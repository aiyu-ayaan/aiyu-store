"""Lists a GitHub Release in Aiyu Store. Run by action.yml; standard library only.

This reads the store folder, inspects the release files and sends everything to the store. With FILES=github the app files
and the video of a public repository stay on GitHub, and the store only learns what they are.

    python3 publish.py --check store [owner/repository@tag]

checks a folder on this computer and publishes nothing. With a release it also looks whether the file patterns fit.
"""

import fnmatch
import hashlib
import json
import os
import re
import struct
import subprocess
import sys
import tempfile
import tomllib
import urllib.error
import urllib.parse
import urllib.request
import uuid
import zipfile
from pathlib import Path

# Cloudflare and other proxies refuse a request above 100 MB.
PIECE = 64 * 1024 * 1024
KINDS = {".apk": "apk", ".appimage": "appimage", ".deb": "deb", ".exe": "exe", ".zip": "zip"}
PLATFORMS = {"android": {"apk"}, "linux": {"appimage", "deb"}, "windows": {"exe"}, "chrome": {"zip"}}
# https://semver.org, where 01 is no number and a pre-release has no empty part.
NUMBER = r"(?:0|[1-9]\d*)"
PART = rf"(?:{NUMBER}|\d*[A-Za-z-][0-9A-Za-z-]*)"
SEMVER = re.compile(rf"{NUMBER}\.{NUMBER}\.{NUMBER}(?:-{PART}(?:\.{PART})*)?(?:\+[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?", re.A)
REQUIRED = ("id", "name", "tagline", "category")


class Problem(Exception):
    """Something the person who publishes can fix."""


def read_folder(folder):
    """The checked store.toml, the description, the icon and the screenshots."""
    folder = Path(folder)
    if not (folder / "store.toml").is_file():
        raise Problem(f"{folder}/store.toml is missing")
    try:
        info = tomllib.loads((folder / "store.toml").read_text("utf-8"))
    except tomllib.TOMLDecodeError as err:
        raise Problem(f"{folder}/store.toml: {err}") from err
    missing = [key for key in REQUIRED if not isinstance(info.get(key), str) or not info[key].strip()]
    if missing:
        raise Problem(f"store.toml needs {', '.join(missing)}")
    unknown = set(info) - {*REQUIRED, "website", "web", "video", "files"}
    if unknown:
        raise Problem(f"store.toml has unknown keys: {', '.join(sorted(unknown))}")
    # A web app has an address in place of files.
    files = info.setdefault("files", {})
    if not isinstance(files, dict) or not (files or info.get("web")) or set(files) - set(PLATFORMS):
        raise Problem("store.toml needs [files] with android, linux, windows or chrome, or `web` with an address")
    for platform, patterns in files.items():
        if not isinstance(patterns, list) or not patterns or not all(isinstance(p, str) for p in patterns):
            raise Problem(f"[files] {platform} must be a list of file name patterns")
    for name in ("description.md", "icon.png"):
        if not (folder / name).is_file():
            raise Problem(f"{folder}/{name} is missing")
    shots = sorted(
        path
        for part in ("android", "desktop")
        for path in (folder / "screenshots" / part).glob("*")
        if path.suffix.lower() in {".png", ".jpg", ".jpeg", ".webp"}
    )
    return info, (folder / "description.md").read_text("utf-8"), folder / "icon.png", shots


def written_notes(folder, version):
    """The part of changelog.md below the heading of this version."""
    path = Path(folder, "changelog.md")
    if not path.is_file():
        return ""
    # Only headings with a version: a "## New" inside the notes belongs to them.
    parts = re.split(r"^## +\[?v?(\d+\.\d+\.\d+[^\]\s]*)\]?.*$", path.read_text("utf-8"), flags=re.M)
    return dict(zip(parts[1::2], parts[2::2])).get(version, "").strip()


