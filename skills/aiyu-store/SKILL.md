---
name: aiyu-store
description: Create, complete or check the `store/` folder that lists an app in Aiyu Store (store.toml, description, icon, screenshots, changelog, video, release workflow). Use when asked to publish an app in Aiyu Store, to prepare a project for the store, to add or fix a store folder or listing, or when a release does not appear there.
---

# Aiyu Store listing

Read `GUIDELINES.md` in this folder first. It has every rule. This file says how to get there from a project.

`publish.py` below is `../../publish/publish.py` from the real path of this folder (`readlink -f`).

## Steps

1. **Look, before writing.** `git status`, README, brand and icon files, build files, the release workflow, and the files
   of the newest release: `gh release view --json tagName,isPrerelease,assets`. If the project has no release with an
   installable file and no web address, say so: the folder can be prepared, but it cannot be published yet.
2. **Collect the facts**, never guess them:
   - `id`: `applicationId` in `build.gradle(.kts)` without the debug suffix, or `identifier` / `appId` of Tauri or Electron.
   - Patterns: from the real file names of the release. Exclude variants, `.aab`, checksums and archives.
   - Private: `gh repo view --json isPrivate`. If so, follow "Apps that are not open source".
3. **Icon.** Take the existing one. From SVG: `rsvg-convert -w 512 -h 512 icon.svg -o store/icon.png`. Never draw a new one.
4. **Screenshots.** Use pictures the project already has and that show the present version. Look at each one: no personal
   data, no frames or advertising text, right folder. If there are none, run the app and take them, or leave them out and
   say so. Never make up a picture of an app.
5. **Texts.** Write `store.toml` and `description.md` from the README and the code. Only features that are released.
6. **Changelog.** Private repository: write the part for the version. Public one: only when the GitHub Release has no
   text a user would understand.
7. **Video.** Only if the repository has one as `.mp4` or `.webm`. Use its `blob` link on the default branch.
8. **Check** with the newest release, and fix everything until it says `The store accepts this folder.`:
   `GH_TOKEN=$(gh auth token) python3 publish.py --check store owner/repository@tag`
9. **Workflow.** Add the job from the guidelines after the job that uploads the files. Keep the rest of the file as it is.

## Rules

- Touch only `store/` and the release workflow. Leave other changes in the project alone, and never commit them along.
- Commit, push or start a release only when the user asked for it.
- Report what is missing: pictures, video, platforms without files.
