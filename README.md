# Aiyu Store

One place to find, install and update the applications made by aiyu-ayaan. In development, nothing is released yet.

| Folder | What it is |
| --- | --- |
| `server/` | Rust server: catalog, publishing, images and the website |
| `web/` | Astro and Svelte frontend: showcase in the browser, store inside the desktop app |
| `desktop/` | Tauri app for Linux and Windows |
| `android/` | Android app, Jetpack Compose with Material 3 Expressive |
| `publish/` | GitHub Action that publishes a release to the store |
| `skills/aiyu-store/` | [Publishing guidelines](skills/aiyu-store/GUIDELINES.md), and the skill that lets an AI agent follow them |

## Development

Needs pnpm, Rust and Python 3.

```sh
pnpm install
pnpm server      # http://127.0.0.1:8090
pnpm test
```
