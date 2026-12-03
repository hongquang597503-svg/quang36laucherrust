package dev.quang36.laucherrust.ui

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.quang36.laucherrust.bridge.AccountProfileDto
import dev.quang36.laucherrust.bridge.FabricInstallReportDto
import dev.quang36.laucherrust.bridge.InstanceConfigDto
import dev.quang36.laucherrust.bridge.LaunchSpecDto
import dev.quang36.laucherrust.bridge.ModEntryDto
import dev.quang36.laucherrust.bridge.ModrinthHitDto
import dev.quang36.laucherrust.bridge.ModrinthSearchResponseDto
import dev.quang36.laucherrust.bridge.OptimizationProfileDto
import dev.quang36.laucherrust.bridge.ProjectInstallOutcomeDto
import dev.quang36.laucherrust.bridge.RustBridge
import dev.quang36.laucherrust.bridge.RuntimeInstallReportDto
import dev.quang36.laucherrust.bridge.VersionManifestDto
import dev.quang36.laucherrust.runtime.RuntimeManager
import dev.quang36.laucherrust.runtime.RuntimeStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class ProgressState(
    val active: Boolean = false,
    val stage: String = "",
    val completed: Int = 0,
    val total: Int = 0,
    val message: String = ""
)

data class LauncherUiState(
    val dataDir: String = "",
    val profile: OptimizationProfileDto? = null,
    val simulatedChip: String? = null,
    val instances: List<InstanceConfigDto> = emptyList(),
    val selectedInstanceId: String? = null,
    val instanceMods: List<ModEntryDto> = emptyList(),
    val instanceShaders: List<ModEntryDto> = emptyList(),
    val instanceResourcePacks: List<ModEntryDto> = emptyList(),
    val modrinthHits: List<ModrinthHitDto> = emptyList(),
    val modrinthLoading: Boolean = false,
    val versions: VersionManifestDto? = null,
    val account: AccountProfileDto? = null,
    val runtimeStatus: RuntimeStatus = RuntimeStatus(),
    val progress: ProgressState = ProgressState(),
    val lastLaunchSpec: LaunchSpecDto? = null,
    val statusBanner: String? = null,
    val errorMessage: String? = null
)

class LauncherViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(LauncherUiState())
    val state: StateFlow<LauncherUiState> = _state.asStateFlow()

    private val dataDirFile: File = File(application.filesDir, "quang36_data")

    init {
        initialize()
    }

    private fun initialize() {
        viewModelScope.launch(Dispatchers.IO) {
            val dir = dataDirFile.absolutePath
            RustBridge.nativeInit(dir)

            val defaultAccount = RustBridge.unwrap<AccountProfileDto>(
                RustBridge.nativeCreateOfflineProfile("Quang36Player")
            ).getOrNull()

            val runtimeStatus = RuntimeManager.inspectRuntime(getApplication(), dataDirFile)

            _state.update {
                it.copy(
                    dataDir = dir,
                    account = defaultAccount,
                    runtimeStatus = runtimeStatus
                )
            }

            detectHardwareProfile()
            refreshInstances()
            searchModrinth("Fabulously Optimized", "modpack", "fabric")
        }
    }

    fun refreshRuntimeStatus() {
        val status = RuntimeManager.inspectRuntime(getApplication(), dataDirFile)
        _state.update { it.copy(runtimeStatus = status) }
    }

    fun detectHardwareProfile(presetOverride: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            val realRamMb = memInfo.totalMem / (1024L * 1024L)
            val cpuCores = Runtime.getRuntime().availableProcessors()

            val (soc, hw, gl, ramMb) = when (presetOverride) {
                "snapdragon" -> Quad("SM8650 (Snapdragon 8 Gen 3)", "Qualcomm PINEAPPLE", "Adreno (TM) 750", 12288L)
                "dimensity" -> Quad("MT6989 (Dimensity 9300)", "MediaTek MT6989", "Immortalis-G720 MC12", 12288L)
                else -> {
                    val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}".trim()
                    } else {
                        Build.HARDWARE
                    }
                    val glRenderer = probeGlRendererString()
                    Quad(socModel, Build.HARDWARE, glRenderer, realRamMb)
                }
            }

            val raw = RustBridge.nativeDetectHardware(soc, hw, gl, ramMb, cpuCores)
            RustBridge.unwrap<OptimizationProfileDto>(raw)
                .onSuccess { prof ->
                    _state.update { it.copy(profile = prof, simulatedChip = presetOverride, errorMessage = null) }
                }
                .onFailure { err ->
                    _state.update { it.copy(errorMessage = err.message) }
                }
        }
    }

    fun refreshInstances() {
        viewModelScope.launch(Dispatchers.IO) {
            val raw = RustBridge.nativeListInstances(dataDirFile.absolutePath)
            RustBridge.unwrap<List<InstanceConfigDto>>(raw)
                .onSuccess { list ->
                    val activeId = _state.value.selectedInstanceId
                        ?.takeIf { id -> list.any { it.id == id } }
                        ?: list.firstOrNull()?.id
                    _state.update { it.copy(instances = list, selectedInstanceId = activeId) }
                    if (activeId != null) {
                        loadInstanceContents(activeId)
                    } else {
                        _state.update {
                            it.copy(
                                instanceMods = emptyList(),
                                instanceShaders = emptyList(),
                                instanceResourcePacks = emptyList()
                            )
                        }
                    }
                }
        }
    }

    fun selectInstance(id: String) {
        _state.update { it.copy(selectedInstanceId = id) }
        loadInstanceContents(id)
    }

    fun createInstance(name: String, mcVersion: String, loader: String, loaderVersion: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val raw = RustBridge.nativeCreateInstance(
                dataDirFile.absolutePath,
                name,
                mcVersion,
                loader,
                loaderVersion
            )
            RustBridge.unwrap<InstanceConfigDto>(raw)
                .onSuccess { created ->
                    _state.update {
                        it.copy(
                            selectedInstanceId = created.id,
                            statusBanner = "Đã tạo instance '${created.name}' (Java ${created.javaMajorVersion})"
                        )
                    }
                    refreshInstances()
                }
                .onFailure { err ->
                    _state.update { it.copy(errorMessage = err.message) }
                }
        }
    }

    fun installVanilla(versionId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update {
                it.copy(progress = ProgressState(active = true, stage = "vanilla", message = "Đang tải $versionId..."))
            }
            val raw = RustBridge.nativeInstallVanillaVersion(dataDirFile.absolutePath, versionId) { stage, done, total, msg ->
                _state.update {
                    it.copy(progress = ProgressState(active = true, stage = stage, completed = done, total = total, message = msg))
                }
            }
            val parsed = RustBridge.unwrap<kotlinx.serialization.json.JsonObject>(raw)
            _state.update {
                it.copy(
                    progress = ProgressState(active = false),
                    statusBanner = if (parsed.isSuccess) "Đã tải xong Vanilla $versionId" else null,
                    errorMessage = parsed.exceptionOrNull()?.message
                )
            }
        }
    }

    fun installFabricLoader(mcVersion: String, loaderVersion: String = "") {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update {
                it.copy(progress = ProgressState(active = true, stage = "fabric", message = "Đang cài Fabric cho $mcVersion..."))
            }
            val raw = RustBridge.nativeInstallFabric(dataDirFile.absolutePath, mcVersion, loaderVersion) { stage, done, total, msg ->
                _state.update {
                    it.copy(progress = ProgressState(active = true, stage = stage, completed = done, total = total, message = msg))
                }
            }
            RustBridge.unwrap<FabricInstallReportDto>(raw)
                .onSuccess { rep ->
                    _state.update {
                        it.copy(
                            progress = ProgressState(active = false),
                            statusBanner = "Đã cài Fabric ${rep.loaderVersion} (${rep.librariesCount} thư viện) cho ${rep.minecraftVersion}"
                        )
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(progress = ProgressState(active = false), errorMessage = err.message)
                    }
                }
        }
    }

    fun installFullPackAndShader(mcVersion: String, shaderSlug: String) {
        val targetInstance = _state.value.selectedInstanceId.orEmpty()
        viewModelScope.launch(Dispatchers.IO) {
            _state.update {
                it.copy(progress = ProgressState(active = true, stage = "full_pack", message = "Đang cài Full Pack + Shader..."))
            }
            val raw = RustBridge.nativeInstallFullPackAndShader(
                dataDirFile.absolutePath,
                targetInstance,
                mcVersion,
                shaderSlug
            ) { stage, done, total, msg ->
                _state.update {
                    it.copy(progress = ProgressState(active = true, stage = stage, completed = done, total = total, message = msg))
                }
            }
            RustBridge.unwrap<ProjectInstallOutcomeDto>(raw)
                .onSuccess { outcome ->
                    _state.update {
                        it.copy(
                            progress = ProgressState(active = false),
                            selectedInstanceId = outcome.instance.id,
                            statusBanner = outcome.summary
                        )
                    }
                    refreshInstances()
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(progress = ProgressState(active = false), errorMessage = err.message)
                    }
                }
        }
    }

    fun loadInstanceContents(instanceId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val mods = RustBridge.unwrap<List<ModEntryDto>>(
                RustBridge.nativeListInstanceMods(dataDirFile.absolutePath, instanceId)
            ).getOrDefault(emptyList())
            val shaders = RustBridge.unwrap<List<ModEntryDto>>(
                RustBridge.nativeListInstancePacks(dataDirFile.absolutePath, instanceId, "shaderpacks")
            ).getOrDefault(emptyList())
            val packs = RustBridge.unwrap<List<ModEntryDto>>(
                RustBridge.nativeListInstancePacks(dataDirFile.absolutePath, instanceId, "resourcepacks")
            ).getOrDefault(emptyList())

            _state.update {
                it.copy(
                    instanceMods = mods,
                    instanceShaders = shaders,
                    instanceResourcePacks = packs
                )
            }
        }
    }

    fun toggleMod(instanceId: String, filename: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val raw = RustBridge.nativeToggleInstanceMod(dataDirFile.absolutePath, instanceId, filename)
            RustBridge.unwrap<ModEntryDto>(raw)
                .onSuccess { loadInstanceContents(instanceId) }
                .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun deletePackFile(instanceId: String, subdir: String, filename: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val raw = RustBridge.nativeDeleteInstancePack(dataDirFile.absolutePath, instanceId, subdir, filename)
            RustBridge.unwrap<kotlinx.serialization.json.JsonObject>(raw)
                .onSuccess {
                    _state.update { it.copy(statusBanner = "Đã xóa $filename") }
                    loadInstanceContents(instanceId)
                }
                .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun searchModrinth(query: String, projectType: String, loader: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(modrinthLoading = true) }
            val raw = RustBridge.nativeSearchModrinth(query, projectType, loader, "", 20)
            RustBridge.unwrap<ModrinthSearchResponseDto>(raw)
                .onSuccess { resp ->
                    _state.update { it.copy(modrinthHits = resp.hits, modrinthLoading = false, errorMessage = null) }
                }
                .onFailure { err ->
                    _state.update { it.copy(modrinthLoading = false, errorMessage = err.message) }
                }
        }
    }

    fun installModrinthProject(slug: String, projectType: String, loader: String) {
        val targetInstance = _state.value.selectedInstanceId.orEmpty()
        viewModelScope.launch(Dispatchers.IO) {
            _state.update {
                it.copy(progress = ProgressState(active = true, stage = "modrinth", message = "Đang tải $slug..."))
            }
            val raw = RustBridge.nativeInstallModrinthProject(
                dataDirFile.absolutePath,
                slug,
                projectType,
                targetInstance,
                loader
            ) { stage, done, total, msg ->
                _state.update {
                    it.copy(progress = ProgressState(active = true, stage = stage, completed = done, total = total, message = msg))
                }
            }
            RustBridge.unwrap<ProjectInstallOutcomeDto>(raw)
                .onSuccess { outcome ->
                    _state.update {
                        it.copy(
                            progress = ProgressState(active = false),
                            selectedInstanceId = outcome.instance.id,
                            statusBanner = outcome.summary
                        )
                    }
                    refreshInstances()
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            progress = ProgressState(active = false),
                            errorMessage = err.message
                        )
                    }
                }
        }
    }

    fun installOpenJdkArm64(jreKind: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update {
                it.copy(progress = ProgressState(active = true, stage = "runtime", message = "Đang tải OpenJDK $jreKind ARM64..."))
            }
            val raw = RustBridge.nativeInstallOpenJdkArm64(dataDirFile.absolutePath, jreKind) { stage, done, total, msg ->
                _state.update {
                    it.copy(progress = ProgressState(active = true, stage = stage, completed = done, total = total, message = msg))
                }
            }
            RustBridge.unwrap<RuntimeInstallReportDto>(raw)
                .onSuccess { rep ->
                    refreshRuntimeStatus()
                    _state.update {
                        it.copy(
                            progress = ProgressState(active = false),
                            statusBanner = "Đã cài ${rep.kind} (${rep.filesExtracted} files, libjvm=${rep.hasLibjvm})"
                        )
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(progress = ProgressState(active = false), errorMessage = err.message)
                    }
                }
        }
    }

    fun importRuntimeUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update {
                it.copy(progress = ProgressState(active = true, stage = "import", message = "Đang nhập gói runtime..."))
            }
            val cacheDir = File(dataDirFile, "cache")
            val copied = RuntimeManager.copySafUriToCache(getApplication(), uri, cacheDir)
            if (copied == null) {
                _state.update {
                    it.copy(progress = ProgressState(active = false), errorMessage = "Không thể đọc file đã chọn.")
                }
                return@launch
            }
            val raw = RustBridge.nativeImportRuntimeArchive(dataDirFile.absolutePath, copied.absolutePath)
            RustBridge.unwrap<RuntimeInstallReportDto>(raw)
                .onSuccess { rep ->
                    refreshRuntimeStatus()
                    _state.update {
                        it.copy(
                            progress = ProgressState(active = false),
                            statusBanner = "Đã nhập ${rep.kind}: ${rep.filesExtracted} files"
                        )
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(progress = ProgressState(active = false), errorMessage = err.message)
                    }
                }
        }
    }

    fun updateOfflineUsername(username: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val raw = RustBridge.nativeCreateOfflineProfile(username)
            RustBridge.unwrap<AccountProfileDto>(raw)
                .onSuccess { acc ->
                    _state.update { it.copy(account = acc, statusBanner = "Đã đổi tài khoản Offline: ${acc.username}") }
                }
                .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun prepareLaunchSpec(onReady: (LaunchSpecDto) -> Unit) {
        val current = _state.value
        val instId = current.selectedInstanceId ?: run {
            _state.update { it.copy(errorMessage = "Hãy tạo hoặc chọn một Instance trước khi khởi chạy.") }
            return
        }
        val acc = current.account ?: return
        val prof = current.profile

        viewModelScope.launch(Dispatchers.IO) {
            val snap = prof?.snapshot
            val raw = RustBridge.nativeBuildLaunchSpec(
                dataDirFile.absolutePath,
                instId,
                snap?.socModel.orEmpty(),
                snap?.hardware.orEmpty(),
                snap?.glRenderer.orEmpty(),
                snap?.totalRamMb ?: 0L,
                snap?.cpuCores ?: 0,
                acc.username,
                acc.uuid,
                acc.accessToken
            )
            RustBridge.unwrap<LaunchSpecDto>(raw)
                .onSuccess { spec ->
                    _state.update { it.copy(lastLaunchSpec = spec, errorMessage = null) }
                    launch(Dispatchers.Main) { onReady(spec) }
                }
                .onFailure { err ->
                    _state.update { it.copy(errorMessage = err.message) }
                }
        }
    }

    fun clearMessages() {
        _state.update { it.copy(statusBanner = null, errorMessage = null) }
    }

    private fun probeGlRendererString(): String {
        return try {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) return ""
            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfig = IntArray(1)
            EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfig, 0)
            val config = configs.firstOrNull() ?: return ""
            val ctx = EGL14.eglCreateContext(
                display, config, EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
            )
            val surf = EGL14.eglCreatePbufferSurface(
                display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0
            )
            EGL14.eglMakeCurrent(display, surf, surf, ctx)
            val renderer = GLES20.glGetString(GLES20.GL_RENDERER).orEmpty()
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surf)
            EGL14.eglDestroyContext(display, ctx)
            EGL14.eglTerminate(display)
            renderer
        } catch (_: Throwable) {
            ""
        }
    }

    private data class Quad(val a: String, val b: String, val c: String, val d: Long)
}
