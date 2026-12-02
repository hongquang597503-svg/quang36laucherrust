use crate::error::{LauncherError, Result};
use futures_util::stream::{self, StreamExt};
use reqwest::Client;
use sha1::{Digest, Sha1};
use sha2::Sha512;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use tokio::fs;
use tokio::io::AsyncWriteExt;

#[derive(Debug, Clone)]
pub enum ExpectedHash {
    Sha1(String),
    Sha512(String),
    None,
}

#[derive(Debug, Clone)]
pub struct DownloadTask {
    pub url: String,
    pub destination: PathBuf,
    pub expected_hash: ExpectedHash,
    pub label: String,
}

#[derive(Debug, Clone)]
pub struct DownloadProgress {
    pub completed: usize,
    pub total: usize,
    pub current_item: String,
}

pub async fn download_batch<F>(
    client: &Client,
    tasks: Vec<DownloadTask>,
    concurrency: usize,
    on_progress: F,
) -> Result<()>
where
    F: Fn(DownloadProgress) + Send + Sync + 'static,
{
    let total = tasks.len();
    if total == 0 {
        return Ok(());
    }
    let callback = Arc::new(on_progress);
    let completed = Arc::new(std::sync::atomic::AtomicUsize::new(0));
    let client = client.clone();

    let results = stream::iter(tasks.into_iter().map(|task| {
        let client = client.clone();
        let callback = callback.clone();
        let completed = completed.clone();
        async move {
            download_single(&client, &task).await?;
            let done = completed.fetch_add(1, std::sync::atomic::Ordering::SeqCst) + 1;
            callback(DownloadProgress {
                completed: done,
                total,
                current_item: task.label,
            });
            Ok::<(), LauncherError>(())
        }
    }))
    .buffer_unordered(concurrency.max(1))
    .collect::<Vec<_>>()
    .await;

    for res in results {
        res?;
    }
    Ok(())
}

pub async fn download_single(client: &Client, task: &DownloadTask) -> Result<()> {
    download_single_with_progress(client, task, |_, _| {}).await
}

pub async fn download_single_with_progress<F>(
    client: &Client,
    task: &DownloadTask,
    on_bytes: F,
) -> Result<()>
where
    F: Fn(u64, u64),
{
    if task.destination.exists() && !matches!(task.expected_hash, ExpectedHash::None) {
        if let Ok(true) = verify_file_hash(&task.destination, &task.expected_hash).await {
            return Ok(());
        }
    }

    if let Some(parent) = task.destination.parent() {
        fs::create_dir_all(parent).await?;
    }

    let response = client.get(&task.url).send().await?.error_for_status()?;
    let total_bytes = response.content_length().unwrap_or(0);

    let tmp_path = task.destination.with_extension("part");
    let mut file = fs::File::create(&tmp_path).await?;
    let mut sha1_hasher = Sha1::new();
    let mut sha512_hasher = Sha512::new();
    let mut downloaded: u64 = 0;

    let mut byte_stream = response.bytes_stream();
    while let Some(chunk_res) = byte_stream.next().await {
        let chunk = chunk_res?;
        file.write_all(&chunk).await?;
        match &task.expected_hash {
            ExpectedHash::Sha1(_) => sha1_hasher.update(&chunk),
            ExpectedHash::Sha512(_) => sha512_hasher.update(&chunk),
            ExpectedHash::None => {}
        }
        downloaded += chunk.len() as u64;
        on_bytes(downloaded, total_bytes);
    }

    file.flush().await?;
    drop(file);

    match &task.expected_hash {
        ExpectedHash::None => {}
        ExpectedHash::Sha1(exp) => {
            let actual = hex::encode(sha1_hasher.finalize());
            if !actual.eq_ignore_ascii_case(exp) {
                let _ = fs::remove_file(&tmp_path).await;
                return Err(LauncherError::ChecksumMismatch {
                    path: task.destination.display().to_string(),
                    expected: exp.clone(),
                    actual,
                });
            }
        }
        ExpectedHash::Sha512(exp) => {
            let actual = hex::encode(sha512_hasher.finalize());
            if !actual.eq_ignore_ascii_case(exp) {
                let _ = fs::remove_file(&tmp_path).await;
                return Err(LauncherError::ChecksumMismatch {
                    path: task.destination.display().to_string(),
                    expected: exp.clone(),
                    actual,
                });
            }
        }
    }

    fs::rename(&tmp_path, &task.destination).await?;
    Ok(())
}

pub async fn verify_file_hash(path: &Path, expected: &ExpectedHash) -> Result<bool> {
    if matches!(expected, ExpectedHash::None) {
        return Ok(false);
    }
    let bytes = fs::read(path).await?;
    Ok(matches_hash(&bytes, expected))
}

#[cfg(test)]
fn verify_bytes_hash(path: &Path, bytes: &[u8], expected: &ExpectedHash) -> Result<()> {
    match expected {
        ExpectedHash::None => Ok(()),
        ExpectedHash::Sha1(exp) => {
            let actual = hex::encode(Sha1::digest(bytes));
            if actual.eq_ignore_ascii_case(exp) {
                Ok(())
            } else {
                Err(LauncherError::ChecksumMismatch {
                    path: path.display().to_string(),
                    expected: exp.clone(),
                    actual,
                })
            }
        }
        ExpectedHash::Sha512(exp) => {
            let actual = hex::encode(Sha512::digest(bytes));
            if actual.eq_ignore_ascii_case(exp) {
                Ok(())
            } else {
                Err(LauncherError::ChecksumMismatch {
                    path: path.display().to_string(),
                    expected: exp.clone(),
                    actual,
                })
            }
        }
    }
}

fn matches_hash(bytes: &[u8], expected: &ExpectedHash) -> bool {
    match expected {
        ExpectedHash::None => false,
        ExpectedHash::Sha1(exp) => hex::encode(Sha1::digest(bytes)).eq_ignore_ascii_case(exp),
        ExpectedHash::Sha512(exp) => hex::encode(Sha512::digest(bytes)).eq_ignore_ascii_case(exp),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sha1_verification_works() {
        let data = b"quang36laucherrust";
        let digest = hex::encode(Sha1::digest(data));
        let path = Path::new("test.jar");
        assert!(verify_bytes_hash(path, data, &ExpectedHash::Sha1(digest)).is_ok());
        assert!(verify_bytes_hash(path, data, &ExpectedHash::Sha1("0000".into())).is_err());
    }
}
