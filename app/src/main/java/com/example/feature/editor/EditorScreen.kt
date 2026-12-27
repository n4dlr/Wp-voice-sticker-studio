package com.example.feature.editor

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.example.core.common.TimeFormat
import com.example.core.storage.MediaStorageManager
import com.example.feature.audio.AudioRecorderSheet
import com.example.ui.components.MetricBadge
import com.example.ui.components.StickerCanvasPreview
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioTopBar
import java.io.File

@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    storage: MediaStorageManager,
    stickerId: String?,
    audioClipId: String?,
    previewVolume: Float = 1f,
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
    val packs by viewModel.availablePacks.collectAsStateWithLifecycle()
    val savedClips by viewModel.savedAudioClips.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var showAspectSheet by remember { mutableStateOf(false) }
    var showRecorderSheet by remember { mutableStateOf(false) }
    var showSavePackDialog by remember { mutableStateOf(false) }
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

    Column(modifier = Modifier.fillMaxSize()) {
        StudioTopBar(
            title = if (stickerId == null) "Voice Sticker Editor" else "Edit Sticker",
            subtitle = state.transform.internalCanvas().label() +
                if (state.rawAudioBuffer != null) " • ${TimeFormat.formatPrecise(state.selectedAudioDurationMs)}" else " • No audio",
            onBack = onBack,
            actions = {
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

        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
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
                        }
                    )
                } else {
                    EditorAudioTab(
                        state = state,
                        playState = playState,
                        savedClips = savedClips,
                        onOpenRecorder = { showRecorderSheet = true },
                        onImportAudio = { audioImportLauncher.launch(arrayOf("audio/*", "video/mp4")) },
                        onSelectSavedClip = viewModel::attachExistingAudioClip,
                        onRemoveAudio = viewModel::removeAudio,
                        onTogglePreview = viewModel::playSynchronizedPreview,
                        onClampToTenSeconds = viewModel::clampAudioToTenSeconds,
                        onToggleAutoClamp = viewModel::toggleAutoClamp,
                        onTrimChanged = viewModel::setTrimWindow,
                        onQuickTrimDuration = viewModel::applyQuickTrimDuration,
                        onNudgeTrim = viewModel::nudgeTrim,
                        onUpdateAudioParams = { block -> viewModel.updateAudioParams(false, block) }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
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
                        if (packs.isNotEmpty()) {
                            showSavePackDialog = true
                        } else {
                            viewModel.saveSticker(asDraft = false, onSaved = onSavedAndDone)
                        }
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
            onUseRecording = { buffer ->
                showRecorderSheet = false
                viewModel.attachRecordedAudio(buffer)
            },
            onDismiss = { showRecorderSheet = false }
        )
    }

    if (showSavePackDialog) {
        AlertDialog(
            onDismissRequest = { showSavePackDialog = false },
            title = { Text("Save to Sticker Pack?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Optionally add this voice sticker straight into a pack for WhatsApp export.",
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
}
