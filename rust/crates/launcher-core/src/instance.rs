use crate::auth::AccountProfile;
use crate::chip_detect::{OptimizationProfile, RendererBackend};
use crate::error::{LauncherError, Result};
use crate::fabric::FabricProfileJson;
use crate::mojang::{collect_classpath, maven_coord_to_path, VersionDetail};
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;
use std::fs;
use std::path::{Path, PathBuf};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct InstanceConfig {
    pub id: String,
    pub name: String,
    pub minecraft_version: String,
    pub loader: String,
    pub loader_version: String,
    pub java_major_version: u32,
    pub renderer_override: Option<RendererBackend>,
    pub xmx_mb_override: Option<u32>,
    pub extra_jvm_args: Vec<String>,
    pub icon_url: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ModEntry {
    pub filename: String,
    pub enabled: bool,
    pub size_bytes: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LaunchSpec {
    pub instance_id: String,
    pub java_major_version: u32,
    pub renderer: RendererBackend,
    pub use_custom_turnip_driver: bool,
    pub main_class: String,
    pub classpath: Vec<String>,
    pub jvm_args: Vec<String>,
    pub game_args: Vec<String>,
    pub env_vars: BTreeMap<String, String>,
    pub game_dir: String,
}

pub struct InstanceManager {
    root_dir: PathBuf,
}

impl InstanceManager {
    pub fn new(data_dir: impl AsRef<Path>) -> Self {
        Self {
            root_dir: data_dir.as_ref().to_path_buf(),
        }
    }

    pub fn instances_dir(&self) -> PathBuf {
        self.root_dir.join("instances")
    }

    pub fn shared_game_dir(&self) -> PathBuf {
        self.root_dir.join("minecraft")
    }

    pub fn instance_dir(&self, id: &str) -> PathBuf {
        self.instances_dir().join(id)
    }

    pub fn create_instance(
        &self,
        name: &str,
        minecraft_version: &str,
        loader: &str,
        loader_version: &str,
    ) -> Result<InstanceConfig> {
        let id = sanitize_id(name);
        if id.is_empty() {
            return Err(LauncherError::InvalidManifest(
                "Tên instance không hợp lệ.".into(),
            ));
        }

        let dir = self.instance_dir(&id);
        fs::create_dir_all(dir.join("mods"))?;
        fs::create_dir_all(dir.join("config"))?;
        fs::create_dir_all(dir.join("resourcepacks"))?;
        fs::create_dir_all(dir.join("shaderpacks"))?;

        let java_major = recommend_java_version(minecraft_version);
        let cfg = InstanceConfig {
            id: id.clone(),
            name: name.trim().to_string(),
            minecraft_version: minecraft_version.trim().to_string(),
            loader: if loader.trim().is_empty() {
                "vanilla".to_string()
            } else {
                loader.trim().to_ascii_lowercase()
            },
            loader_version: loader_version.trim().to_string(),
            java_major_version: java_major,
            renderer_override: None,
            xmx_mb_override: None,
            extra_jvm_args: Vec::new(),
            icon_url: None,
        };

        self.save_instance(&cfg)?;
        Ok(cfg)
    }

    pub fn save_instance(&self, cfg: &InstanceConfig) -> Result<()> {
        let dir = self.instance_dir(&cfg.id);
        fs::create_dir_all(&dir)?;
        let path = dir.join("instance.json");
        fs::write(path, serde_json::to_string_pretty(cfg)?)?;
        Ok(())
    }

    pub fn load_instance(&self, id: &str) -> Result<InstanceConfig> {
        let path = self.instance_dir(id).join("instance.json");
        if !path.exists() {
            return Err(LauncherError::InstanceNotFound(id.to_string()));
        }
        let raw = fs::read_to_string(path)?;
        Ok(serde_json::from_str(&raw)?)
    }

    pub fn list_instances(&self) -> Result<Vec<InstanceConfig>> {
        let dir = self.instances_dir();
        if !dir.exists() {
            return Ok(Vec::new());
        }
        let mut out = Vec::new();
        for entry in fs::read_dir(dir)? {
            let entry = entry?;
            if entry.file_type()?.is_dir() {
                let json_path = entry.path().join("instance.json");
                if json_path.exists() {
                    if let Ok(raw) = fs::read_to_string(&json_path) {
                        if let Ok(cfg) = serde_json::from_str::<InstanceConfig>(&raw) {
                            out.push(cfg);
                        }
                    }
                }
            }
        }
        out.sort_by(|a, b| a.name.cmp(&b.name));
        Ok(out)
    }

    pub fn list_mods(&self, instance_id: &str) -> Result<Vec<ModEntry>> {
        let mods_dir = self.instance_dir(instance_id).join("mods");
        if !mods_dir.exists() {
            return Ok(Vec::new());
        }
        let mut mods = Vec::new();
        for entry in fs::read_dir(mods_dir)? {
            let entry = entry?;
            if !entry.file_type()?.is_file() {
                continue;
            }
            let filename = entry.file_name().to_string_lossy().to_string();
            let enabled = if filename.ends_with(".jar") {
                true
            } else if filename.ends_with(".jar.disabled") {
                false
            } else {
                continue;
            };
            let size_bytes = entry.metadata()?.len();
            mods.push(ModEntry {
                filename,
                enabled,
                size_bytes,
            });
        }
        mods.sort_by(|a, b| a.filename.cmp(&b.filename));
        Ok(mods)
    }

    pub fn toggle_mod(&self, instance_id: &str, filename: &str) -> Result<ModEntry> {
        if filename.contains('/') || filename.contains('\\') || filename.contains("..") {
            return Err(LauncherError::InvalidManifest("Tên file mod không hợp lệ.".into()));
        }
        let mods_dir = self.instance_dir(instance_id).join("mods");
        let src = mods_dir.join(filename);
        if !src.exists() {
            return Err(LauncherError::InstanceNotFound(format!("mod {filename}")));
        }
        let (new_name, enabled) = if let Some(base) = filename.strip_suffix(".disabled") {
            (base.to_string(), true)
        } else {
            (format!("{filename}.disabled"), false)
        };
        let dst = mods_dir.join(&new_name);
        fs::rename(&src, &dst)?;
        let size_bytes = fs::metadata(&dst)?.len();
        Ok(ModEntry {
            filename: new_name,
            enabled,
            size_bytes,
        })
    }

    pub fn list_packs(&self, instance_id: &str, subdir: &str) -> Result<Vec<ModEntry>> {
        if subdir != "shaderpacks" && subdir != "resourcepacks" {
            return Err(LauncherError::InvalidManifest("Thư mục pack không hợp lệ.".into()));
        }
        let dir = self.instance_dir(instance_id).join(subdir);
        if !dir.exists() {
            return Ok(Vec::new());
        }
        let mut packs = Vec::new();
        for entry in fs::read_dir(dir)? {
            let entry = entry?;
            let filename = entry.file_name().to_string_lossy().to_string();
            if filename.starts_with('.') {
                continue;
            }
            let size_bytes = entry.metadata()?.len();
            packs.push(ModEntry {
                filename,
                enabled: true,
                size_bytes,
            });
        }
        packs.sort_by(|a, b| a.filename.cmp(&b.filename));
        Ok(packs)
    }

    pub fn delete_pack(&self, instance_id: &str, subdir: &str, filename: &str) -> Result<()> {
        if subdir != "shaderpacks" && subdir != "resourcepacks" && subdir != "mods" {
            return Err(LauncherError::InvalidManifest("Thư mục không hợp lệ.".into()));
        }
        if filename.contains('/') || filename.contains('\\') || filename.contains("..") {
            return Err(LauncherError::InvalidManifest("Tên file không hợp lệ.".into()));
        }
        let path = self.instance_dir(instance_id).join(subdir).join(filename);
        if path.is_file() {
            fs::remove_file(path)?;
        } else if path.is_dir() {
            fs::remove_dir_all(path)?;
        }
        Ok(())
    }

    /// Builds complete JVM arguments, classpath, game args, and chip-optimized environment variables.
    pub fn build_launch_spec(
        &self,
        instance_id: &str,
        profile: &OptimizationProfile,
        account: &AccountProfile,
    ) -> Result<LaunchSpec> {
        let cfg = self.load_instance(instance_id)?;
        let game_dir = self.instance_dir(instance_id);
        let shared_dir = self.shared_game_dir();

        let version_json_path = shared_dir
            .join("versions")
            .join(&cfg.minecraft_version)
            .join(format!("{}.json", cfg.minecraft_version));

        let (mut main_class, mut classpath, asset_index_id, java_major) = if version_json_path.exists() {
            let detail: VersionDetail =
                serde_json::from_str(&fs::read_to_string(&version_json_path)?)?;
            let cp = collect_classpath(&shared_dir, &detail)
                .into_iter()
                .map(|p| p.display().to_string())
                .collect::<Vec<_>>();
            let jver = detail
                .java_version
                .map(|j| j.major_version)
                .unwrap_or(cfg.java_major_version);
            (detail.main_class, cp, detail.asset_index.id, jver)
        } else {
            (
                "net.minecraft.client.main.Main".to_string(),
                vec![shared_dir
                    .join("versions")
                    .join(&cfg.minecraft_version)
                    .join(format!("{}.jar", cfg.minecraft_version))
                    .display()
                    .to_string()],
                cfg.minecraft_version.clone(),
                cfg.java_major_version,
            )
        };

        let mut extra_loader_jvm = Vec::new();
        if cfg.loader == "fabric" && !cfg.loader_version.is_empty() {
            let fabric_id = format!("fabric-loader-{}-{}", cfg.loader_version, cfg.minecraft_version);
            let fabric_json_path = shared_dir
                .join("versions")
                .join(&fabric_id)
                .join(format!("{fabric_id}.json"));
            if fabric_json_path.exists() {
                if let Ok(raw) = fs::read_to_string(&fabric_json_path) {
                    if let Ok(fprof) = serde_json::from_str::<FabricProfileJson>(&raw) {
                        main_class = fprof.main_class;
                        let libs_dir = shared_dir.join("libraries");
                        let mut fabric_cp: Vec<String> = fprof
                            .libraries
                            .iter()
                            .map(|l| libs_dir.join(maven_coord_to_path(&l.name)).display().to_string())
                            .collect();
                        fabric_cp.extend(classpath);
                        classpath = fabric_cp;
                        if let Some(args) = fprof.arguments {
                            if let Some(jvm) = args.jvm {
                                extra_loader_jvm.extend(jvm);
                            }
                        }
                    }
                }
            }
        }

        let renderer = cfg.renderer_override.unwrap_or(profile.recommended_renderer);
        let use_turnip = renderer == RendererBackend::TurnipZink && profile.use_custom_turnip_driver;

        let mut jvm_args = profile.jvm_flags.clone();
        if let Some(xmx) = cfg.xmx_mb_override {
            jvm_args.retain(|arg| !arg.starts_with("-Xmx"));
            jvm_args.push(format!("-Xmx{xmx}M"));
        }
        jvm_args.push(format!("-Dorg.lwjgl.opengl.libname={}", renderer.so_libname()));
        jvm_args.extend(extra_loader_jvm);
        jvm_args.extend(cfg.extra_jvm_args.clone());

        let mut env_vars = BTreeMap::new();
        for (k, v) in &profile.env_vars {
            env_vars.insert(k.clone(), v.clone());
        }
        env_vars.insert("POJAV_RENDERER".into(), renderer.pojav_renderer_id().into());
        env_vars.entry("FORCE_VSYNC".into()).or_insert_with(|| "false".into());
        env_vars.entry("LIBGL_ES".into()).or_insert_with(|| "3".into());
        if use_turnip {
            env_vars.insert("POJAV_LOAD_TURNIP".into(), "1".into());
        } else {
            env_vars.remove("POJAV_LOAD_TURNIP");
        }
        if renderer == RendererBackend::MobileGlues {
            env_vars.insert("POJAVEXEC_EGL".into(), "libmobileglues.so".into());
            env_vars.insert("LIBGL_EGL".into(), "libmobileglues.so".into());
        } else {
            env_vars.remove("POJAVEXEC_EGL");
            env_vars.remove("LIBGL_EGL");
        }
        env_vars.insert("QUANG36_RENDERER".into(), renderer.id().into());
        env_vars.insert(
            "QUANG36_USE_TURNIP".into(),
            if use_turnip { "1" } else { "0" }.into(),
        );

        let game_args = vec![
            "--username".into(),
            account.username.clone(),
            "--version".into(),
            cfg.minecraft_version.clone(),
            "--gameDir".into(),
            game_dir.display().to_string(),
            "--assetsDir".into(),
            shared_dir.join("assets").display().to_string(),
            "--assetIndex".into(),
            asset_index_id,
            "--uuid".into(),
            account.uuid.clone(),
            "--accessToken".into(),
            account.access_token.clone(),
            "--userType".into(),
            "msa".into(),
            "--versionType".into(),
            format!("quang36laucherrust-{}", cfg.loader),
        ];

        Ok(LaunchSpec {
            instance_id: cfg.id,
            java_major_version: java_major,
            renderer,
            use_custom_turnip_driver: use_turnip,
            main_class,
            classpath,
            jvm_args,
            game_args,
            env_vars,
            game_dir: game_dir.display().to_string(),
        })
    }
}

pub fn recommend_java_version(mc_version: &str) -> u32 {
    let mut parts = mc_version.split('.');
    let major = parts.next().and_then(|s| s.parse::<u32>().ok()).unwrap_or(1);
    let minor = parts.next().and_then(|s| s.parse::<u32>().ok()).unwrap_or(21);
    let patch = parts.next().and_then(|s| s.parse::<u32>().ok()).unwrap_or(0);

    if major >= 2 || (major == 1 && (minor > 20 || (minor == 20 && patch >= 5))) {
        21
    } else if major == 1 && minor >= 18 {
        17
    } else if major == 1 && minor == 17 {
        16
    } else {
        8
    }
}

fn sanitize_id(name: &str) -> String {
    name.trim()
        .to_ascii_lowercase()
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() { c } else { '-' })
        .collect::<String>()
        .split('-')
        .filter(|s| !s.is_empty())
        .collect::<Vec<_>>()
        .join("-")
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::auth::create_offline_profile;
    use crate::chip_detect::{analyze_snapshot, preset_snapshot};

    #[test]
    fn java_version_mapping_matches_mc_history() {
        assert_eq!(recommend_java_version("1.12.2"), 8);
        assert_eq!(recommend_java_version("1.16.5"), 8);
        assert_eq!(recommend_java_version("1.20.1"), 17);
        assert_eq!(recommend_java_version("1.20.6"), 21);
        assert_eq!(recommend_java_version("1.21.4"), 21);
    }

    #[test]
    fn instance_lifecycle_and_mod_toggle_work() {
        let tmp = std::env::temp_dir().join(format!("quang36_test_{}", std::process::id()));
        let _ = fs::remove_dir_all(&tmp);

        let mgr = InstanceManager::new(&tmp);
        let inst = mgr
            .create_instance("Fabulously Optimized", "1.21.1", "fabric", "0.16.5")
            .unwrap();
        assert_eq!(inst.id, "fabulously-optimized");
        assert_eq!(inst.java_major_version, 21);

        let mod_path = mgr.instance_dir(&inst.id).join("mods").join("sodium.jar");
        fs::write(&mod_path, b"dummy").unwrap();

        let mods = mgr.list_mods(&inst.id).unwrap();
        assert_eq!(mods.len(), 1);
        assert!(mods[0].enabled);

        let toggled = mgr.toggle_mod(&inst.id, "sodium.jar").unwrap();
        assert!(!toggled.enabled);
        assert_eq!(toggled.filename, "sodium.jar.disabled");

        let profile = analyze_snapshot(preset_snapshot("dimensity-9300").unwrap());
        let account = create_offline_profile("Quang36").unwrap();
        let spec = mgr.build_launch_spec(&inst.id, &profile, &account).unwrap();
        assert!(!spec.use_custom_turnip_driver);
        assert_eq!(spec.env_vars.get("QUANG36_USE_TURNIP").map(String::as_str), Some("0"));
        assert_eq!(spec.env_vars.get("POJAV_RENDERER").map(String::as_str), Some("opengles3_mobileglues"));
        assert_eq!(spec.env_vars.get("POJAVEXEC_EGL").map(String::as_str), Some("libmobileglues.so"));
        assert!(!spec.env_vars.contains_key("POJAV_LOAD_TURNIP"));
        assert!(spec.jvm_args.iter().any(|a| a == "-Dorg.lwjgl.opengl.libname=libmobileglues.so"));

        let sd_profile = analyze_snapshot(preset_snapshot("snapdragon-8-gen-2").unwrap());
        let sd_spec = mgr.build_launch_spec(&inst.id, &sd_profile, &account).unwrap();
        assert!(sd_spec.use_custom_turnip_driver);
        assert_eq!(sd_spec.env_vars.get("POJAV_RENDERER").map(String::as_str), Some("vulkan_zink"));
        assert_eq!(sd_spec.env_vars.get("POJAV_LOAD_TURNIP").map(String::as_str), Some("1"));
        assert!(!sd_spec.env_vars.contains_key("POJAVEXEC_EGL"));
        assert!(sd_spec.jvm_args.iter().any(|a| a == "-Dorg.lwjgl.opengl.libname=libOSMesa.so"));

        let _ = fs::remove_dir_all(&tmp);
    }
}
