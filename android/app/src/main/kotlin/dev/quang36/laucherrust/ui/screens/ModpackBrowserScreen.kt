package dev.quang36.laucherrust.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
    onInstallProject: (slug: String, projectType: String, loader: String) -> Unit
) {
    var query by remember { mutableStateOf("Fabulously Optimized") }
    var projectType by remember { mutableStateOf("modpack") }
    var loader by remember { mutableStateOf("fabric") }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Tìm Modpack / Mod / Shader trên Modrinth") },
            trailingIcon = {
                IconButton(onClick = { onSearch(query, projectType, loader) }) {
                    Icon(Icons.Rounded.Search, contentDescription = "Tìm")
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("modpack" to "Modpack", "mod" to "Mod", "shader" to "Shader").forEach { (id, label) ->
                FilterChip(
                    selected = projectType == id,
                    onClick = {
                        projectType = id
                        onSearch(query, projectType, loader)
                    },
                    label = { Text(label) }
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

        if (state.modrinthLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            items(state.modrinthHits, key = { it.projectId }) { hit ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = BorderStroke(1.dp, CardBorder),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(hit.title, fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text(
                            "Tác giả: ${hit.author} • ${hit.downloads} lượt tải • ${hit.projectType}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanAccent
                        )
                        Text(hit.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 2)
                        Text(
                            "Phiên bản hỗ trợ: ${hit.versions.takeLast(4).joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Button(
                                onClick = { onInstallProject(hit.slug, hit.projectType, loader) },
                                enabled = !state.progress.active,
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg)
                            ) {
                                Text(if (hit.projectType == "modpack") "Cài Modpack" else "Cài vào Instance")
                            }
                        }
                    }
                }
            }
        }
    }
}
