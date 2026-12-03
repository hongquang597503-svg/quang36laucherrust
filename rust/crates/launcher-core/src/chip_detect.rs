use serde::{Deserialize, Serialize};
use std::fs;
use std::path::Path;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ChipVendor {
    Snapdragon,
    MediaTekDimensity,
    Exynos,
    GoogleTensor,
    Unknown,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum GpuFamily {
    Adreno { series: Option<u32>, raw: String },
    Mali { model: String },
    Immortalis { model: String },
    Xclipse { model: String },
    Unknown { raw: String },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum RendererBackend {
    /// Mesa Turnip (Adreno Vulkan) + Zink (OpenGL-over-Vulkan)
    TurnipZink,
    /// OpenGL ES wrapper optimized for modern MC & shaders on mobile GPUs
    MobileGlues,
    /// Lightweight OpenGL-to-GLES2 translation (broad compatibility on Mali/older chips)
    Gl4es,
    /// Google ANGLE OpenGL ES translation layer
    Angle,
    /// Native system Vulkan driver + Zink (for Immortalis/Mali with capable Vulkan)
    SystemVulkanZink,
}

impl RendererBackend {
    pub fn display_name(&self) -> &'static str {
        match self {
            Self::TurnipZink => "Turnip + Zink (Adreno Vulkan)",
            Self::MobileGlues => "MobileGlues (GLES3 / Shader Ready)",
            Self::Gl4es => "GL4ES (Compatibility / Fast Legacy)",
            Self::Angle => "ANGLE (GLES Translation)",
            Self::SystemVulkanZink => "System Vulkan + Zink",
        }
    }

    pub fn id(&self) -> &'static str {
        match self {
            Self::TurnipZink => "turnip_zink",
            Self::MobileGlues => "mobileglues",
            Self::Gl4es => "gl4es",
            Self::Angle => "angle",
            Self::SystemVulkanZink => "system_vulkan_zink",
        }
    }

    pub fn pojav_renderer_id(&self) -> &'static str {
        match self {
            Self::TurnipZink | Self::SystemVulkanZink => "vulkan_zink",
            Self::MobileGlues => "opengles3_mobileglues",
            Self::Gl4es | Self::Angle => "opengles2",
        }
    }

    pub fn so_libname(&self) -> &'static str {
        match self {
            Self::TurnipZink | Self::SystemVulkanZink => "libOSMesa.so",
            Self::MobileGlues => "libmobileglues.so",
            Self::Gl4es | Self::Angle => "libgl4es_114.so",
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct HardwareSnapshot {
    pub soc_model: String,
    pub hardware: String,
    pub gl_renderer: String,
    pub total_ram_mb: u64,
    pub available_ram_mb: u64,
    pub cpu_cores: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OptimizationProfile {
    pub snapshot: HardwareSnapshot,
    pub chip_vendor: ChipVendor,
    pub chip_display_name: String,
    pub gpu_family: GpuFamily,
    pub recommended_renderer: RendererBackend,
    pub fallback_renderer: RendererBackend,
    pub use_custom_turnip_driver: bool,
    pub driver_strategy_note: String,
    pub recommended_xmx_mb: u32,
    pub recommended_xms_mb: u32,
    pub gc_threads: u32,
    pub conc_gc_threads: u32,
    pub jvm_flags: Vec<String>,
    pub recommended_perf_mods: Vec<String>,
    pub env_vars: Vec<(String, String)>,
    pub warnings: Vec<String>,
}

/// Inspects the current Linux/Android host via Android properties (`getprop`), sysfs, and procfs.
pub fn detect_host_snapshot() -> HardwareSnapshot {
    let (total_ram_mb, available_ram_mb) = read_meminfo_mb();
    let cpu_cores = read_cpu_core_count();
    let cpuinfo = fs::read_to_string("/proc/cpuinfo").unwrap_or_default();

    let prop_soc = read_android_prop("ro.soc.model");
    let prop_mfg = read_android_prop("ro.soc.manufacturer");
    let prop_hw = read_android_prop("ro.hardware");
    let prop_platform = read_android_prop("ro.board.platform");

    let hardware = prop_hw
        .or_else(|| extract_cpuinfo_field(&cpuinfo, "Hardware"))
        .or_else(|| read_trimmed("/sys/devices/soc0/machine"))
        .or(prop_platform)
        .unwrap_or_else(|| "Unknown ARM64".to_string());

    let soc_model = match (prop_mfg, prop_soc) {
        (Some(mfg), Some(soc)) => format!("{mfg} {soc}"),
        (None, Some(soc)) => soc,
        _ => read_trimmed("/sys/devices/soc0/soc_id")
            .or_else(|| read_trimmed("/sys/devices/soc0/family"))
            .or_else(|| extract_cpuinfo_field(&cpuinfo, "Hardware"))
            .unwrap_or_else(|| hardware.clone()),
    };

    HardwareSnapshot {
        soc_model,
        hardware,
        gl_renderer: String::new(),
        total_ram_mb,
        available_ram_mb,
        cpu_cores,
    }
}

/// Computes an optimal Minecraft Java launch profile specifically tuned for Snapdragon vs Dimensity.
pub fn analyze_snapshot(snapshot: HardwareSnapshot) -> OptimizationProfile {
    let combined = format!(
        "{} {} {}",
        snapshot.soc_model, snapshot.hardware, snapshot.gl_renderer
    )
    .to_ascii_lowercase();

    let gpu_family = classify_gpu(&snapshot.gl_renderer, &combined);
    let chip_vendor = classify_vendor(&combined, &gpu_family);
    let chip_display_name = format_chip_name(&snapshot, chip_vendor, &gpu_family);

    let (recommended_xmx_mb, recommended_xms_mb, ram_warning) =
        compute_safe_heap_mb(snapshot.total_ram_mb);

    let cores = snapshot.cpu_cores.max(4);
    // Reserve background/render threads; cap ParallelGCThreads for mobile big.LITTLE efficiency.
    let gc_threads = (cores / 2).clamp(2, 6);
    let conc_gc_threads = (gc_threads / 2).clamp(1, 3);

    let mut warnings = Vec::new();
    if let Some(w) = ram_warning {
        warnings.push(w);
    }

    let (
        recommended_renderer,
        fallback_renderer,
        use_custom_turnip_driver,
        driver_strategy_note,
        mut env_vars,
    ) = match (&chip_vendor, &gpu_family) {
        (ChipVendor::Snapdragon, GpuFamily::Adreno { series, .. }) => {
            let adreno_num = series.unwrap_or(0);
            if adreno_num >= 800 {
                warnings.push(
                    "Adreno 8xx là kiến trúc mới; nếu Turnip gặp lỗi texture/crash, hãy chuyển sang MobileGlues."
                        .to_string(),
                );
                (
                    RendererBackend::MobileGlues,
                    RendererBackend::TurnipZink,
                    false,
                    "Snapdragon Adreno 8xx: ưu tiên MobileGlues ổn định, hỗ trợ thử nghiệm Turnip.".to_string(),
                    vec![
                        ("MESA_GLSL_CACHE_DISABLE".into(), "false".into()),
                        ("POJAV_RENDERER".into(), "opengles3_mobileglues".into()),
                        ("POJAVEXEC_EGL".into(), "libmobileglues.so".into()),
                        ("LIBGL_EGL".into(), "libmobileglues.so".into()),
                        ("LIBGL_ES".into(), "3".into()),
                    ],
                )
            } else if adreno_num >= 600 || adreno_num == 0 {
                (
                    RendererBackend::TurnipZink,
                    RendererBackend::MobileGlues,
                    true,
                    "Snapdragon Adreno: kích hoạt Mesa Turnip Vulkan + Zink để tương thích shader & Sodium tối đa.".to_string(),
                    vec![
                        ("POJAV_RENDERER".into(), "vulkan_zink".into()),
                        ("POJAV_LOAD_TURNIP".into(), "1".into()),
                        ("MESA_LOADER_DRIVER_OVERRIDE".into(), "zink".into()),
                        ("GALLIUM_DRIVER".into(), "zink".into()),
                        ("TU_DEBUG".into(), "noconform".into()),
                        ("MESA_GL_VERSION_OVERRIDE".into(), "4.6".into()),
                        ("MESA_GLSL_VERSION_OVERRIDE".into(), "460".into()),
                        ("LIBGL_ES".into(), "3".into()),
                    ],
                )
            } else {
                warnings.push(
                    "Adreno đời cũ (<600): nên dùng GL4ES để tránh sụt FPS do Zink tốn tài nguyên."
                        .to_string(),
                );
                (
                    RendererBackend::Gl4es,
                    RendererBackend::Angle,
                    false,
                    "Snapdragon Adreno đời cũ: dùng GL4ES nhẹ cho FPS ổn định.".to_string(),
                    vec![
                        ("POJAV_RENDERER".into(), "opengles2".into()),
                        ("LIBGL_ES".into(), "3".into()),
                    ],
                )
            }
        }
        (ChipVendor::MediaTekDimensity, _)
        | (_, GpuFamily::Mali { .. })
        | (_, GpuFamily::Immortalis { .. }) => {
            let is_immortalis = matches!(gpu_family, GpuFamily::Immortalis { .. });
            if is_immortalis {
                (
                    RendererBackend::MobileGlues,
                    RendererBackend::SystemVulkanZink,
                    false,
                    "Dimensity Immortalis GPU: KHÔNG nạp Turnip (chỉ cho Adreno). Dùng MobileGlues tối ưu GLES3 cho Mali/Immortalis, dự phòng System Vulkan + Zink.".to_string(),
                    vec![
                        ("POJAV_RENDERER".into(), "opengles3_mobileglues".into()),
                        ("POJAVEXEC_EGL".into(), "libmobileglues.so".into()),
                        ("LIBGL_EGL".into(), "libmobileglues.so".into()),
                        ("LIBGL_ES".into(), "3".into()),
                        ("LIBGL_MIPMAP".into(), "3".into()),
                        ("MALI_DISABLE_AFBC".into(), "0".into()),
                    ],
                )
            } else {
                warnings.push(
                    "GPU Mali trên Dimensity không hỗ trợ driver Turnip; nếu modpack lỗi shader với MobileGlues hãy chuyển sang GL4ES.".to_string(),
                );
                (
                    RendererBackend::MobileGlues,
                    RendererBackend::Gl4es,
                    false,
                    "Dimensity Mali GPU: KHÔNG nạp Turnip. Dùng MobileGlues (hoặc GL4ES dự phòng) với cấu hình giảm overhead shader cho Mali.".to_string(),
                    vec![
                        ("POJAV_RENDERER".into(), "opengles3_mobileglues".into()),
                        ("POJAVEXEC_EGL".into(), "libmobileglues.so".into()),
                        ("LIBGL_EGL".into(), "libmobileglues.so".into()),
                        ("LIBGL_ES".into(), "3".into()),
                        ("LIBGL_NOERROR".into(), "1".into()),
                    ],
                )
            }
        }
        (ChipVendor::Exynos, GpuFamily::Xclipse { .. }) => (
            RendererBackend::SystemVulkanZink,
            RendererBackend::Angle,
            false,
            "Exynos Xclipse (AMD RDNA): dùng System Vulkan + Zink hoặc ANGLE.".to_string(),
            vec![
                ("POJAV_RENDERER".into(), "vulkan_zink".into()),
                ("GALLIUM_DRIVER".into(), "zink".into()),
                ("LIBGL_ES".into(), "3".into()),
            ],
        ),
        _ => {
            warnings.push(
                "Chưa xác định rõ GPU (chưa có GL_RENDERER thực tế từ Surface); đang dùng cấu hình an toàn GL4ES/MobileGlues.".to_string(),
            );
            (
                RendererBackend::MobileGlues,
                RendererBackend::Gl4es,
                false,
                "Cấu hình phổ thông ARM64: dùng MobileGlues, dự phòng GL4ES.".to_string(),
                vec![
                    ("POJAV_RENDERER".into(), "opengles3_mobileglues".into()),
                    ("POJAVEXEC_EGL".into(), "libmobileglues.so".into()),
                    ("LIBGL_EGL".into(), "libmobileglues.so".into()),
                    ("LIBGL_ES".into(), "3".into()),
                ],
            )
        }
    };

    // Common mobile JVM / LWJGL tuning environment hints
    env_vars.push(("POJAV_BIG_CORE_AFFINITY".into(), "1".into()));
    env_vars.push(("FORCE_VSYNC".into(), "false".into()));

    let jvm_flags = build_jvm_flags(recommended_xms_mb, recommended_xmx_mb, gc_threads, conc_gc_threads);

    let recommended_perf_mods = vec![
        "sodium".to_string(),
        "lithium".to_string(),
        "ferritecore".to_string(),
        "immediatelyfast".to_string(),
        "entityculling".to_string(),
    ];

    OptimizationProfile {
        snapshot,
        chip_vendor,
        chip_display_name,
        gpu_family,
        recommended_renderer,
        fallback_renderer,
        use_custom_turnip_driver,
        driver_strategy_note,
        recommended_xmx_mb,
        recommended_xms_mb,
        gc_threads,
        conc_gc_threads,
        jvm_flags,
        recommended_perf_mods,
        env_vars,
        warnings,
    }
}

/// Builds a simulated snapshot for testing/previewing Snapdragon and Dimensity profiles.
pub fn preset_snapshot(preset: &str) -> Option<HardwareSnapshot> {
    match preset.to_ascii_lowercase().as_str() {
        "snapdragon-8-gen-3" | "sd8g3" => Some(HardwareSnapshot {
            soc_model: "SM8650 (Snapdragon 8 Gen 3)".into(),
            hardware: "Qualcomm Technologies, Inc PINEAPPLE".into(),
            gl_renderer: "Adreno (TM) 750".into(),
            total_ram_mb: 12288,
            available_ram_mb: 7200,
            cpu_cores: 8,
        }),
        "snapdragon-8-gen-2" | "sd8g2" => Some(HardwareSnapshot {
            soc_model: "SM8550 (Snapdragon 8 Gen 2)".into(),
            hardware: "Qualcomm Technologies, Inc KALAMA".into(),
            gl_renderer: "Adreno (TM) 740".into(),
            total_ram_mb: 8192,
            available_ram_mb: 4800,
            cpu_cores: 8,
        }),
        "snapdragon-8-elite" | "sd8e" => Some(HardwareSnapshot {
            soc_model: "SM8750 (Snapdragon 8 Elite)".into(),
            hardware: "Qualcomm Technologies, Inc SUN".into(),
            gl_renderer: "Adreno (TM) 830".into(),
            total_ram_mb: 16384,
            available_ram_mb: 10500,
            cpu_cores: 8,
        }),
        "dimensity-9300" | "d9300" => Some(HardwareSnapshot {
            soc_model: "MT6989 (Dimensity 9300)".into(),
            hardware: "MT6989".into(),
            gl_renderer: "Immortalis-G720 MC12".into(),
            total_ram_mb: 12288,
            available_ram_mb: 7000,
            cpu_cores: 8,
        }),
        "dimensity-8300" | "d8300" => Some(HardwareSnapshot {
            soc_model: "MT6897 (Dimensity 8300)".into(),
            hardware: "MT6897".into(),
            gl_renderer: "Mali-G615 MC6".into(),
            total_ram_mb: 8192,
            available_ram_mb: 4500,
            cpu_cores: 8,
        }),
        "dimensity-7050" | "d7050" => Some(HardwareSnapshot {
            soc_model: "MT6877V (Dimensity 7050)".into(),
            hardware: "MT6877".into(),
            gl_renderer: "Mali-G68 MC4".into(),
            total_ram_mb: 6144,
            available_ram_mb: 3100,
            cpu_cores: 8,
        }),
        _ => None,
    }
}

fn classify_gpu(gl_renderer: &str, combined_lower: &str) -> GpuFamily {
    if combined_lower.contains("adreno") {
        let series = extract_first_number_after(combined_lower, "adreno");
        return GpuFamily::Adreno {
            series,
            raw: if gl_renderer.is_empty() {
                "Adreno".to_string()
            } else {
                gl_renderer.to_string()
            },
        };
    }
    if combined_lower.contains("immortalis") {
        return GpuFamily::Immortalis {
            model: if gl_renderer.is_empty() {
                "Immortalis".to_string()
            } else {
                gl_renderer.to_string()
            },
        };
    }
    if combined_lower.contains("mali") {
        return GpuFamily::Mali {
            model: if gl_renderer.is_empty() {
                "Mali".to_string()
            } else {
                gl_renderer.to_string()
            },
        };
    }
    if combined_lower.contains("xclipse") {
        return GpuFamily::Xclipse {
            model: if gl_renderer.is_empty() {
                "Xclipse".to_string()
            } else {
                gl_renderer.to_string()
            },
        };
    }

    // Fallback inference from Android ro.soc.model when no OpenGL ES surface was probed (e.g. CLI).
    if combined_lower.contains("sm8750") || combined_lower.contains("adreno 8") {
        return GpuFamily::Adreno {
            series: Some(830),
            raw: "Adreno 8xx (inferred from SoC)".to_string(),
        };
    }
    if combined_lower.contains("sm8650") {
        return GpuFamily::Adreno {
            series: Some(750),
            raw: "Adreno 750 (inferred from SM8650)".to_string(),
        };
    }
    if combined_lower.contains("sm8550") {
        return GpuFamily::Adreno {
            series: Some(740),
            raw: "Adreno 740 (inferred from SM8550)".to_string(),
        };
    }
    if combined_lower.contains("sm8450") || combined_lower.contains("sm8475") {
        return GpuFamily::Adreno {
            series: Some(730),
            raw: "Adreno 730 (inferred from SM84xx)".to_string(),
        };
    }
    if combined_lower.contains("mt6991") || combined_lower.contains("mt6989") {
        return GpuFamily::Immortalis {
            model: "Immortalis (inferred from Dimensity flagship)".to_string(),
        };
    }
    if combined_lower.contains("mt68") || combined_lower.contains("mt69") {
        return GpuFamily::Mali {
            model: "Mali (inferred from MediaTek SoC)".to_string(),
        };
    }

    GpuFamily::Unknown {
        raw: gl_renderer.to_string(),
    }
}

fn classify_vendor(combined_lower: &str, gpu: &GpuFamily) -> ChipVendor {
    if combined_lower.contains("snapdragon")
        || combined_lower.contains("qualcomm")
        || combined_lower.contains("qcom")
        || combined_lower.contains("qti")
        || combined_lower.contains("sm8")
        || combined_lower.contains("sm7")
        || combined_lower.contains("sm6")
        || matches!(gpu, GpuFamily::Adreno { .. })
    {
        return ChipVendor::Snapdragon;
    }
    if combined_lower.contains("dimensity")
        || combined_lower.contains("mediatek")
        || combined_lower.contains("mt68")
        || combined_lower.contains("mt69")
        || combined_lower.contains("mt67")
        || matches!(gpu, GpuFamily::Immortalis { .. } | GpuFamily::Mali { .. })
    {
        return ChipVendor::MediaTekDimensity;
    }
    if combined_lower.contains("tensor") {
        return ChipVendor::GoogleTensor;
    }
    if combined_lower.contains("exynos") || matches!(gpu, GpuFamily::Xclipse { .. }) {
        return ChipVendor::Exynos;
    }
    ChipVendor::Unknown
}

fn format_chip_name(
    snapshot: &HardwareSnapshot,
    vendor: ChipVendor,
    gpu: &GpuFamily,
) -> String {
    if !snapshot.soc_model.trim().is_empty() && snapshot.soc_model != "Unknown ARM64" {
        return snapshot.soc_model.clone();
    }
    let vendor_label = match vendor {
        ChipVendor::Snapdragon => "Qualcomm Snapdragon",
        ChipVendor::MediaTekDimensity => "MediaTek Dimensity",
        ChipVendor::Exynos => "Samsung Exynos",
        ChipVendor::GoogleTensor => "Google Tensor",
        ChipVendor::Unknown => "ARM64 Device",
    };
    match gpu {
        GpuFamily::Adreno { raw, .. } => format!("{vendor_label} ({raw})"),
        GpuFamily::Mali { model } | GpuFamily::Immortalis { model } | GpuFamily::Xclipse { model } => {
            format!("{vendor_label} ({model})")
        }
        GpuFamily::Unknown { .. } => vendor_label.to_string(),
    }
}

fn compute_safe_heap_mb(total_ram_mb: u64) -> (u32, u32, Option<String>) {
    // Leave sufficient memory for Android OS, SurfaceFlinger, and native OpenGL/Vulkan drivers.
    if total_ram_mb == 0 {
        return (2048, 512, Some("Không đọc được tổng RAM, đặt mặc định 2048 MB.".into()));
    }
    if total_ram_mb <= 3500 {
        (
            1152,
            384,
            Some("RAM <= 3.5GB: chỉ nên chơi Vanilla hoặc modpack siêu nhẹ (<40 mods) để tránh Android đóng app (OOM).".into()),
        )
    } else if total_ram_mb <= 4600 {
        (
            1536,
            512,
            Some("RAM 4GB: giới hạn heap 1536 MB để tránh Android Low Memory Killer.".into()),
        )
    } else if total_ram_mb <= 6500 {
        (2400, 768, None)
    } else if total_ram_mb <= 9000 {
        (3584, 1024, None)
    } else {
        (4608, 1024, None)
    }
}

fn build_jvm_flags(xms_mb: u32, xmx_mb: u32, gc_threads: u32, conc_gc_threads: u32) -> Vec<String> {
    vec![
        format!("-Xms{xms_mb}M"),
        format!("-Xmx{xmx_mb}M"),
        "-XX:+UseG1GC".into(),
        format!("-XX:ParallelGCThreads={gc_threads}"),
        format!("-XX:ConcGCThreads={conc_gc_threads}"),
        "-XX:+UnlockExperimentalVMOptions".into(),
        "-XX:G1NewSizePercent=20".into(),
        "-XX:G1ReservePercent=20".into(),
        "-XX:MaxGCPauseMillis=50".into(),
        "-XX:G1HeapRegionSize=32M".into(),
        "-XX:+AlwaysPreTouch".into(),
        "-Dfml.ignoreInvalidMinecraftCertificates=true".into(),
    ]
}

fn extract_first_number_after(haystack: &str, keyword: &str) -> Option<u32> {
    let idx = haystack.find(keyword)?;
    let tail = &haystack[idx + keyword.len()..];
    let mut digits = String::new();
    for ch in tail.chars() {
        if ch.is_ascii_digit() {
            digits.push(ch);
        } else if !digits.is_empty() {
            break;
        }
    }
    digits.parse::<u32>().ok()
}

fn read_trimmed(path: impl AsRef<Path>) -> Option<String> {
    fs::read_to_string(path)
        .ok()
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
}

fn read_android_prop(key: &str) -> Option<String> {
    let out = std::process::Command::new("getprop").arg(key).output().ok()?;
    if !out.status.success() {
        return None;
    }
    let val = String::from_utf8_lossy(&out.stdout).trim().to_string();
    if val.is_empty() {
        None
    } else {
        Some(val)
    }
}

fn read_meminfo_mb() -> (u64, u64) {
    let Ok(text) = fs::read_to_string("/proc/meminfo") else {
        return (0, 0);
    };
    let mut total_kb = 0u64;
    let mut avail_kb = 0u64;
    for line in text.lines() {
        if let Some(rest) = line.strip_prefix("MemTotal:") {
            total_kb = parse_kb(rest);
        } else if let Some(rest) = line.strip_prefix("MemAvailable:") {
            avail_kb = parse_kb(rest);
        }
    }
    (total_kb / 1024, avail_kb / 1024)
}

fn parse_kb(s: &str) -> u64 {
    s.split_whitespace()
        .next()
        .and_then(|v| v.parse::<u64>().ok())
        .unwrap_or(0)
}

fn read_cpu_core_count() -> u32 {
    if let Ok(text) = fs::read_to_string("/proc/cpuinfo") {
        let count = text
            .lines()
            .filter(|line| line.trim_start().starts_with("processor"))
            .count();
        if count > 0 {
            return count as u32;
        }
    }
    std::thread::available_parallelism()
        .map(|n| n.get() as u32)
        .unwrap_or(4)
}

fn extract_cpuinfo_field(cpuinfo: &str, field: &str) -> Option<String> {
    for line in cpuinfo.lines() {
        if let Some((k, v)) = line.split_once(':') {
            if k.trim().eq_ignore_ascii_case(field) {
                let val = v.trim();
                if !val.is_empty() {
                    return Some(val.to_string());
                }
            }
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn snapdragon_750_enables_turnip_zink() {
        let snap = preset_snapshot("snapdragon-8-gen-3").unwrap();
        let profile = analyze_snapshot(snap);
        assert_eq!(profile.chip_vendor, ChipVendor::Snapdragon);
        assert_eq!(profile.recommended_renderer, RendererBackend::TurnipZink);
        assert!(profile.use_custom_turnip_driver);
        assert_eq!(profile.recommended_xmx_mb, 4608);
    }

    #[test]
    fn snapdragon_8_elite_warns_about_adreno_8xx() {
        let snap = preset_snapshot("snapdragon-8-elite").unwrap();
        let profile = analyze_snapshot(snap);
        assert_eq!(profile.chip_vendor, ChipVendor::Snapdragon);
        assert_eq!(profile.recommended_renderer, RendererBackend::MobileGlues);
        assert!(!profile.use_custom_turnip_driver);
        assert!(!profile.warnings.is_empty());
    }

    #[test]
    fn dimensity_never_enables_turnip() {
        for preset in ["dimensity-9300", "dimensity-8300", "dimensity-7050"] {
            let snap = preset_snapshot(preset).unwrap();
            let profile = analyze_snapshot(snap);
            assert_eq!(profile.chip_vendor, ChipVendor::MediaTekDimensity);
            assert!(!profile.use_custom_turnip_driver);
            assert_ne!(profile.recommended_renderer, RendererBackend::TurnipZink);
        }
    }

    #[test]
    fn low_ram_caps_heap_safely() {
        let snap = HardwareSnapshot {
            soc_model: "Snapdragon 680".into(),
            hardware: "qcom".into(),
            gl_renderer: "Adreno (TM) 610".into(),
            total_ram_mb: 4096,
            available_ram_mb: 1800,
            cpu_cores: 8,
        };
        let profile = analyze_snapshot(snap);
        assert_eq!(profile.recommended_xmx_mb, 1536);
        assert!(!profile.warnings.is_empty());
    }

    #[test]
    fn sm8550_from_getprop_without_gl_infers_snapdragon_turnip() {
        let snap = HardwareSnapshot {
            soc_model: "QTI SM8550".into(),
            hardware: "qcom".into(),
            gl_renderer: "".into(),
            total_ram_mb: 11190,
            available_ram_mb: 4040,
            cpu_cores: 8,
        };
        let profile = analyze_snapshot(snap);
        assert_eq!(profile.chip_vendor, ChipVendor::Snapdragon);
        assert_eq!(profile.recommended_renderer, RendererBackend::TurnipZink);
        assert!(profile.use_custom_turnip_driver);
    }
}
