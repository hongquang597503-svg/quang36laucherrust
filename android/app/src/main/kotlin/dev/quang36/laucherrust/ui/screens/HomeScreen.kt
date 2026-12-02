package dev.quang36.laucherrust.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.quang36.laucherrust.ui.LauncherUiState
import dev.quang36.laucherrust.ui.theme.*

@Composable
fun HomeScreen(
    state: LauncherUiState,
    onSelectChipPreset: (String?) -> Unit,
    onNavigateInstances: () -> Unit,
    onNavigateModpacks: () -> Unit,
    onLaunchClick: () -> Unit
) {
    val activeInstance = state.instances.firstOrNull { it.id == state.selectedInstanceId }
    val profile = state.profile

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
            border = BorderStroke(1.dp, CardBorder),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.RocketLaunch, contentDescription = null, tint = EmeraldPrimary)
                    Text(
                        text = "quang36laucherrust",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
                Text(
                    text = "Lõi Rust đa luồng • Dark UI • Tối ưu hóa riêng cho Snapdragon & Dimensity",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = {},
                        label = { Text(state.account?.username ?: "Chưa đăng nhập") }
                    )
                    AssistChip(
                        onClick = {},
                        label = {
                            Text(if (state.runtimeStatus.readyForJvmLaunch) "JRE ARM64 Sẵn sàng" else "Chưa cài JRE/Native")
                        }
                    )
                }
            }
        }

        // Chip Auto-Optimization Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
            border = BorderStroke(1.dp, CardBorder),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Memory, contentDescription = null, tint = CyanAccent)
                        Text("Tối ưu phần cứng (Rust Core)", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }
                    if (profile != null) {
                        val badgeColor = when (profile.chipVendor) {
                            "snapdragon" -> SnapdragonAmber
                            "media_tek_dimensity" -> DimensityViolet
                            else -> CyanAccent
                        }
                        val badgeLabel = when (profile.chipVendor) {
                            "snapdragon" -> "SNAPDRAGON"
                            "media_tek_dimensity" -> "DIMENSITY"
                            "exynos" -> "EXYNOS"
                            "google_tensor" -> "TENSOR"
                            else -> "ARM64"
                        }
                        Surface(color = badgeColor.copy(alpha = 0.16f), shape = RoundedCornerShape(8.dp)) {
                            Text(
                                text = badgeLabel,
                                color = badgeColor,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (profile != null) {
                    Text(profile.chipDisplayName, color = TextPrimary, fontWeight = FontWeight.Medium)
                    val rendererLabel = when (profile.recommendedRenderer) {
                        "turnip_zink" -> "Turnip + Zink (Adreno Vulkan)"
                        "mobile_glues" -> "MobileGlues (GLES3)"
                        "gl4es" -> "GL4ES (Compatibility)"
                        "angle" -> "ANGLE (GLES)"
                        "system_vulkan_zink" -> "System Vulkan + Zink"
                        else -> profile.recommendedRenderer
                    }
                    Text(
                        "Renderer đề xuất: $rendererLabel  •  Heap: ${profile.recommendedXmxMb} MB",
                        color = EmeraldPrimary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(profile.driverStrategyNote, color = TextSecondary, style = MaterialTheme.typography.bodySmall)

                    profile.warnings.forEach { warn ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Rounded.Warning, contentDescription = null, tint = SnapdragonAmber, modifier = Modifier.size(16.dp))
                            Text(warn, color = SnapdragonAmber, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.simulatedChip == null,
                        onClick = { onSelectChipPreset(null) },
                        label = { Text("Máy thật") }
                    )
                    FilterChip(
                        selected = state.simulatedChip == "snapdragon",
                        onClick = { onSelectChipPreset("snapdragon") },
                        label = { Text("Test SD 8 Gen 3") }
                    )
                    FilterChip(
                        selected = state.simulatedChip == "dimensity",
                        onClick = { onSelectChipPreset("dimensity") },
                        label = { Text("Test Dimensity 9300") }
                    )
                }
            }
        }

        // Active Instance & Play CTA
        Card(
            colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
            border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.45f)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Instance đang chọn", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                if (activeInstance != null) {
                    Text(activeInstance.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text(
                        "Minecraft ${activeInstance.minecraftVersion} • ${activeInstance.loader.uppercase()} • Java ${activeInstance.javaMajorVersion}",
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    Text("Chưa có Instance nào", color = TextPrimary, fontWeight = FontWeight.Medium)
                    Text("Hãy tạo Instance mới hoặc cài Modpack từ Modrinth.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onNavigateModpacks, modifier = Modifier.weight(1f)) {
                        Text("Tìm Modpack")
                    }
                    OutlinedButton(onClick = onNavigateInstances, modifier = Modifier.weight(1f)) {
                        Text("Quản lý")
                    }
                }

                Button(
                    onClick = onLaunchClick,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("CHƠI NGAY (RUST LAUNCH)", fontWeight = FontWeight.Bold)
                }
            }
        }

        if (state.progress.active) {
            Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark), border = BorderStroke(1.dp, CardBorder)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${state.progress.stage}: ${state.progress.completed}/${state.progress.total}", color = CyanAccent)
                    LinearProgressIndicator(
                        progress = {
                            if (state.progress.total > 0) state.progress.completed.toFloat() / state.progress.total else 0f
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(state.progress.message, color = TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
            }
        }
    }
}