def check(folder, release=None):
    """What the store would refuse, and what looks bad there. The first list must be empty."""
    info, description, icon, shots = read_folder(folder)
    wrong, better = [], []
    if not re.fullmatch(r"[A-Za-z0-9._-]{1,100}", info["id"], re.A):
        wrong.append("id: letters, digits, dots, dashes and underscores only")
    if not re.fullmatch(r"[a-z0-9-]{1,40}", info["category"], re.A):
        wrong.append("category: small letters, digits and dashes only, such as smart-home")
    for field, text, most in (("name", info["name"], 60), ("tagline", info["tagline"], 120), ("description.md", description, 20_000)):
        if not text.strip() or len(text) > most:
            wrong.append(f"{field}: between 1 and {most} characters, it has {len(text)}")
    for field in ("website", "web"):
        if field in info and not str(info[field]).startswith("https://"):
            wrong.append(f"{field}: must start with https://")
    if "video" in info and not re.fullmatch(r"https://github\.com/[\w.-]+/[\w.-]+/(?:blob|raw|releases/download)/[^?#\\]+\.(?:mp4|webm)", str(info["video"])):
        wrong.append("video: must be the GitHub link of an .mp4 or .webm file")
    head = icon.read_bytes()[:24]
    if head[:8] != b"\x89PNG\r\n\x1a\n":
        wrong.append("icon.png is not a PNG file")
    else:
        width, height = struct.unpack(">II", head[16:24])
        if width != height:
            wrong.append(f"icon.png must be square, it is {width}x{height}")
        elif width < 512:
            better.append(f"icon.png is {width}x{height}; 512x512 looks sharp everywhere")
    if len(shots) > 16:
        wrong.append(f"at most 16 screenshots, there are {len(shots)}")
    if sum(p.stat().st_size for p in (icon, *shots)) > 58_000_000:
        wrong.append("icon and screenshots together must stay below 58 MB")
    if not shots:
        better.append("no screenshots")
    if len(description) < 200:
        better.append("description.md is very short")
    if release:
        repository, _, tag = release.partition("@")
        found = github(f"repos/{repository}/releases/tags/{urllib.parse.quote(tag, safe='')}")
        if not SEMVER.fullmatch(tag.removeprefix("v")):
            wrong.append(f"the tag {tag} is no version such as v1.2.0")
        if "video" in info and not info["video"].lower().startswith(f"https://github.com/{repository}/".lower()):
            wrong.append(f"video: must be a file of {repository}")
        if info["files"]:
            for platform, _, asset in pick_assets(info["files"], found["assets"]):
                print(f"{platform}: {asset['name']}")
    return wrong, better


def pick_assets(files, assets):
    """(platform, kind, asset) for each release file that a pattern names."""
    picked = []
    for platform, patterns in files.items():
        found = [a for a in assets if any(fnmatch.fnmatchcase(a["name"], p) for p in patterns)]
        if not found:
            # A release can be built for some platforms only.
            print(f"::warning::No file for {platform} in this release (looked for {', '.join(patterns)})")
        for asset in found:
            kind = KINDS.get(Path(asset["name"]).suffix.lower())
            if kind not in PLATFORMS[platform]:
                raise Problem(f"{asset['name']} cannot be installed on {platform}")
            picked.append((platform, kind, asset))
    if not picked:
        raise Problem("no file of the release matches the patterns in store.toml")
    return picked


def parse_badging(text):
    """Package, version code, minimum SDK and processor from `aapt2 dump badging`."""
    package = re.search(r"^package: name='([^']+)' versionCode='(\d+)'", text, re.M)
    if not package:
        raise Problem("aapt2 did not find a package in the APK")
    sdk = re.search(r"^(?:minSdkVersion|sdkVersion):'(\d+)'", text, re.M)
    native = re.search(r"^native-code: (.+)$", text, re.M)
    processors = re.findall(r"'([^']+)'", native[1]) if native else []
    return {
        "package": package[1],
        "version_code": int(package[2]),
        "min_sdk": int(sdk[1]) if sdk else None,
        "arch": processors[0] if len(processors) == 1 else "universal",
    }


def parse_certificate(text):
    # With a rotated key the newest signer comes last.
    found = re.findall(r"certificate SHA-256 digest: ([0-9a-f]{64})", text)
    if not found:
        raise Problem("the APK is not signed")
    return found[-1]


def build_tool(name):
    home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or ""
    found = [p for p in Path(home, "build-tools").glob(f"*/{name}") if home]
    if not found:
        raise Problem(f"{name} not found: ANDROID_HOME must point to an SDK with build tools")
    return max(found, key=lambda p: [int(n) for n in re.findall(r"\d+", p.parent.name)])


def run(*command):
    done = subprocess.run([str(c) for c in command], capture_output=True, text=True)
    if done.returncode:
        raise Problem(f"{Path(command[0]).name} failed: {(done.stderr or done.stdout).strip()[:500]}")
    return done.stdout


def check_extension(path, version):
    """Chrome loads the unpacked folder, so manifest.json must lie at the top of the zip."""
    try:
        with zipfile.ZipFile(path) as archive:
            manifest = json.loads(archive.read("manifest.json").decode("utf-8-sig"))
    except (zipfile.BadZipFile, KeyError, ValueError) as err:
        raise Problem("the zip is no Chrome extension: it needs a readable manifest.json at the top") from err
    if not isinstance(manifest, dict) or manifest.get("manifest_version") != 3:
        raise Problem("Chrome only loads extensions with manifest_version 3")
    # Chrome knows no pre-releases: 1.2.0-beta.1 is 1.2.0 there, or 1.2.0.1.
    core = re.split(r"[-+]", version)[0]
    if not re.fullmatch(rf"{re.escape(core)}(\.\d+)?", str(manifest.get("version"))):
        raise Problem(f"manifest.json says version {manifest.get('version')}, but the release is {version}")


