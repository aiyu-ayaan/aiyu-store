use crate::{AppState, Config, router};
use aws_lc_rs::{encoding::AsDer, rsa, signature::KeyPair};
use axum::{
    Router,
    body::{Body, to_bytes},
    http::{Request, StatusCode, header},
};
use jsonwebtoken::{Algorithm, DecodingKey, EncodingKey, Header, encode};
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use std::{
    io::Cursor,
    path::PathBuf,
    sync::{
        LazyLock,
        atomic::{AtomicU32, Ordering},
    },
};
use tower::ServiceExt;

const URL: &str = "https://store.test";
const OWNER: u64 = 7;
const STORE_REPO: u64 = 1;

/// The key that stands for GitHub's, and one that does not.
static KEYS: LazyLock<[rsa::KeyPair; 2]> = LazyLock::new(|| [(); 2].map(|_| rsa::KeyPair::generate(rsa::KeySize::Rsa2048).unwrap()));

fn signer(key: &rsa::KeyPair) -> EncodingKey {
    let der = AsDer::<aws_lc_rs::encoding::Pkcs8V1Der>::as_der(key).unwrap();
    let mut pem = String::from("-----BEGIN PRIVATE KEY-----\n");
    for line in base64(der.as_ref()).as_bytes().chunks(64) {
        pem.push_str(std::str::from_utf8(line).unwrap());
        pem.push('\n');
    }
    pem.push_str("-----END PRIVATE KEY-----\n");
    EncodingKey::from_rsa_pem(pem.as_bytes()).unwrap()
}

fn base64(data: &[u8]) -> String {
    const SET: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    data.chunks(3)
        .flat_map(|c| {
            let n = (c[0] as u32) << 16 | (*c.get(1).unwrap_or(&0) as u32) << 8 | *c.get(2).unwrap_or(&0) as u32;
            (0..4).map(move |i| if i > c.len() { '=' } else { SET[(n >> (18 - 6 * i) & 63) as usize] as char })
        })
        .collect()
}

struct Store {
    app: Router,
    state: std::sync::Arc<AppState>,
    dir: PathBuf,
}

impl Drop for Store {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.dir);
    }
}

impl Store {
    async fn new() -> Self {
        static COUNT: AtomicU32 = AtomicU32::new(0);
        let dir = std::env::temp_dir().join(format!("aiyu-store-test-{}-{}", std::process::id(), COUNT.fetch_add(1, Ordering::Relaxed)));
        let state = AppState::open(Config {
            listen: "127.0.0.1:0".parse().unwrap(),
            data_dir: dir.clone(),
            web_dir: Some(dir.join("web")),
            audience: URL.into(),
            jwks_url: "http://127.0.0.1:9/".into(), // never asked: the key is known
            owner_id: Some(OWNER),
            store_repository_id: Some(STORE_REPO),
            store_app_id: "com.aiyu.store".into(),
        })
        .await
        .unwrap();
        let public = KEYS[0].public_key();
        let key = DecodingKey::from_rsa_raw_components(public.modulus().big_endian_without_leading_zero(), public.exponent().big_endian_without_leading_zero());
        state.keys.insert("github", key).await;
        Self { app: router(state.clone()), state, dir }
    }

    async fn send(&self, request: Request<Body>) -> (StatusCode, header::HeaderMap, Vec<u8>) {
        let response = self.app.clone().oneshot(request).await.unwrap();
        let (parts, body) = response.into_parts();
        (parts.status, parts.headers, to_bytes(body, usize::MAX).await.unwrap().to_vec())
    }

    async fn get(&self, path: &str) -> (StatusCode, Value) {
        let (status, _, body) = self.send(Request::get(path).body(Body::empty()).unwrap()).await;
        (status, serde_json::from_slice(&body).unwrap_or(Value::Null))
    }

    async fn publish(&self, token: &str, manifest: &Value) -> (StatusCode, String) {
        self.publish_with(token, manifest, &png(600, 600)).await
    }

