package com.example.feature.editor

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.core.content.ContextCompat
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilterChip
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.audio.AudioDecoder
import com.example.core.common.TimeFormat
import com.example.core.storage.MediaStorageManager
import com.example.feature.audio.AudioRecorderSheet
import com.example.ui.components.MetricBadge
import com.example.ui.components.StickerCanvasPreview
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioTopBar
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.ThemePalette
import com.example.ui.theme.WorkspaceWaveBackdrop
import com.example.ui.theme.WorkspaceWavePattern
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    storage: MediaStorageManager,
    stickerId: String?,
    audioClipId: String?,
    previewVolume: Float = 1f,
    themeMode: ThemeMode = ThemeMode.DARK,
    themePalette: ThemePalette = ThemePalette.MINT_STUDIO,
    workspaceWavePattern: WorkspaceWavePattern = WorkspaceWavePattern.SINE_WAVES,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    onThemePaletteChange: (ThemePalette) -> Unit = {},
    onWavePatternChange: (WorkspaceWavePattern) -> Unit = {},
    onSavedAndDone: (String) -> Unit,
    onBack: () -> Unit
) {
    LaunchedEffect(stickerId, audioClipId) {
        viewModel.initialize(stickerId, audioClipId)
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.stopPreview() }
    }

    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val playState by viewModel.previewPlayer.state.collectAsStateWithLifecycle()
    val transcriptionState by viewModel.transcriptionState.collectAsStateWithLifecycle()
    val packs by viewModel.availablePacks.collectAsStateWithLifecycle()
    val savedClips by viewModel.savedAudioClips.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var showAspectSheet by remember { mutableStateOf(false) }
    var showRecorderSheet by remember { mutableStateOf(false) }
    var showSavePackDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    // Zero-permission Android Photo Picker
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importVisualUri(uri)
    }

    // SAF File Picker supporting GIF / WebP / PNG / JPG / MP4
    val visualFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importVisualUri(uri)
    }

    // System Camera Capture via FileProvider (zero CAMERA permission needed)
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            pendingCameraFile?.let { file ->
                if (file.exists()) viewModel.importCameraFile(file)
            }
        }
    }

    // Audio Import SAF Picker
    val audioImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importAudioUri(uri)
    }

    // Runtime RECORD_AUDIO permission launcher for SpeechRecognizer dictation fallback
    val sttPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.startMicDictation()
    }

    fun launchMicDictation() {
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            viewModel.startMicDictation()
        } else {
            sttPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StudioTopBar(
            title = if (stickerId == null) "Voice Sticker Editor" else "Edit Sticker",
            subtitle = state.transform.internalCanvas().label() +
                if (state.rawAudioBuffer != null) " • ${TimeFormat.formatPrecise(state.selectedAudioDurationMs)}" else " • No audio",
            onBack = onBack,
            actions = {
                IconButton(
                    onClick = { viewModel.toggleFavorite() },
                    modifier = Modifier.testTag("editor_favorite_button")
                ) {
                    Icon(
                        if (state.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = if (state.isFavorite) "Remove from widget favorites" else "Add to widget favorites",
                        tint = if (state.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { showThemeDialog = true },
                    modifier = Modifier.testTag("editor_theme_button")
                ) {
                    Icon(Icons.Rounded.Palette, contentDescription = "Workspace theme and wave pattern")
                }
                IconButton(onClick = { viewModel.undo() }, enabled = state.canUndo) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo")
                }
                IconButton(onClick = { viewModel.redo() }, enabled = state.canRedo) {
                    Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo")
                }
                IconButton(onClick = { viewModel.resetEdits() }) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = "Reset edits")
                }
            }
        )

        WorkspaceWaveBackdrop(
            pattern = workspaceWavePattern,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 800.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                // Synchronized Preview Canvas Header
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StickerCanvasPreview(
                        bitmap = state.previewBitmap,
                        canvasDimensions = state.transform.internalCanvas(),
                        showWhatsAppSquareGuide = state.showWhatsAppGuide,
                        captionText = state.transform.captionText,
                        captionAnimation = state.transform.captionAnimation,
                        captionPosition = state.transform.captionPosition,
                        captionColorArgb = state.transform.captionColorArgb,
                        isAudioPlaying = playState.isPlaying,
                        playheadMs = playState.positionMs,
                        audioDurationMs = state.selectedAudioDurationMs.coerceAtLeast(1_500L),
                        onGestureTransform = { scaleDelta, dx, dy ->
                            viewModel.applyGestureTransform(scaleDelta, dx, dy)
                        },
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MetricBadge(
                            label = if (state.showWhatsAppGuide) "Preview: WhatsApp 512×512" else "Preview: Internal Canvas",
                            color = if (state.showWhatsAppGuide) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                        )
                        TextButton(onClick = { viewModel.toggleWhatsAppGuide() }) {
                            Text(if (state.showWhatsAppGuide) "Show Canvas" else "WA 512 View")
                        }
                        if (state.rawAudioBuffer != null) {
                            IconButton(
                                onClick = { viewModel.playSynchronizedPreview() },
                                modifier = Modifier.testTag("editor_sync_preview_play")
                            ) {
                                Icon(
                                    if (playState.isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                    contentDescription = "Synchronized preview",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                // Feedback Banners
                if (state.isBusy) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Processing media locally...", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (!state.errorMessage.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = state.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else if (!state.statusMessage.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = state.statusMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                // Visual / Audio Studio Tabs
                PrimaryTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.background
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Visual") },
                        icon = { Icon(Icons.Rounded.Image, contentDescription = null) },
                        modifier = Modifier.testTag("editor_tab_visual")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = {
                            val dur = if (state.rawAudioBuffer != null) " (${TimeFormat.formatPrecise(state.selectedAudioDurationMs).substringAfter("00:")})" else ""
                            Text("Audio$dur")
                        },
                        icon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                        modifier = Modifier.testTag("editor_tab_audio")
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                if (selectedTab == 0) {
                    EditorVisualTab(
                        state = state,
                        onPickGallery = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onPickFile = {
                            visualFileLauncher.launch(arrayOf("image/*", "video/mp4"))
                        },
                        onCaptureCamera = {
                            val file = storage.createCameraCaptureFile()
                            pendingCameraFile = file
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            cameraLauncher.launch(uri)
                        },
                        onOpenAspectSheet = { showAspectSheet = true },
                        onSelectAspectPreset = { preset ->
                            viewModel.updateTransform { it.copy(aspectPreset = preset) }
                        },
                        onCustomDimensionsChange = { w, h ->
                            viewModel.updateTransform(recordUndo = false) {
                                it.copy(customWidth = w, customHeight = h)
                            }
                        },
                        onNameChange = viewModel::updateName,
                        onEmojiChange = viewModel::updateEmojis,
                        onRotate90 = {
                            viewModel.updateTransform { it.copy(rotationDegrees = (it.rotationDegrees + 90f) % 360f) }
                        },
                        onFlipH = {
                            viewModel.updateTransform { it.copy(flipHorizontal = !it.flipHorizontal) }
                        },
                        onFlipV = {
                            viewModel.updateTransform { it.copy(flipVertical = !it.flipVertical) }
                        },
                        onScaleChange = { s ->
                            viewModel.updateTransform(recordUndo = false) { it.copy(scale = s) }
                        },
                        onTransparentToggle = { on ->
                            viewModel.updateTransform { it.copy(transparentCanvas = on) }
                        },
                        onBgColorSelect = { argb ->
                            viewModel.updateTransform { it.copy(backgroundColorArgb = argb, transparentCanvas = false) }
                        },
                        onRemoveBgToggle = { on ->
                            viewModel.updateTransform { it.copy(removeBackground = on) }
                        },
                        onBgToleranceChange = { tol ->
                            viewModel.updateTransform(recordUndo = false) { it.copy(bgTolerance = tol) }
                        },
                        onBorderWidthChange = { w ->
                            viewModel.updateTransform(recordUndo = false) { it.copy(borderWidthPx = w) }
                        },
                        onBorderColorSelect = { argb ->
                            viewModel.updateTransform { it.copy(borderColorArgb = argb) }
                        },
                        onShapeSelect = { shape ->
                            viewModel.updateTransform { it.copy(stickerShape = shape) }
                        },
                        onFrameStyleSelect = { style ->
                            viewModel.updateTransform {
                                it.copy(
                                    borderFrameStyle = style,
                                    borderWidthPx = if (it.borderWidthPx == 0) 8 else it.borderWidthPx
                                )
                            }
                        },
                        onBadgePresetSelect = { badge ->
                            viewModel.updateTransform { it.copy(badgePreset = badge) }
                        },
                        onBadgeTextChange = { text ->
                            viewModel.updateTransform(recordUndo = false) { it.copy(badgeCustomText = text) }
                        },
                        onBadgePositionSelect = { pos ->
                            viewModel.updateTransform { it.copy(badgePosition = pos) }
                        },
                        onToggleTag = viewModel::toggleTag,
                        onAddCustomTag = viewModel::addCustomTag,
                        onRemoveTag = viewModel::removeTag
                    )
                } else {
                    EditorAudioTab(
                        state = state,
                        playState = playState,
                        savedClips = savedClips,
                        onOpenRecorder = { showRecorderSheet = true },
                        onImportAudio = { audioImportLauncher.launch(AudioDecoder.AUDIO_IMPORT_MIME_TYPES) },
                        onSelectSavedClip = viewModel::attachExistingAudioClip,
                        onRemoveAudio = viewModel::removeAudio,
                        onTogglePreview = viewModel::playSynchronizedPreview,
                        onClampToTenSeconds = viewModel::clampAudioToTenSeconds,
                        onToggleAutoClamp = viewModel::toggleAutoClamp,
                        onTrimChanged = viewModel::setTrimWindow,
                        onQuickTrimDuration = viewModel::applyQuickTrimDuration,
                        onNudgeTrim = viewModel::nudgeTrim,
                        onUpdateAudioParams = { block -> viewModel.updateAudioParams(false, block) },
                        transcriptionState = transcriptionState,
                        onTranscribeClick = {
                            viewModel.transcribeAttachedAudio(onNeedMicFallback = { launchMicDictation() })
                        },
                        onDictateClick = { launchMicDictation() },
                        onStopTranscription = viewModel::stopTranscription,
                        onCaptionTextChange = { text ->
                            viewModel.updateTransform(recordUndo = false) { it.copy(captionText = text) }
                        },
                        onCaptionAnimationSelect = { anim ->
                            viewModel.updateTransform { it.copy(captionAnimation = anim) }
                        },
                        onCaptionPositionSelect = { pos ->
                            viewModel.updateTransform { it.copy(captionPosition = pos) }
                        },
                        onCaptionColorSelect = { argb ->
                            viewModel.updateTransform { it.copy(captionColorArgb = argb) }
                        },
                        onAutoBalance = viewModel::applyAutoBalance,
                        onPreviewSfx = viewModel::previewSoundEffect,
                        onAddSfx = viewModel::addSoundEffectMix,
                        onUpdateSfxGain = viewModel::updateSoundEffectGain,
                        onRemoveSfx = viewModel::removeSoundEffectMix
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }

        // Bottom Action Bar (Save Draft / Save Voice Sticker)
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.saveSticker(asDraft = true) },
                    enabled = !state.isBusy && state.sourceBitmap != null,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("editor_save_draft_button")
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Draft")
                }
                StudioPrimaryButton(
                    label = "Save Sticker",
                    icon = Icons.Rounded.Check,
                    enabled = !state.isBusy && state.sourceBitmap != null && !state.isAudioExceedingLimit,
                    onClick = {
                        showSavePackDialog = true
                    },
                    modifier = Modifier
                        .weight(1.4f)
                        .testTag("editor_save_sticker_button")
                )
            }
        }
    }

    if (showAspectSheet) {
        EditorAspectRatioSheet(
            current = state.transform,
            onApply = { preset, w, h, fit, cropWa ->
                viewModel.updateTransform {
                    it.copy(
                        aspectPreset = preset,
                        customWidth = w,
                        customHeight = h,
                        fitMode = fit,
                        cropToSquareOnExport = cropWa
                    )
                }
            },
            onDismiss = { showAspectSheet = false }
        )
    }

    if (showRecorderSheet) {
        AudioRecorderSheet(
            previewVolume = previewVolume,
            onUseRecording = { buffer, effectParams ->
                showRecorderSheet = false
                viewModel.attachRecordedAudio(buffer, effectParams)
            },
            onDismiss = { showRecorderSheet = false }
        )
    }

    if (showSavePackDialog) {
        var newPackName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSavePackDialog = false },
            title = { Text("Organize into Sticker Pack") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Add this voice sticker to an existing pack or create a new custom pack for WhatsApp export.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    packs.forEach { pack ->
                        Surface(
                            onClick = {
                                showSavePackDialog = false
                                viewModel.saveSticker(asDraft = false, targetPackId = pack.id, onSaved = onSavedAndDone)
                            },
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(pack.name, style = MaterialTheme.typography.titleSmall)
                                Text("${pack.stickerCount}/30", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = newPackName,
                        onValueChange = { newPackName = it.take(36) },
                        label = { Text("Or create new pack") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            showSavePackDialog = false
                            viewModel.createPackAndSaveSticker(
                                packName = newPackName.ifBlank { "${state.name} Pack" },
                                onSaved = onSavedAndDone
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text("Create Pack & Save")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSavePackDialog = false
                        viewModel.saveSticker(asDraft = false, targetPackId = null, onSaved = onSavedAndDone)
                    }
                ) {
                    Text("Save Only")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSavePackDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("Workspace Theme & Waves") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Mode", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = themeMode == mode,
                                onClick = { onThemeModeChange(mode) },
                                label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) }
                            )
                        }
                    }
                    Text("Color Palette", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ThemePalette.entries.forEach { palette ->
                            FilterChip(
                                selected = themePalette == palette,
                                onClick = { onThemePaletteChange(palette) },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(Color(palette.swatchArgb))
                                    )
                                },
                                label = { Text(palette.label) }
                            )
                        }
                    }
                    Text("Sound Wave Backdrop", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        WorkspaceWavePattern.entries.forEach { pattern ->
                            FilterChip(
                                selected = workspaceWavePattern == pattern,
                                onClick = { onWavePatternChange(pattern) },
                                label = { Text(pattern.label) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) { Text("Done") }
            }
        )
    }
}
