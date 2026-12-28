//! The web frontend: one page for every address, with the title and preview of the app it shows.

use crate::{ApiError, ApiResult, AppState};
use axum::{
    extract::{Request, State},
    http::{HeaderValue, StatusCode, header},
    response::{Html, IntoResponse, Response},
};
use std::sync::Arc;
use tower::ServiceExt;
use tower_http::services::ServeDir;

fn escape(text: &str) -> String {
    text.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;").replace('"', "&quot;")
}

/// Replaces everything from the title to the description of the built page.
fn with_head(page: &str, head: &str) -> Option<String> {
    let start = page.find("<title>")?;
    let description = start + page[start..].find("name=\"description\"")?;
    let end = description + page[description..].find('>')? + 1;
    Some(format!("{}{head}{}", &page[..start], &page[end..]))
}

pub async fn page(State(state): State<Arc<AppState>>, request: Request) -> ApiResult<Response> {
    let Some(folder) = &state.config.web_dir else { return Err(ApiError::not_found()) };
    let path = request.uri().path().to_owned();
    if !matches!(path.as_str(), "/" | "/index.html" | "/get" | "/library" | "/my" | "/update") && !path.starts_with("/apps/") {
        let mut response = ServeDir::new(folder).append_index_html_on_directories(false).oneshot(request).await?.into_response();
        if response.status().is_success() && path.starts_with("/_astro/") {
            // The names hold a hash of the content.
            response.headers_mut().insert(header::CACHE_CONTROL, HeaderValue::from_static("public, max-age=31536000, immutable"));
        }
        return Ok(response);
    }
    let html = tokio::fs::read_to_string(folder.join("index.html")).await?;
    let caching = [(header::CACHE_CONTROL, "no-cache")];
    let Some(id) = path.strip_prefix("/apps/") else { return Ok((caching, Html(html)).into_response()) };
    let app: Option<(String, String, Option<String>)> = sqlx::query_as(
        "SELECT a.name, a.tagline, m.sha256 FROM apps a LEFT JOIN media m ON m.app_id = a.id AND m.kind = 'icon' WHERE a.id = ? AND a.listed = 1",
    )
    .bind(id)
    .fetch_optional(&state.db)
    .await?;
    let Some((name, tagline, icon)) = app else { return Ok((StatusCode::NOT_FOUND, caching, Html(html)).into_response()) };
    let (name, tagline, url) = (escape(&name), escape(&tagline), escape(&state.config.audience));
    let image = icon.map(|sha| format!(r#"<meta property="og:image" content="{url}/media/{sha}.webp">"#)).unwrap_or_default();
    let head = format!(
        r#"<title>{name} · Aiyu Store</title><meta name="description" content="{tagline}"><meta property="og:title" content="{name}"><meta property="og:description" content="{tagline}">{image}"#
    );
    Ok((caching, Html(with_head(&html, &head).unwrap_or(html))).into_response())
}
