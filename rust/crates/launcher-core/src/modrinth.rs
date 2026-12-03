use crate::download::{download_batch, download_single, DownloadProgress, DownloadTask, ExpectedHash};
use crate::error::{LauncherError, Result};
use crate::instance::{InstanceConfig, InstanceManager};
use reqwest::Client;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::fs::File;
use std::io::Read;
use std::path::{Component, Path, PathBuf};
use std::sync::Arc;
use zip::ZipArchive;

const MODRINTH_API_BASE: &str = "https://api.modrinth.com/v2";
const USER_AGENT: &str = "quang36laucherrust/0.1.0 (https://github.com/hongquang597503-svg/quang36laucherrust)";

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ModrinthSearchResponse {
    pub hits: Vec<ModrinthHit>,
    pub offset: u32,
    pub limit: u32,
    pub total_hits: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ModrinthHit {
    pub project_id: String,
    pub project_type: String,
    pub slug: String,
    pub title: String,
    pub description: String,
    pub author: String,
    pub downloads: u64,
    pub follows: u64,
    pub icon_url: Option<String>,
    pub categories: Vec<String>,
    pub versions: Vec<String>,
    pub latest_version: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ModrinthVersion {
    pub id: String,
    pub project_id: String,
    pub name: String,
    pub version_number: String,
    pub game_versions: Vec<String>,
    pub loaders: Vec<String>,
    pub files: Vec<ModrinthVersionFile>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ModrinthVersionFile {
    pub hashes: HashMap<String, String>,
    pub url: String,
    pub filename: String,
    pub primary: bool,
    pub size: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MrpackIndex {
    #[serde(rename = "formatVersion")]
    pub format_version: u32,
    pub game: String,
    #[serde(rename = "versionId")]
    pub version_id: String,
    pub name: String,
    pub summary: Option<String>,
    pub files: Vec<MrpackFile>,
    pub dependencies: HashMap<String, String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MrpackFile {
    pub path: String,
    pub hashes: HashMap<String, String>,
    pub env: Option<MrpackEnv>,
    pub downloads: Vec<String>,
    #[serde(rename = "fileSize")]
    pub file_size: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MrpackEnv {
    pub client: Option<String>,
    pub server: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MrpackInstallReport {
    pub name: String,
    pub version_id: String,
    pub minecraft_version: String,
    pub loader: String,
    pub loader_version: String,
    pub mods_downloaded: usize,
    pub overrides_extracted: usize,
}

pub async fn search_projects(
    client: &Client,
    query: &str,
    project_type: &str,
    loader: Option<&str>,
    mc_version: Option<&str>,
    limit: u32,
) -> Result<ModrinthSearchResponse> {
    let mut facets: Vec<Vec<String>> = Vec::new();
    if !project_type.is_empty() {
        facets.push(vec![format!("project_type:{project_type}")]);
    }
    if let Some(l) = loader.filter(|s| !s.is_empty() && *s != "any") {
        facets.push(vec![format!("categories:{l}")]);
    }
    if let Some(v) = mc_version.filter(|s| !s.is_empty()) {
        facets.push(vec![format!("versions:{v}")]);
    }

    let facets_json = serde_json::to_string(&facets)?;
    let resp = client
        .get(format!("{MODRINTH_API_BASE}/search"))
        .header(reqwest::header::USER_AGENT, USER_AGENT)
        .query(&[
            ("query", query),
            ("facets", &facets_json),
            ("limit", &limit.clamp(1, 50).to_string()),
        ])
        .send()
        .await?
        .error_for_status()?
        .json::<ModrinthSearchResponse>()
        .await?;

    Ok(resp)
}

pub async fn get_project_versions(
    client: &Client,
    project_id_or_slug: &str,
    loader: Option<&str>,
    mc_version: Option<&str>,
) -> Result<Vec<ModrinthVersion>> {
    let mut req = client
        .get(format!("{MODRINTH_API_BASE}/project/{project_id_or_slug}/version"))
        .header(reqwest::header::USER_AGENT, USER_AGENT);

    if let Some(l) = loader.filter(|s| !s.is_empty()) {
        let arr = serde_json::to_string(&[l])?;
        req = req.query(&[("loaders", arr)]);
    }
    if let Some(v) = mc_version.filter(|s| !s.is_empty()) {
        let arr = serde_json::to_string(&[v])?;
        req = req.query(&[("game_versions", arr)]);
    }

    let versions = req
        .send()
        .await?
        .error_for_status()?
        .json::<Vec<ModrinthVersion>>()
        .await?;
    Ok(versions)
}

/// Parses and installs a `.mrpack` modpack archive into `instance_dir`, verifying SHA-512/SHA-1 hashes
/// and protecting against zip path traversal.
pub async fn install_mrpack<F>(
    client: &Client,
    mrpack_path: &Path,
    instance_dir: &Path,
    on_progress: F,
) -> Result<MrpackInstallReport>
where
    F: Fn(DownloadProgress) + Send + Sync + 'static,
{
    let mrpack_path_buf = mrpack_path.to_path_buf();
    let instance_dir_buf = instance_dir.to_path_buf();

    // Parse zip & extract overrides safely in blocking pool.
    let (index, overrides_extracted) = tokio::task::spawn_blocking(move || {
        extract_mrpack_metadata_and_overrides(&mrpack_path_buf, &instance_dir_buf)
    })
    .await
    .map_err(|e| LauncherError::InvalidManifest(format!("Zip worker failed: {e}")))??;

    let minecraft_version = index
        .dependencies
        .get("minecraft")
        .cloned()
        .ok_or_else(|| LauncherError::InvalidManifest("mrpack missing minecraft dependency".into()))?;

    let (loader, loader_version) = detect_loader_from_dependencies(&index.dependencies);

    let mut tasks = Vec::new();
    for file in &index.files {
        if let Some(env) = &file.env {
            if env.client.as_deref() == Some("unsupported") {
                continue;
            }
        }
        let Some(url) = file.downloads.first() else {
            continue;
        };
        let dest = safe_join(instance_dir, &file.path)?;
        let expected_hash = if let Some(sha512) = file.hashes.get("sha512") {
            ExpectedHash::Sha512(sha512.clone())
        } else if let Some(sha1) = file.hashes.get("sha1") {
            ExpectedHash::Sha1(sha1.clone())
        } else {
            ExpectedHash::None
        };

        tasks.push(DownloadTask {
            url: url.clone(),
            destination: dest,
            expected_hash,
            label: file.path.clone(),
        });
    }

    let mods_downloaded = tasks.len();
    download_batch(client, tasks, 12, on_progress).await?;

    Ok(MrpackInstallReport {
        name: index.name,
        version_id: index.version_id,
        minecraft_version,
        loader,
        loader_version,
        mods_downloaded,
        overrides_extracted,
    })
}

fn extract_mrpack_metadata_and_overrides(
    mrpack_path: &Path,
    instance_dir: &Path,
) -> Result<(MrpackIndex, usize)> {
    let file = File::open(mrpack_path)?;
    let mut archive = ZipArchive::new(file)?;

    let index: MrpackIndex = {
        let mut entry = archive.by_name("modrinth.index.json").map_err(|_| {
            LauncherError::InvalidManifest("Archive missing modrinth.index.json".into())
        })?;
        let mut text = String::new();
        entry.read_to_string(&mut text)?;
        serde_json::from_str(&text)?
    };

    if index.game != "minecraft" {
        return Err(LauncherError::InvalidManifest(format!(
            "Unsupported mrpack game: {}",
            index.game
        )));
    }

    std::fs::create_dir_all(instance_dir)?;
    let mut overrides_count = 0usize;

    for i in 0..archive.len() {
        let mut entry = archive.by_index(i)?;
        let name = entry.name().to_string();
        let rel = if let Some(stripped) = name.strip_prefix("overrides/") {
            stripped
        } else if let Some(stripped) = name.strip_prefix("client-overrides/") {
            stripped
        } else {
            continue;
        };

        if rel.is_empty() || entry.is_dir() {
            continue;
        }

        let target = safe_join(instance_dir, rel)?;
        if let Some(parent) = target.parent() {
            std::fs::create_dir_all(parent)?;
        }
        let mut out = File::create(&target)?;
        std::io::copy(&mut entry, &mut out)?;
        overrides_count += 1;
    }

    Ok((index, overrides_count))
}

pub fn detect_loader_from_dependencies(deps: &HashMap<String, String>) -> (String, String) {
    for (key, name) in [
        ("fabric-loader", "fabric"),
        ("neoforge", "neoforge"),
        ("forge", "forge"),
        ("quilt-loader", "quilt"),
    ] {
        if let Some(ver) = deps.get(key) {
            return (name.to_string(), ver.clone());
        }
    }
    ("vanilla".to_string(), String::new())
}

/// Ensures `rel_path` never escapes `base_dir` via `..` or absolute paths.
pub fn safe_join(base_dir: &Path, rel_path: &str) -> Result<PathBuf> {
    let rel = Path::new(rel_path);
    let mut out = base_dir.to_path_buf();
    for comp in rel.components() {
        match comp {
            Component::Normal(seg) => out.push(seg),
            Component::CurDir => {}
            Component::ParentDir | Component::RootDir | Component::Prefix(_) => {
                return Err(LauncherError::InvalidManifest(format!(
                    "Unsafe path inside archive: {rel_path}"
                )));
            }
        }
    }
    Ok(out)
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ProjectInstallOutcome {
    pub project_type: String,
    pub instance: InstanceConfig,
    pub installed_files: usize,
    pub summary: String,
}

#[derive(Debug, Clone)]
pub struct ModrinthInstallRequest<'a> {
    pub data_dir: &'a Path,
    pub project_id_or_slug: &'a str,
    pub project_type: &'a str,
    pub target_instance_id: Option<&'a str>,
    pub loader: Option<&'a str>,
    pub mc_version: Option<&'a str>,
}

/// Downloads and installs a Modrinth modpack (`.mrpack`, creating a new instance) or
/// a single mod/shader file into `req.target_instance_id`.
pub async fn install_modrinth_project<F>(
    client: &Client,
    req: ModrinthInstallRequest<'_>,
    on_progress: F,
) -> Result<ProjectInstallOutcome>
where
    F: Fn(DownloadProgress) + Send + Sync + 'static,
{
    let versions = get_project_versions(
        client,
        req.project_id_or_slug,
        req.loader,
        req.mc_version,
    )
    .await?;
    let chosen_ver = versions.into_iter().next().ok_or_else(|| {
        LauncherError::InvalidManifest(format!(
            "Không tìm thấy phiên bản phù hợp trên Modrinth cho '{}'.",
            req.project_id_or_slug
        ))
    })?;

    let primary_file = chosen_ver
        .files
        .iter()
        .find(|f| f.primary)
        .or_else(|| chosen_ver.files.first())
        .ok_or_else(|| {
            LauncherError::InvalidManifest("Phiên bản Modrinth không có file tải về.".into())
        })?
        .clone();

    let expected_hash = if let Some(sha512) = primary_file.hashes.get("sha512") {
        ExpectedHash::Sha512(sha512.clone())
    } else if let Some(sha1) = primary_file.hashes.get("sha1") {
        ExpectedHash::Sha1(sha1.clone())
    } else {
        ExpectedHash::None
    };

    let mgr = InstanceManager::new(req.data_dir);

    if req.project_type == "modpack" || primary_file.filename.ends_with(".mrpack") {
        let cache_dir = req.data_dir.join("cache");
        std::fs::create_dir_all(&cache_dir)?;
        let mrpack_dest = cache_dir.join(&primary_file.filename);
        download_single(
            client,
            &DownloadTask {
                url: primary_file.url.clone(),
                destination: mrpack_dest.clone(),
                expected_hash,
                label: primary_file.filename.clone(),
            },
        )
        .await?;

        let cb = Arc::new(on_progress);
        let stage_dir = cache_dir.join(format!("stage-{}", req.project_id_or_slug));
        let _ = std::fs::remove_dir_all(&stage_dir);
        let cb_mrpack = cb.clone();
        let report = install_mrpack(client, &mrpack_dest, &stage_dir, move |p| cb_mrpack(p)).await?;

        let cfg = mgr.create_instance(
            &report.name,
            &report.minecraft_version,
            &report.loader,
            &report.loader_version,
        )?;
        let dst_dir = mgr.instance_dir(&cfg.id);
        let _ = std::fs::remove_dir_all(&dst_dir);
        std::fs::rename(&stage_dir, &dst_dir)?;
        mgr.save_instance(&cfg)?;

        let cb_vanilla = cb.clone();
        cb_vanilla(DownloadProgress {
            completed: 0,
            total: 100,
            current_item: format!("Kiểm tra Minecraft {} gốc...", report.minecraft_version),
        });
        let cb_v_inner = cb.clone();
        crate::mojang::ensure_vanilla_installed(
            client,
            &mgr.shared_game_dir(),
            &report.minecraft_version,
            move |p| cb_v_inner(p),
        )
        .await?;

        if report.loader == "fabric" {
            let cb_fab = cb.clone();
            let _ = crate::fabric::install_fabric_profile(
                client,
                &mgr.shared_game_dir(),
                &report.minecraft_version,
                if report.loader_version.is_empty() {
                    None
                } else {
                    Some(report.loader_version.as_str())
                },
                move |p| cb_fab(p),
            )
            .await?;
        }

        let cfg = mgr.load_instance(&cfg.id)?;

        return Ok(ProjectInstallOutcome {
            project_type: "modpack".into(),
            instance: cfg,
            installed_files: report.mods_downloaded + report.overrides_extracted,
            summary: format!(
                "Đã cài modpack {} ({} mods, {} {})",
                report.name, report.mods_downloaded, report.loader, report.minecraft_version
            ),
        });
    }

    let inst_id = req.target_instance_id.ok_or_else(|| {
        LauncherError::InstanceNotFound("Hãy chọn một Instance trước khi cài mod/shader.".into())
    })?;
    let inst = mgr.load_instance(inst_id)?;
    let subdir = match req.project_type {
        "shader" => "shaderpacks",
        "resourcepack" => "resourcepacks",
        _ => "mods",
    };
    let dest = mgr.instance_dir(&inst.id).join(subdir).join(&primary_file.filename);
    download_single(
        client,
        &DownloadTask {
            url: primary_file.url,
            destination: dest,
            expected_hash,
            label: primary_file.filename.clone(),
        },
    )
    .await?;

    Ok(ProjectInstallOutcome {
        project_type: req.project_type.to_string(),
        instance: inst,
        installed_files: 1,
        summary: format!("Đã cài {} vào {subdir}/", primary_file.filename),
    })
}

/// Installs a full Fabric optimization mod stack (Sodium, Lithium, FerriteCore, ImmediatelyFast,
/// EntityCulling, Iris Shaders, ModMenu) plus a shader pack into an instance.
pub async fn install_full_perf_and_shader_pack<F>(
    client: &Client,
    data_dir: &Path,
    target_instance_id: Option<&str>,
    mc_version: &str,
    shader_slug: &str,
    on_progress: F,
) -> Result<ProjectInstallOutcome>
where
    F: Fn(DownloadProgress) + Send + Sync + 'static,
{
    let mgr = InstanceManager::new(data_dir);
    let mut cfg = if let Some(id) = target_instance_id.filter(|s| !s.trim().is_empty()) {
        mgr.load_instance(id)?
    } else {
        mgr.create_instance(&format!("Full Pack + Shader {mc_version}"), mc_version, "fabric", "")?
    };

    let cb = Arc::new(on_progress);
    cb(DownloadProgress {
        completed: 1,
        total: 12,
        current_item: format!("Tải Minecraft {} gốc (JAR & Assets)...", cfg.minecraft_version),
    });

    let cb_vanilla = cb.clone();
    crate::mojang::ensure_vanilla_installed(
        client,
        &mgr.shared_game_dir(),
        &cfg.minecraft_version,
        move |p| cb_vanilla(p),
    )
    .await?;

    cb(DownloadProgress {
        completed: 2,
        total: 12,
        current_item: format!("Cài Fabric Loader cho {}...", cfg.minecraft_version),
    });

    let fabric_rep = crate::fabric::install_fabric_profile(
        client,
        &mgr.shared_game_dir(),
        &cfg.minecraft_version,
        if cfg.loader == "fabric" && !cfg.loader_version.is_empty() {
            Some(cfg.loader_version.as_str())
        } else {
            None
        },
        |_| {},
    )
    .await?;

    cfg.loader = "fabric".into();
    cfg.loader_version = fabric_rep.loader_version;
    mgr.save_instance(&cfg)?;

    let perf_mods = [
        "fabric-api",
        "sodium",
        "lithium",
        "ferritecore",
        "immediatelyfast",
        "entityculling",
        "iris",
        "modmenu",
    ];

    let total_steps = perf_mods.len() + 3;
    let mut installed = 0usize;

    for (idx, slug) in perf_mods.iter().enumerate() {
        cb(DownloadProgress {
            completed: idx + 3,
            total: total_steps,
            current_item: format!("Cài mod {slug}..."),
        });

        let res = install_modrinth_project(
            client,
            ModrinthInstallRequest {
                data_dir,
                project_id_or_slug: slug,
                project_type: "mod",
                target_instance_id: Some(&cfg.id),
                loader: Some("fabric"),
                mc_version: Some(&cfg.minecraft_version),
            },
            |_| {},
        )
        .await;

        if res.is_ok() {
            installed += 1;
        }
    }

    if !shader_slug.trim().is_empty() {
        cb(DownloadProgress {
            completed: total_steps,
            total: total_steps,
            current_item: format!("Cài shader {shader_slug}..."),
        });
        let shader_res = install_modrinth_project(
            client,
            ModrinthInstallRequest {
                data_dir,
                project_id_or_slug: shader_slug,
                project_type: "shader",
                target_instance_id: Some(&cfg.id),
                loader: None,
                mc_version: Some(&cfg.minecraft_version),
            },
            |_| {},
        )
        .await;
        if shader_res.is_ok() {
            installed += 1;
        }
    }

    Ok(ProjectInstallOutcome {
        project_type: "full_pack_shader".into(),
        instance: cfg.clone(),
        installed_files: installed,
        summary: format!(
            "Đã cài Full Pack ({installed} gói: Fabric {} + Sodium/Iris + Shader) cho '{}'",
            cfg.loader_version, cfg.name
        ),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn safe_join_blocks_traversal() {
        let base = Path::new("/tmp/inst");
        assert!(safe_join(base, "mods/sodium.jar").is_ok());
        assert!(safe_join(base, "../../etc/passwd").is_err());
        assert!(safe_join(base, "/abs/path").is_err());
    }

    #[test]
    fn mrpack_index_parses_dependencies() {
        let raw = r#"{
            "formatVersion": 1,
            "game": "minecraft",
            "versionId": "1.0.0",
            "name": "Fabulously Optimized Mobile",
            "dependencies": {
                "minecraft": "1.21.1",
                "fabric-loader": "0.16.5"
            },
            "files": []
        }"#;
        let idx: MrpackIndex = serde_json::from_str(raw).unwrap();
        let (loader, ver) = detect_loader_from_dependencies(&idx.dependencies);
        assert_eq!(loader, "fabric");
        assert_eq!(ver, "0.16.5");
    }
}
