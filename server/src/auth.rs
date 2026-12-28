//! Who may publish: a GitHub Actions run proves its repository with a signed OIDC token, so no app repository
//! holds a secret of the store.

use crate::{ApiError, ApiResult, Config};
use anyhow::Context;
use axum::http::{HeaderMap, StatusCode, header};
use jsonwebtoken::{Algorithm, DecodingKey, Validation, decode, decode_header};
use serde::Deserialize;
use std::{
    collections::HashMap,
    time::{Duration, Instant},
};
use tokio::sync::Mutex;

const ISSUER: &str = "https://token.actions.githubusercontent.com";

/// The repository a run belongs to.
#[derive(Debug)]
pub struct Publisher {
    pub repository: String,
    pub repository_id: u64,
    pub run_id: String,
    /// GitHub says so itself, so nobody has to remember a switch.
    pub private: bool,
    /// The store's own repository, which acts for the others.
    pub is_store: bool,
}

/// GitHub sends the ids as text.
#[derive(Deserialize)]
struct Claims {
    repository: String,
    repository_id: String,
    repository_owner_id: String,
    #[serde(rename = "ref")]
    git_ref: String,
    run_id: String,
    repository_visibility: String,
}

#[derive(Default)]
struct Cached {
    keys: HashMap<String, DecodingKey>,
    fetched: Option<Instant>,
}

/// GitHub's signing keys. They change now and then, so an unknown one is looked up, at most once a minute.
#[derive(Default)]
pub struct Keys(Mutex<Cached>);

impl Keys {
    #[cfg(test)]
    pub async fn insert(&self, kid: &str, key: DecodingKey) {
        self.0.lock().await.keys.insert(kid.into(), key);
    }

    async fn get(&self, kid: &str, jwks: &str) -> anyhow::Result<Option<DecodingKey>> {
        let mut cached = self.0.lock().await;
        if !cached.keys.contains_key(kid) && cached.fetched.is_none_or(|at| at.elapsed() > Duration::from_secs(60)) {
            #[derive(Deserialize)]
            struct Set {
                keys: Vec<Key>,
            }
            #[derive(Deserialize)]
            struct Key {
                kid: String,
                n: String,
                e: String,
            }
            cached.fetched = Some(Instant::now());
            let client = reqwest::Client::builder().timeout(Duration::from_secs(10)).build()?;
            let set: Set = client.get(jwks).send().await?.error_for_status()?.json().await.context("read GitHub's keys")?;
            cached.keys = set
                .keys
                .into_iter()
                .map(|k| Ok((k.kid, DecodingKey::from_rsa_components(&k.n, &k.e)?)))
                .collect::<anyhow::Result<_>>()?;
        }
        Ok(cached.keys.get(kid).cloned())
    }
}

pub async fn check(config: &Config, keys: &Keys, headers: &HeaderMap) -> ApiResult<Publisher> {
    let owner = config.owner_id.ok_or_else(|| ApiError::Refused(StatusCode::SERVICE_UNAVAILABLE, "publishing is off".into()))?;
    let refused = |why: &str| ApiError::Refused(StatusCode::UNAUTHORIZED, why.into());
    let token = headers
        .get(header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok())
        .and_then(|v| v.strip_prefix("Bearer "))
        .ok_or_else(|| refused("a GitHub OIDC token is needed"))?;

    let kid = decode_header(token).ok().and_then(|h| h.kid).ok_or_else(|| refused("the token cannot be read"))?;
    let key = keys.get(&kid, &config.jwks_url).await?.ok_or_else(|| refused("the token is not signed by GitHub"))?;
    let mut rules = Validation::new(Algorithm::RS256);
    rules.set_issuer(&[ISSUER]);
    rules.set_audience(&[&config.audience]);
    rules.set_required_spec_claims(&["exp", "iss", "aud"]);
    let claims = decode::<Claims>(token, &key, &rules).map_err(|e| refused(&format!("the token is not valid: {e}")))?.claims;

    // Ids, not names: they stay the same when an account or repository is renamed. `sub` is not checked, because
    // GitHub changed its default form in 2026.
    if claims.repository_owner_id.parse() != Ok(owner) {
        return Err(ApiError::forbidden(format!("{} does not belong to the owner of this store", claims.repository)));
    }
    let release_ref = claims.git_ref.starts_with("refs/tags/") || matches!(claims.git_ref.as_str(), "refs/heads/main" | "refs/heads/master");
    if !release_ref {
        return Err(ApiError::forbidden(format!("publishing works from main, master or a tag, not from {}", claims.git_ref)));
    }
    let repository_id = claims.repository_id.parse().map_err(|_| refused("the token has no repository id"))?;
    Ok(Publisher {
        is_store: config.store_repository_id == Some(repository_id),
        repository: claims.repository,
        repository_id,
        run_id: claims.run_id,
        private: claims.repository_visibility != "public",
    })
}