    async fn publish_with(&self, token: &str, manifest: &Value, icon: &[u8]) -> (StatusCode, String) {
        let mut body = Vec::new();
        let mut part = |name: &str, file: Option<&str>, data: &[u8]| {
            let file = file.map(|f| format!("; filename=\"{f}\"")).unwrap_or_default();
            body.extend(format!("--x\r\nContent-Disposition: form-data; name=\"{name}\"{file}\r\n\r\n").bytes());
            body.extend(data);
            body.extend(b"\r\n");
        };
        part("manifest", None, manifest.to_string().as_bytes());
        part("icon", Some("icon.png"), icon);
        part("screenshot", Some("desktop/02.png"), &png(30, 20));
        part("screenshot", Some("desktop/01.png"), &png(40, 20));
        body.extend(b"--x--\r\n");
        let request = Request::post("/api/v1/publish")
            .header(header::AUTHORIZATION, format!("Bearer {token}"))
            .header(header::CONTENT_TYPE, "multipart/form-data; boundary=x")
            .body(Body::from(body))
            .unwrap();
        let (status, _, body) = self.send(request).await;
        (status, String::from_utf8(body).unwrap())
    }
}

fn png(width: u32, height: u32) -> Vec<u8> {
    let mut out = Cursor::new(Vec::new());
    image::RgbaImage::from_pixel(width, height, image::Rgba([90, 120, 250, 255])).write_to(&mut out, image::ImageFormat::Png).unwrap();
    out.into_inner()
}

fn claims(repository: &str, id: u64) -> Value {
    json!({
        "iss": "https://token.actions.githubusercontent.com",
        "aud": URL,
        "exp": chrono::Utc::now().timestamp() + 300,
        "repository": repository,
        "repository_id": id.to_string(),
        "repository_owner_id": OWNER.to_string(),
        "ref": "refs/heads/master",
        "run_id": "42",
        "repository_visibility": "public",
    })
}

fn sign(claims: &Value, key: usize) -> String {
    let mut head = Header::new(Algorithm::RS256);
    head.kid = Some("github".into());
    encode(&head, claims, &signer(&KEYS[key])).unwrap()
}

fn tasker() -> String {
    sign(&claims("aiyu/tasker", 10), 0)
}

fn manifest(version: &str) -> Value {
    json!({
        "id": "com.aiyu.tasker", "name": "Tasker", "tagline": "Project manager", "category": "productivity",
        "website": "https://github.com/aiyu/tasker", "description": "# Hi\n\n<script>alert(1)</script>\n\n**bold**",
        "version": version, "notes": format!("Notes of {version}"), "published_at": "2026-12-01T10:00:00Z",
        "repository": "aiyu/tasker", "repository_id": 10,
        "artifacts": [
            { "platform": "android", "arch": "universal", "kind": "apk", "size": 5, "sha256": "a".repeat(64), "version_code": 6, "min_sdk": 26,
              "cert_sha256": "b".repeat(64), "url": format!("https://github.com/aiyu/tasker/releases/download/v{version}/Tasker.apk") },
            { "platform": "linux", "arch": "x86_64", "kind": "appimage", "size": 9, "sha256": "c".repeat(64),
              "url": format!("https://github.com/aiyu/tasker/releases/download/v{version}/Tasker.AppImage") },
        ],
    })
}

#[tokio::test]
async fn a_publish_shows_in_the_catalog() {
    let store = Store::new().await;
    assert_eq!(store.get("/api/v1/catalog").await.1, json!({ "apps": [] }));
    let (status, body) = store.publish(&tasker(), &manifest("0.0.1-alpha.6")).await;
    assert_eq!(status, StatusCode::OK, "{body}");

    let (_, catalog) = store.get("/api/v1/catalog").await;
    let app = &catalog["apps"][0];
    assert_eq!(app["name"], "Tasker");
    assert_eq!(app["color"], "#5a78fa");
    assert_eq!(app["builds"][0]["platform"], "android");
    assert_eq!(app["builds"][0]["channel"], "alpha");
    assert_eq!(app["builds"][0]["artifacts"][0]["version_code"], 6);

    let (_, page) = store.get("/api/v1/apps/com.aiyu.tasker").await;
    let html = page["description_html"].as_str().unwrap();
    assert!(html.contains("<strong>bold</strong>") && !html.contains("script"), "{html}");
    // Sorted by name, whatever the order of upload.
    assert_eq!(page["screenshots"][0]["width"], 40);

    let (status, headers, image) = store.send(Request::get(app["icon"].as_str().unwrap()).body(Body::empty()).unwrap()).await;
    assert_eq!(status, StatusCode::OK);
    assert!(headers[header::CACHE_CONTROL].to_str().unwrap().contains("immutable"));
    let icon = image::load_from_memory(&image).unwrap();
    assert_eq!((icon.width(), icon.height()), (512, 512));
}

