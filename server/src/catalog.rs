use crate::{ApiError, ApiResult, AppState};
use axum::{
    Json,
    body::Bytes,
    extract::{Path, State},
    http::{HeaderMap, StatusCode, header},
    response::{IntoResponse, Response},
};
use semver::Version;
use serde::Serialize;
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use std::{
    collections::{BTreeMap, HashMap},
    sync::Arc,
};
use tokio::sync::RwLock;

/// The finished catalog response. A publish throws it away.
#[derive(Default)]
pub struct Cache(RwLock<Option<(String, Bytes)>>);

impl Cache {
    pub async fn clear(&self) {
        *self.0.write().await = None;
    }
}

#[derive(sqlx::FromRow)]
struct AppRow {
    id: String,
    repository: String,
    private: bool,
    name: String,
    tagline: String,
    description: String,
    category: String,
    website: Option<String>,
    web: Option<String>,
    video: Option<String>,
    updated_at: String,
}

#[derive(sqlx::FromRow)]
struct ReleaseRow {
    id: i64,
    app_id: String,
    version: String,
    channel: String,
    notes: String,
    published_at: String,
}

#[derive(sqlx::FromRow, Serialize, Clone)]
struct ArtifactRow {
    #[serde(skip)]
    release_id: i64,
    platform: String,
    arch: String,
    kind: String,
    url: String,
    size: i64,
    sha256: String,
    version_code: Option<i64>,
    min_sdk: Option<i64>,
    cert_sha256: Option<String>,
}

#[derive(sqlx::FromRow)]
struct MediaRow {
    app_id: String,
    kind: String,
    platform: Option<String>,
    sha256: String,
    width: i64,
    height: i64,
    color: Option<String>,
}

fn media_url(sha256: &str) -> String {
    format!("/media/{sha256}.webp")
}

fn parsed(version: &str) -> Version {
    Version::parse(version).unwrap_or(Version::new(0, 0, 0))
}

/// The newest release that has files for a platform, per platform and channel. The clients pick by their channel.
fn builds(releases: &[&ReleaseRow], files: &HashMap<i64, Vec<ArtifactRow>>) -> Vec<Value> {
    let mut newest: BTreeMap<(&str, &str), &ReleaseRow> = BTreeMap::new();
    for release in releases {
        for file in files.get(&release.id).into_iter().flatten() {
            let best = newest.entry((&file.platform, &release.channel)).or_insert(release);
            if parsed(&release.version) > parsed(&best.version) {
                *best = release;
            }
        }
    }
    newest
        .into_iter()
        .map(|((platform, channel), release)| {
            json!({
                "platform": platform,
                "channel": channel,
                "version": release.version,
                "published_at": release.published_at,
                "artifacts": files[&release.id].iter().filter(|a| a.platform == platform).collect::<Vec<_>>(),
            })
        })
        .collect()
}

fn by_release(rows: Vec<ArtifactRow>) -> HashMap<i64, Vec<ArtifactRow>> {
    let mut map: HashMap<i64, Vec<ArtifactRow>> = HashMap::new();
    for row in rows {
        map.entry(row.release_id).or_default().push(row);
    }
    map
}

