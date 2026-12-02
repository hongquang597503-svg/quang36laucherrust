package dev.quang36.laucherrust.ui.screens

import androidx.compose.foundation.BorderStroke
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
    onUpdateOfflineUser: (String) -> Unit
) {
    var username by remember(state.account?.username) {
        mutableStateOf(state.account?.username ?: "Quang36Player")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
            border = BorderStroke(1.dp, CardBorder),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                Text(
                    "Lưu ý: Để vào server bản quyền (Hypixel, Realms), cần đăng nhập Microsoft OAuth Device Code (được hỗ trợ sẵn trong launcher-core/src/auth.rs với Azure Client ID của dự án).",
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
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Trạng thái Runtime & Renderer Native", fontWeight = FontWeight.Bold, color = TextPrimary)
                Text(
                    "• OpenJDK ARM64: ${if (state.runtimeStatus.hasJre) "Đã tìm thấy" else "Chưa cài (cần gói JRE ARM64)"}\n" +
                    "• Cầu nối LWJGL/Pojav Native: ${if (state.runtimeStatus.hasNativeBridge) "Đã sẵn sàng" else "Chưa nạp thư viện runtime"}\n" +
                    "• Thư mục dữ liệu: ${state.dataDir}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Text(
                    "Giải thích tối ưu chip:\n" +
                    "• Snapdragon (Adreno 6xx/7xx): Tự kích hoạt Turnip Vulkan + Zink để tương thích shader & Sodium.\n" +
                    "• Dimensity (Mali / Immortalis): Không nạp Turnip; tự dùng MobileGlues / GL4ES / System Vulkan phù hợp phần cứng ARM Mali.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CyanAccent
                )
            }
        }

        state.profile?.let { prof ->
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = BorderStroke(1.dp, CardBorder),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Cờ JVM Rust tự sinh", fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text(prof.jvmFlags.joinToString("\n"), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
        }
    }
}