#[tokio::test]
async fn the_page_has_the_video_and_all_changes() {
    let store = Store::new().await;
    let mut m = manifest("1.1.0");
    m["video"] = json!("https://github.com/aiyu/tasker/blob/master/res/launch.mp4");
    let past = |version: &str| json!({ "version": version, "notes": format!("Old {version}"), "published_at": "2026-11-01T10:00:00Z" });
    m["history"] = json!([past("1.0.0"), past("1.0.0-beta.1"), past("2.0.0")]);
    let (status, body) = store.publish(&tasker(), &m).await;
    assert_eq!(status, StatusCode::OK, "{body}");
    let (_, page) = store.get("/api/v1/apps/com.aiyu.tasker").await;
    assert_eq!(page["video"], "https://github.com/aiyu/tasker/raw/master/res/launch.mp4");
    let versions: Vec<_> = page["releases"].as_array().unwrap().iter().map(|r| r["version"].as_str().unwrap()).collect();
    assert_eq!(versions, ["1.1.0", "1.0.0", "1.0.0-beta.1"]); // a later one has its own publish
    // Only what has files can be installed.
    assert!(page["builds"].as_array().unwrap().iter().all(|b| b["version"] == "1.1.0"));
}

#[tokio::test]
async fn a_private_repository_stays_private() {
    let store = Store::new().await;
    // It was public once.
    assert_eq!(store.publish(&tasker(), &manifest("1.0.0-beta.1")).await.0, StatusCode::OK);
    let mut private = claims("aiyu/tasker", 10);
    private["repository_visibility"] = json!("private");
    let token = sign(&private, 0);
    assert_eq!(store.publish(&token, &manifest("1.0.0")).await.0, StatusCode::UNPROCESSABLE_ENTITY, "files on GitHub that nobody can load");

    let sha256 = hex::encode(Sha256::digest(b"the app"));
    let put = |token: &str, name: &str, body: &'static [u8]| {
        Request::put(format!("/api/v1/files/{sha256}/{name}")).header(header::AUTHORIZATION, format!("Bearer {token}")).body(Body::from(body)).unwrap()
    };
    for (key, name, body, wanted) in [
        ("none", "a.apk", &b"the app"[..], StatusCode::UNAUTHORIZED),
        (&token, "a.html", b"the app", StatusCode::UNPROCESSABLE_ENTITY),
        (&token, "..%2Fa.apk", b"the app", StatusCode::UNPROCESSABLE_ENTITY),
        (&token, "a.apk", b"another", StatusCode::UNPROCESSABLE_ENTITY),
        (&token, "a.apk", b"the app", StatusCode::CREATED),
        (&token, "a.apk", b"the app", StatusCode::NO_CONTENT),
        (&token, "a.mp4", b"the app", StatusCode::CREATED),
    ] {
        assert_eq!(store.send(put(key, name, body)).await.0, wanted, "{name}");
    }
    let mut m = manifest("1.0.0");
    let mut file = m["artifacts"][0].clone();
    file["url"] = json!(format!("/files/{sha256}/a.{}", if file["kind"] == "apk" { "apk" } else { "mp4" }));
    file["sha256"] = json!(sha256);
    file["size"] = json!(7);
    m["artifacts"] = json!([file]);
    m["video"] = json!(format!("/files/{sha256}/a.mp4"));
    m["history"] = json!([{ "version": "0.9.0", "notes": "internal", "published_at": "2026-11-01T10:00:00Z" }]);
    m["website"] = json!("https://github.com/Aiyu/Tasker");
    assert_eq!(store.publish(&token, &m).await.0, StatusCode::UNPROCESSABLE_ENTITY, "a link to the repository");
    m["website"] = Value::Null;
    let (status, body) = store.publish(&token, &m).await;
    assert_eq!(status, StatusCode::OK, "{body}");

    let (_, page) = store.get("/api/v1/apps/com.aiyu.tasker").await;
    let (_, catalog) = store.get("/api/v1/catalog").await;
    assert_eq!(page["repository"], Value::Null);
    for text in [page.to_string(), catalog.to_string()] {
        assert!(!text.contains("aiyu/tasker") && !text.contains("internal"), "{text}");
    }
    let part = Request::get(format!("/files/{sha256}/a.apk")).header(header::RANGE, "bytes=4-6").body(Body::empty()).unwrap();
    let (status, _, body) = store.send(part).await;
    assert_eq!((status, &body[..]), (StatusCode::PARTIAL_CONTENT, &b"app"[..]));
}

