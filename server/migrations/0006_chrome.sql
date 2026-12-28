-- Chrome extensions are a platform of their own. SQLite cannot change a CHECK, so the table is written again.
CREATE TABLE artifacts_new (
    id           INTEGER PRIMARY KEY,
    release_id   INTEGER NOT NULL REFERENCES releases(id) ON DELETE CASCADE,
    platform     TEXT NOT NULL CHECK (platform IN ('android', 'linux', 'windows', 'chrome')),
    arch         TEXT NOT NULL,
    kind         TEXT NOT NULL CHECK (kind IN ('apk', 'appimage', 'deb', 'exe', 'zip')),
    url          TEXT NOT NULL,
    size         INTEGER NOT NULL,
    sha256       TEXT NOT NULL,
    version_code INTEGER,
    min_sdk      INTEGER,
    cert_sha256  TEXT,
    -- Only for updates of the desktop store itself (Tauri checks it).
    signature    TEXT
) STRICT;
INSERT INTO artifacts_new (id, release_id, platform, arch, kind, url, size, sha256, version_code, min_sdk, cert_sha256, signature)
    SELECT id, release_id, platform, arch, kind, url, size, sha256, version_code, min_sdk, cert_sha256, signature FROM artifacts;
DROP TABLE artifacts;
ALTER TABLE artifacts_new RENAME TO artifacts;
CREATE INDEX artifacts_release ON artifacts(release_id);