async fn build(state: &AppState) -> anyhow::Result<Bytes> {
    let apps: Vec<AppRow> = sqlx::query_as("SELECT * FROM apps WHERE listed = 1 ORDER BY name COLLATE NOCASE").fetch_all(&state.db).await?;
    let releases: Vec<ReleaseRow> = sqlx::query_as("SELECT id, app_id, version, channel, '' AS notes, published_at FROM releases").fetch_all(&state.db).await?;
    let files = by_release(sqlx::query_as("SELECT * FROM artifacts ORDER BY id").fetch_all(&state.db).await?);
    let icons: Vec<MediaRow> = sqlx::query_as("SELECT * FROM media WHERE kind = 'icon'").fetch_all(&state.db).await?;
    let icons: HashMap<&str, &MediaRow> = icons.iter().map(|m| (m.app_id.as_str(), m)).collect();
    let mut of_app: HashMap<&str, Vec<&ReleaseRow>> = HashMap::new();
    for release in &releases {
        of_app.entry(&release.app_id).or_default().push(release);
    }
    let apps: Vec<Value> = apps
        .iter()
        .map(|app| {
            let icon = icons.get(app.id.as_str());
            json!({
                "id": app.id,
                "name": app.name,
                "tagline": app.tagline,
                "category": app.category,
                "icon": icon.map(|m| media_url(&m.sha256)),
                "color": icon.and_then(|m| m.color.as_deref()),
                "web": app.web,
                "updated_at": app.updated_at,
                "builds": builds(of_app.get(app.id.as_str()).map(Vec::as_slice).unwrap_or_default(), &files),
            })
        })
        .collect();
    Ok(serde_json::to_vec(&json!({ "apps": apps }))?.into())
}

pub async fn list(State(state): State<Arc<AppState>>, headers: HeaderMap) -> ApiResult<Response> {
    let cached = state.catalog.0.read().await.clone();
    let (etag, body) = match cached {
        Some(found) => found,
        None => {
            // Built under the lock: a publish that lands meanwhile clears it afterwards, never before.
            let mut slot = state.catalog.0.write().await;
            let body = build(&state).await?;
            // Weak, because compression changes the bytes.
            let fresh = (format!("W/\"{}\"", &hex::encode(Sha256::digest(&body))[..32]), body);
            *slot = Some(fresh.clone());
            fresh
        }
    };
    let caching = [(header::ETAG, etag.clone()), (header::CACHE_CONTROL, "no-cache".into())];
    if headers.get(header::IF_NONE_MATCH).is_some_and(|v| v.as_bytes() == etag.as_bytes()) {
        return Ok((StatusCode::NOT_MODIFIED, caching).into_response());
    }
    Ok((caching, [(header::CONTENT_TYPE, "application/json")], body).into_response())
}

/// Markdown from a repository, as HTML that is safe to show.
/// `- !fix(web): Text` becomes `- Text`. The projects start commits with such a marker to release them, and it lands in
/// the notes that GitHub collects from the commits.
fn without_marker(line: &str) -> String {
    let start = line.find(|c: char| !(c.is_whitespace() || c == '-' || c == '*')).unwrap_or(line.len());
    let (bullet, text) = line.split_at(start);
    let Some(rest) = text.strip_prefix('!') else { return line.into() };
    let word = rest.find(|c: char| !c.is_ascii_lowercase()).unwrap_or(rest.len());
    let mut after = &rest[word..];
    if let Some((_, end)) = after.strip_prefix('(').and_then(|scope| scope.split_once(')')) {
        after = end;
    }
    let marked = word > 0 && after.starts_with([' ', ':']);
    if marked { format!("{bullet}{}", after.trim_start_matches([' ', ':'])) } else { line.into() }
}

fn html(markdown: &str) -> String {
    let markdown = &markdown.lines().map(without_marker).collect::<Vec<_>>().join("\n");
    use pulldown_cmark::{Options, Parser, html::push_html};
    let mut out = String::new();
    push_html(&mut out, Parser::new_ext(markdown, Options::ENABLE_TABLES | Options::ENABLE_STRIKETHROUGH | Options::ENABLE_TASKLISTS));
    ammonia::clean(&out)
}

