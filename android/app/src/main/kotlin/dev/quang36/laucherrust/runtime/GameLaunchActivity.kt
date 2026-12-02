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
    var busyMessage by remember { mutableStateOf<String?>(null) }

    val safPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                busyMessage = "Đang nhập gói runtime..."
                val copied = RuntimeManager.copySafUriToCache(context, uri, File(dataDir, "cache"))
                if (copied != null) {
                    val raw = RustBridge.nativeImportRuntimeArchive(dataDir.absolutePath, copied.absolutePath)
                    val res = RustBridge.unwrap<RuntimeInstallReportDto>(raw)
                    runtimeStatus = RuntimeManager.inspectRuntime(dataDir)
                    busyMessage = res.fold(
                        onSuccess = { "Đã nhập ${it.kind} (${it.filesExtracted} files)" },
                        onFailure = { "Lỗi nhập runtime: ${it.message}" }
                    )
                } else {
                    busyMessage = "Không đọc được file đã chọn."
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
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            // Native ANativeWindow handle attaches here when JRE + LWJGL bridge is installed.
                        }
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
                        override fun surfaceDestroyed(holder: SurfaceHolder) {}
                    })
                }
            }
        )

        if (!runtimeStatus.readyForJvmLaunch && !previewControls) {
            // Clean Landscape Modal Card — NO overlapping controls on top!
            Surface(
                color = SurfaceDark.copy(alpha = 0.96f),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, CardBorder),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(20.dp)
                    .fillMaxWidth(0.9f)
                    .fillMaxHeight(0.86f)
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Left: LaunchSpec Diagnostics
                    Column(
                        modifier = Modifier.weight(1.1f).fillMaxHeight().verticalScroll(rememberScrollState()),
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
                        if (busyMessage != null) {
                            Text(busyMessage!!, color = SnapdragonAmber, style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    // Right: Direct In-App Actions (No Root Needed)
                    Column(
                        modifier = Modifier.weight(0.9f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Cài đặt nhanh trong App", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Button(
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    busyMessage = "Đang tải OpenJDK 17 ARM64..."
                                    val raw = RustBridge.nativeInstallOpenJdkArm64(dataDir.absolutePath, "jre17") { _, done, total, msg ->
                                        busyMessage = "[$done/$total] $msg"
                                    }
                                    val res = RustBridge.unwrap<RuntimeInstallReportDto>(raw)
                                    runtimeStatus = RuntimeManager.inspectRuntime(dataDir)
                                    busyMessage = res.fold(
                                        onSuccess = { "Đã cài JRE 17 (${it.filesExtracted} files)" },
                                        onFailure = { "Lỗi tải JRE: ${it.message}" }
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg)
                        ) {
                            Text("Tải OpenJDK 17 ARM64 (~21MB)")
                        }
                        OutlinedButton(
                            onClick = { safPicker.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Nhập gói Runtime (.tar.xz / .zip)")
                        }
                        OutlinedButton(
                            onClick = { previewControls = true },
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
            // Game Viewport + Full Upgraded Touch Controls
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