#[tokio::test]
async fn files_come_in_pieces_and_old_ones_go() {
    let store = Store::new().await;
    let put = |content: &'static [u8], from: usize, to: usize| {
        let sha256 = hex::encode(Sha256::digest(content));
        let request = Request::put(format!("/api/v1/files/{sha256}/a.apk?offset={from}&total={}", content.len()))
            .header(header::AUTHORIZATION, format!("Bearer {}", tasker()))
            .body(Body::from(&content[from..to]))
            .unwrap();
        async { store.send(request).await.0 }
    };
    let mut kept = Vec::new();
    for (version, content) in [("1.0.0", &b"first app"[..]), ("1.1.0", b"second app")] {
        assert_eq!(put(content, 4, 9).await, StatusCode::CONFLICT, "the start is missing");
        assert_eq!(put(content, 0, 6).await, StatusCode::ACCEPTED);
        assert_eq!(put(content, 4, 8).await, StatusCode::ACCEPTED, "sent again from an earlier place");
        assert_eq!(put(content, 8, content.len()).await, StatusCode::CREATED);
        let url = format!("/files/{}/a.apk", hex::encode(Sha256::digest(content)));
        let mut m = manifest(version);
        m["artifacts"][0]["url"] = json!(url);
        m["artifacts"][0]["sha256"] = json!(hex::encode(Sha256::digest(content)));
        assert_eq!(store.publish(&tasker(), &m).await.0, StatusCode::UNPROCESSABLE_ENTITY, "the size is wrong");
        m["artifacts"][0]["size"] = json!(content.len());
        let (status, body) = store.publish(&tasker(), &m).await;
        assert_eq!(status, StatusCode::OK, "{body}");
        kept.push(url);
    }
    let there = |url: String| async { store.send(Request::get(url).body(Body::empty()).unwrap()).await };
    assert_eq!(there(kept[0].clone()).await.0, StatusCode::OK, "young files stay");
    crate::files::clean(&store.state, "com.aiyu.tasker", std::time::Duration::ZERO).await.unwrap();
    assert_eq!(there(kept[0].clone()).await.0, StatusCode::NOT_FOUND);
    assert_eq!(there(kept[1].clone()).await.2, b"second app");
    let (_, page) = store.get("/api/v1/apps/com.aiyu.tasker").await;
    assert_eq!(page["repository"], "aiyu/tasker");
}

#[tokio::test]
async fn a_web_app_needs_no_files() {
    let store = Store::new().await;
    let mut m = manifest("1.0.0");
    m["artifacts"] = json!([]);
    m["web"] = json!("https://tasker.test/");
    let (status, body) = store.publish(&tasker(), &m).await;
    assert_eq!(status, StatusCode::OK, "{body}");
    let app = &store.get("/api/v1/catalog").await.1["apps"][0];
    assert_eq!((&app["web"], &app["builds"]), (&json!("https://tasker.test/"), &json!([])));
}

