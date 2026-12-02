package dev.quang36.laucherrust.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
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
    onToggleMod: (instanceId: String, filename: String) -> Unit
) {
    var showCreate by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("Survival Fabric 1.21.1") }
    var mcVersion by remember { mutableStateOf("1.21.1") }
    var loader by remember { mutableStateOf("fabric") }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Quản lý Instance & Mod", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
            Button(
                onClick = { showCreate = !showCreate },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Tạo mới")
            }
        }

        if (showCreate) {
            Card(colors = CardDefaults.cardColors(containerColor = SurfaceElevated), border = BorderStroke(1.dp, CardBorder)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("Tên Instance") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = mcVersion, onValueChange = { mcVersion = it }, label = { Text("Minecraft Version") }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("vanilla", "fabric", "forge", "neoforge").forEach { l ->
                            FilterChip(selected = loader == l, onClick = { loader = l }, label = { Text(l) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            onCreateInstance(newName, mcVersion, loader, "")
                            showCreate = false
                        }) { Text("Lưu Instance") }
                        OutlinedButton(onClick = { onInstallVanilla(mcVersion) }) {
                            Text("Tải Vanilla $mcVersion")
                        }
                    }
                }
            }
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
            items(state.instances, key = { it.id }) { inst ->
                val selected = inst.id == state.selectedInstanceId
                Card(
                    onClick = { onSelectInstance(inst.id) },
                    colors = CardDefaults.cardColors(containerColor = if (selected) SurfaceElevated else SurfaceDark),
                    border = BorderStroke(1.dp, if (selected) EmeraldPrimary else CardBorder),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(inst.name, fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text(
                            "MC ${inst.minecraftVersion} • ${inst.loader.uppercase()} • Java ${inst.javaMajorVersion}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (selected) EmeraldPrimary else TextSecondary
                        )
                    }
                }
            }

            val selectedId = state.selectedInstanceId
            if (selectedId != null && state.instanceMods.isNotEmpty()) {
                item {
                    Text(
                        "Danh sách Mod trong Instance (${state.instanceMods.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = CyanAccent,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                items(state.instanceMods, key = { it.filename }) { mod ->
                    Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark), border = BorderStroke(1.dp, CardBorder)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(mod.filename, color = TextPrimary, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            Switch(
                                checked = mod.enabled,
                                onCheckedChange = { onToggleMod(selectedId, mod.filename) }
                            )
                        }
                    }
                }
            }
        }
    }
}
