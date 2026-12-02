use crate::download::{download_batch, DownloadProgress, DownloadTask, ExpectedHash};
use crate::error::{LauncherError, Result};
use crate::mojang::maven_coord_to_path;
use reqwest::Client;
use serde::{Deserialize, Serialize};
use std::path::Path;
use tokio::fs;

const FABRIC_META_BASE: &str = "https://meta.fabricmc.net/v2";

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FabricLoaderListItem {
    pub loader: FabricLoaderMeta,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FabricLoaderMeta {
    pub version: String,
    pub stable: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FabricProfileJson {
    pub id: String,
    #[serde(rename = "inheritsFrom")]
    pub inherits_from: String,
    #[serde(rename = "mainClass")]
    pub main_class: String,
    pub arguments: Option<FabricArguments>,
    pub libraries: Vec<FabricLibrary>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FabricArguments {
    pub game: Option<Vec<String>>,
    pub jvm: Option<Vec<String>>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FabricLibrary {
    pub name: String,
    pub url: Option<String>,
    pub sha1: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FabricInstallReport {
    pub profile_id: String,
    pub minecraft_version: String,
    pub loader_version: String,
    pub libraries_count: usize,
}

pub async fn fetch_latest_fabric_loader(client: &Client, mc_version: &str) -> Result<String> {
    let url = format!("{FABRIC_META_BASE}/versions/loader/{mc_version}");
    let items = client
        .get(url)
        .send()
        .await?
        .error_for_status()?
        .json::<Vec<FabricLoaderListItem>>()
        .await?;

    let chosen = items
        .iter()
        .find(|x| x.loader.stable)
        .or_else(|| items.first())
        .ok_or_else(|| {
            LauncherError::VersionNotFound(format!(
                "Không có Fabric Loader cho Minecraft {mc_version}"
            ))
        })?;
    Ok(chosen.loader.version.clone())
}

pub async fn install_fabric_profile<F>(
    client: &Client,
    game_dir: &Path,
    mc_version: &str,
    loader_version: Option<&str>,
    on_progress: F,
) -> Result<FabricInstallReport>
where
    F: Fn(DownloadProgress) + Send + Sync + 'static,
{
    let resolved_loader = match loader_version.filter(|s| !s.trim().is_empty()) {
        Some(v) => v.to_string(),
        None => fetch_latest_fabric_loader(client, mc_version).await?,
    };

    let url = format!("{FABRIC_META_BASE}/versions/loader/{mc_version}/{resolved_loader}/profile/json");
    let profile = client
        .get(url)
        .send()
        .await?
        .error_for_status()?
        .json::<FabricProfileJson>()
        .await?;

    let profile_dir = game_dir.join("versions").join(&profile.id);
    fs::create_dir_all(&profile_dir).await?;
    let json_path = profile_dir.join(format!("{}.json", profile.id));
    fs::write(&json_path, serde_json::to_string_pretty(&profile)?).await?;

    let libs_dir = game_dir.join("libraries");
    let mut tasks = Vec::new();
    for lib in &profile.libraries {
        let base = lib
            .url
            .as_deref()
            .unwrap_or("https://maven.fabricmc.net/")
            .trim_end_matches('/');
        let rel = maven_coord_to_path(&lib.name);
        let full_url = format!("{base}/{rel}");
        let expected_hash = match &lib.sha1 {
            Some(s) if !s.is_empty() => ExpectedHash::Sha1(s.clone()),
            _ => ExpectedHash::None,
        };
        tasks.push(DownloadTask {
            url: full_url,
            destination: libs_dir.join(&rel),
            expected_hash,
            label: lib.name.clone(),
        });
    }

    let libraries_count = tasks.len();
    download_batch(client, tasks, 8, on_progress).await?;

    Ok(FabricInstallReport {
        profile_id: profile.id,
        minecraft_version: mc_version.to_string(),
        loader_version: resolved_loader,
        libraries_count,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parse_fabric_profile_json_sample() {
        let raw = r#"{
            "id": "fabric-loader-0.16.5-1.21.1",
            "inheritsFrom": "1.21.1",
            "mainClass": "net.fabricmc.loader.impl.launch.knot.KnotClient",
            "arguments": {
                "game": [],
                "jvm": ["-DFabricMcEmu=net.minecraft.client.main.Main"]
            },
            "libraries": [
                {
                    "name": "org.ow2.asm:asm:9.6",
                    "url": "https://maven.fabricmc.net/",
                    "sha1": "aa205cf0a06dbd8e04ece91c0b37c3f5d567546a"
                }
            ]
        }"#;
        let parsed: FabricProfileJson = serde_json::from_str(raw).unwrap();
        assert_eq!(parsed.inherits_from, "1.21.1");
        assert_eq!(parsed.main_class, "net.fabricmc.loader.impl.launch.knot.KnotClient");
        assert_eq!(parsed.libraries.len(), 1);
    }
}