pub async fn app(State(state): State<Arc<AppState>>, Path(id): Path<String>) -> ApiResult<Json<Value>> {
    let app: AppRow =
        sqlx::query_as("SELECT * FROM apps WHERE id = ? AND listed = 1").bind(&id).fetch_optional(&state.db).await?.ok_or_else(ApiError::not_found)?;
    let mut releases: Vec<ReleaseRow> = sqlx::query_as("SELECT * FROM releases WHERE app_id = ?").bind(&id).fetch_all(&state.db).await?;
    releases.sort_by_key(|r| std::cmp::Reverse(parsed(&r.version)));
    let files = by_release(
        sqlx::query_as("SELECT a.* FROM artifacts a JOIN releases r ON r.id = a.release_id WHERE r.app_id = ? ORDER BY a.id")
            .bind(&id)
            .fetch_all(&state.db)
            .await?,
    );
    let media: Vec<MediaRow> = sqlx::query_as("SELECT * FROM media WHERE app_id = ? ORDER BY position").bind(&id).fetch_all(&state.db).await?;
    let icon = media.iter().find(|m| m.kind == "icon");
    Ok(Json(json!({
        "id": app.id,
        "name": app.name,
        "tagline": app.tagline,
        "category": app.category,
        "website": app.website,
        "web": app.web,
        "video": app.video,
        "repository": (!app.private).then_some(&app.repository),
        "description": app.description,
        "description_html": html(&app.description),
        "updated_at": app.updated_at,
        "icon": icon.map(|m| media_url(&m.sha256)),
        "color": icon.and_then(|m| m.color.as_deref()),
        "screenshots": media.iter().filter(|m| m.kind == "screenshot").map(|m| json!({
            "platform": m.platform, "url": media_url(&m.sha256), "width": m.width, "height": m.height,
        })).collect::<Vec<_>>(),
        "builds": builds(&releases.iter().collect::<Vec<_>>(), &files),
        "releases": releases.iter().map(|r| json!({
            "version": r.version, "channel": r.channel, "published_at": r.published_at, "notes": r.notes, "notes_html": html(&r.notes),
        })).collect::<Vec<_>>(),
    })))
}

/// The desktop store asks for its own update, in the form Tauri's updater expects. 204 means there is none.
pub async fn updater(State(state): State<Arc<AppState>>, Path((target, arch, version)): Path<(String, String, String)>) -> ApiResult<Response> {
    let current = Version::parse(&version).map_err(|e| ApiError::bad(format!("version: {e}")))?;
    let rows: Vec<(String, String, String, String, String, String)> = sqlx::query_as(
        "SELECT r.version, r.channel, r.notes, r.published_at, a.url, a.signature FROM artifacts a
         JOIN releases r ON r.id = a.release_id JOIN apps p ON p.id = r.app_id
         WHERE p.id = ? AND p.listed = 1 AND a.platform = ? AND a.arch = ? AND a.signature IS NOT NULL",
    )
    .bind(&state.config.store_app_id)
    .bind(&target)
    .bind(&arch)
    .fetch_all(&state.db)
    .await?;
    // A stable store stays on stable releases.
    let newest = rows.into_iter().filter(|r| !current.pre.is_empty() || r.1 == "stable").max_by_key(|r| parsed(&r.0));
    Ok(match newest {
        Some((version, _, notes, pub_date, url, signature)) if parsed(&version) > current => {
            // The updater needs a whole address.
            let url = if url.starts_with('/') { format!("{}{url}", state.config.audience) } else { url };
            Json(json!({ "version": version, "notes": notes, "pub_date": pub_date, "url": url, "signature": signature })).into_response()
        }
        _ => StatusCode::NO_CONTENT.into_response(),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn release_markers_are_not_shown() {
        for (line, shown) in [
            ("- !alpha(all) : Release LAN media", "- Release LAN media"),
            ("* !docs: restore pictures", "* restore pictures"),
            ("- !fix release(App) : Ship it", "- release(App) : Ship it"),
            ("- web(Player) : Play !important", "- web(Player) : Play !important"),
            ("![picture](a.png)", "![picture](a.png)"),
            ("- !important!", "- !important!"),
            ("", ""),
        ] {
            assert_eq!(without_marker(line), shown);
        }
        assert_eq!(html("- !beta: One\n- Two").replace('\n', ""), "<ul><li>One</li><li>Two</li></ul>");
    }
}