def desktop_arch(name):
    return "aarch64" if re.search(r"aarch64|arm64", name, re.I) else "x86_64"


def fetch(url, headers=None, data=None, method=None):
    request = urllib.request.Request(url, data, {"User-Agent": "aiyu-store-publish"}, method=method)
    for name, value in (headers or {}).items():
        # GitHub passes downloads on to another host, which must not get the token.
        request.add_unredirected_header(name, value) if name == "Authorization" else request.add_header(name, value)
    return urllib.request.urlopen(request, timeout=120)


def github_headers(accept):
    token = os.environ.get("GH_TOKEN")
    return {"Accept": accept, **({"Authorization": f"Bearer {token}"} if token else {})}


def github(path):
    try:
        with fetch(f"https://api.github.com/{path}", github_headers("application/vnd.github+json")) as response:
            return json.load(response)
    except urllib.error.HTTPError as err:
        raise Problem(f"GitHub answered {err.code} for {path}") from err


def save(source, target):
    """Writes a response to a file and returns the hash of it."""
    digest = hashlib.sha256()
    with source as response, target.open("wb") as out:
        while chunk := response.read(1 << 20):
            digest.update(chunk)
            out.write(chunk)
    return digest.hexdigest()


def keep(store, target, sha256, name):
    """Gives a file to the store, in pieces, and returns its address there."""
    name = re.sub(r"[^A-Za-z0-9._+-]", "-", name).lstrip(".")
    path = f"/files/{sha256}/{name}"
    total = target.stat().st_size
    with target.open("rb") as data:
        for offset in range(0, total, PIECE):
            piece = data.read(PIECE)
            for attempt in (1, 2, 3):
                try:
                    send(store, f"/api/v1{path}?offset={offset}&total={total}", "application/octet-stream", piece, "PUT")
                    break
                except (urllib.error.URLError, OSError):
                    if attempt == 3:
                        raise
    return path


def upload_video(store, repository, link, private):
    """Gives the launch video to the store."""
    found = re.fullmatch(rf"https://github\.com/{re.escape(repository)}/(?:blob|raw)/([^/]+)/(.+\.(?:mp4|webm))", link, re.I)
    attached = not private and link.startswith(f"https://github.com/{repository}/releases/download/")
    if not found and not attached:
        raise Problem(f"video: must be the GitHub link of an .mp4 or .webm file in {repository}")
    path = urllib.parse.unquote(found[2] if found else link.rsplit("/", 1)[1])
    with tempfile.TemporaryDirectory() as temp:
        target = Path(temp, "video")
        try:
            if found:
                place = f"repos/{repository}/contents/{urllib.parse.quote(path)}?ref={urllib.parse.quote(found[1], safe='')}"
                source = fetch(f"https://api.github.com/{place}", github_headers("application/vnd.github.raw+json"))
            else:
                source = fetch(link)
            sha256 = save(source, target)
        except urllib.error.HTTPError as err:
            raise Problem(f"video: GitHub answered {err.code} for {path}") from err
        return keep(store, target, sha256, Path(path).name)


def inspect(app_id, version, platform, kind, asset, signature, store=None):
    """What a release file is. With `store` the file is uploaded there."""
    with tempfile.TemporaryDirectory() as temp:
        target = Path(temp, "app" + Path(asset["name"]).suffix)
        # Without a token: the clients have none either, so this also proves that everybody can download it.
        source = fetch(asset["url"], github_headers("application/octet-stream")) if store else fetch(asset["browser_download_url"])
        sha256 = save(source, target)
        item = {
            "platform": platform,
            "arch": "universal" if kind == "zip" else desktop_arch(asset["name"]),
            "kind": kind,
            "url": asset["browser_download_url"],
            "size": target.stat().st_size,
            "sha256": sha256,
        }
        if kind == "apk":
            facts = parse_badging(run(build_tool("aapt2"), "dump", "badging", target))
            package = facts.pop("package")
            if package != app_id:
                raise Problem(f"{asset['name']} is {package}, but store.toml says {app_id}")
            item |= facts
            item["cert_sha256"] = parse_certificate(run(build_tool("apksigner"), "verify", "--print-certs", target))
        if kind == "zip":
            check_extension(target, version)
        if store:
            item["url"] = keep(store, target, sha256, asset["name"])
        if signature:
            with fetch(signature["url"], github_headers("application/octet-stream")) as response:
                item["signature"] = response.read().decode().strip()
        return item


