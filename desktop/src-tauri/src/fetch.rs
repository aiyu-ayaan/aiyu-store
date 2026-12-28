//! Downloads a file and accepts it only if it is the one that was published.

use sha2::{Digest, Sha256};
use std::{path::Path, time::Duration};
use tokio::io::AsyncWriteExt;

/// App files come from the developer's releases or, as `/files/…`, from the store itself, whatever the catalog says.
const PLACES: [&str; 2] = ["https://github.com/aiyu-ayaan/", "/files/"];

/// `..` would lead out of the folder again, also when it is written as `%2e%2e`.
pub fn is_ours(url: &str) -> bool {
    PLACES.iter().any(|p| url.starts_with(p)) && !url.contains("..") && !url.contains('\\') && !url.to_ascii_lowercase().contains("%2e")
}

pub fn client() -> reqwest::Client {
    reqwest::Client::builder()
        .connect_timeout(Duration::from_secs(15))
        .read_timeout(Duration::from_secs(30))
        .build()
        .expect("the TLS setup is fixed")
}

fn offline(_: reqwest::Error) -> String {
    "The download stopped. Check the connection and try again.".into()
}

pub fn disk(err: std::io::Error) -> String {
    match err.kind() {
        std::io::ErrorKind::StorageFull => "There is not enough free storage.".into(),
        _ => format!("The file could not be saved: {err}"),
    }
}

/// Writes `url` to `target`. The caller deletes the file when this fails.
pub async fn download(url: &str, size: u64, sha256: &str, target: &Path, tell: impl Fn(u64)) -> Result<(), String> {
    let mut response = client().get(url).send().await.and_then(|r| r.error_for_status()).map_err(offline)?;
    let mut file = tokio::fs::File::create(target).await.map_err(disk)?;
    let mut digest = Sha256::new();
    let mut received = 0;
    while let Some(chunk) = response.chunk().await.map_err(offline)? {
        received += chunk.len() as u64;
        // Nobody can fill the disk with an endless answer.
        if received > size {
            break;
        }
        digest.update(&chunk);
        file.write_all(&chunk).await.map_err(disk)?;
        tell(received);
    }
    file.sync_all().await.map_err(disk)?;
    if received != size || !hex::encode(digest.finalize()).eq_ignore_ascii_case(sha256) {
        return Err("The file is not the one that was published. It was deleted. Try again.".into());
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use tokio::{io::AsyncReadExt, net::TcpListener};

    #[test]
    fn only_our_releases_are_downloaded() {
        assert!(is_ours("https://github.com/aiyu-ayaan/tasker/releases/download/v1/Tasker.AppImage"));
        assert!(is_ours("/files/ab/Tasker.AppImage"));
        for url in [
            "http://github.com/aiyu-ayaan/tasker/a",
            "//evil.test/files/a",
            "/files/../media/a",
            "https://github.com/someone/tasker/a",
            "https://github.com/aiyu-ayaan-evil/a",
            "https://github.com/aiyu-ayaan/../evil/a",
            "https://github.com/aiyu-ayaan/%2E%2e/evil/a",
            "https://github.com/aiyu-ayaan/..\\evil/a",
            "https://github.com.evil.test/aiyu-ayaan/a",
        ] {
            assert!(!is_ours(url), "{url}");
        }
    }

    #[tokio::test]
    async fn a_changed_file_is_refused() {
        let server = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let url = format!("http://{}/app", server.local_addr().unwrap());
        tokio::spawn(async move {
            loop {
                let (mut stream, _) = server.accept().await.unwrap();
                let _ = stream.read(&mut [0; 2048]).await;
                let _ = stream.write_all(b"HTTP/1.1 200 OK\r\nContent-Length: 5\r\nConnection: close\r\n\r\nhello").await;
            }
        });
        let target = std::env::temp_dir().join(format!("aiyu-store-fetch-{}", std::process::id()));
        let right = hex::encode(Sha256::digest(b"hello"));
        assert_eq!(download(&url, 5, &right, &target, |_| {}).await, Ok(()));
        assert_eq!(std::fs::read(&target).unwrap(), b"hello");
        for (size, sha256) in [(5, "0".repeat(64)), (4, right.clone()), (6, right.clone())] {
            assert!(download(&url, size, &sha256, &target, |_| {}).await.unwrap_err().contains("not the one"));
        }
        let _ = std::fs::remove_file(&target);
    }
}