#[tokio::test]
async fn a_chrome_extension_is_a_platform() {
    let store = Store::new().await;
    let mut m = manifest("1.0.0");
    m["artifacts"] = json!([{ "platform": "linux", "arch": "universal", "kind": "zip", "size": 9, "sha256": "c".repeat(64),
        "url": "https://github.com/aiyu/tasker/releases/download/v1.0.0/tasker.zip" }]);
    assert_eq!(store.publish(&tasker(), &m).await.0, StatusCode::UNPROCESSABLE_ENTITY);
    m["artifacts"][0]["platform"] = json!("chrome");
    let (status, body) = store.publish(&tasker(), &m).await;
    assert_eq!(status, StatusCode::OK, "{body}");
    assert_eq!(store.get("/api/v1/catalog").await.1["apps"][0]["builds"][0]["platform"], "chrome");
}

#[tokio::test]
async fn wrong_tokens_are_refused() {
    let store = Store::new().await;
    let with = |field: &str, value: Value| {
        let mut c = claims("aiyu/tasker", 10);
        c[field] = value;
        sign(&c, 0)
    };
    let cases = [
        ("no token", String::new(), StatusCode::UNAUTHORIZED),
        ("another key", sign(&claims("aiyu/tasker", 10), 1), StatusCode::UNAUTHORIZED),
        ("expired", with("exp", json!(chrono::Utc::now().timestamp() - 600)), StatusCode::UNAUTHORIZED),
        ("another audience", with("aud", json!("https://github.com/aiyu")), StatusCode::UNAUTHORIZED),
        ("another issuer", with("iss", json!("https://example.com")), StatusCode::UNAUTHORIZED),
        ("another owner", with("repository_owner_id", json!("8")), StatusCode::FORBIDDEN),
        ("a pull request", with("ref", json!("refs/pull/3/merge")), StatusCode::FORBIDDEN),
        ("a feature branch", with("ref", json!("refs/heads/test")), StatusCode::FORBIDDEN),
        ("another repository", sign(&claims("aiyu/other", 11), 0), StatusCode::FORBIDDEN),
    ];
    for (name, token, expected) in cases {
        let (status, body) = store.publish(&token, &manifest("1.0.0")).await;
        assert_eq!(status, expected, "{name}: {body}");
    }
    assert_eq!(store.get("/api/v1/catalog").await.1, json!({ "apps": [] }));
}

#[tokio::test]
async fn an_app_id_belongs_to_its_first_repository() {
    let store = Store::new().await;
    assert_eq!(store.publish(&tasker(), &manifest("1.0.0")).await.0, StatusCode::OK);
    let mut taken = manifest("2.0.0");
    taken["repository"] = json!("aiyu/other");
    taken["repository_id"] = json!(11);
    for a in taken["artifacts"].as_array_mut().unwrap() {
        a["url"] = json!("https://github.com/aiyu/other/releases/download/v2.0.0/x");
    }
    assert_eq!(store.publish(&sign(&claims("aiyu/other", 11), 0), &taken).await.0, StatusCode::FORBIDDEN);
    // Not even the store's own repository can move an app.
    assert_eq!(store.publish(&sign(&claims("aiyu/store", STORE_REPO), 0), &taken).await.0, StatusCode::FORBIDDEN);
}

