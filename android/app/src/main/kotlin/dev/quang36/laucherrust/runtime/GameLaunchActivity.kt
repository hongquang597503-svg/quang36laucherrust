package dev.quang36.laucherrust.runtime

import android.os.Bundle
import android.view.SurfaceHolder
import android.view.SurfaceView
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
import java.io.File

class GameLaunchActivity : ComponentActivity() {
    companion object {
        const val EXTRA_LAUNCH_SPEC_JSON = "launch_spec_json"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
    var runtimeStatus by remember { mutableStateOf(RuntimeManager.inspectRuntime(dataDir)) }
    var previewControls by remember { mutableStateOf(false) }
    var lastInput by remember { mutableStateOf("Sẵn sàng") }
    var isBusy by remember { mutableStateOf(false) }
    var progressRatio by remember { mutableStateOf(0f) }
    var busyMessage by remember { mutableStateOf<String?>(null) }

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
            val updated = RuntimeManager.inspectRuntime(dataDir)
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
                    val updated = RuntimeManager.inspectRuntime(dataDir)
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
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {}
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
                        override fun surfaceDestroyed(holder: SurfaceHolder) {}
                    })
                }
            }
        )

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
                    // Left: LaunchSpec Diagnostics
                    Column(
                        modifier = Modifier.weight(1.05f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Rust LaunchSpec Sẵn Sàng — Cần Gói Runtime",
                            color = EmeraldPrimary,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "• OpenJDK ARM64 (libjvm.so): ${if (runtimeStatus.hasJre) "Đã cài" else "Chưa cài"}\n" +
                            "• Native Bridge (libpojavexec.so): ${if (runtimeStatus.hasNativeBridge) "Đã cài" else "Chưa nhập"}",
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

                    // Right: Direct In-App Actions + Visible Live Progress
                    Column(
                        modifier = Modifier.weight(0.95f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Cài đặt nhanh trong App", fontWeight = FontWeight.SemiBold, color = TextPrimary)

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
                                onClick = { startJreDownload("jre17") },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg)
                            ) {
                                Text("Tải JRE 17 (~26MB)", maxLines = 1)
                            }
                            Button(
                                onClick = { startJreDownload("jre21") },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Tải JRE 21 (~28MB)", maxLines = 1)
                            }
                        }

                        OutlinedButton(
                            onClick = { safPicker.launch(arrayOf("*/*")) },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Nhập gói Runtime (.tar.xz / .zip)")
                        }
                        OutlinedButton(
                            onClick = { previewControls = true },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Xem thử bộ nút bấm mới")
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
                onKeyEvent = { lastInput = it },
                onExitGame = {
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
                    text = "Input: $lastInput",
                    color = CyanAccent,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}
