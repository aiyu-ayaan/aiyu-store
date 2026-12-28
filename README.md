# Aiyu Store

One place to find, install and update the applications made by aiyu-ayaan. In development, nothing is released yet.

| Folder | What it is |
| --- | --- |
| `server/` | Rust server: catalog, publishing, images and the website |
| `web/` | Astro and Svelte frontend: showcase in the browser, store inside the desktop app |
| `desktop/` | Tauri app for Linux and Windows |
| `android/` | Android app, Jetpack Compose with Material 3 Expressive |
| `publish/` | GitHub Action that publishes a release to the store |
| `mcp/` | MCP server: AI agents read the guidelines, publish apps and change their listings |
| `skills/aiyu-store/` | [Publishing guidelines](skills/aiyu-store/GUIDELINES.md), and the skill that lets an AI agent follow them |

## Development

Needs pnpm, Rust and Python 3.

```sh
pnpm install
pnpm dev:web      # http://localhost:4330, changes appear at once
pnpm dev:desktop  # the desktop app, beside an installed one
pnpm dev:android  # installs on the connected device or emulator and opens it
pnpm test
```

Each of the first three also starts the server on http://127.0.0.1:8090. When it runs already, pnpm says that `server`
failed, and the rest goes on.

## How an app gets in

A project holds a `store/` folder and calls the action of `publish/` in its release workflow. The action sends the app
files, the video, the pictures and the texts to the server, which knows the project by a token that GitHub signs. The
next release does the same, and the store offers the update. The rules are in the
[publishing guidelines](skills/aiyu-store/GUIDELINES.md).

## MCP server for AI agents

Needs Python 3.11, git and `gh`, signed in with an account that may start workflows in the store's repository and push to
the repositories of the apps.

1. Copy `.env.example` to `.env`. Set the link `MCP_URL` and the key `MCP_AUTH_KEY` (`openssl rand -hex 32`).
2. `pnpm mcp`
3. Connect the agents. Run the commands in this folder: they read the link and the key from `.env`.

**Claude Code**

```sh
(. ./.env && claude mcp add --scope user --transport http aiyu-store "$MCP_URL" --header "Authorization: Bearer $MCP_AUTH_KEY")
```

**Antigravity**

```sh
(. ./.env && agy mcp add --type http -H "Authorization: Bearer $MCP_AUTH_KEY" aiyu-store "$MCP_URL")
```

Or by hand in `~/.gemini/config/mcp_config.json`. The address is called `serverUrl` there:

```json
{
  "mcpServers": {
    "aiyu-store": {
      "serverUrl": "http://127.0.0.1:8092/mcp",
      "headers": { "Authorization": "Bearer <MCP_AUTH_KEY>" }
    }
  }
}
```

**Codex** reads the key from the environment, so `MCP_AUTH_KEY` must be set in the shell that starts it:

```sh
(. ./.env && codex mcp add aiyu-store --url "$MCP_URL" --bearer-token-env-var MCP_AUTH_KEY)
```

**VS Code**

```sh
(. ./.env && code --add-mcp "{\"name\":\"aiyu-store\",\"type\":\"http\",\"url\":\"$MCP_URL\",\"headers\":{\"Authorization\":\"Bearer $MCP_AUTH_KEY\"}}")
```

**Any other agent** that can use MCP over streamable HTTP needs three things. The names of the fields differ:

| Setting | Value |
| --- | --- |
| Type | `http`, also called streamable HTTP |
| Address | `MCP_URL`, such as `http://127.0.0.1:8092/mcp` |
| Header | `Authorization: Bearer <MCP_AUTH_KEY>` |

Whoever has the key can publish and hide apps of the account in `STORE_REPOSITORY`, and push to their `store/` folders. Keep it out of repositories, and use an
`https://` link as soon as agents connect from another computer. To change the key, edit `.env` and start the server again.

## Hosting

One container: server, website, SQLite database and app files. Everything it keeps is in the volume `data`.

1. On the server, in an empty folder: copy `docker-compose.yml` there, and `.env.example` as `.env`. Fill in the `.env`.
2. `docker compose up -d --wait` (Docker Engine 25 or newer)
3. Put HTTPS in front of `127.0.0.1:8090`, with a reverse proxy or a Cloudflare Tunnel. App files are uploaded in pieces
   of 64 MB, so a limit of 100 MB for a request is fine.

`.github/workflows/server.yml` does the rest: each push to master is tested, built for amd64 and arm64, and put on the
server. A tag such as `v1.2.0`, equal to the version in `package.json`, makes a GitHub Release with the two files
of step 1. It needs these settings in the repository on GitHub:

| Setting | Kind | Value |
| --- | --- | --- |
| `STORE_URL` | Variable | Address of the store, `https://store.aiyu.co.in` when empty. Must be the `STORE_URL` in the `.env` of the server |
| `DEPLOY_HOST`, `DEPLOY_USER` | Variable | Where to connect. Without the host nothing is deployed |
| `DEPLOY_DIR` | Variable | Folder with the `.env`, `aiyu-store` when empty |
| `DEPLOY_SSH_KEY` | Secret | Private key of a user who may run Docker there |
| `DEPLOY_KNOWN_HOSTS` | Secret | Output of `ssh-keyscan <host>`, checked by you |
| `TS_OAUTH_CLIENT_ID`, `TS_OAUTH_SECRET` | Secret | Only when the server is reached over Tailscale |
| `APPS_TOKEN` | Secret | Only to publish private repositories by hand: may read their contents |

The first image of a new repository on GitHub is private. Make the package public, or run `docker login ghcr.io` on the
server once.

Back to an earlier version: `STORE_TAG=sha-<commit>` in `.env`, then `docker compose up -d --wait`.

The address is built into the apps, so they need a new build after it changes: `STORE_URL` for Android,
`PUBLIC_STORE_URL` for the desktop. The website needs none, because the server hands it out itself.

To try the image here: `docker compose -f docker-compose.yml -f docker-compose.local.yml up -d --build --wait`
