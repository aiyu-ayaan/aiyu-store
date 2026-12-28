#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod fetch;
mod linux;

use linux::{Apps, Known};
use serde::{Deserialize, Serialize};
use std::{
    collections::{HashMap, hash_map::Entry},
    path::Path,
    sync::{Arc, Mutex},
    time::{Duration, Instant},
};
use tauri::{AppHandle, Emitter, Manager, State, WebviewUrl, WebviewWindowBuilder, webview::NewWindowResponse};
use tokio::sync::Notify;

const STORE: &str = match option_env!("PUBLIC_STORE_URL") {
    Some(url) => url,
    None if cfg!(debug_assertions) => "http://127.0.0.1:8090",
    None => "https://store.aiyu.co.in",
};

/// The installations that run now, and how to stop them.
#[derive(Default)]
struct Jobs(Mutex<HashMap<String, Arc<Notify>>>);

impl Jobs {
    fn begin(&self, id: &str) -> Result<Arc<Notify>, String> {
        match self.0.lock().unwrap().entry(id.into()) {
            Entry::Occupied(_) => Err("This app is being installed already.".into()),
            Entry::Vacant(free) => Ok(free.insert(Arc::default()).clone()),
        }
    }

    fn end(&self, id: &str) {
        self.0.lock().unwrap().remove(id);
    }
}

/// One change of the installed apps at a time.
struct Installed(Mutex<Apps>);

#[derive(Serialize)]
struct Device {
    platform: &'static str,
    arch: &'static str,
    /// Of the store itself.
    version: String,
    /// A development build is updated by building it again.
    released: bool,
    /// Runs from an AppImage, which it can replace. A package is downloaded and opened by the user.
    self_install: bool,
}

#[derive(Serialize)]
struct InstalledApp {
    id: String,
    version: Option<String>,
    /// Installed in another way: it goes to the trash when it is removed.
    outside: bool,
}

#[derive(Deserialize)]
struct Artifact {
    kind: String,
    url: String,
    size: u64,
    sha256: String,
}

#[derive(Deserialize)]
struct Request {
    id: String,
    name: String,
    version: String,
    icon: Option<String>,
    artifact: Artifact,
}

#[derive(Serialize, Clone)]
struct Progress<'a> {
    id: &'a str,
    phase: &'a str,
    received: u64,
    total: u64,
}

/// An id becomes a folder name.
fn is_id(id: &str) -> bool {
    id.len() <= 100 && id.starts_with(|c: char| c.is_ascii_alphanumeric()) && id.bytes().all(|b| b.is_ascii_alphanumeric() || b"._-".contains(&b))
}

#[tauri::command]
fn device(app: AppHandle) -> Device {
    Device {
        platform: std::env::consts::OS,
        arch: std::env::consts::ARCH,
        version: app.package_info().version.to_string(),
        released: !cfg!(debug_assertions),
        self_install: linux::own_file().is_some(),
    }
}

#[tauri::command]
async fn installed(app: AppHandle, known: Vec<Known>) -> Result<Vec<InstalledApp>, String> {
    let read = move || {
        let state = app.state::<Installed>();
        let apps = state.0.lock().unwrap();
        let own = apps.installed();
        let outside = known.iter().filter(|k| !own.contains_key(&k.id)).filter_map(|k| Some(InstalledApp { id: k.id.clone(), version: apps.found(k)?, outside: true }));
        let mut all: Vec<_> = outside.collect();
        all.extend(own.into_iter().map(|(id, record)| InstalledApp { id, version: Some(record.version), outside: false }));
        all
    };
    tauri::async_runtime::spawn_blocking(read).await.map_err(|e| e.to_string())
}

/// The icon as PNG, which every menu can show. Without it the app installs all the same.
async fn icon(path: &str) -> Option<Vec<u8>> {
    let name = path.strip_prefix("/media/").filter(|n| !n.contains("..") && !n.contains('/'))?;
    let webp = fetch::client().get(format!("{STORE}/media/{name}")).send().await.ok()?.error_for_status().ok()?.bytes().await.ok()?;
    let mut png = std::io::Cursor::new(Vec::new());
    image::load_from_memory(&webp).ok()?.write_to(&mut png, image::ImageFormat::Png).ok()?;
    Some(png.into_inner())
}

#[tauri::command]
async fn install(app: AppHandle, jobs: State<'_, Jobs>, request: Request) -> Result<(), String> {
    let id = request.id.clone();
    if !is_id(&id) {
        return Err("The store sent a name that cannot be used.".into());
    }
    let stop = jobs.begin(&id)?;
    let result = run(&app, request, &stop).await;
    jobs.end(&id);
    result
}

