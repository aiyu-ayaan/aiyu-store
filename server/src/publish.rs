use crate::{ApiError, ApiResult, AppState, auth, db, files, media};
use anyhow::Context;
use axum::{
    Json,
    extract::{Multipart, Path, State},
    http::{HeaderMap, StatusCode},
};
use semver::Version;
use serde::Deserialize;
use serde_json::{Value, json};
use std::{sync::Arc, time::Duration};

const MAX_SCREENSHOTS: usize = 16;

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Manifest {
    id: String,
    name: String,
    tagline: String,
    category: String,
    #[serde(default)]
    website: Option<String>,
    /// Where the app runs in a browser. Such an app needs no files.
    #[serde(default)]
    web: Option<String>,
    /// The launch video, as a link into the repository or one of its releases.
    #[serde(default)]
    video: Option<String>,
    description: String,
    version: String,
    #[serde(default)]
    notes: String,
    published_at: chrono::DateTime<chrono::Utc>,
    artifacts: Vec<Artifact>,
    /// The releases before this one, for the list of changes. They cannot be installed from here.
    #[serde(default)]
    history: Vec<Past>,
    /// Whose app this is. Only the store's own repository may name another one than itself.
    repository: String,
    repository_id: u64,
    /// Only read from the store's own repository. For the others GitHub's token says it.
    #[serde(default)]
    private: bool,
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Past {
    version: Version,
    notes: String,
    published_at: chrono::DateTime<chrono::Utc>,
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Artifact {
    platform: String,
    arch: String,
    kind: String,
    url: String,
    size: i64,
    sha256: String,
    version_code: Option<i64>,
    min_sdk: Option<i64>,
    cert_sha256: Option<String>,
    signature: Option<String>,
}

pub fn channel(version: &Version) -> &'static str {
    match version.pre.split('.').next().unwrap_or_default() {
        "" => "stable",
        "beta" | "rc" => "beta",
        _ => "alpha",
    }
}

pub fn is_sha256(text: &str) -> bool {
    text.len() == 64 && text.bytes().all(|b| matches!(b, b'0'..=b'9' | b'a'..=b'f'))
}

/// GitHub's page of a file becomes the file itself.
fn video_file(link: &str, repository: &str) -> Option<String> {
    let path = link.strip_prefix(&format!("https://github.com/{repository}/"))?;
    let path = path.strip_prefix("blob/").map(|p| format!("raw/{p}")).unwrap_or_else(|| path.into());
    let inside = path.starts_with("raw/") || path.starts_with("releases/download/");
    let plays = path.ends_with(".mp4") || path.ends_with(".webm");
    (inside && plays && !path.contains("..") && !path.contains(['?', '#', '\\'])).then(|| format!("https://github.com/{repository}/{path}"))
}

impl Manifest {
    fn check(&self, state: &AppState) -> Result<Version, String> {
        let slug = |text: &str, extra: &[u8]| {
            !text.is_empty() && text.bytes().all(|b| b.is_ascii_alphanumeric() || extra.contains(&b))
        };
        if self.id.len() > 100 || !slug(&self.id, b"._-") {
            return Err("id: letters, digits, dots, dashes and underscores only".into());
        }
        if self.category.len() > 40 || !slug(&self.category, b"-") {
            return Err("category: letters, digits and dashes only".into());
        }
        for (field, text, max) in [("name", &self.name, 60), ("tagline", &self.tagline, 120), ("description", &self.description, 20_000)] {
            if text.trim().is_empty() || text.chars().count() > max {
                return Err(format!("{field}: between 1 and {max} characters"));
            }
        }
        for (field, link) in [("website", &self.website), ("web", &self.web)] {
            if link.as_deref().is_some_and(|l| !l.starts_with("https://")) {
                return Err(format!("{field}: must start with https://"));
            }
        }
        let kept = |url: &str| files::find(state, url);
        if self.private {
            // The page is public, so nothing on it may lead to the repository.
            let home = format!("github.com/{}", self.repository).to_lowercase();
            if [&self.website, &self.web].into_iter().flatten().any(|l| l.to_lowercase().contains(&home)) {
                return Err("website: the repository is private, so the store must not link to it".into());
            }
        }
        let outside = |v: &str| !self.private && video_file(v, &self.repository).is_some();
        if self.video.as_deref().is_some_and(|v| kept(v).is_none() && !outside(v)) {
            return Err(format!("video: must be uploaded, or the GitHub link of an .mp4 or .webm file in {}", self.repository));
        }
        let version = Version::parse(&self.version).map_err(|e| format!("version {}: {e}", self.version))?;
        if self.artifacts.is_empty() && self.web.is_none() {
            return Err("no installable file in this release".into());
        }
        let home = format!("https://github.com/{}/releases/download/", self.repository);
        for a in &self.artifacts {
            let fits = match a.kind.as_str() {
                "apk" => a.platform == "android",
                "appimage" | "deb" => a.platform == "linux",
                "exe" => a.platform == "windows",
                "zip" => a.platform == "chrome",
                _ => false,
            };
            if !fits {
                return Err(format!("a file of kind {} does not belong to {}", a.kind, a.platform));
            }
            if self.private || a.url.starts_with("/files/") {
                let same = |(sha256, path): (String, std::path::PathBuf)| sha256 == a.sha256 && path.metadata().is_ok_and(|m| m.len() == a.size as u64);
                if !kept(&a.url).is_some_and(same) {
                    return Err(format!("{} was not uploaded", a.url));
                }
            } else if !a.url.starts_with(&home) {
                return Err(format!("{} is not a release file of {}", a.url, self.repository));
            }
            if a.size <= 0 || !is_sha256(&a.sha256) || !slug(&a.arch, b"_-") {
                return Err(format!("{}: size, sha256 or arch is wrong", a.url));
            }
            if a.kind == "apk" && (a.version_code.is_none() || !a.cert_sha256.as_deref().is_some_and(is_sha256)) {
                return Err(format!("{}: an APK needs its version code and certificate", a.url));
            }
        }
        Ok(version)
    }
}

/// `android/01.png` belongs to Android, `desktop/01.png` to the desktop.
struct Screenshot {
    platform: String,
    name: String,
    data: axum::body::Bytes,
}

pub async fn publish(State(state): State<Arc<AppState>>, headers: HeaderMap, mut form: Multipart) -> ApiResult<Json<Value>> {
    let publisher = auth::check(&state.config, &state.keys, &headers).await?;

    let (mut manifest, mut icon, mut shots) = (None, None, Vec::new());
    let broken = |e: axum::extract::multipart::MultipartError| ApiError::Refused(e.status(), e.body_text());
    while let Some(field) = form.next_field().await.map_err(broken)? {
        match field.name().unwrap_or_default() {
            "manifest" => {
                let bytes = field.bytes().await.map_err(broken)?;
                manifest = Some(serde_json::from_slice::<Manifest>(&bytes).map_err(|e| ApiError::bad(format!("manifest: {e}")))?);
            }
            "icon" => icon = Some(field.bytes().await.map_err(broken)?),
            "screenshot" => {
                let path = field.file_name().unwrap_or_default().to_owned();
                let (platform, name) = path.split_once('/').filter(|(p, _)| matches!(*p, "android" | "desktop")).ok_or_else(|| {
                    ApiError::bad(format!("screenshot {path}: must be in android/ or desktop/"))
                })?;
                shots.push(Screenshot { platform: platform.into(), name: name.into(), data: field.bytes().await.map_err(broken)? });
            }
            other => return Err(ApiError::bad(format!("unknown field {other}"))),
        }
    }
    let mut manifest = manifest.ok_or_else(|| ApiError::bad("manifest is missing"))?;
    let icon = icon.ok_or_else(|| ApiError::bad("icon is missing"))?;
    if shots.len() > MAX_SCREENSHOTS {
        return Err(ApiError::bad(format!("at most {MAX_SCREENSHOTS} screenshots")));
    }
    if !publisher.is_store && (manifest.repository_id != publisher.repository_id || manifest.repository != publisher.repository) {
        return Err(ApiError::forbidden(format!("{} cannot publish for {}", publisher.repository, manifest.repository)));
    }
    if !publisher.is_store {
        manifest.private = publisher.private;
    }
    if manifest.private {
        manifest.history.clear(); // written for people who can see the repository
    } else {
        manifest.video = manifest.video.map(|v| video_file(&v, &manifest.repository).unwrap_or(v));
    }
    let version = manifest.check(&state).map_err(ApiError::bad)?;
    let owner: Option<i64> = sqlx::query_scalar("SELECT repository_id FROM apps WHERE id = ?").bind(&manifest.id).fetch_optional(&state.db).await?;
    if owner.is_some_and(|id| id != manifest.repository_id as i64) {
        return Err(ApiError::forbidden(format!("{} belongs to another repository", manifest.id)));
    }

    shots.sort_by(|a, b| (&a.platform, &a.name).cmp(&(&b.platform, &b.name)));
    let folder = state.config.data_dir.join("media");
    // shortcut: images of earlier publishes stay on disk, clean them up when the folder grows noticeably.
    let images = tokio::task::spawn_blocking(move || -> anyhow::Result<_> {
        let mut stored = vec![("icon", None, media::store(&folder, &icon, true).context("icon")?)];
        for shot in shots {
            let picture = media::store(&folder, &shot.data, false).with_context(|| format!("screenshot {}/{}", shot.platform, shot.name))?;
            stored.push(("screenshot", Some(shot.platform), picture));
        }
        Ok(stored)
    })
    .await?
    .map_err(|e| ApiError::bad(format!("{e:#}")))?;

    let now = db::now();
    let mut tx = state.db.begin_with("BEGIN IMMEDIATE").await?;
    let known: Vec<String> = sqlx::query_scalar("SELECT version FROM releases WHERE app_id = ?").bind(&manifest.id).fetch_all(&mut *tx).await?;
    // Publishing an old release again must not bring back its old description.
    let newest = known.iter().filter_map(|v| Version::parse(v).ok()).all(|v| v <= version);
    if newest {
        // The owner is checked again here: two first publishes may have raced. An unlisted app stays hidden when its
        // next release publishes itself; only the store's own repository lists it again.
        let changed = sqlx::query(
            "INSERT INTO apps (id, repository_id, repository, name, tagline, description, category, website, created_at, updated_at, web, video)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?9, ?11, ?12)
             ON CONFLICT (id) DO UPDATE SET repository = ?3, name = ?4, tagline = ?5, description = ?6, category = ?7, website = ?8,
                listed = MAX(listed, ?10), updated_at = ?9, web = ?11, video = ?12
             WHERE repository_id = ?2",
        )
        .bind(&manifest.id)
        .bind(manifest.repository_id as i64)
        .bind(&manifest.repository)
        .bind(&manifest.name)
        .bind(&manifest.tagline)
        .bind(&manifest.description)
        .bind(manifest.category.to_lowercase())
        .bind(&manifest.website)
        .bind(&now)
        .bind(publisher.is_store)
        .bind(&manifest.web)
        .bind(&manifest.video)
        .execute(&mut *tx)
        .await?;
        if changed.rows_affected() == 0 {
            return Err(ApiError::forbidden(format!("{} belongs to another repository", manifest.id)));
        }
        sqlx::query("DELETE FROM media WHERE app_id = ?").bind(&manifest.id).execute(&mut *tx).await?;
        for (position, (kind, platform, image)) in images.iter().enumerate() {
            sqlx::query("INSERT INTO media (app_id, kind, platform, position, sha256, width, height, color) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
                .bind(&manifest.id)
                .bind(kind)
                .bind(platform)
                .bind(position as i64)
                .bind(&image.sha256)
                .bind(image.width)
                .bind(image.height)
                .bind(&image.color)
                .execute(&mut *tx)
                .await?;
        }
    }
    sqlx::query("UPDATE apps SET private = ? WHERE id = ?").bind(manifest.private).bind(&manifest.id).execute(&mut *tx).await?;
    if manifest.private {
        // Left from the time when the repository was public: the links are dead now and would show its name.
        sqlx::query("DELETE FROM artifacts WHERE url NOT LIKE '/files/%' AND release_id IN (SELECT id FROM releases WHERE app_id = ?)")
            .bind(&manifest.id)
            .execute(&mut *tx)
            .await?;
        sqlx::query("UPDATE apps SET video = NULL WHERE id = ? AND video NOT LIKE '/files/%'").bind(&manifest.id).execute(&mut *tx).await?;
    }
    let release: i64 = sqlx::query_scalar(
        "INSERT INTO releases (app_id, version, channel, notes, published_at) VALUES (?1, ?2, ?3, ?4, ?5)
         ON CONFLICT (app_id, version) DO UPDATE SET notes = ?4 RETURNING id",
    )
    .bind(&manifest.id)
    .bind(version.to_string())
    .bind(channel(&version))
    .bind(&manifest.notes)
    .bind(manifest.published_at.to_rfc3339_opts(chrono::SecondsFormat::Secs, true))
    .fetch_one(&mut *tx)
    .await?;
    for past in manifest.history.iter().filter(|p| p.version < version) {
        sqlx::query(
            "INSERT INTO releases (app_id, version, channel, notes, published_at) VALUES (?1, ?2, ?3, ?4, ?5)
             ON CONFLICT (app_id, version) DO UPDATE SET notes = ?4",
        )
        .bind(&manifest.id)
        .bind(past.version.to_string())
        .bind(channel(&past.version))
        .bind(&past.notes)
        .bind(past.published_at.to_rfc3339_opts(chrono::SecondsFormat::Secs, true))
        .execute(&mut *tx)
        .await?;
    }
    // A release can be rebuilt in place, with other files under the same version.
    sqlx::query("DELETE FROM artifacts WHERE release_id = ?").bind(release).execute(&mut *tx).await?;
    for a in &manifest.artifacts {
        sqlx::query(
            "INSERT INTO artifacts (release_id, platform, arch, kind, url, size, sha256, version_code, min_sdk, cert_sha256, signature)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        )
        .bind(release)
        .bind(&a.platform)
        .bind(&a.arch)
        .bind(&a.kind)
        .bind(&a.url)
        .bind(a.size)
        .bind(&a.sha256)
        .bind(a.version_code)
        .bind(a.min_sdk)
        .bind(&a.cert_sha256)
        .bind(&a.signature)
        .execute(&mut *tx)
        .await?;
    }
    log(&mut tx, &manifest.id, &publisher, "publish", &now).await?;
    tx.commit().await?;
    // The release is published, whatever happens to old files.
    if let Err(err) = files::clean(&state, &manifest.id, Duration::from_secs(24 * 3600)).await {
        tracing::warn!(error = %format!("{err:#}"), "old files were not deleted");
    }
    state.catalog.clear().await;
    tracing::info!(app = manifest.id, %version, repository = publisher.repository, "published");
    Ok(Json(json!({ "id": manifest.id, "version": version.to_string(), "channel": channel(&version) })))
}

pub async fn unlist(State(state): State<Arc<AppState>>, Path(id): Path<String>, headers: HeaderMap) -> ApiResult<StatusCode> {
    let publisher = auth::check(&state.config, &state.keys, &headers).await?;
    if !publisher.is_store {
        return Err(ApiError::forbidden("only the store's own repository can unlist an app"));
    }
    let now = db::now();
    let mut tx = state.db.begin_with("BEGIN IMMEDIATE").await?;
    let hidden = sqlx::query("UPDATE apps SET listed = 0, updated_at = ? WHERE id = ?").bind(&now).bind(&id).execute(&mut *tx).await?;
    if hidden.rows_affected() == 0 {
        return Err(ApiError::not_found());
    }
    log(&mut tx, &id, &publisher, "unlist", &now).await?;
    tx.commit().await?;
    state.catalog.clear().await;
    Ok(StatusCode::NO_CONTENT)
}

async fn log(tx: &mut sqlx::SqliteConnection, app: &str, publisher: &auth::Publisher, action: &str, at: &str) -> sqlx::Result<()> {
    sqlx::query("INSERT INTO publishes (app_id, repository, run_id, action, at) VALUES (?, ?, ?, ?, ?)")
        .bind(app)
        .bind(&publisher.repository)
        .bind(&publisher.run_id)
        .bind(action)
        .bind(at)
        .execute(tx)
        .await?;
    Ok(())
}