def history(releases):
    """The notes of the published releases. Tags that are no version have no place in the list."""
    found = []
    for release in releases:
        version = release["tag_name"].removeprefix("v")
        if not release["draft"] and SEMVER.fullmatch(version):
            found.append({"version": version, "notes": release.get("body") or "", "published_at": release["published_at"]})
    return found


def oidc_token(audience):
    url, secret = os.environ.get("ACTIONS_ID_TOKEN_REQUEST_URL"), os.environ.get("ACTIONS_ID_TOKEN_REQUEST_TOKEN")
    if not url or not secret:
        raise Problem("the job needs `permissions: id-token: write`")
    joiner = "&" if "?" in url else "?"
    with fetch(f"{url}{joiner}audience={urllib.parse.quote(audience, safe='')}", {"Authorization": f"Bearer {secret}"}) as response:
        return json.load(response)["value"]


def form(manifest, icon, shots):
    boundary = uuid.uuid4().hex
    parts = [("manifest", None, json.dumps(manifest).encode()), ("icon", "icon.png", icon.read_bytes())]
    parts += [("screenshot", f"{shot.parent.name}/{shot.name}", shot.read_bytes()) for shot in shots]
    body = bytearray()
    for name, file, data in parts:
        file = f'; filename="{file}"' if file else ""
        body += f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"{file}\r\n\r\n'.encode() + data + b"\r\n"
    return f"multipart/form-data; boundary={boundary}", bytes(body + f"--{boundary}--\r\n".encode())


def send(store, path, content_type=None, body=b"", method="POST"):
    headers = {"Authorization": f"Bearer {oidc_token(store)}", **({"Content-Type": content_type} if content_type else {})}
    try:
        with fetch(store + path, headers, body, method) as response:
            return response.read().decode()
    except urllib.error.HTTPError as err:
        text = err.read().decode(errors="replace")
        try:
            text = json.loads(text)["error"]
        except (ValueError, KeyError, TypeError):
            text = text[:300]
        raise Problem(f"the store refused ({err.code}): {text}") from err


def main():
    if sys.argv[1:2] == ["--check"]:
        wrong, better = check(*(sys.argv[2:4] or ["store"]))
        for text in better:
            print(f"could be better: {text}")
        if wrong:
            raise Problem("; ".join(wrong))
        print("The store accepts this folder.")
        return
    store = os.environ["STORE_URL"].rstrip("/")
    if unlist := os.environ.get("UNLIST"):
        send(store, f"/api/v1/apps/{urllib.parse.quote(unlist, safe='')}/unlist")
        print(f"Unlisted {unlist}")
        return
    tag, repository = os.environ.get("TAG"), os.environ["REPOSITORY"]
    if not tag:
        raise Problem("the input `tag` is missing")
    info, description, icon, shots = read_folder(os.environ.get("FOLDER") or "store")
    about = github(f"repos/{repository}")
    private = about["private"]
    # Nobody can load the files of a private repository from GitHub.
    host = store if private or os.environ.get("FILES") != "github" else None
    release = github(f"repos/{repository}/releases/tags/{urllib.parse.quote(tag, safe='')}")
    assets = {a["name"]: a for a in release["assets"]}
    artifacts = []
    for platform, kind, asset in pick_assets(info["files"], release["assets"]) if info["files"] else []:
        print(f"Inspecting {asset['name']}", flush=True)
        artifacts.append(inspect(info["id"], tag.removeprefix("v"), platform, kind, asset, assets.get(asset["name"] + ".sig"), host))
    version, video = tag.removeprefix("v"), info.get("video")
    notes = written_notes(os.environ.get("FOLDER") or "store", version)
    if private:
        # The page of the store is public. Release notes of a private repository can name things that are not.
        if not notes:
            print(f"::warning::The repository is private and changelog.md has no part for {version}, so the store shows no notes")
    if video and host:
        video = upload_video(store, repository, video, private)
    manifest = {
        **{key: info[key] for key in REQUIRED},
        "website": info.get("website"),
        "web": info.get("web"),
        "video": video,
        "description": description,
        "version": version,
        "notes": notes if private else notes or release.get("body") or "",
        "published_at": release["published_at"],
        "artifacts": artifacts,
        # The newest hundred are enough for a list that people read.
        "history": [] if private else history(github(f"repos/{repository}/releases?per_page=100")),
        "repository": repository,
        "repository_id": about["id"],
        "private": private,
    }
    print(send(store, "/api/v1/publish", *form(manifest, icon, shots)))


if __name__ == "__main__":
    try:
        main()
    except Problem as problem:
        sys.exit(f"::error::{problem}")
    except urllib.error.URLError as err:
        sys.exit(f"::error::Network: {err}")
