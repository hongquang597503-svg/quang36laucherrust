package dev.quang36.laucherrust.runtime

import android.os.Bundle
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.quang36.laucherrust.bridge.LaunchSpecDto
import dev.quang36.laucherrust.bridge.RustBridge
import dev.quang36.laucherrust.ui.theme.*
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
        val runtimeStatus = RuntimeManager.inspectRuntime(dataDir)

        setContent {
            Quang36LauncherTheme {
                GameViewportScreen(
                    spec = spec,
                    runtimeStatus = runtimeStatus,
                    onFinish = { finish() }
                )
            }
        }
    }
}

@Composable
private fun GameViewportScreen(
    spec: LaunchSpecDto?,
    runtimeStatus: RuntimeStatus,
    onFinish: () -> Unit
) {
    var lastInput by remember { mutableStateOf("None") }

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

        if (!runtimeStatus.readyForJvmLaunch) {
            Surface(
                color = SurfaceDark.copy(alpha = 0.92f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .fillMaxWidth(0.82f)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Rust LaunchSpec đã sẵn sàng — Chờ gói JRE & Native Renderer",
                        color = EmeraldPrimary,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        "Để thực thi file .jar của Minecraft Java Edition & modpack trên thiết bị ARM64, cần đặt gói OpenJDK ARM64 (libjvm.so) và thư viện cầu nối LWJGL/renderer (Turnip/Zink/MobileGlues/GL4ES) vào:\n• ${runtimeStatus.jrePath}\n• ${runtimeStatus.nativeBridgePath}",
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (spec != null) {
                        Text(
                            "Renderer đã chọn: ${spec.renderer} (Turnip=${spec.useCustomTurnipDriver}) | Java ${spec.javaMajorVersion}\nEnv: ${spec.envVars}\nLast control input: $lastInput",
                            color = CyanAccent,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Button(onClick = onFinish) {
                        Text("Quay lại Launcher")
                    }
                }
            }
        }

        ControlsOverlay(
            onKeyEvent = { lastInput = it },
            onExitGame = onFinish
        )
    }
}
