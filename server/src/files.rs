//! Files of apps whose repository is private. GitHub gives them to nobody without a login, so they are kept here, under
//! the hash of their content.

use crate::{ApiError, ApiResult, AppState, auth, publish::is_sha256};
use axum::{
    body::Body,
    extract::{Path, State},
    http::{HeaderMap, StatusCode},
};
use http_body_util::BodyExt;
use sha2::{Digest, Sha256};
use std::{
    path::PathBuf,
    sync::{
        Arc,
        atomic::{AtomicU64, Ordering},
    },
};
use tokio::io::AsyncWriteExt;

const MAX_FILE: u64 = 1024 * 1024 * 1024;
/// Nothing that a browser would run as a page of the store.
const KINDS: [&str; 6] = ["apk", "appimage", "deb", "exe", "mp4", "webm"];

fn is_name(name: &str) -> bool {
    let fits = name.len() <= 200 && !name.starts_with('.') && name.bytes().all(|b| b.is_ascii_alphanumeric() || b"._+-".contains(&b));
    fits && name.rsplit_once('.').is_some_and(|(_, kind)| KINDS.contains(&kind.to_ascii_lowercase().as_str()))
}

/// Where the file of `/files/<sha256>/<name>` lies, if the address is a proper one and the file is there.
pub fn find(state: &AppState, url: &str) -> Option<(String, PathBuf)> {
    let (sha256, name) = url.strip_prefix("/files/")?.split_once('/')?;
    let path = state.config.data_dir.join("files").join(sha256).join(name);
    (is_sha256(sha256) && is_name(name) && path.is_file()).then(|| (sha256.into(), path))
}

pub async fn upload(State(state): State<Arc<AppState>>, Path((sha256, name)): Path<(String, String)>, headers: HeaderMap, mut body: Body) -> ApiResult<StatusCode> {
    auth::check(&state.config, &state.keys, &headers).await?;
    if !is_sha256(&sha256) || !is_name(&name) {
        return Err(ApiError::bad(format!("{name}: only {} files with plain names are kept here", KINDS.join(", "))));
    }
    // shortcut: files of earlier versions stay on disk, clean them up when the folder grows noticeably.
    let folder = state.config.data_dir.join("files").join(&sha256);
    if folder.join(&name).is_file() {
        return Ok(StatusCode::NO_CONTENT);
    }
    static COUNT: AtomicU64 = AtomicU64::new(0);
    let part = state.config.data_dir.join("files").join(format!("{}-{}.part", std::process::id(), COUNT.fetch_add(1, Ordering::Relaxed)));
    let result = async {
        let mut file = tokio::fs::File::create(&part).await?;
        let (mut digest, mut size) = (Sha256::new(), 0);
        while let Some(frame) = body.frame().await {
            let Ok(data) = frame.map_err(|_| ApiError::bad("the upload was cut off"))?.into_data() else { continue };
            size += data.len() as u64;
            if size > MAX_FILE {
                return Err(ApiError::Refused(StatusCode::PAYLOAD_TOO_LARGE, "a file can have 1 GB at most".into()));
            }
            digest.update(&data);
            file.write_all(&data).await?;
        }
        file.sync_all().await?;
        if hex::encode(digest.finalize()) != sha256 {
            return Err(ApiError::bad(format!("{name}: the content does not have this sha256")));
        }
        tokio::fs::create_dir_all(&folder).await?;
        tokio::fs::rename(&part, folder.join(&name)).await?;
        Ok(StatusCode::CREATED)
    }
    .await;
    if result.is_err() {
        let _ = tokio::fs::remove_file(&part).await;
    }
    result
}
