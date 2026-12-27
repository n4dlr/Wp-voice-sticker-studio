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
import com.example.core.audio.AudioLoudnessReport
import com.example.core.audio.AudioPreviewPlayer
import com.example.core.audio.AudioProcessor
import com.example.core.audio.DurationValidationResult
import com.example.core.audio.ExportAudioFormat
import com.example.core.audio.NormalizationTarget
import com.example.core.audio.PcmBuffer
import com.example.core.audio.SfxPlacement
import com.example.core.audio.SoundEffectLibrary
import com.example.core.audio.SoundEffectMix
import com.example.core.audio.SoundEffectType
import com.example.core.audio.SpeechTranscriber
import com.example.core.audio.TranscriptionState
import com.example.core.audio.TrimHandle
import com.example.core.audio.VoiceEffectParams
import com.example.core.audio.VoiceEffectProcessor
import com.example.core.audio.WavCodec
import com.example.core.common.AspectRatioPreset
import com.example.core.common.FileUtils
import com.example.core.common.FitMode
import com.example.core.common.TimeFormat
import com.example.core.image.BadgePosition
import com.example.core.image.BadgePresetStyle
import com.example.core.image.BorderFrameStyle
import com.example.core.image.CaptionAnimationStyle
import com.example.core.image.CaptionPosition
import com.example.core.image.StickerImageProcessor
import com.example.core.image.StickerShape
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
import com.example.domain.model.StickerTags
import com.example.widget.VoiceStickerWidgetProvider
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
    val isFavorite: Boolean = false,
    val tags: List<String> = emptyList(),
    val loudnessReport: AudioLoudnessReport? = null,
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
    private val settingsStore: SettingsStore,
    private val speechTranscriber: SpeechTranscriber = SpeechTranscriber(context)
) : ViewModel() {

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    val availablePacks: StateFlow<List<StickerPack>> = packRepository.allPacks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedAudioClips: StateFlow<List<AudioClip>> = audioRepository.allClips
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val previewPlayer = AudioPreviewPlayer()
    val transcriptionState: StateFlow<TranscriptionState> = speechTranscriber.state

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
            cropToSquareOnExport = sticker.cropToSquareOnExport,
            stickerShape = StickerShape.fromId(sticker.stickerShapeId),
            borderFrameStyle = BorderFrameStyle.fromId(sticker.borderFrameStyleId),
            badgePreset = BadgePresetStyle.fromId(sticker.badgePresetId),
            badgeCustomText = sticker.badgeCustomText,
            badgePosition = BadgePosition.fromId(sticker.badgePositionId),
            captionText = sticker.captionText,
            captionAnimation = CaptionAnimationStyle.fromId(sticker.captionAnimationId),
            captionPosition = CaptionPosition.fromId(sticker.captionPositionId),
            captionColorArgb = sticker.captionColorArgb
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
            isFavorite = sticker.isFavorite,
            tags = sticker.tags,
            loudnessReport = rawBuffer?.let { AudioProcessor.analyzeLoudness(it, params.normalizationTarget) },
            peakDbfsLabel = rawBuffer?.let { AudioProcessor.formatDbfs(AudioProcessor.computePeakLevel(it)) } ?: "-∞ dB",
            isBusy = false
        )
        rerenderPreview()
    }

    fun importVisualUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, errorMessage = null, statusMessage = null)
            val ext = storage.resolveExtension(uri, "png")
            val isVideo = ext in setOf("mp4", "mov", "mkv", "webm")
            val isGif = ext.equals("gif", ignoreCase = true)
            runCatching {
                withContext(Dispatchers.IO) {
                    val bitmap = if (isVideo) {
                        VideoFrameExtractor.extractPosterFrame(context, uri).getOrThrow()
                    } else {
                        val dest = storage.createSourceImageFile("src_tmp", ext)
                        try {
                            storage.copyUriToFile(uri, dest).getOrThrow()
                            StickerImageProcessor.decodeSampled(dest, 1024).getOrThrow()
                        } finally {
                            dest.delete()
                        }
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
                    statusMessage = when {
                        isVideo && extractedPcm != null -> "Video poster frame & audio track imported (static sticker mode)."
                        isVideo -> "Video poster frame imported (static sticker mode; no audio track found)."
                        isGif -> "GIF imported as static first frame (static audio sticker mode)."
                        else -> "Visual imported."
                    }
                )
                if (extractedPcm != null) {
                    val peaks = AudioProcessor.extractWaveformPeaks(extractedPcm, 72).toList()
                    val endMs = extractedPcm.durationMs.coerceAtMost(TimeFormat.MAX_AUDIO_DURATION_MS)
                    val report = AudioProcessor.analyzeLoudness(extractedPcm, _uiState.value.audioParams.normalizationTarget)
                    nextState = nextState.copy(
                        rawAudioBuffer = extractedPcm,
                        audioLabel = "Extracted from video",
                        waveformPeaks = peaks,
                        loudnessReport = report,
                        peakDbfsLabel = report.peakLabel,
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

    fun attachRecordedAudio(buffer: PcmBuffer, initialEffect: VoiceEffectParams = VoiceEffectParams()) {
        pushUndo()
        val displayBuf = if (initialEffect.isActive) VoiceEffectProcessor.apply(buffer, initialEffect) else buffer
        val peaks = AudioProcessor.extractWaveformPeaks(displayBuf, 72).toList()
        val report = AudioProcessor.analyzeLoudness(displayBuf, _uiState.value.audioParams.normalizationTarget)
        val clamped = AudioProcessor.clampTrimWindow(
            proposedStartMs = 0L,
            proposedEndMs = buffer.durationMs,
            totalDurationMs = buffer.durationMs,
            activeHandle = TrimHandle.END,
            autoClampToLimit = true
        )
        _uiState.value = _uiState.value.copy(
            audioClipId = null,
            audioLabel = if (initialEffect.isActive) "Recorded voice • ${initialEffect.preset.shortLabel}" else "Recorded voice",
            rawAudioBuffer = buffer,
            waveformPeaks = peaks,
            peakDbfsLabel = report.peakLabel,
            loudnessReport = report,
            trimAlertMessage = if (clamped.wasClamped) clamped.alertMessage else null,
            audioParams = AudioEditParams(
                trimStartMs = clamped.startMs,
                trimEndMs = clamped.endMs,
                voiceEffect = initialEffect,
                soundEffects = _uiState.value.audioParams.soundEffects
            ),
            statusMessage = if (report.needsBoost) {
                "Recording is quiet (${report.rmsLabel}) — tap Auto-Balance for louder WhatsApp audio."
            } else {
                "Recording attached (${TimeFormat.formatPrecise(buffer.durationMs)})."
            }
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
                val report = AudioProcessor.analyzeLoudness(pcm, _uiState.value.audioParams.normalizationTarget)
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
                    peakDbfsLabel = report.peakLabel,
                    loudnessReport = report,
                    trimAlertMessage = if (clamped.wasClamped) clamped.alertMessage else null,
                    audioParams = AudioEditParams(
                        trimStartMs = clamped.startMs,
                        trimEndMs = clamped.endMs,
                        soundEffects = _uiState.value.audioParams.soundEffects
                    ),
                    isBusy = false,
                    statusMessage = when {
                        clamped.wasClamped -> "Audio is ${TimeFormat.formatPrecise(pcm.durationMs)} — auto-clamped to 00:10.00 for WhatsApp."
                        report.needsBoost -> "Imported audio is quiet (${report.rmsLabel}) — tap Auto-Balance."
                        else -> "Audio attached (${TimeFormat.formatPrecise(pcm.durationMs)})."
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
            val report = AudioProcessor.analyzeLoudness(pcm, _uiState.value.audioParams.normalizationTarget)
            _uiState.value = _uiState.value.copy(
                audioClipId = clip.id,
                audioLabel = clip.name,
                rawAudioBuffer = pcm,
                waveformPeaks = peaks,
                loudnessReport = report,
                peakDbfsLabel = report.peakLabel,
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

    fun toggleTag(tag: String) {
        val normalized = StickerTags.normalizeTag(tag)
        if (normalized.isEmpty()) return
        val current = _uiState.value.tags
        val exists = current.any { it.equals(normalized, ignoreCase = true) }
        val updated = if (exists) {
            current.filterNot { it.equals(normalized, ignoreCase = true) }
        } else if (current.size < StickerTags.MAX_TAGS) {
            current + normalized
        } else {
            current
        }
        _uiState.value = _uiState.value.copy(tags = updated)
    }

    fun addCustomTag(raw: String) {
        val normalized = StickerTags.normalizeTag(raw)
        if (normalized.isEmpty()) return
        val current = _uiState.value.tags
        if (current.any { it.equals(normalized, ignoreCase = true) } || current.size >= StickerTags.MAX_TAGS) return
        _uiState.value = _uiState.value.copy(tags = current + normalized)
    }

    fun removeTag(tag: String) {
        _uiState.value = _uiState.value.copy(
            tags = _uiState.value.tags.filterNot { it.equals(tag, ignoreCase = true) }
        )
    }

    fun toggleWhatsAppGuide() {
        _uiState.value = _uiState.value.copy(showWhatsAppGuide = !_uiState.value.showWhatsAppGuide)
        rerenderPreview()
    }

    fun toggleFavorite() {
        val next = !_uiState.value.isFavorite
        _uiState.value = _uiState.value.copy(
            isFavorite = next,
            statusMessage = if (next) "Pinned to widget favorites." else "Removed from widget favorites."
        )
        val id = _uiState.value.stickerId ?: return
        viewModelScope.launch {
            stickerRepository.setFavorite(id, next)
            VoiceStickerWidgetProvider.refreshAllWidgets(context)
        }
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
        val raw = _uiState.value.rawAudioBuffer
        val rawDuration = raw?.durationMs ?: 0L
        val prev = _uiState.value.audioParams
        val next = block(prev)
        val clamped = AudioProcessor.clampTrimWindow(
            proposedStartMs = next.trimStartMs,
            proposedEndMs = next.trimEndMs,
            totalDurationMs = rawDuration,
            activeHandle = TrimHandle.END,
            autoClampToLimit = _uiState.value.autoClampTo10s
        )
        val updatedParams = next.copy(trimStartMs = clamped.startMs, trimEndMs = clamped.endMs)
        _uiState.value = _uiState.value.copy(
            audioParams = updatedParams,
            trimAlertMessage = clamped.alertMessage
        )
        if (raw != null && (
                prev.voiceEffect != updatedParams.voiceEffect ||
                    prev.normalize != updatedParams.normalize ||
                    prev.normalizationTarget != updatedParams.normalizationTarget ||
                    prev.soundEffects != updatedParams.soundEffects
                )
        ) {
            refreshEffectWaveform(raw, updatedParams)
        }
    }

    fun applyAutoBalance(target: NormalizationTarget = _uiState.value.audioParams.normalizationTarget) {
        val raw = _uiState.value.rawAudioBuffer ?: return
        pushUndo()
        val before = AudioProcessor.analyzeLoudness(
            AudioProcessor.trim(raw, _uiState.value.audioParams.trimStartMs, _uiState.value.audioParams.trimEndMs),
            target
        )
        val nextParams = _uiState.value.audioParams.copy(
            normalize = true,
            normalizationTarget = target,
            volume = 1.0f
        )
        _uiState.value = _uiState.value.copy(
            audioParams = nextParams,
            statusMessage = "Auto-balanced to ${target.label} (${String.format(Locale.US, "%+.1f dB", before.recommendedGainDb)})."
        )
        refreshEffectWaveform(raw, nextParams)
    }

    fun previewSoundEffect(type: SoundEffectType) {
        viewModelScope.launch {
            val settings = settingsStore.settingsFlow.first()
            val sfxBuf = withContext(Dispatchers.Default) {
                SoundEffectLibrary.synthesize(type, AudioProcessor.TARGET_SAMPLE_RATE)
            }
            previewPlayer.play(viewModelScope, sfxBuf, settings.previewVolume)
        }
    }

    fun addSoundEffectMix(type: SoundEffectType, placement: SfxPlacement) {
        val state = _uiState.value
        val raw = state.rawAudioBuffer ?: return
        pushUndo()
        val trimmedLen = state.selectedAudioDurationMs
        val offsetMs = when (placement) {
            SfxPlacement.START -> 0L
            SfxPlacement.END -> (trimmedLen - type.durationMs / 2L).coerceIn(0L, (TimeFormat.MAX_AUDIO_DURATION_MS - 300L).coerceAtLeast(0L))
            SfxPlacement.PLAYHEAD -> previewPlayer.state.value.positionMs.coerceIn(0L, trimmedLen)
        }
        val nextList = (state.audioParams.soundEffects + SoundEffectMix(type = type, offsetMs = offsetMs, gain = 0.72f)).takeLast(6)
        val nextParams = state.audioParams.copy(soundEffects = nextList)
        _uiState.value = state.copy(
            audioParams = nextParams,
            statusMessage = "Mixed ${type.label} at ${TimeFormat.formatPrecise(offsetMs)}."
        )
        refreshEffectWaveform(raw, nextParams)
    }

    fun updateSoundEffectGain(mixId: String, gain: Float) {
        val raw = _uiState.value.rawAudioBuffer ?: return
        val nextList = _uiState.value.audioParams.soundEffects.map {
            if (it.id == mixId) it.copy(gain = gain.coerceIn(0.1f, 1.4f)) else it
        }
        val nextParams = _uiState.value.audioParams.copy(soundEffects = nextList)
        _uiState.value = _uiState.value.copy(audioParams = nextParams)
        refreshEffectWaveform(raw, nextParams)
    }

    fun removeSoundEffectMix(mixId: String) {
        val raw = _uiState.value.rawAudioBuffer ?: return
        pushUndo()
        val nextList = _uiState.value.audioParams.soundEffects.filterNot { it.id == mixId }
        val nextParams = _uiState.value.audioParams.copy(soundEffects = nextList)
        _uiState.value = _uiState.value.copy(audioParams = nextParams)
        refreshEffectWaveform(raw, nextParams)
    }

    private fun refreshEffectWaveform(raw: PcmBuffer, params: AudioEditParams) {
        viewModelScope.launch {
            val (peaks, report) = withContext(Dispatchers.Default) {
                val preview = AudioProcessor.applyEdits(raw, params)
                AudioProcessor.extractWaveformPeaks(preview, 72).toList() to
                    AudioProcessor.analyzeLoudness(preview, params.normalizationTarget)
            }
            _uiState.value = _uiState.value.copy(
                waveformPeaks = peaks,
                peakDbfsLabel = report.peakLabel,
                loudnessReport = report
            )
        }
    }

    fun createPackAndSaveSticker(
        packName: String,
        publisher: String = "Voice Sticker Studio",
        onSaved: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val created = packRepository.createPack(packName.trim().ifBlank { "My Voice Pack" }, publisher.ifBlank { "Voice Sticker Studio" })
            saveSticker(asDraft = false, targetPackId = created.id, onSaved = onSaved)
        }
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

    fun transcribeAttachedAudio(onNeedMicFallback: () -> Unit) {
        val raw = _uiState.value.rawAudioBuffer
        if (raw == null) {
            onNeedMicFallback()
            return
        }
        viewModelScope.launch {
            val wavFile = withContext(Dispatchers.IO) {
                val trimmed = AudioProcessor.applyEdits(raw, _uiState.value.audioParams, targetRate = 16_000)
                val tmp = storage.createTempFile("stt", "wav")
                WavCodec.write(trimmed, tmp)
                tmp
            }
            speechTranscriber.transcribeWavFileIfSupported(
                wavFile = wavFile,
                sampleRate = 16_000,
                onResult = { text ->
                    applyTranscribedCaption(text)
                    wavFile.delete()
                },
                onUnsupported = {
                    wavFile.delete()
                    onNeedMicFallback()
                }
            )
        }
    }

    fun startMicDictation() {
        speechTranscriber.startMicrophoneTranscription { text ->
            applyTranscribedCaption(text)
        }
    }

    fun stopTranscription() {
        speechTranscriber.stop()
    }

    private fun applyTranscribedCaption(rawText: String) {
        val cleaned = rawText.trim().take(120)
        if (cleaned.isEmpty()) return
        pushUndo()
        val current = _uiState.value.transform
        val anim = if (current.captionAnimation == CaptionAnimationStyle.NONE) {
            CaptionAnimationStyle.POP
        } else {
            current.captionAnimation
        }
        _uiState.value = _uiState.value.copy(
            transform = current.copy(captionText = cleaned, captionAnimation = anim),
            statusMessage = "Auto-caption added from speech!"
        )
    }

    private fun rerenderPreview() {
        val src = _uiState.value.sourceBitmap ?: return
        val transform = _uiState.value.transform
        val showWa = _uiState.value.showWhatsAppGuide
        viewModelScope.launch {
            val rendered = withContext(Dispatchers.Default) {
                runCatching {
                    // Omit static baked caption during live preview so AnimatedCaptionOverlay renders crisply
                    if (showWa) {
                        StickerImageProcessor.renderWhatsAppSticker(src, transform, includeStaticCaption = false)
                    } else {
                        StickerImageProcessor.renderInternalCanvas(src, transform, includeStaticCaption = false)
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
                        } else if (processedPcm.durationMs > TimeFormat.MAX_AUDIO_DURATION_MS) {
                            error("Processed audio exceeds 10.00 seconds (${TimeFormat.formatPrecise(processedPcm.durationMs)}). Trim it before saving.")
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
                        updatedAt = now,
                        stickerShapeId = state.transform.stickerShape.id,
                        borderFrameStyleId = state.transform.borderFrameStyle.id,
                        badgePresetId = state.transform.badgePreset.id,
                        badgeCustomText = state.transform.badgeCustomText,
                        badgePositionId = state.transform.badgePosition.id,
                        captionText = state.transform.captionText,
                        captionAnimationId = state.transform.captionAnimation.id,
                        captionPositionId = state.transform.captionPosition.id,
                        captionColorArgb = state.transform.captionColorArgb,
                        isFavorite = state.isFavorite,
                        tags = state.tags
                    )
                    stickerRepository.save(sticker)

                    if (!targetPackId.isNullOrBlank()) {
                        packRepository.addStickerToPack(targetPackId, stickerId)
                    }
                    stickerId
                }
            }.onSuccess { id ->
                VoiceStickerWidgetProvider.refreshAllWidgets(context)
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
        speechTranscriber.stop()
        super.onCleared()
    }
}
