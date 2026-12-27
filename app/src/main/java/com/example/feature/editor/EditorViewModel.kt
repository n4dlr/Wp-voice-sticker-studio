package com.example.feature.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.audio.AudioDecoder
import com.example.core.audio.AudioEditParams
import com.example.core.audio.AudioEncoder
import com.example.core.audio.AudioPreviewPlayer
import com.example.core.audio.AudioProcessor
import com.example.core.audio.DurationValidationResult
import com.example.core.audio.ExportAudioFormat
import com.example.core.audio.PcmBuffer
import com.example.core.audio.TrimHandle
import com.example.core.audio.WavCodec
import com.example.core.common.AspectRatioPreset
import com.example.core.common.FileUtils
import com.example.core.common.FitMode
import com.example.core.common.TimeFormat
import com.example.core.image.StickerImageProcessor
import com.example.core.image.VideoFrameExtractor
import com.example.core.image.VisualTransform
import com.example.core.storage.MediaStorageManager
import com.example.data.preferences.SettingsStore
import com.example.data.repository.AudioRepository
import com.example.data.repository.PackRepository
import com.example.data.repository.StickerRepository
import com.example.domain.model.AudioClip
import com.example.domain.model.ExportStatus
import com.example.domain.model.Sticker
import com.example.domain.model.StickerPack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID

data class EditorSnapshot(
    val transform: VisualTransform,
    val audioParams: AudioEditParams
)

data class EditorUiState(
    val stickerId: String? = null,
    val name: String = "Voice Sticker",
    val emojisText: String = "🎙️",
    val sourceImagePath: String? = null,
    val sourceBitmap: Bitmap? = null,
    val previewBitmap: Bitmap? = null,
    val transform: VisualTransform = VisualTransform(),
    val showWhatsAppGuide: Boolean = false,
    val audioClipId: String? = null,
    val audioLabel: String? = null,
    val rawAudioBuffer: PcmBuffer? = null,
    val waveformPeaks: List<Float> = emptyList(),
    val audioParams: AudioEditParams = AudioEditParams(trimStartMs = 0L, trimEndMs = 0L),
    val autoClampTo10s: Boolean = true,
    val trimAlertMessage: String? = null,
    val peakDbfsLabel: String = "-∞ dB",
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val savedStickerId: String? = null
) {
    val selectedAudioDurationMs: Long
        get() = (audioParams.trimEndMs - audioParams.trimStartMs).coerceAtLeast(0L)

    val audioValidation: DurationValidationResult
        get() = if (rawAudioBuffer == null) {
            DurationValidationResult.Empty
        } else {
            AudioProcessor.validateDuration(selectedAudioDurationMs)
        }

    val isAudioExceedingLimit: Boolean
        get() = rawAudioBuffer != null && selectedAudioDurationMs > TimeFormat.MAX_AUDIO_DURATION_MS
}

