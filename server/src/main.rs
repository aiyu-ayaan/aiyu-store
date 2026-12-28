use aiyu_store_server::{AppState, Config, router};

#[tokio::main]
async fn main() -> anyhow::Result<()> {
    let config = Config::from_env()?;
    // For Docker: succeeds when the server on this machine answers.
    if std::env::args().nth(1).as_deref() == Some("healthcheck") {
        let url = format!("http://127.0.0.1:{}/healthz", config.listen.port());
        reqwest::get(url).await?.error_for_status()?;
        return Ok(());
    }
    tracing_subscriber::fmt()
        .with_env_filter(tracing_subscriber::EnvFilter::try_from_default_env().unwrap_or_else(|_| "info".into()))
        .init();

    let listener = tokio::net::TcpListener::bind(config.listen).await?;
    tracing::info!(listen = %config.listen, "aiyu-store-server starting");
    let app = router(AppState::open(config).await?);
    axum::serve(listener, app).with_graceful_shutdown(stopped()).await?;
    Ok(())
}

async fn stopped() {
    let ctrl_c = async { tokio::signal::ctrl_c().await.expect("listen for Ctrl+C") };
    #[cfg(unix)]
    let term = async {
        tokio::signal::unix::signal(tokio::signal::unix::SignalKind::terminate()).expect("listen for SIGTERM").recv().await;
    };
    #[cfg(not(unix))]
    let term = std::future::pending::<()>();
    tokio::select! { _ = ctrl_c => {}, _ = term => {} }
}
