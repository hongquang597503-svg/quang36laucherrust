package dev.quang36.laucherrust.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.quang36.laucherrust.BuildConfig
import dev.quang36.laucherrust.R
import dev.quang36.laucherrust.bridge.LaunchSpecDto
import dev.quang36.laucherrust.bridge.RustBridge
import dev.quang36.laucherrust.runtime.GameLaunchActivity
import dev.quang36.laucherrust.ui.screens.HomeScreen
import dev.quang36.laucherrust.ui.screens.InstancesScreen
import dev.quang36.laucherrust.ui.screens.ModpackBrowserScreen
import dev.quang36.laucherrust.ui.screens.SettingsScreen
import dev.quang36.laucherrust.ui.theme.*

class MainActivity : ComponentActivity() {
    private var vmRef: LauncherViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: LauncherViewModel = viewModel()
            vmRef = vm
            Quang36LauncherTheme {
                Quang36App(
                    vm = vm,
                    onOpenGameActivity = { specJson ->
                        val intent = Intent(this, GameLaunchActivity::class.java).apply {
                            putExtra(GameLaunchActivity.EXTRA_LAUNCH_SPEC_JSON, specJson)
                        }
                        startActivity(intent)
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vmRef?.refreshRuntimeStatus()
    }
}

private enum class NavTab(val label: String) {
    HOME("Trang chủ"),
    MODPACKS("Pack & Shader"),
    INSTANCES("Instances"),
    SETTINGS("Cài đặt")
}

@Composable
private fun Quang36App(
    vm: LauncherViewModel = viewModel(),
    onOpenGameActivity: (String) -> Unit
) {
    val state by vm.state.collectAsState()
    var activeTab by remember { mutableStateOf(NavTab.HOME) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.statusBanner, state.errorMessage) {
        val msg = state.errorMessage ?: state.statusBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            vm.clearMessages()
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Landscape Left Navigation Rail with Custom App Avatar
            NavigationRail(
                containerColor = SurfaceDark,
                header = {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 8.dp, bottom = 6.dp)
                    ) {
                        Surface(
                            color = ObsidianBg,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.6f)),
                            modifier = Modifier.size(46.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_launcher_foreground),
                                contentDescription = "quang36laucherrust icon",
                                modifier = Modifier.fillMaxSize().padding(3.dp)
                            )
                        }
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            color = CyanAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            ) {
                NavigationRailItem(
                    selected = activeTab == NavTab.HOME,
                    onClick = { activeTab = NavTab.HOME },
                    icon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                    label = { Text(NavTab.HOME.label, fontSize = 10.sp) }
                )
                NavigationRailItem(
                    selected = activeTab == NavTab.MODPACKS,
                    onClick = { activeTab = NavTab.MODPACKS },
                    icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                    label = { Text("Pack/Shader", fontSize = 10.sp) }
                )
                NavigationRailItem(
                    selected = activeTab == NavTab.INSTANCES,
                    onClick = { activeTab = NavTab.INSTANCES },
                    icon = { Icon(Icons.Rounded.Folder, contentDescription = null) },
                    label = { Text(NavTab.INSTANCES.label, fontSize = 10.sp) }
                )
                NavigationRailItem(
                    selected = activeTab == NavTab.SETTINGS,
                    onClick = { activeTab = NavTab.SETTINGS },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                    label = { Text(NavTab.SETTINGS.label, fontSize = 10.sp) }
                )
            }

            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                if (state.progress.active) {
                    Surface(color = SurfaceElevated) {
                        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    state.progress.message.ifEmpty { state.progress.stage },
                                    color = CyanAccent,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                                if (state.progress.total > 0) {
                                    Text(
                                        "${state.progress.completed}/${state.progress.total}",
                                        color = TextSecondary,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = {
                                    if (state.progress.total > 0) {
                                        state.progress.completed.toFloat() / state.progress.total
                                    } else 0f
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (activeTab) {
                        NavTab.HOME -> HomeScreen(
                            state = state,
                            onSelectChipPreset = { vm.detectHardwareProfile(it) },
                            onNavigateInstances = { activeTab = NavTab.INSTANCES },
                            onNavigateModpacks = { activeTab = NavTab.MODPACKS },
                            onNavigateSettings = { activeTab = NavTab.SETTINGS },
                            onLaunchClick = {
                                vm.prepareLaunchSpec { spec ->
                                    val raw = RustBridge.json.encodeToString(
                                        LaunchSpecDto.serializer(),
                                        spec
                                    )
                                    onOpenGameActivity(raw)
                                }
                            }
                        )
                        NavTab.MODPACKS -> ModpackBrowserScreen(
                            state = state,
                            onSearch = { q, t, l -> vm.searchModrinth(q, t, l) },
                            onInstallProject = { slug, ptype, ldr -> vm.installModrinthProject(slug, ptype, ldr) },
                            onInstallFullPack = { mc, shader -> vm.installFullPackAndShader(mc, shader) }
                        )
                        NavTab.INSTANCES -> InstancesScreen(
                            state = state,
                            onCreateInstance = { n, mc, l, lv -> vm.createInstance(n, mc, l, lv) },
                            onSelectInstance = { vm.selectInstance(it) },
                            onInstallVanilla = { vm.installVanilla(it) },
                            onInstallFabric = { mc -> vm.installFabricLoader(mc) },
                            onToggleMod = { instId, file -> vm.toggleMod(instId, file) },
                            onDeletePack = { instId, sub, file -> vm.deletePackFile(instId, sub, file) }
                        )
                        NavTab.SETTINGS -> SettingsScreen(
                            state = state,
                            onUpdateOfflineUser = { vm.updateOfflineUsername(it) },
                            onDownloadJre = { kind -> vm.installOpenJdkArm64(kind) },
                            onImportRuntimeUri = { uri -> vm.importRuntimeUri(uri) }
                        )
                    }
                }
            }
        }
    }
}