#[tokio::test]
async fn broken_manifests_are_refused_and_change_nothing() {
    let store = Store::new().await;
    let cases: [(&str, fn(&mut Value)); 10] = [
        ("foreign download", |m| m["artifacts"][0]["url"] = json!("https://example.com/Tasker.apk")),
        ("other repository's release", |m| m["artifacts"][0]["url"] = json!("https://github.com/aiyu/tasker2/releases/download/v1/x.apk")),
        ("apk without certificate", |m| m["artifacts"][0]["cert_sha256"] = Value::Null),
        ("apk for linux", |m| m["artifacts"][0]["platform"] = json!("linux")),
        ("version", |m| m["version"] = json!("v1")),
        ("nothing to install", |m| m["artifacts"] = json!([])),
        ("video of another repository", |m| m["video"] = json!("https://github.com/aiyu/other/blob/master/a.mp4")),
        ("video outside the repository", |m| m["video"] = json!("https://github.com/aiyu/tasker/raw/../../other/a.mp4")),
        ("video that does not play", |m| m["video"] = json!("https://github.com/aiyu/tasker/blob/master/a.html")),
        ("web app without https", |m| m["web"] = json!("javascript:alert(1)")),
    ];
    for (name, change) in cases {
        let mut m = manifest("1.0.0");
        change(&mut m);
        let (status, body) = store.publish(&tasker(), &m).await;
        assert_eq!(status, StatusCode::UNPROCESSABLE_ENTITY, "{name}: {body}");
    }
    assert_eq!(store.publish_with(&tasker(), &manifest("1.0.0"), b"not an image").await.0, StatusCode::UNPROCESSABLE_ENTITY);
    assert_eq!(store.publish_with(&tasker(), &manifest("1.0.0"), &png(30, 20)).await.0, StatusCode::UNPROCESSABLE_ENTITY);
    assert_eq!(store.get("/api/v1/catalog").await.1, json!({ "apps": [] }));
}

#[tokio::test]
async fn channels_rebuilds_and_old_releases() {
    let store = Store::new().await;
    for version in ["1.9.0", "1.10.0", "2.0.0-beta.1", "2.0.0-alpha.3"] {
        assert_eq!(store.publish(&tasker(), &manifest(version)).await.0, StatusCode::OK);
    }
    let version = |catalog: &Value, channel: &str| {
        let builds = catalog["apps"][0]["builds"].as_array().unwrap().clone();
        builds.into_iter().find(|b| b["platform"] == "linux" && b["channel"] == channel).unwrap()
    };
    let (_, catalog) = store.get("/api/v1/catalog").await;
    assert_eq!(version(&catalog, "stable")["version"], "1.10.0"); // not 1.9.0, as text order would say
    assert_eq!(version(&catalog, "beta")["version"], "2.0.0-beta.1");

    // Rebuilt in place: new hash, still one release. An old release does not bring back its old text.
    let mut again = manifest("1.10.0");
    again["artifacts"][1]["sha256"] = json!("d".repeat(64));
    again["tagline"] = json!("Old text");
    assert_eq!(store.publish(&tasker(), &again).await.0, StatusCode::OK);
    let (_, catalog) = store.get("/api/v1/catalog").await;
    assert_eq!(version(&catalog, "stable")["artifacts"][0]["sha256"], "d".repeat(64));
    assert_eq!(catalog["apps"][0]["tagline"], "Project manager");
    let (_, page) = store.get("/api/v1/apps/com.aiyu.tasker").await;
    assert_eq!(page["releases"].as_array().unwrap().len(), 4);
    assert_eq!(page["releases"][0]["version"], "2.0.0-beta.1");
}

#[tokio::test]
async fn unlisted_apps_stay_hidden_until_the_store_lists_them() {
    let store = Store::new().await;
    let own = sign(&claims("aiyu/store", STORE_REPO), 0);
    // The store publishes for a repository without a workflow of its own.
    assert_eq!(store.publish(&own, &manifest("1.0.0")).await.0, StatusCode::OK);
    let unlist = |token: String| {
        Request::post("/api/v1/apps/com.aiyu.tasker/unlist").header(header::AUTHORIZATION, format!("Bearer {token}")).body(Body::empty()).unwrap()
    };
    assert_eq!(store.send(unlist(tasker())).await.0, StatusCode::FORBIDDEN);
    assert_eq!(store.send(unlist(own.clone())).await.0, StatusCode::NO_CONTENT);
    assert_eq!(store.get("/api/v1/apps/com.aiyu.tasker").await.0, StatusCode::NOT_FOUND);
    assert_eq!(store.publish(&tasker(), &manifest("1.1.0")).await.0, StatusCode::OK);
    assert_eq!(store.get("/api/v1/catalog").await.1, json!({ "apps": [] }));
    assert_eq!(store.publish(&own, &manifest("1.1.0")).await.0, StatusCode::OK);
    assert_eq!(store.get("/api/v1/catalog").await.1["apps"].as_array().unwrap().len(), 1);
}

