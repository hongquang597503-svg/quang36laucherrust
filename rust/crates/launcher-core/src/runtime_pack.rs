use crate::download::{download_single, DownloadProgress, DownloadTask, ExpectedHash};
use crate::error::{LauncherError, Result};
use crate::modrinth::safe_join;
use reqwest::Client;
use serde::{Deserialize, Serialize};
use std::fs::{self, File};
use std::io::{BufReader, BufWriter};
use std::path::Path;
use tar::Archive;
use zip::ZipArchive;

pub const JRE17_ARM64_URL: &str = "https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch/releases/download/jre17-ca01427/jre17-arm64-20220817-release.tar.xz";
pub const JRE8_ARM64_URL: &str = "https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch/releases/download/jre8-40df388/jre8-arm64-20220811-release.tar.xz";

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RuntimeInstallReport {
    pub kind: String,
    pub target_dir: String,
    pub files_extracted: usize,
    pub has_libjvm: bool,
    pub has_native_bridge: bool,
}

/// Downloads an ARM64 OpenJDK `.tar.xz` bundle from `PojavLauncherTeam/android-openjdk-build-multiarch`
/// and extracts it safely into `<data_dir>/runtime/jre-arm64`.
pub async fn install_openjdk_arm64<F>(
    client: &Client,
    data_dir: &Path,
    jre_kind: &str,
    on_progress: F,
) -> Result<RuntimeInstallReport>
where
    F: Fn(DownloadProgress) + Send + Sync + 'static,
{
    let (url, label) = match jre_kind {
        "jre8" => (JRE8_ARM64_URL, "jre8-arm64.tar.xz"),
        _ => (JRE17_ARM64_URL, "jre17-arm64.tar.xz"),
    };

    let cache_dir = data_dir.join("cache");
    fs::create_dir_all(&cache_dir)?;
    let archive_path = cache_dir.join(label);

    on_progress(DownloadProgress {
        completed: 1,
        total: 3,
        current_item: format!("Đang tải {label}..."),
    });

    download_single(
        client,
        &DownloadTask {
            url: url.to_string(),
            destination: archive_path.clone(),
            expected_hash: ExpectedHash::None,
            label: label.to_string(),
        },
    )
    .await?;

    on_progress(DownloadProgress {
        completed: 2,
        total: 3,
        current_item: format!("Đang giải nén {label}..."),
    });

    let data_dir_buf = data_dir.to_path_buf();
    let archive_buf = archive_path.clone();
    let report = tokio::task::spawn_blocking(move || extract_tar_xz_to_jre(&archive_buf, &data_dir_buf))
        .await
        .map_err(|e| LauncherError::InvalidManifest(format!("Extract worker failed: {e}")))??;

    on_progress(DownloadProgress {
        completed: 3,
        total: 3,
        current_item: "Hoàn tất cài đặt OpenJDK ARM64".to_string(),
    });

    Ok(report)
}

/// Imports a user-selected runtime archive (`.tar.xz`, `.tar`, or `.zip`) into `<data_dir>/runtime/`.
pub fn import_runtime_archive(archive_path: &Path, data_dir: &Path) -> Result<RuntimeInstallReport> {
    let name_lower = archive_path
        .file_name()
        .map(|s| s.to_string_lossy().to_ascii_lowercase())
        .unwrap_or_default();

    if name_lower.ends_with(".tar.xz") || name_lower.ends_with(".xz") {
        extract_tar_xz_to_jre(archive_path, data_dir)
    } else if name_lower.ends_with(".zip") {
        extract_zip_runtime(archive_path, data_dir)
    } else {
        Err(LauncherError::InvalidManifest(
            "Chỉ hỗ trợ gói runtime định dạng .tar.xz hoặc .zip".into(),
        ))
    }
}

