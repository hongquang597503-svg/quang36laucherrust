package dev.quang36.laucherrust.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.quang36.laucherrust.bridge.RustBridge
import dev.quang36.laucherrust.runtime.GameLaunchActivity
import dev.quang36.laucherrust.ui.screens.HomeScreen
import dev.quang36.laucherrust.ui.screens.InstancesScreen
import dev.quang36.laucherrust.ui.screens.ModpackBrowserScreen
import dev.quang36.laucherrust.ui.screens.SettingsScreen
import dev.quang36.laucherrust.ui.theme.ObsidianBg
import dev.quang36.laucherrust.ui.theme.Quang36LauncherTheme
import dev.quang36.laucherrust.ui.theme.SurfaceDark

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            Quang36LauncherTheme {
                Quang36App(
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
}

private enum class NavTab(val label: String) {
    HOME("Trang chủ"),
    MODPACKS("Modpacks"),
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
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar(containerColor = SurfaceDark) {
                NavigationBarItem(
                    selected = activeTab == NavTab.HOME,
                    onClick = { activeTab = NavTab.HOME },
                    icon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                    label = { Text(NavTab.HOME.label) }
                )
                NavigationBarItem(
                    selected = activeTab == NavTab.MODPACKS,
                    onClick = { activeTab = NavTab.MODPACKS },
                    icon = { Icon(Icons.Rounded.Extension, contentDescription = null) },
                    label = { Text(NavTab.MODPACKS.label) }
                )
                NavigationBarItem(
                    selected = activeTab == NavTab.INSTANCES,
                    onClick = { activeTab = NavTab.INSTANCES },
                    icon = { Icon(Icons.Rounded.Folder, contentDescription = null) },
                    label = { Text(NavTab.INSTANCES.label) }
                )
                NavigationBarItem(
                    selected = activeTab == NavTab.SETTINGS,
                    onClick = { activeTab = NavTab.SETTINGS },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                    label = { Text(NavTab.SETTINGS.label) }
                )
            }
        }
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding)) {
            if (state.progress.active) {
                LinearProgressIndicator(
                    progress = {
                        if (state.progress.total > 0) {
                            state.progress.completed.toFloat() / state.progress.total
                        } else 0f
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                when (activeTab) {
                    NavTab.HOME -> HomeScreen(
                        state = state,
                        onSelectChipPreset = { vm.detectHardwareProfile(it) },
                        onNavigateInstances = { activeTab = NavTab.INSTANCES },
                        onNavigateModpacks = { activeTab = NavTab.MODPACKS },
                        onLaunchClick = {
                            vm.prepareLaunchSpec { spec ->
                                val raw = RustBridge.json.encodeToString(
                                    dev.quang36.laucherrust.bridge.LaunchSpecDto.serializer(),
                                    spec
                                )
                                onOpenGameActivity(raw)
                            }
                        }
                    )
                    NavTab.MODPACKS -> ModpackBrowserScreen(
                        state = state,
                        onSearch = { q, t, l -> vm.searchModrinth(q, t, l) },
                        onInstallProject = { slug, ptype, ldr -> vm.installModrinthProject(slug, ptype, ldr) }
                    )
                    NavTab.INSTANCES -> InstancesScreen(
                        state = state,
                        onCreateInstance = { n, mc, l, lv -> vm.createInstance(n, mc, l, lv) },
                        onSelectInstance = { vm.selectInstance(it) },
                        onInstallVanilla = { vm.installVanilla(it) },
                        onToggleMod = { instId, file -> vm.toggleMod(instId, file) }
                    )
                    NavTab.SETTINGS -> SettingsScreen(
                        state = state,
                        onUpdateOfflineUser = { vm.updateOfflineUsername(it) }
                    )
                }
            }
        }
    }
}
