//! The catalog of Aiyu Store. App files are kept here, or stay on GitHub Releases when
//! an app wants that.

pub mod auth;
mod catalog;
pub mod db;
mod files;
mod media;
mod publish;
mod site;
#[cfg(test)]
mod tests;

use anyhow::Context;
use axum::{
    Json, Router,
    extract::DefaultBodyLimit,
    http::{HeaderValue, Method, StatusCode, header},
    response::{IntoResponse, Response},
    routing::{get, post, put},
};
use std::{env, net::SocketAddr, path::PathBuf, sync::Arc};
use tower_http::{compression::CompressionLayer, cors::CorsLayer, services::ServeDir, set_header::SetResponseHeaderLayer};

/// Icon and screenshots of one publish together.
const MAX_BODY: usize = 60 * 1024 * 1024;

pub struct Config {
    pub listen: SocketAddr,
    pub data_dir: PathBuf,
    /// The built web frontend. Without it only the API is served.
    pub web_dir: Option<PathBuf>,
    /// The address of the store. GitHub's tokens must be made for it.
    pub audience: String,
    /// Where GitHub's signing keys are. Another address only makes sense for local development.
    pub jwks_url: String,
    /// Only repositories of this GitHub account may publish. Without it publishing is off.
    pub owner_id: Option<u64>,
    /// The store's own repository, which may publish and unlist for the others.
    pub store_repository_id: Option<u64>,
    /// The catalog entry of the desktop store, for its own updates.
    pub store_app_id: String,
}

impl Config {
    pub fn from_env() -> anyhow::Result<Self> {
        let var = |name: &str| env::var(name).ok().filter(|v| !v.is_empty());
        let id = |name: &str| var(name).map(|v| v.parse().with_context(|| format!("{name} must be a number"))).transpose();
        Ok(Self {
            listen: var("STORE_LISTEN").unwrap_or_else(|| "127.0.0.1:8090".into()).parse().context("STORE_LISTEN")?,
            data_dir: var("STORE_DATA_DIR").unwrap_or_else(|| "data".into()).into(),
            web_dir: var("STORE_WEB_DIR").map(Into::into),
            audience: var("STORE_URL").unwrap_or_else(|| "https://store.aiyu.co.in".into()),
            jwks_url: var("STORE_JWKS_URL").unwrap_or_else(|| "https://token.actions.githubusercontent.com/.well-known/jwks".into()),
            owner_id: id("GITHUB_OWNER_ID")?,
            store_repository_id: id("STORE_REPOSITORY_ID")?,
            store_app_id: var("STORE_APP_ID").unwrap_or_else(|| "com.aiyu.store".into()),
        })
    }
}

pub struct AppState {
    pub config: Config,
    pub db: db::Db,
    pub keys: auth::Keys,
    catalog: catalog::Cache,
}

impl AppState {
    pub async fn open(config: Config) -> anyhow::Result<Arc<Self>> {
        tokio::fs::create_dir_all(config.data_dir.join("media")).await.context("create the data folder")?;
        tokio::fs::create_dir_all(config.data_dir.join("files")).await?;
        files::clear_parts(&config.data_dir.join("files"))?;
        let db = db::open(&config.data_dir.join("store.db")).await?;
        if config.owner_id.is_none() {
            tracing::warn!("GITHUB_OWNER_ID is not set: publishing is off");
        }
        Ok(Arc::new(Self { config, db, keys: auth::Keys::default(), catalog: Default::default() }))
    }
}

pub fn router(state: Arc<AppState>) -> Router {
    let folder = |name: &str| {
        Router::new().fallback_service(ServeDir::new(state.config.data_dir.join(name))).layer(
            // Named by content, so a file never changes. A missing one can still arrive: a proxy must not remember that.
            SetResponseHeaderLayer::overriding(header::CACHE_CONTROL, |res: &Response<_>| {
                let failed = res.status().is_client_error() || res.status().is_server_error();
                Some(HeaderValue::from_static(if failed { "no-store" } else { "public, max-age=31536000, immutable" }))
            }),
        )
    };
    let (media, files) = (folder("media"), folder("files"));
    Router::new()
        .route("/healthz", get(|| async { "ok" }))
        .route("/api/v1/catalog", get(catalog::list))
        .route("/api/v1/apps/{id}", get(catalog::app))
        .route("/api/v1/updater/{target}/{arch}/{version}", get(catalog::updater))
        .route("/api/v1/publish", post(publish::publish).layer(DefaultBodyLimit::max(MAX_BODY)))
        .route("/api/v1/files/{sha256}/{name}", put(files::upload))
        .route("/api/v1/apps/{id}/unlist", post(publish::unlist))
        .nest_service("/media", media)
        .fallback(site::page)
        .layer(CompressionLayer::new())
        // Not compressed: they are already, and a player asks for parts of them.
        .nest_service("/files", files)
        // Everything readable is public; the desktop app and local development come from another origin.
        .layer(CorsLayer::new().allow_origin(tower_http::cors::Any).allow_methods([Method::GET]))
        .layer(SetResponseHeaderLayer::overriding(header::X_CONTENT_TYPE_OPTIONS, HeaderValue::from_static("nosniff")))
        .with_state(state)
}

pub enum ApiError {
    Refused(StatusCode, String),
    Internal(anyhow::Error),
}

pub type ApiResult<T> = Result<T, ApiError>;

impl ApiError {
    pub fn bad(message: impl Into<String>) -> Self {
        Self::Refused(StatusCode::UNPROCESSABLE_ENTITY, message.into())
    }
    pub fn forbidden(message: impl Into<String>) -> Self {
        Self::Refused(StatusCode::FORBIDDEN, message.into())
    }
    pub fn not_found() -> Self {
        Self::Refused(StatusCode::NOT_FOUND, "not found".into())
    }
}

impl<E: Into<anyhow::Error>> From<E> for ApiError {
    fn from(err: E) -> Self {
        Self::Internal(err.into())
    }
}

impl IntoResponse for ApiError {
    fn into_response(self) -> Response {
        let (status, message) = match self {
            Self::Refused(status, message) => (status, message),
            Self::Internal(err) => {
                tracing::error!(error = %format!("{err:#}"), "request failed");
                (StatusCode::INTERNAL_SERVER_ERROR, "internal error".into())
            }
        };
        (status, Json(serde_json::json!({ "error": message }))).into_response()
    }
}
