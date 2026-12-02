package dev.quang36.laucherrust.bridge

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class RustEnvelope<T>(
    val ok: Boolean,
    val data: T? = null,
    val error: String? = null
)

@Serializable
data class HardwareSnapshotDto(
    @SerialName("soc_model") val socModel: String = "",
    val hardware: String = "",
    @SerialName("gl_renderer") val glRenderer: String = "",
    @SerialName("total_ram_mb") val totalRamMb: Long = 0,
    @SerialName("available_ram_mb") val availableRamMb: Long = 0,
    @SerialName("cpu_cores") val cpuCores: Int = 8
)

@Serializable
data class OptimizationProfileDto(
    val snapshot: HardwareSnapshotDto,
    @SerialName("chip_vendor") val chipVendor: String,
    @SerialName("chip_display_name") val chipDisplayName: String,
    @SerialName("gpu_family") val gpuFamily: JsonObject,
    @SerialName("recommended_renderer") val recommendedRenderer: String,
    @SerialName("fallback_renderer") val fallbackRenderer: String,
    @SerialName("use_custom_turnip_driver") val useCustomTurnipDriver: Boolean,
    @SerialName("driver_strategy_note") val driverStrategyNote: String,
    @SerialName("recommended_xmx_mb") val recommendedXmxMb: Int,
    @SerialName("recommended_xms_mb") val recommendedXmsMb: Int,
    @SerialName("gc_threads") val gcThreads: Int,
    @SerialName("conc_gc_threads") val concGcThreads: Int,
    @SerialName("jvm_flags") val jvmFlags: List<String>,
    @SerialName("recommended_perf_mods") val recommendedPerfMods: List<String>,
    @SerialName("env_vars") val envVars: List<List<String>>,
    val warnings: List<String>
)

@Serializable
data class ModrinthSearchResponseDto(
    val hits: List<ModrinthHitDto> = emptyList(),
    val offset: Int = 0,
    val limit: Int = 10,
    @SerialName("total_hits") val totalHits: Int = 0
)

@Serializable
data class ModrinthHitDto(
    @SerialName("project_id") val projectId: String,
    @SerialName("project_type") val projectType: String,
    val slug: String,
    val title: String,
    val description: String,
    val author: String,
    val downloads: Long,
    val follows: Long,
    @SerialName("icon_url") val iconUrl: String? = null,
    val categories: List<String> = emptyList(),
    val versions: List<String> = emptyList(),
    @SerialName("latest_version") val latestVersion: String? = null
)

@Serializable
data class VersionManifestDto(
    val latest: LatestVersionsDto,
    val versions: List<VersionSummaryDto> = emptyList()
)

@Serializable
data class LatestVersionsDto(
    val release: String,
    val snapshot: String
)

@Serializable
data class VersionSummaryDto(
    val id: String,
    val type: String,
    val url: String,
    @SerialName("releaseTime") val releaseTime: String
)

@Serializable
data class InstanceConfigDto(
    val id: String,
    val name: String,
    @SerialName("minecraft_version") val minecraftVersion: String,
    val loader: String,
    @SerialName("loader_version") val loaderVersion: String,
    @SerialName("java_major_version") val javaMajorVersion: Int,
    @SerialName("renderer_override") val rendererOverride: String? = null,
    @SerialName("xmx_mb_override") val xmxMbOverride: Int? = null,
    @SerialName("extra_jvm_args") val extraJvmArgs: List<String> = emptyList(),
    @SerialName("icon_url") val iconUrl: String? = null
)

@Serializable
data class ModEntryDto(
    val filename: String,
    val enabled: Boolean,
    @SerialName("size_bytes") val sizeBytes: Long
)

@Serializable
data class AccountProfileDto(
    val kind: String,
    val username: String,
    val uuid: String,
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String? = null
)

@Serializable
data class LaunchSpecDto(
    @SerialName("instance_id") val instanceId: String,
    @SerialName("java_major_version") val javaMajorVersion: Int,
    val renderer: String,
    @SerialName("use_custom_turnip_driver") val useCustomTurnipDriver: Boolean,
    @SerialName("main_class") val mainClass: String,
    val classpath: List<String>,
    @SerialName("jvm_args") val jvmArgs: List<String>,
    @SerialName("game_args") val gameArgs: List<String>,
    @SerialName("env_vars") val envVars: Map<String, String>,
    @SerialName("game_dir") val gameDir: String
)

@Serializable
data class MrpackInstallReportDto(
    val name: String,
    @SerialName("version_id") val versionId: String,
    @SerialName("minecraft_version") val minecraftVersion: String,
    val loader: String,
    @SerialName("loader_version") val loaderVersion: String,
    @SerialName("mods_downloaded") val modsDownloaded: Int,
    @SerialName("overrides_extracted") val overridesExtracted: Int
)

@Serializable
data class ProjectInstallOutcomeDto(
    @SerialName("project_type") val projectType: String,
    val instance: InstanceConfigDto,
    @SerialName("installed_files") val installedFiles: Int,
    val summary: String
)

@Serializable
data class FabricInstallReportDto(
    @SerialName("profile_id") val profileId: String,
    @SerialName("minecraft_version") val minecraftVersion: String,
    @SerialName("loader_version") val loaderVersion: String,
    @SerialName("libraries_count") val librariesCount: Int
)

@Serializable
data class RuntimeInstallReportDto(
    val kind: String,
    @SerialName("target_dir") val targetDir: String,
    @SerialName("files_extracted") val filesExtracted: Int,
    @SerialName("has_libjvm") val hasLibjvm: Boolean,
    @SerialName("has_native_bridge") val hasNativeBridge: Boolean
)
