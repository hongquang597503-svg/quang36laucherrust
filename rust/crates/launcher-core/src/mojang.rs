use crate::download::{download_batch, download_single, DownloadProgress, DownloadTask, ExpectedHash};
use crate::error::{LauncherError, Result};
use reqwest::Client;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use tokio::fs;

const VERSION_MANIFEST_URL: &str =
    "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
const RESOURCES_BASE_URL: &str = "https://resources.download.minecraft.net";

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VersionManifest {
    pub latest: LatestVersions,
    pub versions: Vec<VersionSummary>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LatestVersions {
    pub release: String,
    pub snapshot: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VersionSummary {
    pub id: String,
    #[serde(rename = "type")]
    pub kind: String,
    pub url: String,
    #[serde(rename = "releaseTime")]
    pub release_time: String,
    pub sha1: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VersionDetail {
    pub id: String,
    #[serde(rename = "mainClass")]
    pub main_class: String,
    #[serde(rename = "javaVersion")]
    pub java_version: Option<JavaVersionInfo>,
    #[serde(rename = "assetIndex")]
    pub asset_index: AssetIndexInfo,
    pub downloads: VersionDownloads,
    pub libraries: Vec<LibraryEntry>,
    #[serde(rename = "minecraftArguments")]
    pub minecraft_arguments: Option<String>,
    pub arguments: Option<ModernArguments>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct JavaVersionInfo {
    #[serde(rename = "majorVersion")]
    pub major_version: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AssetIndexInfo {
    pub id: String,
    pub sha1: String,
    pub url: String,
    #[serde(rename = "totalSize")]
    pub total_size: Option<u64>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VersionDownloads {
    pub client: DownloadArtifact,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DownloadArtifact {
    pub sha1: String,
    pub size: Option<u64>,
    pub url: String,
    pub path: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LibraryEntry {
    pub name: String,
    pub downloads: Option<LibraryDownloads>,
    pub rules: Option<Vec<MojangRule>>,
    pub natives: Option<HashMap<String, String>>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LibraryDownloads {
    pub artifact: Option<DownloadArtifact>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MojangRule {
    pub action: String,
    pub os: Option<OsCondition>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OsCondition {
    pub name: Option<String>,
    pub arch: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ModernArguments {
    pub game: Option<Vec<serde_json::Value>>,
    pub jvm: Option<Vec<serde_json::Value>>,
}

#[derive(Debug, Clone, Deserialize)]
struct AssetIndexFile {
    objects: HashMap<String, AssetObject>,
}

#[derive(Debug, Clone, Deserialize)]
struct AssetObject {
    hash: String,
    #[allow(dead_code)]
    size: u64,
}

pub async fn fetch_version_manifest(client: &Client) -> Result<VersionManifest> {
    let manifest = client
        .get(VERSION_MANIFEST_URL)
        .send()
        .await?
        .error_for_status()?
        .json::<VersionManifest>()
        .await?;
    Ok(manifest)
}

pub async fn fetch_version_detail(client: &Client, version_id: &str) -> Result<VersionDetail> {
    let manifest = fetch_version_manifest(client).await?;
    let entry = manifest
        .versions
        .into_iter()
        .find(|v| v.id == version_id)
        .ok_or_else(|| LauncherError::VersionNotFound(version_id.to_string()))?;

    let detail = client
        .get(&entry.url)
        .send()
        .await?
        .error_for_status()?
        .json::<VersionDetail>()
        .await?;
    Ok(detail)
}

/// Evaluates Mojang rules for an Android ARM64 Linux runtime.
/// Android runs Linux ARM64 JVM libraries and uses Pojav/Zalith native LWJGL bridges
/// rather than desktop Windows/macOS/x86 natives.
pub fn rule_allows_android_arm64(rules: Option<&[MojangRule]>) -> bool {
    let Some(rules) = rules else {
        return true;
    };
    if rules.is_empty() {
        return true;
    }

    let mut allowed = false;
    for rule in rules {
        let matches = match &rule.os {
            None => true,
            Some(os) => {
                let name_ok = os
                    .name
                    .as_deref()
                    .map(|n| n == "linux" || n == "android")
                    .unwrap_or(true);
                let arch_ok = os
                    .arch
                    .as_deref()
                    .map(|a| a == "arm64" || a == "aarch64")
                    .unwrap_or(true);
                name_ok && arch_ok
            }
        };
        if matches {
            allowed = rule.action == "allow";
        }
    }
    allowed
}

/// Ensures the Vanilla client JAR and version JSON are installed in `game_dir`.
pub async fn ensure_vanilla_installed<F>(
    client: &Client,
    game_dir: &Path,
    version_id: &str,
    on_progress: F,
) -> Result<()>
where
    F: Fn(DownloadProgress) + Send + Sync + 'static,
{
    let ver_dir = game_dir.join("versions").join(version_id);
    let jar_ok = ver_dir.join(format!("{version_id}.jar")).is_file();
    let json_path = ver_dir.join(format!("{version_id}.json"));
    if jar_ok && json_path.is_file() {
        return Ok(());
    }
    let _ = install_vanilla_version(client, game_dir, version_id, on_progress).await?;
    Ok(())
}

/// Installs a Vanilla Minecraft Java version (version JSON, client JAR, libraries, asset index & objects).
pub async fn install_vanilla_version<F>(
    client: &Client,
    game_dir: &Path,
    version_id: &str,
    on_progress: F,
) -> Result<VersionDetail>
where
    F: Fn(DownloadProgress) + Send + Sync + 'static,
{
    let detail = fetch_version_detail(client, version_id).await?;

    let version_dir = game_dir.join("versions").join(&detail.id);
    fs::create_dir_all(&version_dir).await?;
    let version_json_path = version_dir.join(format!("{}.json", detail.id));
    let json_text = serde_json::to_string_pretty(&detail)?;
    fs::write(&version_json_path, json_text).await?;

    let mut tasks = Vec::new();

    // 1. Client JAR
    tasks.push(DownloadTask {
        url: detail.downloads.client.url.clone(),
        destination: version_dir.join(format!("{}.jar", detail.id)),
        expected_hash: ExpectedHash::Sha1(detail.downloads.client.sha1.clone()),
        label: format!("client-{}.jar", detail.id),
    });

    // 2. Java libraries compatible with Android ARM64 (skip desktop org.lwjgl jars handled by Pojav components/lwjgl3)
    let libraries_dir = game_dir.join("libraries");
    for lib in &detail.libraries {
        if !rule_allows_android_arm64(lib.rules.as_deref()) {
            continue;
        }
        if lib.name.starts_with("org.lwjgl:") {
            continue;
        }
        if let Some(artifact) = lib.downloads.as_ref().and_then(|d| d.artifact.as_ref()) {
            let rel_path = artifact
                .path
                .clone()
                .unwrap_or_else(|| maven_coord_to_path(&lib.name));
            tasks.push(DownloadTask {
                url: artifact.url.clone(),
                destination: libraries_dir.join(rel_path),
                expected_hash: ExpectedHash::Sha1(artifact.sha1.clone()),
                label: lib.name.clone(),
            });
        }
    }

    // 3. Asset Index JSON
    let index_path = game_dir
        .join("assets")
        .join("indexes")
        .join(format!("{}.json", detail.asset_index.id));
    download_single(
        client,
        &DownloadTask {
            url: detail.asset_index.url.clone(),
            destination: index_path.clone(),
            expected_hash: ExpectedHash::Sha1(detail.asset_index.sha1.clone()),
            label: format!("asset-index-{}", detail.asset_index.id),
        },
    )
    .await?;

    let index_raw = fs::read_to_string(&index_path).await?;
    let asset_index: AssetIndexFile = serde_json::from_str(&index_raw)?;
    let objects_dir = game_dir.join("assets").join("objects");

    for (name, obj) in asset_index.objects {
        if obj.hash.len() < 2 {
            continue;
        }
        let prefix = &obj.hash[..2];
        let dest = objects_dir.join(prefix).join(&obj.hash);
        let url = format!("{RESOURCES_BASE_URL}/{prefix}/{}", obj.hash);
        tasks.push(DownloadTask {
            url,
            destination: dest,
            expected_hash: ExpectedHash::Sha1(obj.hash),
            label: name,
        });
    }

    download_batch(client, tasks, 16, on_progress).await?;
    Ok(detail)
}

pub fn collect_classpath(game_dir: &Path, detail: &VersionDetail) -> Vec<PathBuf> {
    let mut cp = Vec::new();
    let libraries_dir = game_dir.join("libraries");
    for lib in &detail.libraries {
        if !rule_allows_android_arm64(lib.rules.as_deref()) {
            continue;
        }
        if lib.name.starts_with("org.lwjgl:") {
            continue;
        }
        let rel = lib
            .downloads
            .as_ref()
            .and_then(|d| d.artifact.as_ref())
            .and_then(|a| a.path.clone())
            .unwrap_or_else(|| maven_coord_to_path(&lib.name));
        cp.push(libraries_dir.join(rel));
    }
    cp.push(
        game_dir
            .join("versions")
            .join(&detail.id)
            .join(format!("{}.jar", detail.id)),
    );
    cp
}

pub fn maven_coord_to_path(coord: &str) -> String {
    let parts: Vec<&str> = coord.split(':').collect();
    if parts.len() < 3 {
        return coord.to_string();
    }
    let group = parts[0].replace('.', "/");
    let artifact = parts[1];
    let version = parts[2];
    if parts.len() >= 4 {
        let classifier = parts[3];
        format!("{group}/{artifact}/{version}/{artifact}-{version}-{classifier}.jar")
    } else {
        format!("{group}/{artifact}/{version}/{artifact}-{version}.jar")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn maven_path_conversion_handles_classifier() {
        assert_eq!(
            maven_coord_to_path("org.lwjgl:lwjgl:3.3.3"),
            "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar"
        );
        assert_eq!(
            maven_coord_to_path("org.lwjgl:lwjgl:3.3.3:natives-linux"),
            "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar"
        );
    }

    #[test]
    fn rules_filter_windows_and_osx_out() {
        let win_only = vec![MojangRule {
            action: "allow".into(),
            os: Some(OsCondition {
                name: Some("windows".into()),
                arch: None,
            }),
        }];
        assert!(!rule_allows_android_arm64(Some(&win_only)));

        let disallow_osx = vec![
            MojangRule {
                action: "allow".into(),
                os: None,
            },
            MojangRule {
                action: "disallow".into(),
                os: Some(OsCondition {
                    name: Some("osx".into()),
                    arch: None,
                }),
            },
        ];
        assert!(rule_allows_android_arm64(Some(&disallow_osx)));
    }
}
