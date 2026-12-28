//! Apps as AppImages in the user's own data folder, each with an entry in the menu. Nothing here needs admin rights.
//! An AppImage that was installed in another way is found by its menu entry. It is updated where it lies, when the user
//! asks for it, and goes to the trash when they remove it.

use crate::fetch::disk;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::{
    collections::{BTreeMap, HashMap},
    fs,
    io::Read,
    os::unix::{fs::PermissionsExt, process::CommandExt},
    path::{Path, PathBuf},
    process::{Command, Stdio},
    sync::Mutex,
    time::SystemTime,
};

/// Development has a folder of its own, so it never changes what the installed store knows.
const FOLDER: &str = if cfg!(debug_assertions) { "aiyu-store-dev" } else { "aiyu-store" };

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
pub struct Record {
    pub version: String,
    /// What the app's own menu entry adds to its command, such as `--no-sandbox`.
    #[serde(default)]
    args: Vec<String>,
}

/// An app of the catalog, with the published files of this platform.
#[derive(Deserialize)]
pub struct Known {
    pub id: String,
    pub name: String,
    files: Vec<Published>,
}

#[derive(Deserialize)]
struct Published {
    version: String,
    sha256: String,
}

/// An AppImage that somebody else put here.
#[derive(Clone, Debug, PartialEq)]
struct Outside {
    entry: PathBuf,
    file: PathBuf,
    args: Vec<String>,
}

/// What a file says about itself.
#[derive(Clone)]
enum Identity {
    Version(String),
    Sha256(String),
}

pub struct Apps {
    /// `~/.local/share`
    data: PathBuf,
    /// Reading a file of 100 MB takes a moment, so it is read again only after a change.
    read: Mutex<HashMap<PathBuf, (u64, SystemTime, Identity)>>,
}

impl Apps {
    pub fn new() -> Self {
        let data = std::env::var_os("XDG_DATA_HOME").map(PathBuf::from).filter(|p| p.is_absolute());
        Self::at(data.unwrap_or_else(|| PathBuf::from(std::env::var_os("HOME").unwrap_or_default()).join(".local/share")))
    }

    fn at(data: PathBuf) -> Self {
        Self { data, read: Mutex::default() }
    }

    fn root(&self) -> PathBuf {
        self.data.join(FOLDER)
    }

    fn list(&self) -> PathBuf {
        self.root().join("apps.json")
    }

    pub fn folder(&self, id: &str) -> PathBuf {
        self.root().join("apps").join(id)
    }

    fn file(&self, id: &str) -> PathBuf {
        self.folder(id).join("app.AppImage")
    }

    fn entry(&self, id: &str) -> PathBuf {
        self.data.join("applications").join(format!("{FOLDER}-{id}.desktop"))
    }

    /// What this store installed and what is still there.
    pub fn installed(&self) -> BTreeMap<String, Record> {
        let kept: BTreeMap<String, Record> = fs::read(self.list()).ok().and_then(|text| serde_json::from_slice(&text).ok()).unwrap_or_default();
        kept.into_iter().filter(|(id, _)| self.file(id).is_file()).collect()
    }

    /// The AppImage that a menu entry with this name starts. An entry whose file is gone does not count.
    fn outside(&self, name: &str) -> Option<Outside> {
        let ours = self.root();
        let entries = fs::read_dir(self.data.join("applications")).ok()?.flatten().map(|f| f.path());
        entries.filter(|p| p.extension().is_some_and(|e| e == "desktop")).find_map(|p| {
            let (file, args) = started_by(&fs::read_to_string(&p).ok()?, name)?;
            (!file.starts_with(&ours) && is_appimage(&file)).then_some(Outside { entry: p, file, args })
        })
    }

