# Publishing an app in Aiyu Store

Every app has a folder `store/` at the root of its repository. It holds everything the store shows. The release workflow
of the app calls one GitHub Action, and the app is listed. The next release updates it by itself.

For now only repositories of the GitHub account aiyu-ayaan can publish.

## The folder

```
store/
  store.toml                   required   what the app is
  description.md               required   the long text
  icon.png                     required   square, 512x512
  changelog.md                 optional   what is new, by version
  screenshots/
    android/01.png, 02.png     phone pictures
    desktop/01.png, 02.png     Linux, Windows and Chrome pictures
```

## store.toml

```toml
id = "com.aiyu.tasker"
name = "Tasker"
tagline = "Local-first project manager"
category = "productivity"
website = "https://github.com/aiyu-ayaan/tasker"
video = "https://github.com/aiyu-ayaan/tasker/blob/master/res/launch.mp4"

[files]
android = ["Tasker-*.apk"]
linux = ["Tasker-*.AppImage"]
windows = ["Tasker-*-Setup.exe"]
chrome = ["tasker-extension-*.zip"]
```

| Key | Rule |
| --- | --- |
| `id` | Required. Never changes. With an Android app it is exactly the `applicationId` of the released APK; otherwise the desktop identifier, or for an extension `com.aiyu.<name>` |
| `name` | Required. At most 60 characters. The same name as in the menu of the computer: the store finds AppImages installed elsewhere by it |
| `tagline` | Required. At most 120 characters, better below 50. Says what the app does, without a full stop |
| `category` | Required. One, in small letters with dashes. In use: `development`, `education`, `media`, `photography`, `productivity`, `smart-home`, `tools`. Use one of these before you make a new one |
| `website` | Optional, `https://`. Not a link to the repository when that is private |
| `web` | Optional, `https://`. Address of the app itself, if it runs in the browser. An app with `web` needs no files |
| `video` | Optional. GitHub link of an `.mp4` or `.webm` **in the same repository** (`blob`, `raw` or `releases/download`). H.264 plays everywhere |
| `[files]` | File names of the release by platform, `*` stands for anything. Any other key is refused |

**File patterns.** Name exactly the files a person should install. `Rewire-*.apk` would also take `Rewire-Lite-1.0.apk`;
`Rewire-[0-9]*.apk` does not. `.aab`, `.tar.gz` and `.sha256` cannot be installed from the
store, and a `.zip` only counts as a Chrome extension.

| Platform | Accepted | Notes |
| --- | --- | --- |
| `android` | `.apk` | Signed with the release key, always the same one. The version code grows with each release. Several APKs for different processors are fine |
| `linux` | `.AppImage`, `.deb` | The store installs AppImages. A `.deb` alone can only be shown for now |
| `windows` | `.exe` | An installer |
| `chrome` | `.zip` | An extension with Manifest V3. `manifest.json` lies at the top of the zip, and its `version` is the one of the tag; for `v1.2.0-beta.1` it is `1.2.0` or `1.2.0.1` |

Chrome installs extensions by itself only from the Chrome Web Store. Aiyu Store offers the download and explains how to
load it, but it cannot install, update or detect an extension.

ARM files for desktops need `arm64` or `aarch64` in their name.

## Texts

- `description.md`: Markdown, 20,000 characters at most. Two or three sentences on what the app does and for whom, then a
  short list of what it can do. No badges, no build instructions, no pictures: a README is not a description.
- Only what the released version can do. No plans, no superlatives.

## Pictures

- `icon.png`: PNG, square, 512x512. The real icon of the app, filling its area, without text around it.
- Screenshots: PNG, JPEG or WebP, at most 16 in all, sorted by file name. The longer side is scaled down to 1600 pixels.
- Show the released app with made-up example data. No personal data, addresses, tokens or notifications.
- One size within a folder. The first two pictures are the ones people see.
- Icon and screenshots together stay below 58 MB.

