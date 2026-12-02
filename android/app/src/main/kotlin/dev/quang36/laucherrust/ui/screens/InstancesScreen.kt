package dev.quang36.laucherrust.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.quang36.laucherrust.ui.LauncherUiState
import dev.quang36.laucherrust.ui.theme.*

@Composable
fun InstancesScreen(
    state: LauncherUiState,
    onCreateInstance: (name: String, mcVersion: String, loader: String, loaderVersion: String) -> Unit,
    onSelectInstance: (String) -> Unit,
    onInstallVanilla: (String) -> Unit,
    onInstallFabric: (mcVersion: String) -> Unit,
    onToggleMod: (instanceId: String, filename: String) -> Unit,
    onDeletePack: (instanceId: String, subdir: String, filename: String) -> Unit
) {
    var showCreate by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("Survival Fabric 1.21.1") }
    var mcVersion by remember { mutableStateOf("1.21.1") }
    var loader by remember { mutableStateOf("fabric") }
    var contentTab by remember { mutableStateOf(0) } // 0 = Mods, 1 = Shaders, 2 = Resource Packs

    val selectedId = state.selectedInstanceId

    // Landscape Master-Detail Layout
    Row(
        modifier = Modifier.fillMaxSize().padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Left Pane: Instances & Creator
        Column(modifier = Modifier.weight(0.45f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Instances", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                Button(
                    onClick = { showCreate = !showCreate },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(if (showCreate) "Đóng" else "Tạo mới")
                }
            }

            if (showCreate) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                    border = BorderStroke(1.dp, CardBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("Tên Instance") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = mcVersion, onValueChange = { mcVersion = it }, label = { Text("MC Version") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            listOf("vanilla", "fabric", "forge", "neoforge").forEach { l ->
                                FilterChip(selected = loader == l, onClick = { loader = l }, label = { Text(l) })
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            Button(onClick = {
                                onCreateInstance(newName, mcVersion, loader, "")
                                showCreate = false
                            }) { Text("Lưu") }
                            OutlinedButton(onClick = { onInstallVanilla(mcVersion) }, enabled = !state.progress.active) {
                                Text("Tải Vanilla")
                            }
                            OutlinedButton(onClick = { onInstallFabric(mcVersion) }, enabled = !state.progress.active) {
                                Text("Cài Fabric")
                            }
                        }
                    }
                }
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                items(state.instances, key = { it.id }) { inst ->
                    val selected = inst.id == selectedId
                    Card(
                        onClick = { onSelectInstance(inst.id) },
                        colors = CardDefaults.cardColors(containerColor = if (selected) SurfaceElevated else SurfaceDark),
                        border = BorderStroke(1.dp, if (selected) EmeraldPrimary else CardBorder),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(inst.name, fontWeight = FontWeight.Bold, color = TextPrimary)
                            Text(
                                "MC ${inst.minecraftVersion} • ${inst.loader.uppercase()} ${inst.loaderVersion} • Java ${inst.javaMajorVersion}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) EmeraldPrimary else TextSecondary
                            )
                        }
                    }
                }
            }
        }

        // Right Pane: Mods, Shaders & Resource Packs for Selected Instance
        Column(modifier = Modifier.weight(0.55f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                FilterChip(
                    selected = contentTab == 0,
                    onClick = { contentTab = 0 },
                    label = { Text("Mods (${state.instanceMods.size})") }
                )
                FilterChip(
                    selected = contentTab == 1,
                    onClick = { contentTab = 1 },
                    label = { Text("Shaders (${state.instanceShaders.size})") }
                )
                FilterChip(
                    selected = contentTab == 2,
                    onClick = { contentTab = 2 },
                    label = { Text("Resource Packs (${state.instanceResourcePacks.size})") }
                )
            }

            if (selectedId == null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = BorderStroke(1.dp, CardBorder),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(modifier = Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                        Text("Hãy tạo hoặc chọn một Instance bên trái để quản lý Mod & Shader.", color = TextSecondary)
                    }
                }
            } else {
                val activeList = when (contentTab) {
                    1 -> state.instanceShaders
                    2 -> state.instanceResourcePacks
                    else -> state.instanceMods
                }
                val subdir = when (contentTab) {
                    1 -> "shaderpacks"
                    2 -> "resourcepacks"
                    else -> "mods"
                }

                if (activeList.isEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                        border = BorderStroke(1.dp, CardBorder),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(modifier = Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                            Text(
                                "Chưa có file nào trong $subdir/. Vào mục 'Pack/Shader' để cài 1 chạm!",
                                color = TextSecondary
                            )
                        }
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                        items(activeList, key = { it.filename }) { item ->
                            Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark), border = BorderStroke(1.dp, CardBorder)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.filename, color = TextPrimary, style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            "${(item.sizeBytes / 1024).coerceAtLeast(1)} KB",
                                            color = TextMuted,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                    if (contentTab == 0) {
                                        Switch(
                                            checked = item.enabled,
                                            onCheckedChange = { onToggleMod(selectedId, item.filename) }
                                        )
                                    }
                                    IconButton(onClick = { onDeletePack(selectedId, subdir, item.filename) }) {
                                        Icon(Icons.Rounded.Delete, contentDescription = "Xóa", tint = DangerRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
