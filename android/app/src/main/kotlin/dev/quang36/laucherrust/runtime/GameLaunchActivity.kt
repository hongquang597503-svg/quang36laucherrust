package dev.quang36.laucherrust.runtime

import android.os.Bundle
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.quang36.laucherrust.bridge.LaunchSpecDto
import dev.quang36.laucherrust.bridge.RustBridge
import dev.quang36.laucherrust.bridge.RuntimeInstallReportDto
import dev.quang36.laucherrust.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.kdt.pojavlaunch.Logger
import net.kdt.pojavlaunch.utils.JREUtils
import org.lwjgl.glfw.CallbackBridge
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class GameLaunchActivity : ComponentActivity() {
    companion object {
        const val EXTRA_LAUNCH_SPEC_JSON = "launch_spec_json"
        private const val TAG = "GameLaunchActivity"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val rawJson = intent.getStringExtra(EXTRA_LAUNCH_SPEC_JSON).orEmpty()
        val spec = runCatching {
            RustBridge.json.decodeFromString<LaunchSpecDto>(rawJson)
        }.getOrNull()

        val dataDir = File(filesDir, "quang36_data")

        setContent {
            Quang36LauncherTheme {
                GameViewportScreen(
                    spec = spec,
                    dataDir = dataDir,
                    onFinish = { finish() }
                )
            }
        }
    }
}