    /// The version of a found AppImage. Unknown when it neither says it nor is a published file.
    pub fn found(&self, app: &Known) -> Option<Option<String>> {
        let file = self.outside(&app.name)?.file;
        let facts = fs::metadata(&file).ok()?;
        let (size, changed) = (facts.len(), facts.modified().ok()?);
        let kept = self.read.lock().unwrap().get(&file).filter(|(s, c, _)| (*s, *c) == (size, changed)).map(|(_, _, i)| i.clone());
        let identity = match kept {
            Some(identity) => identity,
            None => {
                let own = own_entry(&file, &self.root().join("extract")).and_then(|text| text.lines().find_map(|l| Some(l.strip_prefix("X-AppImage-Version=")?.trim().to_owned())));
                let identity = match own {
                    Some(version) => Identity::Version(version),
                    None => Identity::Sha256(sha256(&file)?),
                };
                self.read.lock().unwrap().insert(file, (size, changed, identity.clone()));
                identity
            }
        };
        Some(match identity {
            Identity::Version(version) => Some(version),
            Identity::Sha256(sum) => app.files.iter().find(|f| f.sha256.eq_ignore_ascii_case(&sum)).map(|f| f.version.clone()),
        })
    }

    fn save(&self, records: &BTreeMap<String, Record>) -> Result<(), String> {
        let text = serde_json::to_vec_pretty(records).map_err(|e| e.to_string())?;
        // Written beside and renamed, so a crash leaves the last good list.
        let part = self.list().with_extension("part");
        fs::write(&part, text).and_then(|_| fs::rename(&part, self.list())).map_err(disk)
    }

    /// Puts a checked file in its place. A running older version goes on with the old file.
    pub fn install(&self, id: &str, name: &str, version: &str, part: &Path, icon: Option<Vec<u8>>) -> Result<(), String> {
        let file = self.file(id);
        fs::set_permissions(part, fs::Permissions::from_mode(0o755)).map_err(disk)?;
        // One app stays one app: a copy from elsewhere is replaced in its place and keeps its menu entry.
        if let Some(found) = self.outside(name).filter(|_| !self.installed().contains_key(id)) {
            let beside = found.file.with_extension("aiyu-store-part"); // it can lie on another disk
            let done = fs::copy(part, &beside).and_then(|_| fs::rename(&beside, &found.file)).map_err(disk);
            let _ = fs::remove_file(&beside);
            let _ = fs::remove_dir_all(self.folder(id));
            return done;
        }
        fs::rename(part, &file).map_err(disk)?;
        let picture = match icon {
            Some(png) => put_icon(&self.folder(id), &png).map_err(disk)?,
            // Not reachable just now: the one from before, or the general picture for a program.
            None => pictures(&self.folder(id)).next().unwrap_or_else(|| "application-x-executable".into()),
        };
        let own = own_entry(&file, &self.folder(id).join("extract")).unwrap_or_else(|| format!("[Desktop Entry]\nType=Application\nName={name}\nExec=app\nIcon=app\nTerminal=false\n"));
        let (text, args) = rewrite(&own, &file, &picture);
        let entry = self.entry(id);
        fs::create_dir_all(self.data.join("applications")).and_then(|_| fs::write(&entry, text)).map_err(disk)?;
        self.refresh_menu();
        let mut records = self.installed();
        records.insert(id.into(), Record { version: version.into(), args });
        self.save(&records)
    }

    /// The app's settings and files stay, as with any other uninstall on Linux.
    pub fn uninstall(&self, id: &str, name: &str) -> Result<(), String> {
        let mut records = self.installed();
        if records.remove(id).is_none() {
            let found = self.outside(name).ok_or("This app is not installed any more.")?;
            // The store did not put it there, so it can be brought back from the trash.
            let done = host("gio").arg("trash").args([&found.file, &found.entry]).status();
            self.refresh_menu();
            return if done.is_ok_and(|s| s.success()) { Ok(()) } else { Err("The app could not be moved to the trash.".into()) };
        }
        fs::remove_dir_all(self.folder(id)).map_err(|e| format!("The app could not be removed: {e}"))?;
        let _ = fs::remove_file(self.entry(id));
        self.refresh_menu();
        self.save(&records)
    }

