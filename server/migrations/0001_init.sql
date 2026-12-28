-- Times are RFC 3339 in UTC, so text order is time order.

CREATE TABLE apps (
    id            TEXT PRIMARY KEY,
    -- The repository that published first owns the id. GitHub's numeric id survives renames.
    repository_id INTEGER NOT NULL,
    repository    TEXT NOT NULL,
    name          TEXT NOT NULL,
    tagline       TEXT NOT NULL,
    description   TEXT NOT NULL,
    category      TEXT NOT NULL,
    website       TEXT,
    listed        INTEGER NOT NULL DEFAULT 1,
    created_at    TEXT NOT NULL,
    updated_at    TEXT NOT NULL
) STRICT;

CREATE TABLE releases (
    id           INTEGER PRIMARY KEY,
    app_id       TEXT NOT NULL REFERENCES apps(id) ON DELETE CASCADE,
    version      TEXT NOT NULL,
    channel      TEXT NOT NULL CHECK (channel IN ('stable', 'beta', 'alpha')),
    notes        TEXT NOT NULL,
    published_at TEXT NOT NULL,
    UNIQUE (app_id, version)
) STRICT;

CREATE TABLE artifacts (
    id           INTEGER PRIMARY KEY,
    release_id   INTEGER NOT NULL REFERENCES releases(id) ON DELETE CASCADE,
    platform     TEXT NOT NULL CHECK (platform IN ('android', 'linux', 'windows')),
    arch         TEXT NOT NULL,
    kind         TEXT NOT NULL CHECK (kind IN ('apk', 'appimage', 'deb', 'exe')),
    url          TEXT NOT NULL,
    size         INTEGER NOT NULL,
    sha256       TEXT NOT NULL,
    version_code INTEGER,
    min_sdk      INTEGER,
    cert_sha256  TEXT,
    -- Only for updates of the desktop store itself (Tauri checks it).
    signature    TEXT
) STRICT;
CREATE INDEX artifacts_release ON artifacts(release_id);

CREATE TABLE media (
    id       INTEGER PRIMARY KEY,
    app_id   TEXT NOT NULL REFERENCES apps(id) ON DELETE CASCADE,
    kind     TEXT NOT NULL CHECK (kind IN ('icon', 'screenshot')),
    platform TEXT,
    position INTEGER NOT NULL,
    sha256   TEXT NOT NULL,
    width    INTEGER NOT NULL,
    height   INTEGER NOT NULL
) STRICT;
CREATE INDEX media_app ON media(app_id);

-- Every accepted publish and unlist, for looking back.
CREATE TABLE publishes (
    id         INTEGER PRIMARY KEY,
    app_id     TEXT NOT NULL,
    repository TEXT NOT NULL,
    run_id     TEXT NOT NULL,
    action     TEXT NOT NULL,
    at         TEXT NOT NULL
) STRICT;