@Composable
private fun GameViewportScreen(
    spec: LaunchSpecDto?,
    dataDir: File,
    onFinish: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var runtimeStatus by remember { mutableStateOf(RuntimeManager.inspectRuntime(context, dataDir)) }
    var componentsReady by remember { mutableStateOf(runtimeStatus.hasComponents) }
    var previewControls by remember { mutableStateOf(false) }
    var lastInput by remember { mutableStateOf("Sẵn sàng") }
    var isBusy by remember { mutableStateOf(false) }
    var progressRatio by remember { mutableStateOf(0f) }
    var busyMessage by remember { mutableStateOf<String?>(null) }

    val jvmLaunched = remember { AtomicBoolean(false) }
    var jvmRunningState by remember { mutableStateOf(false) }
    var showLogPanel by remember { mutableStateOf(true) }
    val logLines = remember { mutableStateListOf<String>() }

    fun appendUiLog(line: String) {
        scope.launch(Dispatchers.Main) {
            if (line.isBlank()) return@launch
            logLines.add(line.take(220))
            while (logLines.size > 16) {
                logLines.removeAt(0)
            }
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val ok = RuntimeManager.ensureBundledComponents(context, dataDir)
            val refreshed = RuntimeManager.inspectRuntime(context, dataDir)
            withContext(Dispatchers.Main) {
                componentsReady = ok
                runtimeStatus = refreshed
                if (!ok) {
                    appendUiLog("Cảnh báo: Không thể giải nén components LWJGL/Cacio từ APK assets.")
                }
            }
        }
    }

    fun recommendedJreKind(): String {
        val major = spec?.javaMajorVersion ?: 17
        return when {
            major <= 8 -> "jre8"
            major >= 21 -> "jre21"
            else -> "jre17"
        }
    }

    fun startJreDownload(jreKind: String) {
        if (isBusy) return
        isBusy = true
        progressRatio = 0f
        busyMessage = "Đang kết nối tải OpenJDK $jreKind ARM64..."
        scope.launch(Dispatchers.IO) {
            val raw = RustBridge.nativeInstallOpenJdkArm64(dataDir.absolutePath, jreKind) { _, done, total, msg ->
                scope.launch(Dispatchers.Main) {
                    progressRatio = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
                    busyMessage = msg
                }
            }
            val res = RustBridge.unwrap<RuntimeInstallReportDto>(raw)
            val updated = RuntimeManager.inspectRuntime(context, dataDir)
            withContext(Dispatchers.Main) {
                runtimeStatus = updated
                isBusy = false
                progressRatio = 1f
                busyMessage = res.fold(
                    onSuccess = { "Đã cài ${it.kind} thành công (${it.filesExtracted} files, libjvm.so=${it.hasLibjvm})" },
                    onFailure = { "Lỗi tải JRE: ${it.message}" }
                )
            }
        }
    }

    fun maybeStartJvm(width: Int, height: Int) {
        if (!runtimeStatus.readyForJvmLaunch || !componentsReady || spec == null) return
        val existingJars = spec.classpath.count { File(it).exists() }
        if (existingJars == 0) {
            appendUiLog("Chưa tìm thấy file .jar của Minecraft trong instance '${spec.instanceId}'.")
            appendUiLog("Hãy quay lại Launcher -> Tab Modpack/Instance để tải Vanilla/Fabric hoặc Full Pack trước!")
            showLogPanel = true
            return
        }
        if (!jvmLaunched.compareAndSet(false, true)) return
        jvmRunningState = true
        appendUiLog("Đang khởi chạy JVM (${spec.renderer}, Java ${spec.javaMajorVersion}, ${existingJars} libs)...")

        Thread({
            try {
                val exitCode = JREUtils.launchJvmWithSpec(
                    context,
                    dataDir,
                    File(runtimeStatus.jrePath),
                    spec.renderer,
                    spec.useCustomTurnipDriver,
                    spec.javaMajorVersion,
                    spec.mainClass,
                    spec.classpath,
                    spec.jvmArgs,
                    spec.gameArgs,
                    spec.envVars,
                    File(spec.gameDir),
                    width,
                    height,
                    Logger.eventLogListener { text -> appendUiLog(text) }
                )
                appendUiLog("JVM exited with code: $exitCode")
            } catch (t: Throwable) {
                Log.e("GameLaunchActivity", "JVM launch failed", t)
                appendUiLog("LỖI khởi chạy JVM: ${t.message ?: t.javaClass.simpleName}")
            }
        }, "Quang36MinecraftJVM").start()
    }

    val safPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && !isBusy) {
            isBusy = true
            busyMessage = "Đang nhập gói runtime..."
            scope.launch(Dispatchers.IO) {
                val copied = RuntimeManager.copySafUriToCache(context, uri, File(dataDir, "cache"))
                if (copied != null) {
                    val raw = RustBridge.nativeImportRuntimeArchive(dataDir.absolutePath, copied.absolutePath)
                    val res = RustBridge.unwrap<RuntimeInstallReportDto>(raw)
                    val updated = RuntimeManager.inspectRuntime(context, dataDir)
                    withContext(Dispatchers.Main) {
                        runtimeStatus = updated
                        isBusy = false
                        busyMessage = res.fold(
                            onSuccess = { "Đã nhập ${it.kind} (${it.filesExtracted} files)" },
                            onFailure = { "Lỗi nhập runtime: ${it.message}" }
                        )
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        isBusy = false
                        busyMessage = "Không đọc được file đã chọn."
                    }
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (runtimeStatus.readyForJvmLaunch && componentsReady && spec != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    SurfaceView(ctx).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) {
                                val w = width.coerceAtLeast(854)
                                val h = height.coerceAtLeast(480)
                                CallbackBridge.physicalWidth = w
                                CallbackBridge.physicalHeight = h
                                CallbackBridge.windowWidth = w
                                CallbackBridge.windowHeight = h
                                runCatching { JREUtils.setupBridgeWindow(holder.surface) }
                                maybeStartJvm(w, h)
                            }

                            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                                val w = width.coerceAtLeast(640)
                                val h = height.coerceAtLeast(360)
                                CallbackBridge.physicalWidth = w
                                CallbackBridge.physicalHeight = h
                                CallbackBridge.windowWidth = w
                                CallbackBridge.windowHeight = h
                                runCatching { CallbackBridge.sendUpdateWindowSize(w, h) }
                            }

                            override fun surfaceDestroyed(holder: SurfaceHolder) {
                                if (jvmLaunched.get()) {
                                    runCatching { JREUtils.releaseBridgeWindow() }
                                }
                            }
                        })
                    }
                }
            )
        }

        if (!runtimeStatus.readyForJvmLaunch && !previewControls) {
            Surface(
                color = SurfaceDark.copy(alpha = 0.96f),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, CardBorder),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(18.dp)
                    .fillMaxWidth(0.92f)
                    .fillMaxHeight(0.88f)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1.05f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Native Bridge & Renderer Đã Tích Hợp — Chỉ Cần OpenJDK",
                            color = EmeraldPrimary,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "• Native Bridge + Turnip + MobileGlues + GL4ES: ${if (runtimeStatus.hasNativeBridge) "Có sẵn trong APK ✓" else "Thiếu"}\n" +
                            "• LWJGL3 + Caciocavallo: ${if (componentsReady) "Sẵn sàng ✓" else "Đang giải nén..."}\n" +
                            "• OpenJDK ARM64 (libjvm.so): ${if (runtimeStatus.hasJre) "Đã cài ✓" else "Chưa cài (cần tải ${recommendedJreKind().uppercase()})"}",
                            color = TextPrimary,
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (spec != null) {
                            Text(
                                "Renderer: ${spec.renderer} (Turnip=${spec.useCustomTurnipDriver}) | Java ${spec.javaMajorVersion}\n" +
                                "MainClass: ${spec.mainClass}\n" +
                                "Env: ${spec.envVars}",
                                color = CyanAccent,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(0.95f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Tải OpenJDK ARM64 trực tiếp (Không cần tìm bên ngoài)", fontWeight = FontWeight.SemiBold, color = TextPrimary)

                        if (isBusy || busyMessage != null) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                                border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.45f))
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        busyMessage.orEmpty(),
                                        color = if (busyMessage?.startsWith("Lỗi") == true) DangerRed else CyanAccent,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    if (isBusy) {
                                        LinearProgressIndicator(
                                            progress = { progressRatio },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { startJreDownload("jre21") },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg)
                            ) {
                                Text("Tải JRE 21 (~28MB)", maxLines = 1)
                            }
                            Button(
                                onClick = { startJreDownload("jre17") },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Tải JRE 17 (~26MB)", maxLines = 1)
                            }
                        }

                        OutlinedButton(
                            onClick = { startJreDownload("jre8") },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Tải JRE 8 ARM64 (MC 1.16.5 trở xuống)")
                        }

                        OutlinedButton(
                            onClick = { safPicker.launch(arrayOf("*/*")) },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Nhập file OpenJDK (.tar.xz / .zip) thủ công")
                        }
                        OutlinedButton(
                            onClick = { previewControls = true },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Xem thử bộ nút bấm & chạm màn hình")
                        }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = onFinish,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated, contentColor = TextPrimary)
                        ) {
                            Text("Quay lại Launcher")
                        }
                    }
                }
            }
        } else {
            ControlsOverlay(
                bridgeActive = jvmRunningState,
                showLogPanel = showLogPanel,
                onToggleLogPanel = { showLogPanel = !showLogPanel },
                onInputEvent = { lastInput = it },
                onFinishActivity = {
                    if (previewControls && !runtimeStatus.readyForJvmLaunch) {
                        previewControls = false
                    } else {
                        onFinish()
                    }
                }
            )

            Surface(
                color = Color.Black.copy(alpha = 0.65f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
            ) {
                Text(
                    text = "${if (jvmRunningState) "JVM LIVE" else "PREVIEW"} • $lastInput",
                    color = CyanAccent,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            if (showLogPanel && logLines.isNotEmpty()) {
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, CardBorder),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth(0.62f)
                        .heightIn(max = 170.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp).verticalScroll(rememberScrollState())) {
                        logLines.forEach { line ->
                            Text(
                                text = line,
                                color = TextPrimary,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }
    }
}
