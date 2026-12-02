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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.quang36.laucherrust.ui.LauncherUiState
import dev.quang36.laucherrust.ui.theme.*

@Composable
fun ModpackBrowserScreen(
    state: LauncherUiState,
    onSearch: (query: String, projectType: String, loader: String) -> Unit,
    onInstallProject: (slug: String, projectType: String, loader: String) -> Unit,
    onInstallFullPack: (mcVersion: String, shaderSlug: String) -> Unit
) {
    var query by remember { mutableStateOf("Fabulously Optimized") }
    var projectType by remember { mutableStateOf("modpack") }
    var loader by remember { mutableStateOf("fabric") }

    var packMcVersion by remember { mutableStateOf("1.21.1") }
    var selectedShader by remember { mutableStateOf("complementary-reimagined") }

    // Landscape 2-column layout: Left = Quick Full Pack + Search Controls, Right = Modrinth Results
    Row(
        modifier = Modifier.fillMaxSize().padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(0.45f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1-Tap Full Pack Mod + Shader Card
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.55f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(18.dp))
                        Text("1-Chạm Full Pack Mod & Shader", fontWeight = FontWeight.Bold, color = TextPrimary)
                    }
                    Text(
                        "Tự cài Fabric Loader + Sodium + Lithium + FerriteCore + ImmediatelyFast + EntityCulling + Iris + Shader.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("1.21.1", "1.20.1").forEach { ver ->
                            FilterChip(
                                selected = packMcVersion == ver,
                                onClick = { packMcVersion = ver },
                                label = { Text("MC $ver") }
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        listOf(
                            "complementary-reimagined" to "Complementary",
                            "bsl-shaders" to "BSL",
                            "photon-shader" to "Photon"
                        ).forEach { (slug, label) ->
                            FilterChip(
                                selected = selectedShader == slug,
                                onClick = { selectedShader = slug },
                                label = { Text(label) }
                            )
                        }
                    }
                    Button(
                        onClick = { onInstallFullPack(packMcVersion, selectedShader) },
                        enabled = !state.progress.active,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg)
                    ) {
                        Text("Cài Full Pack + Shader", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Search & Filter Card
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = BorderStroke(1.dp, CardBorder),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Tìm trên Modrinth") },
                        trailingIcon = {
                            IconButton(onClick = { onSearch(query, projectType, loader) }) {
                                Icon(Icons.Rounded.Search, contentDescription = "Tìm")
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        listOf(
                            "modpack" to "Pack",
                            "mod" to "Mod",
                            "shader" to "Shader",
                            "resourcepack" to "RP"
                        ).forEach { (id, label) ->
                            FilterChip(
                                selected = projectType == id,
                                onClick = {
                                    projectType = id
                                    val defaultQ = when (id) {
                                        "shader" -> "Complementary"
                                        "resourcepack" -> "Faithful"
                                        "mod" -> "Sodium"
                                        else -> "Fabulously Optimized"
                                    }
                                    query = defaultQ
                                    onSearch(defaultQ, projectType, loader)
                                },
                                label = { Text(label) }
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        listOf("fabric", "forge", "neoforge", "any").forEach { l ->
                            FilterChip(
                                selected = loader == l,
                                onClick = {
                                    loader = l
                                    onSearch(query, projectType, loader)
                                },
                                label = { Text(l.uppercase()) }
                            )
                        }
                    }
                }
            }
        }

        // Right Column: Modrinth Search Results
        Column(modifier = Modifier.weight(0.55f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.modrinthLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                items(state.modrinthHits, key = { it.projectId }) { hit ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                        border = BorderStroke(1.dp, CardBorder),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(hit.title, fontWeight = FontWeight.Bold, color = TextPrimary)
                                    Text(
                                        "${hit.author} • ${hit.downloads} lượt tải • ${hit.projectType}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CyanAccent
                                    )
                                }
                                Button(
                                    onClick = { onInstallProject(hit.slug, hit.projectType, loader) },
                                    enabled = !state.progress.active,
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg)
                                ) {
                                    Text(if (hit.projectType == "modpack") "Cài Pack" else "Cài")
                                }
                            }
                            Text(hit.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 2)
                        }
                    }
                }
            }
        }
    }
}