    pub fn open(&self, id: &str, name: &str) -> Result<(), String> {
        let own = self.installed().remove(id).map(|record| (self.file(id), record.args));
        let (file, args) = own.or_else(|| self.outside(name).map(|found| (found.file, found.args))).ok_or("This app is not installed any more.")?;
        let mut command = host(file);
        command.args(args);
        detach(command).map_err(|e| format!("The app did not start: {e}"))
    }

    /// An AppImage does not appear in the menu by itself, so the store adds its own entry. A package brings its own.
    pub fn add_store(&self) {
        let file = std::env::var_os("APPIMAGE").map(PathBuf::from).or_else(|| std::env::current_exe().ok());
        let Some(file) = file.filter(|f| !f.starts_with("/usr") && !f.starts_with("/opt")) else { return };
        let Ok(icon) = fs::create_dir_all(self.root()).and_then(|_| put_icon(&self.root(), include_bytes!("../icons/icon.png"))) else { return };
        let own = "[Desktop Entry]\nType=Application\nName=Aiyu Store\nComment=Install and update the apps made by Aiyu\nExec=aiyu-store\nIcon=aiyu-store\nTerminal=false\nCategories=System;PackageManager;\nStartupWMClass=aiyu-store\n";
        let text = rewrite(own, &file, &icon).0;
        // GNOME finds the icon of a window through the entry with the window's name.
        let entry = self.data.join("applications").join(format!("{FOLDER}.desktop"));
        if fs::read_to_string(&entry).is_ok_and(|have| have == text) {
            return;
        }
        let _ = fs::create_dir_all(self.data.join("applications")).and_then(|_| fs::write(entry, text));
        self.refresh_menu();
    }

    fn refresh_menu(&self) {
        let _ = host("update-desktop-database").arg(self.data.join("applications")).stderr(Stdio::null()).status();
    }
}

fn pictures(folder: &Path) -> impl Iterator<Item = PathBuf> {
    fs::read_dir(folder).into_iter().flatten().flatten().map(|f| f.path()).filter(|p| p.extension().is_some_and(|e| e == "png"))
}

/// The desktop keeps a picture as long as its path stays the same, so a new icon gets a new name.
fn put_icon(folder: &Path, png: &[u8]) -> std::io::Result<PathBuf> {
    let icon = folder.join(format!("icon-{}.png", hex::encode(&Sha256::digest(png)[..4])));
    fs::write(&icon, png)?;
    for old in pictures(folder).filter(|p| *p != icon) {
        let _ = fs::remove_file(old);
    }
    Ok(icon)
}

/// The program and arguments of a menu entry, if it is the one of the app `name`.
fn started_by(entry: &str, name: &str) -> Option<(PathBuf, Vec<String>)> {
    let main = entry.split_once("[Desktop Entry]")?.1.split("\n[").next()?;
    let value = |key: &str| main.lines().find_map(|l| l.strip_prefix(key)?.strip_prefix('=').map(str::trim));
    if !value("Name")?.eq_ignore_ascii_case(name) {
        return None;
    }
    let command = value("Exec")?;
    // shortcut: escaped characters in the path are not read, needed once somebody has such a folder.
    let (file, rest) = match command.strip_prefix('"') {
        Some(quoted) => quoted.split_once('"')?,
        None => command.split_once(' ').unwrap_or((command, "")),
    };
    Some((file.into(), rest.split_whitespace().filter(|a| !a.starts_with('%')).map(Into::into).collect()))
}

/// A real AppImage of type 2. Anything else would run as a program when it is asked to unpack itself.
fn is_appimage(file: &Path) -> bool {
    let mut head = [0; 11];
    file.is_absolute() && fs::File::open(file).and_then(|mut f| f.read_exact(&mut head)).is_ok() && head.starts_with(b"\x7fELF") && head.ends_with(b"AI\x02")
}

/// The AppImage this store runs from.
pub fn own_file() -> Option<PathBuf> {
    std::env::var_os("APPIMAGE").map(PathBuf::from).filter(|file| is_appimage(file))
}

