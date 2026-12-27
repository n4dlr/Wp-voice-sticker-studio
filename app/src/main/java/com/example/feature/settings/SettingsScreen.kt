package com.example.feature.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.core.audio.ExportAudioFormat
import com.example.core.common.AspectRatioPreset
import com.example.core.common.TimeFormat
import com.example.core.storage.MediaStorageManager
import com.example.core.storage.PackBackupManager
import com.example.core.storage.StorageBreakdown
import com.example.data.preferences.SettingsStore
import com.example.data.preferences.StudioSettings
import com.example.ui.components.StudioTopBar
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.example.ui.theme.MonoBadgeStyle
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.ThemePalette
import com.example.ui.theme.WorkspaceWavePattern
import com.example.widget.VoiceStickerWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class SettingsViewModel(
    private val settingsStore: SettingsStore,
    private val storage: MediaStorageManager,
    private val backupManager: PackBackupManager? = null
) : ViewModel() {

    val settings: StateFlow<StudioSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StudioSettings())

    private val _storage = MutableStateFlow(StorageBreakdown(0, 0, 0, 0, 0))
    val storageUsage: StateFlow<StorageBreakdown> = _storage.asStateFlow()

    private val _cacheNote = MutableStateFlow<String?>(null)
    val cacheNote: StateFlow<String?> = _cacheNote.asStateFlow()

    private val _backupBusy = MutableStateFlow(false)
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    private val _backupNote = MutableStateFlow<String?>(null)
    val backupNote: StateFlow<String?> = _backupNote.asStateFlow()

    fun refreshStorage() {
        viewModelScope.launch {
            _storage.value = withContext(Dispatchers.IO) { storage.computeStorageUsageBytes() }
        }
    }

    fun clearTemp() {
        viewModelScope.launch {
            val freed = withContext(Dispatchers.IO) { storage.clearTempFiles() }
            _cacheNote.value = "Cleared ${TimeFormat.formatBytes(freed)} of temporary files."
            refreshStorage()
        }
    }

    fun exportAllBackup(uri: Uri) {
        val mgr = backupManager ?: return
        viewModelScope.launch {
            _backupBusy.value = true
            mgr.exportAllPacksToUri(uri)
                .onSuccess {
                    _backupNote.value = "Backup saved: ${it.packCount} pack(s), ${it.stickerCount} sticker(s) (${TimeFormat.formatBytes(it.bytesWritten)})."
                }
                .onFailure { _backupNote.value = it.message ?: "Backup export failed." }
            _backupBusy.value = false
        }
    }

    fun importBackup(uri: Uri) {
        val mgr = backupManager ?: return
        viewModelScope.launch {
            _backupBusy.value = true
            mgr.importBackupFromUri(uri)
                .onSuccess {
                    _backupNote.value = "Restored ${it.importedPacks} pack(s), ${it.importedStickers} sticker(s), ${it.importedAudioClips} audio clip(s)."
                    refreshStorage()
                }
                .onFailure { _backupNote.value = it.message ?: "Backup import failed." }
            _backupBusy.value = false
        }
    }

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { settingsStore.setThemeMode(mode) }
    fun setThemePalette(palette: ThemePalette) = viewModelScope.launch { settingsStore.setThemePalette(palette) }
    fun setWorkspaceWavePattern(pattern: WorkspaceWavePattern) = viewModelScope.launch { settingsStore.setWorkspaceWavePattern(pattern) }
    fun setAspectRatio(preset: AspectRatioPreset) = viewModelScope.launch { settingsStore.setDefaultAspectRatio(preset) }
    fun setWebpQuality(q: Int) = viewModelScope.launch { settingsStore.setExportWebpQuality(q) }
    fun setAudioFormat(fmt: ExportAudioFormat) = viewModelScope.launch { settingsStore.setPreferredAudioFormat(fmt) }
    fun setPreviewVolume(v: Float) = viewModelScope.launch { settingsStore.setPreviewVolume(v) }
    fun setPublisher(p: String) = viewModelScope.launch { settingsStore.setDefaultPublisher(p) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val storage by viewModel.storageUsage.collectAsStateWithLifecycle()
    val cacheNote by viewModel.cacheNote.collectAsStateWithLifecycle()
    val backupBusy by viewModel.backupBusy.collectAsStateWithLifecycle()
    val backupNote by viewModel.backupNote.collectAsStateWithLifecycle()
    var widgetNote by remember { mutableStateOf<String?>(null) }
    var publisherDraft by remember(settings.defaultPublisher) { mutableStateOf(settings.defaultPublisher) }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) viewModel.exportAllBackup(uri)
    }
    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importBackup(uri)
    }

    LaunchedEffect(Unit) { viewModel.refreshStorage() }

    Column(modifier = Modifier.fillMaxSize()) {
        StudioTopBar(
            title = "Settings",
            subtitle = "Voice Sticker Studio v${BuildConfig.VERSION_NAME}",
            onBack = onBack
        )
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Appearance
                item {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Appearance & Workspace", style = MaterialTheme.typography.titleMedium)
                            Text("Theme Mode", style = MaterialTheme.typography.titleSmall)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ThemeMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = settings.themeMode == mode,
                                        onClick = { viewModel.setThemeMode(mode) },
                                        label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                        modifier = Modifier.testTag("settings_theme_${mode.name.lowercase()}")
                                    )
                                }
                            }
                            Text("Color Palette", style = MaterialTheme.typography.titleSmall)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                ThemePalette.entries.forEach { palette ->
                                    FilterChip(
                                        selected = settings.themePalette == palette,
                                        onClick = { viewModel.setThemePalette(palette) },
                                        leadingIcon = {
                                            Box(
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(palette.swatchArgb))
                                            )
                                        },
                                        label = { Text(palette.label) },
                                        modifier = Modifier.testTag("settings_palette_${palette.id}")
                                    )
                                }
                            }
                            Text("Editor Sound Wave Pattern", style = MaterialTheme.typography.titleSmall)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                WorkspaceWavePattern.entries.forEach { pattern ->
                                    FilterChip(
                                        selected = settings.workspaceWavePattern == pattern,
                                        onClick = { viewModel.setWorkspaceWavePattern(pattern) },
                                        label = { Text(pattern.label) },
                                        modifier = Modifier.testTag("settings_pattern_${pattern.id}")
                                    )
                                }
                            }
                        }
                    }
                }

                // Home Screen Widget
                item {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Widgets,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text("Home Screen Widget", style = MaterialTheme.typography.titleMedium)
                            }
                            Text(
                                text = "Pin the Voice Sticker Quick-Play widget to your home screen to trigger your ★ favorite voice stickers with one tap.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        val ok = VoiceStickerWidgetProvider.requestPinWidget(context)
                                        widgetNote = if (ok) {
                                            "Pin prompt sent to your launcher."
                                        } else {
                                            "Long-press your home screen and add Voice Sticker Studio from the Widgets menu."
                                        }
                                    },
                                    modifier = Modifier.testTag("settings_pin_widget_button")
                                ) {
                                    Text("Pin Widget to Home")
                                }
                                OutlinedButton(
                                    onClick = {
                                        VoiceStickerWidgetProvider.refreshAllWidgets(context)
                                        widgetNote = "Widget favorites refreshed."
                                    },
                                    modifier = Modifier.testTag("settings_refresh_widget_button")
                                ) {
                                    Text("Refresh Widget")
                                }
                            }
                            if (!widgetNote.isNullOrBlank()) {
                                Text(widgetNote.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                // Export Defaults
                item {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Export & Audio Defaults", style = MaterialTheme.typography.titleMedium)

                            Text("Preferred WhatsApp Sound Format", style = MaterialTheme.typography.titleSmall)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ExportAudioFormat.entries.forEach { fmt ->
                                    FilterChip(
                                        selected = settings.preferredAudioFormat == fmt,
                                        onClick = { viewModel.setAudioFormat(fmt) },
                                        label = { Text(fmt.label) }
                                    )
                                }
                            }
                            Text(
                                text = settings.preferredAudioFormat.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Default WebP Quality", style = MaterialTheme.typography.titleSmall)
                                Text("${settings.exportWebpQuality}%", style = MonoBadgeStyle, color = MaterialTheme.colorScheme.primary)
                            }
                            Slider(
                                value = settings.exportWebpQuality.toFloat(),
                                onValueChange = { viewModel.setWebpQuality(it.roundToInt()) },
                                valueRange = 50f..95f
                            )

                            Text("Default Editor Aspect Ratio", style = MaterialTheme.typography.titleSmall)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(
                                    AspectRatioPreset.SQUARE,
                                    AspectRatioPreset.FOUR_THREE,
                                    AspectRatioPreset.THREE_FOUR,
                                    AspectRatioPreset.SIXTEEN_NINE,
                                    AspectRatioPreset.NINE_SIXTEEN
                                ).forEach { preset ->
                                    FilterChip(
                                        selected = settings.defaultAspectRatio == preset,
                                        onClick = { viewModel.setAspectRatio(preset) },
                                        label = { Text(preset.label) }
                                    )
                                }
                            }

                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Audio Preview Volume", style = MaterialTheme.typography.titleSmall)
                                Text("${(settings.previewVolume * 100).roundToInt()}%", style = MonoBadgeStyle, color = MaterialTheme.colorScheme.primary)
                            }
                            Slider(
                                value = settings.previewVolume,
                                onValueChange = { viewModel.setPreviewVolume(it) },
                                valueRange = 0.1f..1.0f
                            )

                            OutlinedTextField(
                                value = publisherDraft,
                                onValueChange = {
                                    publisherDraft = it.take(40)
                                    viewModel.setPublisher(publisherDraft)
                                },
                                label = { Text("Default Pack Publisher / Author") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // Storage Management
                item {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Local Storage", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Total used: ${TimeFormat.formatBytes(storage.totalBytes)}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Stickers: ${TimeFormat.formatBytes(storage.stickersBytes)} • Audio: ${TimeFormat.formatBytes(storage.audioBytes)} • Packs: ${TimeFormat.formatBytes(storage.packsBytes)} • Temp: ${TimeFormat.formatBytes(storage.tempBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = { viewModel.clearTemp() },
                                modifier = Modifier.testTag("settings_clear_temp_button")
                            ) {
                                Text("Clear Temporary Files")
                            }
                            if (!cacheNote.isNullOrBlank()) {
                                Text(cacheNote.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                // Local Backup & Device Migration
                item {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Backup & Migration", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Export all sticker packs, voice clips, shapes, badges, and captions into a portable ZIP archive to move across devices.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        exportBackupLauncher.launch("voice_stickers_backup_${System.currentTimeMillis() % 100000}.zip")
                                    },
                                    enabled = !backupBusy,
                                    modifier = Modifier.testTag("settings_export_backup_button")
                                ) {
                                    Text("Export Packs (.zip)")
                                }
                                OutlinedButton(
                                    onClick = {
                                        importBackupLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                                    },
                                    enabled = !backupBusy,
                                    modifier = Modifier.testTag("settings_import_backup_button")
                                ) {
                                    Text("Import Backup (.zip)")
                                }
                            }
                            if (!backupNote.isNullOrBlank()) {
                                Text(backupNote.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                // Privacy & Compatibility Info
                item {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Privacy & Compatibility", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "• Zero trackers, zero ads, zero cloud uploads. All images, videos, and microphone recordings stay strictly on your device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "• Uses Android Photo Picker & Storage Access Framework — no broad storage permissions.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "• Microphone permission is requested only when recording and immediately released when you stop or leave.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "• ContentProvider Authority: ${BuildConfig.CONTENT_PROVIDER_AUTHORITY}",
                                style = MonoBadgeStyle,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                }
            }
        }
    }
}
