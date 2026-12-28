//! App files and videos that the store hands out itself, under the hash of their content.

use crate::{ApiError, ApiResult, AppState, auth, publish::is_sha256};
use axum::{
    body::Body,
    extract::{Path, Query, State},
    http::{HeaderMap, StatusCode},
};
use http_body_util::BodyExt;
use semver::Version;
use serde::Deserialize;
use sha2::{Digest, Sha256};
use std::{
    collections::HashSet,
    io::{Read, SeekFrom},
    path::PathBuf,
    sync::Arc,
    time::Duration,
};
use tokio::io::{AsyncSeekExt, AsyncWriteExt};

const MAX_FILE: u64 = 1024 * 1024 * 1024;
/// Nothing that a browser would run as a page of the store.
const KINDS: [&str; 7] = ["apk", "appimage", "deb", "exe", "zip", "mp4", "webm"];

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

/// Large files come in pieces, because a proxy in front of the store may limit the size of one request.
#[derive(Deserialize)]
pub struct Piece {
    #[serde(default)]
    offset: u64,
    /// The size of the whole file. Without it this piece is the last one.
    total: Option<u64>,
}

pub async fn upload(
    State(state): State<Arc<AppState>>,
    Path((sha256, name)): Path<(String, String)>,
    Query(piece): Query<Piece>,
    headers: HeaderMap,
    mut body: Body,
) -> ApiResult<StatusCode> {
    auth::check(&state.config, &state.keys, &headers).await?;
    if !is_sha256(&sha256) || !is_name(&name) {
        return Err(ApiError::bad(format!("{name}: only {} files with plain names are kept here", KINDS.join(", "))));
    }
    let all = state.config.data_dir.join("files");
    let folder = all.join(&sha256);
    if folder.join(&name).is_file() {
        return Ok(StatusCode::NO_CONTENT);
    }
    let too_large = || ApiError::Refused(StatusCode::PAYLOAD_TOO_LARGE, "a file can have 1 GB at most".into());
    if piece.total.is_some_and(|t| t > MAX_FILE) {
        return Err(too_large());
    }
    let part = all.join(format!("{sha256}-{name}.part"));
    let mut file = tokio::fs::OpenOptions::new().create(true).truncate(false).write(true).open(&part).await?;
    let there = file.metadata().await?.len();
    if piece.offset > there {
        return Err(ApiError::Refused(StatusCode::CONFLICT, format!("{name}: the next piece starts at {there}")));
    }
    // A piece that was cut off is sent again.
    file.set_len(piece.offset).await?;
    file.seek(SeekFrom::End(0)).await?;
    let mut size = piece.offset;
    while let Some(frame) = body.frame().await {
        let Ok(data) = frame.map_err(|_| ApiError::bad("the upload was cut off"))?.into_data() else { continue };
        size += data.len() as u64;
        if size > piece.total.unwrap_or(MAX_FILE) {
            drop(file);
            tokio::fs::remove_file(&part).await?;
            return Err(too_large());
        }
        file.write_all(&data).await?;
    }
    file.sync_all().await?;
    if piece.total.is_some_and(|t| size < t) {
        return Ok(StatusCode::ACCEPTED);
    }
    let path = part.clone();
    let found = tokio::task::spawn_blocking(move || digest(&path)).await??;
    if found != sha256 {
        tokio::fs::remove_file(&part).await?;
        return Err(ApiError::bad(format!("{name}: the content does not have this sha256")));
    }
    tokio::fs::create_dir_all(&folder).await?;
    tokio::fs::rename(&part, folder.join(&name)).await?;
    Ok(StatusCode::CREATED)
}

fn digest(path: &std::path::Path) -> std::io::Result<String> {
    let mut file = std::fs::File::open(path)?;
    let (mut digest, mut block) = (Sha256::new(), vec![0; 1 << 20]);
    loop {
        match file.read(&mut block)? {
            0 => return Ok(hex::encode(digest.finalize())),
            n => digest.update(&block[..n]),
        }
    }
}

/// Pieces of uploads that nobody will finish after a restart.
pub fn clear_parts(folder: &std::path::Path) -> std::io::Result<()> {
    for entry in std::fs::read_dir(folder)? {
        let path = entry?.path();
        if path.extension().is_some_and(|e| e == "part") {
            std::fs::remove_file(path)?;
        }
    }
    Ok(())
}

/// Forgets the files of `app` that a newer release has replaced, then deletes what no app uses. `age` protects files that
/// were uploaded for a publish which has not arrived yet.
pub async fn clean(state: &AppState, app: &str, age: Duration) -> anyhow::Result<()> {
    let rows: Vec<(i64, String, String, String)> = sqlx::query_as(
        "SELECT a.id, a.platform, r.channel, r.version FROM artifacts a JOIN releases r ON r.id = a.release_id WHERE r.app_id = ? AND a.url LIKE '/files/%'",
    )
    .bind(app)
    .fetch_all(&state.db)
    .await?;
    let version = |text: &str| Version::parse(text).unwrap_or(Version::new(0, 0, 0));
    for (id, platform, channel, own) in &rows {
        if rows.iter().any(|(_, p, c, other)| (p, c) == (platform, channel) && version(other) > version(own)) {
            sqlx::query("DELETE FROM artifacts WHERE id = ?").bind(id).execute(&state.db).await?;
        }
    }
    let used: Vec<String> =
        sqlx::query_scalar("SELECT url FROM artifacts WHERE url LIKE '/files/%' UNION SELECT video FROM apps WHERE video LIKE '/files/%'").fetch_all(&state.db).await?;
    let used: HashSet<&str> = used.iter().filter_map(|url| url.split('/').nth(2)).collect();
    let mut folders = tokio::fs::read_dir(state.config.data_dir.join("files")).await?;
    while let Some(folder) = folders.next_entry().await? {
        let name = folder.file_name();
        let about = folder.metadata().await?;
        let old = about.modified()?.elapsed().unwrap_or_default() >= age;
        if about.is_dir() && old && name.to_str().is_some_and(|n| is_sha256(n) && !used.contains(n)) {
            tokio::fs::remove_dir_all(folder.path()).await?;
        }
    }
    Ok(())
}