/// Puts a checked AppImage in the place of another one. A failure before the rename leaves the old one as it is.
pub fn replace(part: &Path, file: &Path) -> Result<(), String> {
    if !is_appimage(part) {
        return Err("The file is no AppImage. It was deleted.".into());
    }
    fs::set_permissions(part, fs::Permissions::from_mode(0o755)).and_then(|_| fs::rename(part, file)).map_err(disk)
}

fn sha256(file: &Path) -> Option<String> {
    let mut digest = Sha256::new();
    let mut file = fs::File::open(file).ok()?;
    let mut block = vec![0; 1 << 20];
    loop {
        match file.read(&mut block).ok()? {
            0 => break,
            n => digest.update(&block[..n]),
        }
    }
    Some(digest.finalize().iter().map(|b| format!("{b:02x}")).collect())
}

/// The menu entry that the AppImage brings along. The file was checked before, so it may run to unpack itself.
fn own_entry(file: &Path, temp: &Path) -> Option<String> {
    let _ = fs::remove_dir_all(temp);
    fs::create_dir_all(temp).ok()?;
    let _ = host(file).args(["--appimage-extract", "*.desktop"]).current_dir(temp).stdin(Stdio::null()).stdout(Stdio::null()).stderr(Stdio::null()).status();
    let inside = temp.canonicalize().ok()?;
    let found = fs::read_dir(temp.join("squashfs-root")).ok().and_then(|files| {
        files.flatten().map(|f| f.path()).filter(|p| p.extension().is_some_and(|e| e == "desktop")).find_map(|p| {
            // It can be a link, but not one that leads out of the AppImage.
            let real = p.canonicalize().ok().filter(|r| r.starts_with(&inside))?;
            Some(with_window(&fs::read_to_string(real).ok()?, p.file_stem()?.to_str()?))
        })
    });
    let _ = fs::remove_dir_all(temp);
    found.filter(|text| text.contains("[Desktop Entry]") && text.contains("\nExec="))
}

/// The dock finds the icon of a window by name: the one in the entry, or else the file name of the entry, which is
/// another one here. Windows write that name in small letters, so an entry with `Tasker` for `tasker` is corrected too.
fn with_window(entry: &str, file: &str) -> String {
    let name = file.to_lowercase();
    let own = entry.lines().find_map(|l| l.strip_prefix("StartupWMClass=")).map(str::trim).filter(|own| !own.is_empty());
    if own.is_some_and(|own| own.to_lowercase() != name) {
        return entry.into();
    }
    let rest: Vec<&str> = entry.lines().filter(|l| !l.starts_with("StartupWMClass=")).collect();
    rest.join("\n").replacen("[Desktop Entry]", &format!("[Desktop Entry]\nStartupWMClass={name}"), 1) + "\n"
}

/// Points the entry at our file and icon, and says which arguments its command has.
fn rewrite(entry: &str, file: &Path, icon: &Path) -> (String, Vec<String>) {
    let quoted = file.to_string_lossy().replace('\\', "\\\\").replace('"', "\\\"").replace('$', "\\$").replace('`', "\\`").replace('%', "%%");
    let mut args = None;
    let mut out = String::new();
    for line in entry.lines() {
        if line.starts_with("TryExec=") || line.starts_with("DBusActivatable=") {
            continue;
        }
        if let Some(command) = line.strip_prefix("Exec=") {
            let rest: Vec<&str> = command.split_whitespace().skip(1).collect();
            // `%U` and the like stand for files to open.
            args.get_or_insert_with(|| rest.iter().filter(|a| !a.starts_with('%')).map(|a| a.to_string()).collect());
            out += &format!("Exec=\"{quoted}\" {}", rest.join(" ")).trim_end();
        } else if line.starts_with("Icon=") {
            out += &format!("Icon={}", icon.display());
        } else {
            out += line;
        }
        out.push('\n');
    }
    (out, args.unwrap_or_default())
}

