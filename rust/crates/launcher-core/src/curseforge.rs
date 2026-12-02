use crate::error::{LauncherError, Result};
use serde::{Deserialize, Serialize};
use std::fs::File;
use std::io::Read;
use std::path::Path;
use zip::ZipArchive;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CurseForgeManifest {
    pub minecraft: CurseForgeMinecraft,
    #[serde(rename = "manifestType")]
    pub manifest_type: String,
    #[serde(rename = "manifestVersion")]
    pub manifest_version: u32,
    pub name: String,
    pub version: String,
    pub author: Option<String>,
    pub files: Vec<CurseForgeFileRef>,
    pub overrides: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CurseForgeMinecraft {
    pub version: String,
    #[serde(rename = "modLoaders")]
    pub mod_loaders: Vec<CurseForgeModLoader>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CurseForgeModLoader {
    pub id: String,
    pub primary: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CurseForgeFileRef {
    #[serde(rename = "projectID")]
    pub project_id: u64,
    #[serde(rename = "fileID")]
    pub file_id: u64,
    pub required: bool,
}

/// Parses `manifest.json` from a local CurseForge modpack `.zip`.
/// Note: resolving `projectID`/`fileID` download URLs via CurseForge Core API requires a CurseForge API key.
pub fn parse_curseforge_zip(zip_path: &Path) -> Result<CurseForgeManifest> {
    let file = File::open(zip_path)?;
    let mut archive = ZipArchive::new(file)?;
    let mut entry = archive.by_name("manifest.json").map_err(|_| {
        LauncherError::InvalidManifest("CurseForge archive missing manifest.json".into())
    })?;
    let mut raw = String::new();
    entry.read_to_string(&mut raw)?;
    let manifest: CurseForgeManifest = serde_json::from_str(&raw)?;
    Ok(manifest)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parse_curseforge_manifest_json() {
        let raw = r#"{
            "minecraft": {
                "version": "1.20.1",
                "modLoaders": [{ "id": "forge-47.3.0", "primary": true }]
            },
            "manifestType": "minecraftModpack",
            "manifestVersion": 1,
            "name": "All The Mods Mobile",
            "version": "1.2.0",
            "files": [{ "projectID": 238222, "fileID": 5100000, "required": true }],
            "overrides": "overrides"
        }"#;
        let parsed: CurseForgeManifest = serde_json::from_str(raw).unwrap();
        assert_eq!(parsed.minecraft.version, "1.20.1");
        assert_eq!(parsed.files.len(), 1);
    }
}