/// Replaces the store with a newer version of itself and starts that one.
#[tauri::command]
async fn update(app: AppHandle, jobs: State<'_, Jobs>, id: String, artifact: Artifact) -> Result<(), String> {
    let file = linux::own_file().ok_or("This copy of the store cannot replace itself.")?;
    let part = file.with_extension("part");
    let stop = jobs.begin(&id)?;
    let result = async {
        load(&app, &id, artifact, &part, &stop).await?;
        linux::replace(&part, &file)
    }
    .await;
    jobs.end(&id);
    if result.is_err() {
        let _ = std::fs::remove_file(&part);
    } else {
        app.request_restart();
    }
    result
}

/// Downloads a published file and tells the page how far it is.
async fn load(app: &AppHandle, id: &str, artifact: Artifact, part: &Path, stop: &Notify) -> Result<(), String> {
    if artifact.kind != "appimage" {
        return Err("The store cannot install this kind of file yet.".into());
    }
    if !fetch::is_ours(&artifact.url) {
        return Err("This file does not come from the developer’s releases. It was not downloaded.".into());
    }
    let total = artifact.size;
    let tell = |phase, received| drop(app.emit("progress", Progress { id, phase, received, total }));
    let last = Mutex::new(Instant::now() - Duration::from_secs(1));
    // What the store keeps itself has no host in its address.
    let url = if artifact.url.starts_with('/') { format!("{STORE}{}", artifact.url) } else { artifact.url };
    let download = fetch::download(&url, total, &artifact.sha256, part, |received| {
        let mut last = last.lock().unwrap();
        if last.elapsed() > Duration::from_millis(100) {
            *last = Instant::now();
            tell("download", received);
        }
    });
    tokio::select! {
        done = download => done?,
        // The page knows this word and shows no error for it.
        _ = stop.notified() => return Err("cancelled".into()),
    }
    tell("install", total);
    Ok(())
}

async fn run(app: &AppHandle, request: Request, stop: &Notify) -> Result<(), String> {
    let Request { id, name, version, icon: picture, artifact } = request;
    let folder = app.state::<Installed>().0.lock().unwrap().folder(&id);
    let fresh = !folder.exists();
    std::fs::create_dir_all(&folder).map_err(fetch::disk)?;
    let part = folder.join("download.part");
    if let Err(problem) = load(app, &id, artifact, &part, stop).await {
        let _ = std::fs::remove_file(&part);
        if fresh {
            let _ = std::fs::remove_dir(&folder);
        }
        return Err(problem);
    }
    let png = match &picture {
        Some(path) => icon(path).await,
        None => None,
    };
    let app = app.clone();
    tauri::async_runtime::spawn_blocking(move || app.state::<Installed>().0.lock().unwrap().install(&id, &name, &version, &part, png)).await.map_err(|e| e.to_string())?
}

#[tauri::command]
fn cancel(jobs: State<'_, Jobs>, id: String) {
    if let Some(stop) = jobs.0.lock().unwrap().get(&id) {
        stop.notify_one();
    }
}

#[tauri::command]
async fn open(apps: State<'_, Installed>, id: String, name: String) -> Result<(), String> {
    apps.0.lock().unwrap().open(&id, &name)
}

#[tauri::command]
async fn uninstall(apps: State<'_, Installed>, id: String, name: String) -> Result<(), String> {
    if !is_id(&id) {
        return Err("This app was not installed by the store.".into());
    }
    apps.0.lock().unwrap().uninstall(&id, &name)
}

fn main() {
    tauri::Builder::default()
        .plugin(tauri_plugin_single_instance::init(|app, _, _| {
            if let Some(window) = app.get_webview_window("main") {
                let _ = window.unminimize();
                let _ = window.set_focus();
            }
        }))
        .manage(Jobs::default())
        .manage(Installed(Mutex::new(Apps::new())))
        .invoke_handler(tauri::generate_handler![device, installed, install, update, cancel, open, uninstall])
        .setup(|app| {
            app.state::<Installed>().0.lock().unwrap().add_store();
            WebviewWindowBuilder::new(app, "main", WebviewUrl::default())
                .title("Aiyu Store")
                .inner_size(1180.0, 800.0)
                .min_inner_size(420.0, 520.0)
                // The page draws the bar of the window.
                .decorations(false)
                .background_color(tauri::window::Color(0x1d, 0x1e, 0x22, 0xff))
                // Links to GitHub, to web apps and to Chrome extensions belong to the browser.
                .on_new_window(|url, _| {
                    if url.scheme() == "https" || url.as_str().starts_with(&format!("{STORE}/")) {
                        let mut browser = linux::host("xdg-open");
                        browser.arg(url.as_str());
                        let _ = linux::detach(browser);
                    }
                    NewWindowResponse::Deny
                })
                .build()?;
            Ok(())
        })
        .run(tauri::generate_context!())
        .expect("the window could not open");
}

#[cfg(test)]
mod tests {
    #[test]
    fn an_id_stays_in_its_folder() {
        assert!(super::is_id("com.aiyu.tasker"));
        for id in ["", "..", ".hidden", "a/b", "a b", "../x"] {
            assert!(!super::is_id(id), "{id}");
        }
    }
}