/// A program of the computer, without the libraries that the store's own AppImage brings along. With them it would fail.
pub fn host(program: impl AsRef<std::ffi::OsStr>) -> Command {
    let mut command = Command::new(program);
    for var in ["APPIMAGE", "APPDIR", "ARGV0", "OWD"] {
        command.env_remove(var);
    }
    if let Some(own) = std::env::var("APPDIR").ok().filter(|d| !d.is_empty()) {
        for (var, value) in std::env::vars().filter(|(var, value)| var != "APPDIR" && value.contains(&own)) {
            let kept: Vec<&str> = value.split(':').filter(|part| !part.is_empty() && !part.starts_with(&own)).collect();
            if kept.is_empty() { command.env_remove(var) } else { command.env(var, kept.join(":")) };
        }
    }
    command
}

/// Starts a program that outlives the store.
pub fn detach(mut command: Command) -> std::io::Result<()> {
    let mut child = command.stdin(Stdio::null()).stdout(Stdio::null()).stderr(Stdio::null()).process_group(0).spawn()?;
    std::thread::spawn(move || child.wait()); // or it stays behind as a zombie
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_entry_points_at_our_file() {
        let own = "[Desktop Entry]\nName=Tasker\nTryExec=tasker\nExec=AppRun --no-sandbox %U\nIcon=tasker\nStartupWMClass=Tasker\n[Desktop Action new]\nExec=AppRun --new\n";
        let (text, args) = rewrite(own, Path::new("/home/a b/app.AppImage"), Path::new("/i.png"));
        assert_eq!(args, ["--no-sandbox"]);
        assert_eq!(
            text,
            "[Desktop Entry]\nName=Tasker\nExec=\"/home/a b/app.AppImage\" --no-sandbox %U\nIcon=/i.png\nStartupWMClass=Tasker\n[Desktop Action new]\nExec=\"/home/a b/app.AppImage\" --new\n"
        );
    }

    #[test]
    fn finds_and_updates_an_app_from_elsewhere() {
        let data = std::env::temp_dir().join(format!("aiyu-store-outside-{}", std::process::id()));
        let apps = Apps::at(data.clone());
        let file = data.join("tasker-desktop/Tasker.AppImage");
        let entry = |target: &Path| format!("[Desktop Entry]\nName=Tasker\nExec=\"{}\" --no-sandbox %U\n[Desktop Action x]\nName=Other\n", target.display());
        fs::create_dir_all(data.join("applications")).unwrap();
        fs::write(data.join("applications/tasker.desktop"), entry(&file)).unwrap();
        // The entry alone is what a careless uninstall leaves behind.
        assert_eq!(apps.outside("Tasker"), None);

        let mut old = b"\x7fELF\x02\x01\x01\x00AI\x02 old".to_vec();
        fs::create_dir_all(file.parent().unwrap()).unwrap();
        fs::write(&file, &old).unwrap();
        assert_eq!(apps.outside("Tasker"), Some(Outside { entry: data.join("applications/tasker.desktop"), file: file.clone(), args: vec!["--no-sandbox".into()] }));
        assert_eq!(apps.outside("Other"), None);
        let known = |sha256| Known { id: "com.aiyu.tasker".into(), name: "Tasker".into(), files: vec![Published { version: "1.0.0".into(), sha256 }] };
        assert_eq!(apps.found(&known(sha256(&file).unwrap())), Some(Some("1.0.0".into())));
        assert_eq!(apps.found(&known("0".into())), Some(None));

        old.extend(b"new");
        fs::create_dir_all(apps.folder("com.aiyu.tasker")).unwrap();
        let part = apps.folder("com.aiyu.tasker").join("download.part");
        fs::write(&part, &old).unwrap();
        apps.install("com.aiyu.tasker", "Tasker", "1.1.0", &part, None).unwrap();
        assert_eq!(fs::read(&file).unwrap(), old);
        assert!(apps.installed().is_empty() && !apps.folder("com.aiyu.tasker").exists());
        let _ = fs::remove_dir_all(data);
    }

    #[test]
    fn only_an_appimage_replaces_the_store() {
        let folder = std::env::temp_dir().join(format!("aiyu-store-self-{}", std::process::id()));
        fs::create_dir_all(&folder).unwrap();
        let (file, part) = (folder.join("Store.AppImage"), folder.join("Store.part"));
        fs::write(&file, "old").unwrap();
        fs::write(&part, "<html>").unwrap();
        assert!(replace(&part, &file).is_err());
        assert_eq!(fs::read(&file).unwrap(), b"old");
        fs::write(&part, b"\x7fELF\x02\x01\x01\x00AI\x02 new").unwrap();
        replace(&part, &file).unwrap();
        assert!(is_appimage(&file) && !part.exists() && fs::metadata(&file).unwrap().permissions().mode() & 0o111 == 0o111);
        let _ = fs::remove_dir_all(folder);
    }

    #[test]
    fn the_dock_finds_the_window() {
        for (file, own, expected) in [
            ("tasker", "StartupWMClass=Tasker\n", "tasker"),
            ("Unpack", "", "unpack"),
            ("kinema-desktop", "StartupWMClass=Kinema\n", "Kinema"),
            ("betweenus", "StartupWMClass=betweenus\n", "betweenus"),
        ] {
            let entry = with_window(&format!("[Desktop Entry]\nName=A\n{own}[Desktop Action new]\nExec=a\n"), file);
            let main = entry.split("\n[").next().unwrap();
            assert!(main.contains(&format!("\nStartupWMClass={expected}")) && entry.matches("StartupWMClass").count() == 1, "{entry}");
        }
    }

    #[test]
    fn a_new_icon_gets_a_new_name() {
        let data = std::env::temp_dir().join(format!("aiyu-store-icon-{}", std::process::id()));
        let apps = Apps::at(data.clone());
        fs::create_dir_all(apps.root()).unwrap();
        fs::write(apps.root().join("icon.png"), "old").unwrap();
        apps.add_store();
        let pictures: Vec<_> = fs::read_dir(apps.root()).unwrap().flatten().map(|f| f.path()).collect();
        assert!(pictures.len() == 1 && pictures[0] != apps.root().join("icon.png"), "{pictures:?}");
        let entry = fs::read_to_string(data.join(format!("applications/{FOLDER}.desktop"))).unwrap();
        assert!(entry.contains(&format!("Icon={}\n", pictures[0].display())));
        let _ = fs::remove_dir_all(data);
    }

    #[test]
    fn installs_updates_and_removes() {
        let data = std::env::temp_dir().join(format!("aiyu-store-linux-{}", std::process::id()));
        let apps = Apps::at(data.clone());
        let id = "com.aiyu.test";
        for version in ["1.0.0", "1.1.0"] {
            fs::create_dir_all(apps.folder(id)).unwrap();
            let part = apps.folder(id).join("download.part");
            fs::write(&part, format!("#!/bin/sh\n# {version}\n")).unwrap();
            apps.install(id, "Test", version, &part, None).unwrap();
            assert_eq!(apps.installed()[id].version, version);
            assert!(fs::read_to_string(apps.file(id)).unwrap().contains(version) && !part.exists());
        }
        assert!(fs::read_to_string(apps.entry(id)).unwrap().contains("Name=Test\n"));
        assert!(fs::read_to_string(apps.entry(id)).unwrap().contains("Icon=application-x-executable\n"));
        let mut before = PathBuf::new();
        for (icon, changed) in [(Some("one"), true), (Some("two"), true), (None, false)] {
            let part = apps.folder(id).join("download.part");
            fs::write(&part, "#!/bin/sh\n").unwrap();
            apps.install(id, "Test", "1.2.0", &part, icon.map(Into::into)).unwrap();
            let now: Vec<_> = pictures(&apps.folder(id)).collect();
            assert!(now.len() == 1 && (now[0] != before) == changed, "{now:?}");
            assert!(fs::read_to_string(apps.entry(id)).unwrap().contains(&format!("Icon={}\n", now[0].display())));
            before = now[0].clone();
        }
        assert!(apps.uninstall("com.aiyu.other", "Other").is_err());
        apps.uninstall(id, "Test").unwrap();
        assert!(apps.installed().is_empty() && !apps.folder(id).exists() && !apps.entry(id).exists());
        let _ = fs::remove_dir_all(data);
    }
}