#[tokio::test]
async fn an_unchanged_catalog_costs_nothing() {
    let store = Store::new().await;
    let ask = |etag: &str| Request::get("/api/v1/catalog").header(header::IF_NONE_MATCH, etag).body(Body::empty()).unwrap();
    let (_, headers, _) = store.send(ask("")).await;
    let etag = headers[header::ETAG].to_str().unwrap().to_owned();
    assert_eq!(store.send(ask(&etag)).await.0, StatusCode::NOT_MODIFIED);
    store.publish(&tasker(), &manifest("1.0.0")).await;
    assert_eq!(store.send(ask(&etag)).await.0, StatusCode::OK);
}

#[tokio::test]
async fn the_desktop_store_finds_its_update() {
    let store = Store::new().await;
    for version in ["1.0.0", "1.1.0-beta.1"] {
        let mut m = manifest(version);
        m["id"] = json!("com.aiyu.store");
        m["artifacts"][1]["signature"] = json!(format!("sig {version}"));
        assert_eq!(store.publish(&tasker(), &m).await.0, StatusCode::OK);
    }
    let (status, update) = store.get("/api/v1/updater/linux/x86_64/0.9.0").await;
    assert_eq!((status, &update["version"], &update["signature"]), (StatusCode::OK, &json!("1.0.0"), &json!("sig 1.0.0")));
    assert_eq!(store.get("/api/v1/updater/linux/x86_64/1.0.0").await.0, StatusCode::NO_CONTENT);
    assert_eq!(store.get("/api/v1/updater/linux/x86_64/1.0.0-beta.2").await.1["version"], "1.1.0-beta.1");
    assert_eq!(store.get("/api/v1/updater/windows/x86_64/0.9.0").await.0, StatusCode::NO_CONTENT);
}

#[tokio::test]
async fn app_pages_have_their_own_title() {
    let store = Store::new().await;
    std::fs::create_dir_all(store.dir.join("web/_astro")).unwrap();
    std::fs::write(store.dir.join("web/index.html"), r#"<head><title>Aiyu Store</title><meta name="description" content="All"><link></head>"#).unwrap();
    std::fs::write(store.dir.join("web/_astro/app.js"), "js").unwrap();
    let mut m = manifest("1.0.0");
    m["name"] = json!("Task<er>");
    assert_eq!(store.publish(&tasker(), &m).await.0, StatusCode::OK);
    let get = |path: &str| store.send(Request::get(path).body(Body::empty()).unwrap());
    let (status, _, html) = get("/apps/com.aiyu.tasker").await;
    let html = String::from_utf8(html).unwrap();
    assert_eq!(status, StatusCode::OK);
    assert!(html.contains("<title>Task&lt;er&gt; · Aiyu Store</title>") && html.contains("Project manager") && !html.contains("\"All\""), "{html}");
    assert!(html.contains("content=\"https://store.test/media/") && html.ends_with("<link></head>"), "{html}");
    for (path, expected) in [("/", 200), ("/get", 200), ("/apps/com.aiyu.none", 404), ("/nothing", 404), ("/_astro/none.js", 404), ("/../store.db", 404)] {
        assert_eq!(get(path).await.0.as_u16(), expected, "{path}");
    }
    for missing in ["/media/none.webp", "/files/none/a.apk"] {
        let (status, headers, _) = get(missing).await;
        assert_eq!((status.as_u16(), &headers[header::CACHE_CONTROL]), (404, &header::HeaderValue::from_static("no-store")), "{missing}");
    }
    let (_, headers, js) = get("/_astro/app.js").await;
    assert_eq!(js, b"js");
    assert!(headers[header::CACHE_CONTROL].to_str().unwrap().contains("immutable"));
}
