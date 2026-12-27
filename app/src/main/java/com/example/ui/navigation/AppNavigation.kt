package com.example.ui.navigation

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.VoiceStickerApp
import com.example.di.AppContainer
import com.example.feature.audio.AudioLibraryScreen
import com.example.feature.audio.AudioLibraryViewModel
import com.example.feature.editor.EditorScreen
import com.example.feature.editor.EditorViewModel
import com.example.feature.export.ExportScreen
import com.example.feature.export.ExportViewModel
import com.example.feature.home.HomeScreen
import com.example.feature.home.HomeViewModel
import com.example.feature.packs.PackDetailScreen
import com.example.feature.packs.PacksScreen
import com.example.feature.packs.PacksViewModel
import com.example.feature.settings.SettingsScreen
import com.example.feature.settings.SettingsViewModel
import com.example.feature.stickers.MyStickersScreen
import com.example.feature.stickers.MyStickersViewModel

object Routes {
    const val HOME = "home"
    const val LIBRARY = "library"
    const val PACKS = "packs"
    const val EXPORT = "export"
    const val AUDIO = "audio"
    const val SETTINGS = "settings"
    const val EDITOR = "editor?stickerId={stickerId}&audioClipId={audioClipId}"
    const val PACK_DETAIL = "pack_detail/{packId}"
    const val EXPORT_PACK = "export_pack/{packId}"

    fun editor(stickerId: String? = null, audioClipId: String? = null): String {
        return "editor?stickerId=${stickerId.orEmpty()}&audioClipId=${audioClipId.orEmpty()}"
    }

    fun packDetail(packId: String): String = "pack_detail/$packId"
    fun exportPack(packId: String): String = "export_pack/$packId"
}

private data class NavTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val primaryTabs = listOf(
    NavTab(Routes.HOME, "Studio", Icons.Rounded.Home, Icons.Outlined.Home),
    NavTab(Routes.LIBRARY, "Stickers", Icons.Rounded.GridView, Icons.Outlined.GridView),
    NavTab(Routes.PACKS, "Packs", Icons.Rounded.Inventory2, Icons.Outlined.Inventory2),
    NavTab(Routes.EXPORT, "Export", Icons.Rounded.Share, Icons.Outlined.Share)
)