fn extract_tar_xz_to_jre(archive_path: &Path, data_dir: &Path) -> Result<RuntimeInstallReport> {
    let cache_dir = data_dir.join("cache");
    fs::create_dir_all(&cache_dir)?;
    let tmp_tar = cache_dir.join(format!("jre-unpack-{}.tar", std::process::id()));

    {
        let src = File::open(archive_path)?;
        let mut reader = BufReader::new(src);
        let dst = File::create(&tmp_tar)?;
        let mut writer = BufWriter::new(dst);
        lzma_rs::xz_decompress(&mut reader, &mut writer)
            .map_err(|e| LauncherError::InvalidManifest(format!("Lỗi giải nén XZ: {e}")))?;
    }

    let jre_dir = data_dir.join("runtime").join("jre-arm64");
    let _ = fs::remove_dir_all(&jre_dir);
    fs::create_dir_all(&jre_dir)?;

    let mut extracted = 0usize;
    {
        let tar_file = File::open(&tmp_tar)?;
        let mut archive = Archive::new(tar_file);
        for entry_res in archive.entries()? {
            let mut entry = entry_res?;
            let path = entry.path()?.to_path_buf();
            let rel_str = path.to_string_lossy().to_string();
            let clean_rel = rel_str.trim_start_matches("./");
            if clean_rel.is_empty() {
                continue;
            }
            let target = safe_join(&jre_dir, clean_rel)?;
            if entry.header().entry_type().is_dir() {
                fs::create_dir_all(&target)?;
            } else if entry.header().entry_type().is_file() {
                if let Some(parent) = target.parent() {
                    fs::create_dir_all(parent)?;
                }
                entry.unpack(&target)?;
                extracted += 1;
            }
        }
    }

    let _ = fs::remove_file(&tmp_tar);
    flatten_single_nested_root(&jre_dir, "lib")?;

    let has_libjvm = jre_dir.join("lib").join("server").join("libjvm.so").exists()
        || jre_dir.join("lib").join("aarch64").join("server").join("libjvm.so").exists();
    let has_native_bridge = data_dir
        .join("runtime")
        .join("native")
        .join("libpojavexec.so")
        .exists();

    Ok(RuntimeInstallReport {
        kind: "jre-arm64".into(),
        target_dir: jre_dir.display().to_string(),
        files_extracted: extracted,
        has_libjvm,
        has_native_bridge,
    })
}

fn extract_zip_runtime(archive_path: &Path, data_dir: &Path) -> Result<RuntimeInstallReport> {
    let file = File::open(archive_path)?;
    let mut archive = ZipArchive::new(file)?;

    let mut contains_libjvm = false;
    for i in 0..archive.len() {
        let entry = archive.by_index(i)?;
        if entry.name().ends_with("libjvm.so") {
            contains_libjvm = true;
            break;
        }
    }

    let dest_root = if contains_libjvm {
        data_dir.join("runtime").join("jre-arm64")
    } else {
        data_dir.join("runtime").join("native")
    };
    fs::create_dir_all(&dest_root)?;

    let mut extracted = 0usize;
    for i in 0..archive.len() {
        let mut entry = archive.by_index(i)?;
        let name = entry.name().to_string();
        if entry.is_dir() || name.is_empty() {
            continue;
        }
        let target = safe_join(&dest_root, &name)?;
        if let Some(parent) = target.parent() {
            fs::create_dir_all(parent)?;
        }
        let mut out = File::create(&target)?;
        std::io::copy(&mut entry, &mut out)?;
        extracted += 1;
    }

    let jre_dir = data_dir.join("runtime").join("jre-arm64");
    let has_libjvm = jre_dir.join("lib").join("server").join("libjvm.so").exists()
        || jre_dir.join("lib").join("aarch64").join("server").join("libjvm.so").exists();
    let has_native_bridge = data_dir
        .join("runtime")
        .join("native")
        .join("libpojavexec.so")
        .exists();

    Ok(RuntimeInstallReport {
        kind: if contains_libjvm { "jre-arm64" } else { "native-runtime" }.into(),
        target_dir: dest_root.display().to_string(),
        files_extracted: extracted,
        has_libjvm,
        has_native_bridge,
    })
}

fn flatten_single_nested_root(dir: &Path, expected_child: &str) -> Result<()> {
    if dir.join(expected_child).exists() {
        return Ok(());
    }
    let entries: Vec<_> = fs::read_dir(dir)?.filter_map(|e| e.ok()).collect();
    if entries.len() == 1 && entries[0].file_type().map(|t| t.is_dir()).unwrap_or(false) {
        let inner = entries[0].path();
        if inner.join(expected_child).exists() {
            for item in fs::read_dir(&inner)? {
                let item = item?;
                let dst = dir.join(item.file_name());
                let _ = fs::rename(item.path(), dst);
            }
            let _ = fs::remove_dir(&inner);
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    #[test]
    fn import_zip_detects_native_bridge() {
        let tmp = std::env::temp_dir().join(format!("quang36_rt_test_{}", std::process::id()));
        let _ = fs::remove_dir_all(&tmp);
        fs::create_dir_all(&tmp).unwrap();

        let zip_path = tmp.join("native_pack.zip");
        {
            let file = File::create(&zip_path).unwrap();
            let mut zw = zip::ZipWriter::new(file);
            let options = zip::write::SimpleFileOptions::default();
            zw.start_file("libpojavexec.so", options).unwrap();
            zw.write_all(b"ELF_DUMMY").unwrap();
            zw.finish().unwrap();
        }

        let report = import_runtime_archive(&zip_path, &tmp).unwrap();
        assert_eq!(report.kind, "native-runtime");
        assert!(report.has_native_bridge);
        assert_eq!(report.files_extracted, 1);

        let _ = fs::remove_dir_all(&tmp);
    }
}
