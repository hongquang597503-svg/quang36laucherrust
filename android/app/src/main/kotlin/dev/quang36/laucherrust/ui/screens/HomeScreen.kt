package dev.quang36.laucherrust.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.quang36.laucherrust.BuildConfig
import dev.quang36.laucherrust.R
import dev.quang36.laucherrust.ui.LauncherUiState
import dev.quang36.laucherrust.ui.theme.*

@Composable
fun HomeScreen(
    state: LauncherUiState,
    onSelectChipPreset: (String?) -> Unit,
    onNavigateInstances: () -> Unit,
    onNavigateModpacks: () -> Unit,
    onNavigateSettings: () -> Unit,
    onLaunchClick: () -> Unit
) {
    val activeInstance = state.instances.firstOrNull { it.id == state.selectedInstanceId }
    val profile = state.profile

    // Landscape 2-column layout
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Left Column: Brand + Hardware Auto-Optimization
        Column(
            modifier = Modifier
                .weight(1.05f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = BorderStroke(1.dp, CardBorder),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        color = ObsidianBg,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.5f)),
                        modifier = Modifier.size(52.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_launcher_foreground),
                            contentDescription = "Avatar",
                            modifier = Modifier.fillMaxSize().padding(4.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "quang36laucherrust v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Lõi Rust đa luồng • Màn ngang • Full Pack Mod & Shader",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = BorderStroke(1.dp, CardBorder),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Memory, contentDescription = null, tint = CyanAccent)
                            Text("Tối ưu Chip (Rust Core)", fontWeight = FontWeight.SemiBold, color = TextPrimary)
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
                            "Renderer: $rendererLabel • Heap: ${profile.recommendedXmxMb} MB",
                            color = EmeraldPrimary,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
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

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        FilterChip(
                            selected = state.simulatedChip == null,
                            onClick = { onSelectChipPreset(null) },
                            label = { Text("Máy thật") }
                        )
                        FilterChip(
                            selected = state.simulatedChip == "snapdragon",
                            onClick = { onSelectChipPreset("snapdragon") },
                            label = { Text("SD 8 Gen 3") }
                        )
                        FilterChip(
                            selected = state.simulatedChip == "dimensity",
                            onClick = { onSelectChipPreset("dimensity") },
                            label = { Text("Dimensity 9300") }
                        )
                    }
                }
            }
        }

        // Right Column: Active Instance, Runtime Status & Launch
        Column(
            modifier = Modifier
                .weight(0.95f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = BorderStroke(1.dp, CardBorder),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Tài khoản & Runtime ARM64", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        AssistChip(onClick = onNavigateSettings, label = { Text(state.account?.username ?: "Quang36Player") })
                        AssistChip(
                            onClick = onNavigateSettings,
                            label = {
                                val txt = if (state.runtimeStatus.hasJre) {
                                    if (state.runtimeStatus.jreMajorVersion > 0) "JRE ${state.runtimeStatus.jreMajorVersion}: OK" else "OpenJDK: OK"
                                } else "Chưa có JRE"
                                Text(txt)
                            }
                        )
                        AssistChip(
                            onClick = onNavigateSettings,
                            label = { Text(if (state.runtimeStatus.hasNativeBridge) "Bridge: OK" else "Thiếu Bridge") }
                        )
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Instance đang chọn", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    if (activeInstance != null) {
                        Text(activeInstance.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text(
                            "MC ${activeInstance.minecraftVersion} • ${activeInstance.loader.uppercase()} • Java ${activeInstance.javaMajorVersion}",
                            color = CyanAccent,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "Đã cài: ${state.instanceMods.size} mods • ${state.instanceShaders.size} shaders • ${state.instanceResourcePacks.size} resource packs",
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        Text("Chưa có Instance nào", color = TextPrimary, fontWeight = FontWeight.Medium)
                        Text("Vào mục Pack/Shader để cài nhanh Full Pack + Shader hoặc tự tạo ở mục Instances.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onNavigateModpacks, modifier = Modifier.weight(1f)) {
                            Text("Full Pack & Shader")
                        }
                        OutlinedButton(onClick = onNavigateInstances, modifier = Modifier.weight(1f)) {
                            Text("Instances")
                        }
                    }

                    Button(
                        onClick = onLaunchClick,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("CHƠI NGAY (RUST LAUNCH)", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
