package dev.quang36.laucherrust.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.quang36.laucherrust.ui.LauncherUiState
import dev.quang36.laucherrust.ui.theme.*

@Composable
fun SettingsScreen(
    state: LauncherUiState,
    onUpdateOfflineUser: (String) -> Unit,
    onDownloadJre: (String) -> Unit,
    onImportRuntimeUri: (Uri) -> Unit
) {
    var username by remember(state.account?.username) {
        mutableStateOf(state.account?.username ?: "Quang36Player")
    }

    val safPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportRuntimeUri(uri)
        }
    }

    // Landscape 2-column settings layout
    Row(
        modifier = Modifier.fillMaxSize().padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Left Column: Account & Runtime Setup
        Column(
            modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = BorderStroke(1.dp, CardBorder),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Quản lý Runtime ARM64 (Đã tích hợp Native Bridge)", fontWeight = FontWeight.Bold, color = EmeraldPrimary)
                    val jreLabel = if (state.runtimeStatus.hasJre) {
                        val verText = if (state.runtimeStatus.jreMajorVersion > 0) "JRE ${state.runtimeStatus.jreMajorVersion}" else "JRE ARM64"
                        "Đã cài ($verText) ✓"
                    } else {
                        "Chưa cài (Tải trực tiếp bên dưới)"
                    }
                    Text(
                        "• OpenJDK ARM64: $jreLabel\n" +
                        "• Native Bridge + Turnip/MobileGlues/GL4ES: ${if (state.runtimeStatus.hasNativeBridge) "Tích hợp sẵn trong APK ✓" else "Chưa có"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        Button(
                            onClick = { onDownloadJre("jre21") },
                            enabled = !state.progress.active,
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg)
                        ) {
                            Text("Tải JRE 21 (~28MB)")
                        }
                        Button(
                            onClick = { onDownloadJre("jre17") },
                            enabled = !state.progress.active
                        ) {
                            Text("Tải JRE 17 (~26MB)")
                        }
                        OutlinedButton(
                            onClick = { onDownloadJre("jre8") },
                            enabled = !state.progress.active
                        ) {
                            Text("Tải JRE 8 (~28MB)")
                        }
                    }
                    OutlinedButton(
                        onClick = { safPicker.launch(arrayOf("*/*")) },
                        enabled = !state.progress.active,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Nhập gói Runtime / Bridge (.tar.xz hoặc .zip)")
                    }
                    Text(
                        "OpenJDK Android ARM64 (có sẵn libjvm.so) được tải từ AngelAuraMC/angelauramc-openjdk-build và giải nén trực tiếp vào bộ nhớ riêng của app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = BorderStroke(1.dp, CardBorder),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Tài khoản (Offline / Microsoft)", fontWeight = FontWeight.Bold, color = TextPrimary)
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Tên người chơi (Offline / LAN)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(onClick = { onUpdateOfflineUser(username) }) {
                        Text("Lưu tài khoản Offline")
                    }
                }
            }
        }

        // Right Column: Chip Strategy & Generated JVM Flags
        Column(
            modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = BorderStroke(1.dp, CardBorder),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Tối ưu hóa Chip Snapdragon & Dimensity", fontWeight = FontWeight.Bold, color = CyanAccent)
                    Text(
                        "• Snapdragon (Adreno 6xx/7xx): Tự kích hoạt Mesa Turnip + Zink (GL 4.6) giúp tương thích Iris Shaders & Sodium.\n" +
                        "• Dimensity (Mali / Immortalis): Khóa không nạp Turnip để tránh crash, chuyển sang MobileGlues / GL4ES / System Vulkan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            state.profile?.let { prof ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = BorderStroke(1.dp, CardBorder),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Cờ JVM Rust tự sinh (${prof.chipDisplayName})", fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text(prof.jvmFlags.joinToString("\n"), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
            }
        }
    }
}