class EditorViewModel(
    private val context: Context,
    private val stickerRepository: StickerRepository,
    private val packRepository: PackRepository,
    private val audioRepository: AudioRepository,
    private val audioDecoder: AudioDecoder,
    private val storage: MediaStorageManager,
    private val settingsStore: SettingsStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    val availablePacks: StateFlow<List<StickerPack>> = packRepository.allPacks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedAudioClips: StateFlow<List<AudioClip>> = audioRepository.allClips
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val previewPlayer = AudioPreviewPlayer()

    private val undoStack = ArrayDeque<EditorSnapshot>()
    private val redoStack = ArrayDeque<EditorSnapshot>()
    private var initializedKey: String? = null

    fun initialize(stickerId: String?, audioClipId: String?) {
        val key = "${stickerId.orEmpty()}_${audioClipId.orEmpty()}"
        if (initializedKey == key) return
        initializedKey = key
        viewModelScope.launch {
            val settings = settingsStore.settingsFlow.first()
            if (!stickerId.isNullOrBlank()) {
                loadExistingSticker(stickerId)
            } else {
                _uiState.value = EditorUiState(
                    transform = VisualTransform(aspectPreset = settings.defaultAspectRatio)
                )
                if (!audioClipId.isNullOrBlank()) {
                    attachExistingAudioClip(audioClipId)
                }
            }
        }
    }

    private suspend fun loadExistingSticker(id: String) {
        _uiState.value = _uiState.value.copy(isBusy = true, errorMessage = null)
        val sticker = stickerRepository.getById(id)
        if (sticker == null) {
            _uiState.value = _uiState.value.copy(isBusy = false, errorMessage = "Sticker not found.")
            return
        }
        val bitmap = withContext(Dispatchers.IO) {
            StickerImageProcessor.decodeSampled(File(sticker.sourceImagePath), 1024).getOrNull()
                ?: StickerImageProcessor.decodeSampled(File(sticker.previewPath), 1024).getOrNull()
        }
        val transform = VisualTransform(
            aspectPreset = sticker.aspectPreset,
            customWidth = sticker.customWidth,
            customHeight = sticker.customHeight,
            fitMode = sticker.fitMode,
            scale = sticker.scale,
            offsetX = sticker.offsetX,
            offsetY = sticker.offsetY,
            rotationDegrees = sticker.rotationDegrees,
            flipHorizontal = sticker.flipHorizontal,
            flipVertical = sticker.flipVertical,
            transparentCanvas = sticker.transparentCanvas,
            backgroundColorArgb = sticker.backgroundColorArgb,
            removeBackground = sticker.removeBackground,
            bgTolerance = sticker.bgTolerance,
            borderWidthPx = sticker.borderWidthPx,
            borderColorArgb = sticker.borderColorArgb,
            cropToSquareOnExport = sticker.cropToSquareOnExport
        )
        var rawBuffer: PcmBuffer? = null
        var peaks: List<Float> = emptyList()
        var params = AudioEditParams(trimStartMs = 0L, trimEndMs = 0L)
        if (!sticker.audioPath.isNullOrBlank()) {
            val loaded = withContext(Dispatchers.IO) {
                audioDecoder.decodeFile(File(sticker.audioPath)).getOrNull()
            }
            if (loaded != null) {
                rawBuffer = loaded
                peaks = AudioProcessor.extractWaveformPeaks(loaded, 72).toList()
                params = AudioEditParams(
                    trimStartMs = 0L,
                    trimEndMs = loaded.durationMs.coerceAtMost(TimeFormat.MAX_AUDIO_DURATION_MS)
                )
            }
        }
        _uiState.value = EditorUiState(
            stickerId = sticker.id,
            name = sticker.name,
            emojisText = sticker.emojis.joinToString(" "),
            sourceImagePath = sticker.sourceImagePath,
            sourceBitmap = bitmap,
            transform = transform,
            audioClipId = sticker.audioClipId,
            audioLabel = if (rawBuffer != null) "Attached audio (${sticker.audioFormatExt ?: "audio"})" else null,
            rawAudioBuffer = rawBuffer,
            waveformPeaks = peaks,
            audioParams = params,
            isBusy = false
        )
        rerenderPreview()
    }

    fun importVisualUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, errorMessage = null, statusMessage = null)
            val ext = storage.resolveExtension(uri, "png")
            val isVideo = ext in setOf("mp4", "mov", "mkv", "webm")
            runCatching {
                withContext(Dispatchers.IO) {
                    val bitmap = if (isVideo) {
                        VideoFrameExtractor.extractPosterFrame(context, uri).getOrThrow()
                    } else {
                        val dest = storage.createSourceImageFile("src", ext)
                        storage.copyUriToFile(uri, dest).getOrThrow()
                        StickerImageProcessor.decodeSampled(dest, 1024).getOrThrow()
                    }
                    val savedSrc = storage.createSourceImageFile("src", "png")
                    StickerImageProcessor.savePng(bitmap, savedSrc).getOrThrow()

                    // If MP4 video, also try extracting its embedded audio track automatically
                    val extractedAudio = if (isVideo) {
                        audioDecoder.decodeUri(uri, maxDecodeSeconds = 60).getOrNull()
                    } else null

                    Triple(bitmap, savedSrc.absolutePath, extractedAudio)
                }
            }.onSuccess { (bmp, path, extractedPcm) ->
                _uiState.value.sourceBitmap?.let { old -> if (!old.isRecycled && old !== bmp) old.recycle() }
                var nextState = _uiState.value.copy(
                    sourceImagePath = path,
                    sourceBitmap = bmp,
                    isBusy = false,
                    statusMessage = if (isVideo && extractedPcm != null) {
                        "Video frame & audio track imported!"
                    } else if (isVideo) {
                        "Video frame imported (no audio track found)."
                    } else {
                        "Visual imported."
                    }
                )
                if (extractedPcm != null) {
                    val peaks = AudioProcessor.extractWaveformPeaks(extractedPcm, 72).toList()
                    val endMs = extractedPcm.durationMs.coerceAtMost(TimeFormat.MAX_AUDIO_DURATION_MS)
                    nextState = nextState.copy(
                        rawAudioBuffer = extractedPcm,
                        audioLabel = "Extracted from video",
                        waveformPeaks = peaks,
                        audioParams = AudioEditParams(trimStartMs = 0L, trimEndMs = endMs)
                    )
                }
                _uiState.value = nextState
                rerenderPreview()
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isBusy = false,
                    errorMessage = err.message ?: "Unsupported or corrupted image/video file."
                )
            }
        }
    }

    fun importCameraFile(file: File) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, errorMessage = null)
            runCatching {
                withContext(Dispatchers.IO) {
                    val bmp = StickerImageProcessor.decodeSampled(file, 1024).getOrThrow()
                    val savedSrc = storage.createSourceImageFile("cam", "png")
                    StickerImageProcessor.savePng(bmp, savedSrc).getOrThrow()
                    bmp to savedSrc.absolutePath
                }
            }.onSuccess { (bmp, path) ->
                _uiState.value = _uiState.value.copy(
                    sourceImagePath = path,
                    sourceBitmap = bmp,
                    isBusy = false,
                    statusMessage = "Photo captured."
                )
                rerenderPreview()
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isBusy = false,
                    errorMessage = err.message ?: "Could not load captured photo."
                )
            }
        }
    }

    fun attachRecordedAudio(buffer: PcmBuffer) {
        pushUndo()
        val peaks = AudioProcessor.extractWaveformPeaks(buffer, 72).toList()
        val peakDb = AudioProcessor.formatDbfs(AudioProcessor.computePeakLevel(buffer))
        val clamped = AudioProcessor.clampTrimWindow(
            proposedStartMs = 0L,
            proposedEndMs = buffer.durationMs,
            totalDurationMs = buffer.durationMs,
            activeHandle = TrimHandle.END,
            autoClampToLimit = true
        )
        _uiState.value = _uiState.value.copy(
            audioClipId = null,
            audioLabel = "Recorded voice",
            rawAudioBuffer = buffer,
            waveformPeaks = peaks,
            peakDbfsLabel = peakDb,
            trimAlertMessage = if (clamped.wasClamped) clamped.alertMessage else null,
            audioParams = AudioEditParams(trimStartMs = clamped.startMs, trimEndMs = clamped.endMs),
            statusMessage = "Recording attached (${TimeFormat.formatPrecise(buffer.durationMs)})."
        )
    }

    fun importAudioUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, errorMessage = null)
            runCatching {
                withContext(Dispatchers.IO) {
                    val name = storage.resolveDisplayName(uri)?.substringBeforeLast('.') ?: "Imported audio"
                    val pcm = audioDecoder.decodeUri(uri, maxDecodeSeconds = 60).getOrThrow()
                    val peaks = AudioProcessor.extractWaveformPeaks(pcm, 72).toList()
                    Triple(name.take(32), pcm, peaks)
                }
            }.onSuccess { (name, pcm, peaks) ->
                pushUndo()
                val peakDb = AudioProcessor.formatDbfs(AudioProcessor.computePeakLevel(pcm))
                val clamped = AudioProcessor.clampTrimWindow(
                    proposedStartMs = 0L,
                    proposedEndMs = pcm.durationMs,
                    totalDurationMs = pcm.durationMs,
                    activeHandle = TrimHandle.END,
                    autoClampToLimit = true
                )
                _uiState.value = _uiState.value.copy(
                    audioClipId = null,
                    audioLabel = name,
                    rawAudioBuffer = pcm,
                    waveformPeaks = peaks,
                    peakDbfsLabel = peakDb,
                    trimAlertMessage = if (clamped.wasClamped) clamped.alertMessage else null,
                    audioParams = AudioEditParams(trimStartMs = clamped.startMs, trimEndMs = clamped.endMs),
                    isBusy = false,
                    statusMessage = if (clamped.wasClamped) {
                        "Audio is ${TimeFormat.formatPrecise(pcm.durationMs)} — auto-clamped to 00:10.00 for WhatsApp."
                    } else {
                        "Audio attached (${TimeFormat.formatPrecise(pcm.durationMs)})."
                    }
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isBusy = false,
                    errorMessage = err.message ?: "Unsupported or corrupted audio file."
                )
            }
        }
    }

    fun attachExistingAudioClip(clipId: String) {
        viewModelScope.launch {
            val clip = audioRepository.getById(clipId) ?: return@launch
            val pcm = withContext(Dispatchers.IO) {
                audioDecoder.decodeFile(File(clip.filePath)).getOrNull()
            } ?: run {
                _uiState.value = _uiState.value.copy(errorMessage = "Audio file could not be decoded.")
                return@launch
            }
            pushUndo()
            val peaks = AudioProcessor.extractWaveformPeaks(pcm, 72).toList()
            _uiState.value = _uiState.value.copy(
                audioClipId = clip.id,
                audioLabel = clip.name,
                rawAudioBuffer = pcm,
                waveformPeaks = peaks,
                audioParams = AudioEditParams(
                    trimStartMs = clip.trimStartMs.coerceIn(0L, pcm.durationMs),
                    trimEndMs = clip.trimEndMs.coerceIn(0L, pcm.durationMs)
                        .let { if (it <= clip.trimStartMs) pcm.durationMs.coerceAtMost(TimeFormat.MAX_AUDIO_DURATION_MS) else it }
                        .coerceAtMost(clip.trimStartMs + TimeFormat.MAX_AUDIO_DURATION_MS),
                    volume = clip.volume,
                    fadeInMs = clip.fadeInMs,
                    fadeOutMs = clip.fadeOutMs,
                    normalize = clip.normalize,
                    removeSilence = clip.removeSilence
                ),
                statusMessage = "Loaded '${clip.name}'."
            )
        }
    }

    fun removeAudio() {
        previewPlayer.stop()
        pushUndo()
        _uiState.value = _uiState.value.copy(
            audioClipId = null,
            audioLabel = null,
            rawAudioBuffer = null,
            waveformPeaks = emptyList(),
            audioParams = AudioEditParams(0L, 0L)
        )
    }

    fun updateName(value: String) {
        _uiState.value = _uiState.value.copy(name = value.take(40))
    }

    fun updateEmojis(value: String) {
        _uiState.value = _uiState.value.copy(emojisText = value.take(24))
    }

    fun toggleWhatsAppGuide() {
        _uiState.value = _uiState.value.copy(showWhatsAppGuide = !_uiState.value.showWhatsAppGuide)
        rerenderPreview()
    }

    fun updateTransform(recordUndo: Boolean = true, transformBlock: (VisualTransform) -> VisualTransform) {
        if (recordUndo) pushUndo()
        val updated = transformBlock(_uiState.value.transform)
        _uiState.value = _uiState.value.copy(transform = updated)
        rerenderPreview()
    }

    fun applyGestureTransform(scaleDelta: Float, panX: Float, panY: Float) {
        val t = _uiState.value.transform
        val nextScale = (t.scale * scaleDelta).coerceIn(0.3f, 3.5f)
        val nextX = (t.offsetX + panX).coerceIn(-1.2f, 1.2f)
        val nextY = (t.offsetY + panY).coerceIn(-1.2f, 1.2f)
        _uiState.value = _uiState.value.copy(
            transform = t.copy(scale = nextScale, offsetX = nextX, offsetY = nextY)
        )
        rerenderPreview()
    }

    fun toggleAutoClamp(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(autoClampTo10s = enabled)
        if (enabled) {
            val s = _uiState.value
            val total = s.rawAudioBuffer?.durationMs ?: return
            setTrimWindow(s.audioParams.trimStartMs, s.audioParams.trimEndMs, TrimHandle.END)
        }
    }

    fun setTrimWindow(proposedStartMs: Long, proposedEndMs: Long, activeHandle: TrimHandle) {
        val total = _uiState.value.rawAudioBuffer?.durationMs ?: return
        val result = AudioProcessor.clampTrimWindow(
            proposedStartMs = proposedStartMs,
            proposedEndMs = proposedEndMs,
            totalDurationMs = total,
            activeHandle = activeHandle,
            autoClampToLimit = _uiState.value.autoClampTo10s
        )
        _uiState.value = _uiState.value.copy(
            audioParams = _uiState.value.audioParams.copy(
                trimStartMs = result.startMs,
                trimEndMs = result.endMs
            ),
            trimAlertMessage = result.alertMessage
        )
    }

    fun applyQuickTrimDuration(durationMs: Long) {
        val s = _uiState.value
        val total = s.rawAudioBuffer?.durationMs ?: return
        pushUndo()
        val safeTarget = durationMs.coerceIn(AudioProcessor.MIN_TRIM_SPAN_MS, TimeFormat.MAX_AUDIO_DURATION_MS)
        val end = (s.audioParams.trimStartMs + safeTarget).coerceAtMost(total)
        val start = (end - safeTarget).coerceAtLeast(0L)
        setTrimWindow(start, end, TrimHandle.END)
    }

    fun nudgeTrim(deltaStartMs: Long, deltaEndMs: Long) {
        val s = _uiState.value
        val handle = if (deltaStartMs != 0L) TrimHandle.START else TrimHandle.END
        setTrimWindow(
            proposedStartMs = s.audioParams.trimStartMs + deltaStartMs,
            proposedEndMs = s.audioParams.trimEndMs + deltaEndMs,
            activeHandle = handle
        )
    }

    fun updateAudioParams(recordUndo: Boolean = false, block: (AudioEditParams) -> AudioEditParams) {
        if (recordUndo) pushUndo()
        val rawDuration = _uiState.value.rawAudioBuffer?.durationMs ?: 0L
        val next = block(_uiState.value.audioParams)
        val clamped = AudioProcessor.clampTrimWindow(
            proposedStartMs = next.trimStartMs,
            proposedEndMs = next.trimEndMs,
            totalDurationMs = rawDuration,
            activeHandle = TrimHandle.END,
            autoClampToLimit = _uiState.value.autoClampTo10s
        )
        _uiState.value = _uiState.value.copy(
            audioParams = next.copy(trimStartMs = clamped.startMs, trimEndMs = clamped.endMs),
            trimAlertMessage = clamped.alertMessage
        )
    }

    fun clampAudioToTenSeconds() {
        pushUndo()
        val p = _uiState.value.audioParams
        val total = _uiState.value.rawAudioBuffer?.durationMs ?: TimeFormat.MAX_AUDIO_DURATION_MS
        val result = AudioProcessor.clampTrimWindow(
            proposedStartMs = p.trimStartMs,
            proposedEndMs = p.trimEndMs,
            totalDurationMs = total,
            activeHandle = TrimHandle.END,
            autoClampToLimit = true
        )
        _uiState.value = _uiState.value.copy(
            audioParams = p.copy(trimStartMs = result.startMs, trimEndMs = result.endMs),
            trimAlertMessage = "Auto-clamped to 00:10.00 for WhatsApp compatibility.",
            statusMessage = "Trimmed window fitted to 00:10.00 max."
        )
    }

    fun playSynchronizedPreview() {
        val state = _uiState.value
        val buffer = state.rawAudioBuffer ?: return
        if (previewPlayer.state.value.isPlaying) {
            previewPlayer.stop()
            return
        }
        viewModelScope.launch {
            val settings = settingsStore.settingsFlow.first()
            val processed = withContext(Dispatchers.Default) {
                AudioProcessor.applyEdits(buffer, state.audioParams)
            }
            previewPlayer.play(viewModelScope, processed, settings.previewVolume)
        }
    }

    fun stopPreview() {
        previewPlayer.stop()
    }

    private fun pushUndo() {
        val s = _uiState.value
        undoStack.addLast(EditorSnapshot(s.transform, s.audioParams))
        if (undoStack.size > 30) undoStack.removeFirst()
        redoStack.clear()
        _uiState.value = s.copy(canUndo = undoStack.isNotEmpty(), canRedo = false)
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        val s = _uiState.value
        redoStack.addLast(EditorSnapshot(s.transform, s.audioParams))
        _uiState.value = s.copy(
            transform = prev.transform,
            audioParams = prev.audioParams,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty()
        )
        rerenderPreview()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        val s = _uiState.value
        undoStack.addLast(EditorSnapshot(s.transform, s.audioParams))
        _uiState.value = s.copy(
            transform = next.transform,
            audioParams = next.audioParams,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty()
        )
        rerenderPreview()
    }

    fun resetEdits() {
        pushUndo()
        val rawEnd = _uiState.value.rawAudioBuffer?.durationMs?.coerceAtMost(TimeFormat.MAX_AUDIO_DURATION_MS) ?: 0L
        _uiState.value = _uiState.value.copy(
            transform = VisualTransform(aspectPreset = AspectRatioPreset.SQUARE, fitMode = FitMode.FIT),
            audioParams = AudioEditParams(trimStartMs = 0L, trimEndMs = rawEnd),
            statusMessage = "Edits reset."
        )
        rerenderPreview()
    }

    private fun rerenderPreview() {
        val src = _uiState.value.sourceBitmap ?: return
        val transform = _uiState.value.transform
        val showWa = _uiState.value.showWhatsAppGuide
        viewModelScope.launch {
            val rendered = withContext(Dispatchers.Default) {
                runCatching {
                    if (showWa) {
                        StickerImageProcessor.renderWhatsAppSticker(src, transform)
                    } else {
                        StickerImageProcessor.renderInternalCanvas(src, transform)
                    }
                }.getOrNull()
            }
            if (rendered != null) {
                _uiState.value = _uiState.value.copy(previewBitmap = rendered)
            }
        }
    }

    fun saveSticker(
        asDraft: Boolean,
        targetPackId: String? = null,
        onSaved: (String) -> Unit = {}
    ) {
        val state = _uiState.value
        val srcBmp = state.sourceBitmap
        if (srcBmp == null) {
            _uiState.value = state.copy(errorMessage = "Please import an image, GIF, photo, or video frame first.")
            return
        }
        if (!asDraft && state.isAudioExceedingLimit) {
            _uiState.value = state.copy(
                errorMessage = "Selected audio exceeds 10.00 seconds. Trim it or tap 'Fit to 10s' before saving."
            )
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, errorMessage = null, statusMessage = null)
            runCatching {
                withContext(Dispatchers.IO) {
                    val settings = settingsStore.settingsFlow.first()
                    val now = System.currentTimeMillis()
                    val stickerId = state.stickerId ?: "stk_${UUID.randomUUID().toString().replace("-", "").take(10)}"

                    // Render internal preview PNG & strict 512×512 WhatsApp WebP (≤ 100 KB)
                    val internalBmp = StickerImageProcessor.renderInternalCanvas(srcBmp, state.transform)
                    val previewFile = storage.createStickerFile("prev_$stickerId", "png")
                    StickerImageProcessor.savePng(internalBmp, previewFile).getOrThrow()
                    internalBmp.recycle()

                    val waBmp = StickerImageProcessor.renderWhatsAppSticker(srcBmp, state.transform)
                    val webpFile = storage.createStickerFile("wa_$stickerId", "webp")
                    StickerImageProcessor.saveWhatsAppWebP(waBmp, webpFile, settings.exportWebpQuality).getOrThrow()
                    waBmp.recycle()

                    val srcPath = state.sourceImagePath ?: previewFile.absolutePath

                    // Process & encode audio clip if attached
                    var savedAudioPath: String? = null
                    var savedAudioDurationMs = 0L
                    var savedAudioExt: String? = null
                    var savedAudioClipId = state.audioClipId

                    val rawPcm = state.rawAudioBuffer
                    if (rawPcm != null) {
                        val processedPcm = AudioProcessor.applyEdits(
                            rawPcm,
                            state.audioParams,
                            targetRate = AudioProcessor.TARGET_SAMPLE_RATE
                        )
                        if (processedPcm.durationMs <= TimeFormat.MAX_AUDIO_DURATION_MS && !processedPcm.isEmpty) {
                            val encoded = AudioEncoder.encodeForWhatsApp(
                                buffer = processedPcm,
                                outputDir = storage.audioDir,
                                baseName = "snd_${FileUtils.sanitizeId(stickerId, "s")}_${now % 100000}",
                                preferredFormat = settings.preferredAudioFormat
                            )
                            if (encoded.isSuccess) {
                                val res = encoded.getOrThrow()
                                savedAudioPath = res.file.absolutePath
                                savedAudioDurationMs = res.durationMs
                                savedAudioExt = res.format.extension
                            } else {
                                // Fallback: store trimmed WAV so user never loses audio work
                                val wavFile = storage.createAudioFile("trim_$stickerId", "wav")
                                WavCodec.write(processedPcm, wavFile)
                                savedAudioPath = wavFile.absolutePath
                                savedAudioDurationMs = processedPcm.durationMs
                                savedAudioExt = "wav"
                            }

                            if (savedAudioClipId == null) {
                                val peaks = AudioProcessor.extractWaveformPeaks(processedPcm, 64)
                                savedAudioClipId = "aud_${UUID.randomUUID().toString().replace("-", "").take(10)}"
                                audioRepository.save(
                                    AudioClip(
                                        id = savedAudioClipId,
                                        name = (state.audioLabel ?: state.name).take(32),
                                        filePath = savedAudioPath,
                                        durationMs = savedAudioDurationMs,
                                        sampleRate = processedPcm.sampleRate,
                                        sizeBytes = File(savedAudioPath).length(),
                                        sourceType = "RECORDED",
                                        trimStartMs = 0L,
                                        trimEndMs = savedAudioDurationMs,
                                        volume = 1f,
                                        fadeInMs = 0L,
                                        fadeOutMs = 0L,
                                        normalize = state.audioParams.normalize,
                                        removeSilence = state.audioParams.removeSilence,
                                        waveformPeaksCsv = peaks.joinToString(",") { "%.2f".format(Locale.US, it) },
                                        createdAt = now
                                    )
                                )
                            }
                        } else if (asDraft) {
                            val wavFile = storage.createAudioFile("draft_$stickerId", "wav")
                            WavCodec.write(rawPcm, wavFile)
                            savedAudioPath = wavFile.absolutePath
                            savedAudioDurationMs = rawPcm.durationMs
                            savedAudioExt = "wav"
                        }
                    }

                    val emojis = state.emojisText.split(" ", ",").map { it.trim() }.filter { it.isNotEmpty() }.take(3)
                        .ifEmpty { listOf("🎙️") }

                    val status = when {
                        asDraft -> ExportStatus.DRAFT
                        savedAudioDurationMs > TimeFormat.MAX_AUDIO_DURATION_MS -> ExportStatus.INVALID
                        else -> ExportStatus.READY
                    }

                    val sticker = Sticker(
                        id = stickerId,
                        name = state.name.trim().ifBlank { "Voice Sticker" },
                        emojis = emojis,
                        sourceImagePath = srcPath,
                        previewPath = previewFile.absolutePath,
                        whatsappWebpPath = webpFile.absolutePath,
                        audioClipId = savedAudioClipId,
                        audioPath = savedAudioPath,
                        audioDurationMs = savedAudioDurationMs,
                        audioFormatExt = savedAudioExt,
                        aspectRatioId = state.transform.aspectPreset.id,
                        customWidth = state.transform.customWidth,
                        customHeight = state.transform.customHeight,
                        fitModeId = state.transform.fitMode.id,
                        scale = state.transform.scale,
                        offsetX = state.transform.offsetX,
                        offsetY = state.transform.offsetY,
                        rotationDegrees = state.transform.rotationDegrees,
                        flipHorizontal = state.transform.flipHorizontal,
                        flipVertical = state.transform.flipVertical,
                        transparentCanvas = state.transform.transparentCanvas,
                        backgroundColorArgb = state.transform.backgroundColorArgb,
                        removeBackground = state.transform.removeBackground,
                        bgTolerance = state.transform.bgTolerance,
                        borderWidthPx = state.transform.borderWidthPx,
                        borderColorArgb = state.transform.borderColorArgb,
                        cropToSquareOnExport = state.transform.cropToSquareOnExport,
                        isAnimated = false,
                        exportStatus = status,
                        createdAt = now,
                        updatedAt = now
                    )
                    stickerRepository.save(sticker)

                    if (!targetPackId.isNullOrBlank()) {
                        packRepository.addStickerToPack(targetPackId, stickerId)
                    }
                    stickerId
                }
            }.onSuccess { id ->
                _uiState.value = _uiState.value.copy(
                    stickerId = id,
                    savedStickerId = id,
                    isBusy = false,
                    statusMessage = if (asDraft) "Draft saved locally." else "Voice sticker saved & ready for WhatsApp!"
                )
                onSaved(id)
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isBusy = false,
                    errorMessage = err.message ?: "Failed to save sticker."
                )
            }
        }
    }

    fun clearBannerMessages() {
        _uiState.value = _uiState.value.copy(statusMessage = null, errorMessage = null)
    }

    override fun onCleared() {
        previewPlayer.stop()
        super.onCleared()
    }
}