## Changelog

Without `changelog.md` the store shows the text of the GitHub Release. With it, the part below the heading of the version
is shown:

```markdown
## 1.2.0

- Tasks can be sorted by hand
- Fixed: the list jumped after a deletion
```

Write what a user notices, not commit titles.

## Versions

The tag is a version by [SemVer](https://semver.org), `v1.2.0` or `v1.2.0-alpha.3`. It decides the channel: none after the
number is stable, `-beta` and `-rc` are beta, everything else is alpha.

## The workflow

Add this as the last job of the release workflow, after the job that uploads the files (`release` here):

```yaml
  store:
    needs: release
    runs-on: ubuntu-latest
    permissions:
      contents: read
      id-token: write   # proves to the store which repository this is; no secret is needed
    steps:
      - uses: actions/checkout@v7
      - uses: aiyu-ayaan/aiyu-store/publish@v1
        with:
          tag: ${{ github.ref_name }}
```

The run must come from a tag, `main` or `master`. The GitHub Release must be published, not a draft.

The action uploads the app files, the video and the pictures to the store, which hands them out. A file can have 1 GB at
most. With `files: github` below `tag`, app files and video stay on GitHub and the store only links to them. When a newer
release arrives, the store deletes the files it replaced.

**From an AI agent:** the [MCP server](#for-ai-agents) starts the same publish for a release that already exists.

**By hand:** the store's own repository can publish for the others from its folder `apps/<id>/`.

## Apps that are not open source

The store learns from GitHub that a repository is private. Nothing has to be switched on. Then:

- `files: github` is not possible: the files always go to the store.
- The name of the repository and a source link are never shown, and `website` must not lead there.
- Notes come only from `changelog.md`. The text of the GitHub Release is not used, because it can name internal things.

The listing itself is public: whoever sees the store can install the app. Everything in `description.md`, `changelog.md`
and the screenshots is public too.

## Check before publishing

```sh
python3 publish/publish.py --check path/to/store
GH_TOKEN=$(gh auth token) python3 publish/publish.py --check path/to/store owner/repository@v1.2.0
```

Nothing is published. The second form also looks whether the file patterns fit a real release. Python 3.11 is enough.

## For AI agents

The MCP server of the store has these tools:

| Tool | What it does |
| --- | --- |
| `publishing_guidelines` | This text, with the address of the store and its repository |
| `read_app` | The files of a listing, with `store.toml`, description and changelog |
| `update_app` | Changes texts, icon, screenshots and video: checks them, then pushes one commit to `store/` in the repository of the app |
| `check_app` | Checks the pushed `store/` folder against a release. Publishes nothing |
| `publish_app` | Checks, then starts the workflow `publish-app.yml` of the store's repository with `gh` |
| `unlist_app` | Hides an app. `publish_app` lists it again |
| `publish_status` | The last runs, or one run with its error log |

1. Prepare `store/` in the repository of the app, by the rules above. Never make up facts, pictures or features.
2. The folder must be pushed to the default branch, and the GitHub Release published with its files. Commit, push and
   release only when the user asked for it.
3. `check_app` with the repository and the tag. Fix what it names, push, and check again.
4. `publish_app` only when the user asked to publish: everybody can see the listing.
5. `publish_status` until the run is `completed` with `success`. Before that the app is not published. Report a failure
   with its reason.

To change a listing: `read_app`, then `update_app` with only what changes, then `publish_app` with the newest tag. An
older tag does not change the listing. Pictures and videos are given as absolute paths on the computer of the MCP server,
at most 100 MB each. For a video also set `video` in `store.toml`, such as
`https://github.com/<repository>/blob/<branch>/store/launch.mp4`.

An app goes to Aiyu Store and nowhere else. Do not upload files to the store's server yourself: it accepts only runs of
GitHub Actions. For later releases, add the job from [The workflow](#the-workflow), so nobody has to publish by hand.
