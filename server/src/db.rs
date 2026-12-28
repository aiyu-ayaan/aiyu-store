use anyhow::Context;
use sqlx::Connection;
use sqlx::sqlite::{SqliteConnectOptions, SqliteJournalMode, SqlitePoolOptions, SqliteSynchronous};
use std::{path::Path, time::Duration};

pub type Db = sqlx::SqlitePool;

/// Applied in order; `PRAGMA user_version` counts the ones a database has. Never edit a released file.
const MIGRATIONS: &[&str] = &[
    include_str!("../migrations/0001_init.sql"),
    include_str!("../migrations/0002_icon_color.sql"),
    include_str!("../migrations/0003_web.sql"),
    include_str!("../migrations/0004_video.sql"),
    include_str!("../migrations/0005_private.sql"),
    include_str!("../migrations/0006_chrome.sql"),
];

pub async fn open(path: &Path) -> anyhow::Result<Db> {
    let options = SqliteConnectOptions::new()
        .filename(path)
        .create_if_missing(true)
        .journal_mode(SqliteJournalMode::Wal)
        .synchronous(SqliteSynchronous::Normal)
        .foreign_keys(true)
        .busy_timeout(Duration::from_secs(10));
    let db = SqlitePoolOptions::new().max_connections(4).connect_with(options).await?;
    // One connection for all of them: another one could keep the old columns in mind and fail at its first query.
    let mut one = db.acquire().await?;
    for (index, sql) in MIGRATIONS.iter().enumerate() {
        let version = index as i64 + 1;
        let mut tx = one.begin_with("BEGIN IMMEDIATE").await?;
        let current: i64 = sqlx::query_scalar("PRAGMA user_version").fetch_one(&mut *tx).await?;
        anyhow::ensure!(current <= MIGRATIONS.len() as i64, "the database is newer than this server (schema {current})");
        if current < version {
            sqlx::raw_sql(*sql).execute(&mut *tx).await.with_context(|| format!("migration {version}"))?;
            sqlx::raw_sql(sqlx::AssertSqlSafe(format!("PRAGMA user_version = {version}"))).execute(&mut *tx).await?;
        }
        tx.commit().await?;
    }
    drop(one);
    Ok(db)
}

pub fn now() -> String {
    chrono::Utc::now().to_rfc3339_opts(chrono::SecondsFormat::Secs, true)
}