@Composable
fun VoiceStickerNavApp(container: AppContainer) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showChrome = currentRoute in primaryTabs.map { it.route }

    val settings by container.settingsStore.settingsFlow.collectAsStateWithLifecycle(
        initialValue = com.example.data.preferences.StudioSettings()
    )
    val scope = rememberCoroutineScope()

    val appContext = LocalContext.current.applicationContext as VoiceStickerApp
    val packsVm: PacksViewModel = viewModel(
        factory = simpleFactory {
            PacksViewModel(
                container.packRepository,
                container.stickerRepository,
                container.settingsStore,
                container.packBackupManager
            )
        }
    )

    fun navigateTab(route: String) {
        navController.navigate(route) {
            popUpTo(Routes.HOME) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        val navHostContent: @Composable (Modifier) -> Unit = { mod ->
            NavHost(
                navController = navController,
                startDestination = Routes.HOME,
                modifier = mod
            ) {
                composable(Routes.HOME) {
                    val vm: HomeViewModel = viewModel(
                        factory = simpleFactory {
                            HomeViewModel(
                                container.stickerRepository,
                                container.packRepository,
                                container.audioRepository
                            )
                        }
                    )
                    HomeScreen(
                        viewModel = vm,
                        onCreateSticker = { navController.navigate(Routes.editor()) },
                        onOpenSticker = { id -> navController.navigate(Routes.editor(stickerId = id)) },
                        onNavigateLibrary = { navigateTab(Routes.LIBRARY) },
                        onNavigatePacks = { navigateTab(Routes.PACKS) },
                        onNavigateAudio = { navController.navigate(Routes.AUDIO) },
                        onNavigateExport = { navigateTab(Routes.EXPORT) },
                        onNavigateSettings = { navController.navigate(Routes.SETTINGS) }
                    )
                }

                composable(Routes.LIBRARY) {
                    val vm: MyStickersViewModel = viewModel(
                        factory = simpleFactory {
                            MyStickersViewModel(
                                container.stickerRepository,
                                container.packRepository,
                                container.audioDecoder,
                                container.exportManager
                            )
                        }
                    )
                    MyStickersScreen(
                        viewModel = vm,
                        previewVolume = settings.previewVolume,
                        onCreateNew = { navController.navigate(Routes.editor()) },
                        onEditSticker = { id -> navController.navigate(Routes.editor(stickerId = id)) },
                        onExportPack = { packId -> navController.navigate(Routes.exportPack(packId)) }
                    )
                }

                composable(Routes.PACKS) {
                    PacksScreen(
                        viewModel = packsVm,
                        onOpenPack = { id -> navController.navigate(Routes.packDetail(id)) },
                        onExportPack = { id -> navController.navigate(Routes.exportPack(id)) }
                    )
                }

                composable(
                    route = Routes.PACK_DETAIL,
                    arguments = listOf(navArgument("packId") { type = NavType.StringType })
                ) { entry ->
                    val packId = entry.arguments?.getString("packId").orEmpty()
                    PackDetailScreen(
                        packId = packId,
                        viewModel = packsVm,
                        onExportPack = { id -> navController.navigate(Routes.exportPack(id)) },
                        onEditSticker = { sId -> navController.navigate(Routes.editor(stickerId = sId)) },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(Routes.EXPORT) {
                    val vm: ExportViewModel = viewModel(
                        factory = simpleFactory {
                            ExportViewModel(
                                appContext,
                                container.packRepository,
                                container.stickerRepository,
                                container.exportManager,
                                container.settingsStore
                            )
                        }
                    )
                    ExportScreen(
                        viewModel = vm,
                        onOpenPack = { packId -> navController.navigate(Routes.packDetail(packId)) }
                    )
                }

                composable(
                    route = Routes.EXPORT_PACK,
                    arguments = listOf(navArgument("packId") { type = NavType.StringType })
                ) { entry ->
                    val packId = entry.arguments?.getString("packId")
                    val vm: ExportViewModel = viewModel(
                        factory = simpleFactory {
                            ExportViewModel(
                                appContext,
                                container.packRepository,
                                container.stickerRepository,
                                container.exportManager,
                                container.settingsStore
                            )
                        }
                    )
                    ExportScreen(
                        viewModel = vm,
                        initialPackId = packId,
                        onOpenPack = { id -> navController.navigate(Routes.packDetail(id)) },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(Routes.AUDIO) {
                    val vm: AudioLibraryViewModel = viewModel(
                        factory = simpleFactory {
                            AudioLibraryViewModel(
                                container.audioRepository,
                                container.audioDecoder,
                                container.storageManager
                            )
                        }
                    )
                    AudioLibraryScreen(
                        viewModel = vm,
                        previewVolume = settings.previewVolume,
                        onCreateStickerWithAudio = { clipId ->
                            navController.navigate(Routes.editor(audioClipId = clipId))
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(Routes.SETTINGS) {
                    val vm: SettingsViewModel = viewModel(
                        factory = simpleFactory {
                            SettingsViewModel(
                                container.settingsStore,
                                container.storageManager,
                                container.packBackupManager
                            )
                        }
                    )
                    SettingsScreen(
                        viewModel = vm,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = Routes.EDITOR,
                    arguments = listOf(
                        navArgument("stickerId") { type = NavType.StringType; defaultValue = "" },
                        navArgument("audioClipId") { type = NavType.StringType; defaultValue = "" }
                    )
                ) { entry ->
                    val stickerId = entry.arguments?.getString("stickerId")?.ifBlank { null }
                    val audioClipId = entry.arguments?.getString("audioClipId")?.ifBlank { null }
                    val vm: EditorViewModel = viewModel(
                        factory = simpleFactory {
                            EditorViewModel(
                                appContext,
                                container.stickerRepository,
                                container.packRepository,
                                container.audioRepository,
                                container.audioDecoder,
                                container.storageManager,
                                container.settingsStore,
                                container.speechTranscriber
                            )
                        }
                    )
                    EditorScreen(
                        viewModel = vm,
                        storage = container.storageManager,
                        stickerId = stickerId,
                        audioClipId = audioClipId,
                        previewVolume = settings.previewVolume,
                        themeMode = settings.themeMode,
                        themePalette = settings.themePalette,
                        workspaceWavePattern = settings.workspaceWavePattern,
                        onThemeModeChange = { mode -> scope.launch { container.settingsStore.setThemeMode(mode) } },
                        onThemePaletteChange = { palette -> scope.launch { container.settingsStore.setThemePalette(palette) } },
                        onWavePatternChange = { pattern -> scope.launch { container.settingsStore.setWorkspaceWavePattern(pattern) } },
                        onSavedAndDone = { navController.popBackStack() },
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }

        if (useRail && showChrome) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    primaryTabs.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTab(tab.route) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label
                                )
                            },
                            label = { Text(tab.label) }
                        )
                    }
                }
                navHostContent(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (showChrome) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            primaryTabs.forEach { tab ->
                                val selected = currentRoute == tab.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTab(tab.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                    )
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                navHostContent(Modifier.fillMaxSize().padding(innerPadding))
            }
        }
    }
}

@Suppress("UNCHECKED_CAST")
private fun <T : ViewModel> simpleFactory(creator: () -> T): ViewModelProvider.Factory {
    return object : ViewModelProvider.Factory {
        override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = creator() as VM
    }
}
