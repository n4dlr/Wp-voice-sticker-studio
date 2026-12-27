package com.example.feature.audio

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.audio.AudioDecoder
import com.example.core.audio.AudioPreviewPlayer
import com.example.core.audio.AudioProcessor
import com.example.core.audio.PcmBuffer
import com.example.core.audio.VoiceEffectParams
import com.example.core.audio.VoiceEffectProcessor
import com.example.core.audio.WavCodec
import com.example.core.common.TimeFormat
import com.example.core.storage.MediaStorageManager
import com.example.data.repository.AudioRepository
import com.example.domain.model.AudioClip
import com.example.ui.components.EmptyStudioCard
import com.example.ui.components.InteractiveWaveformCanvas
import com.example.ui.components.MetricBadge
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioTopBar
import com.example.ui.theme.MonoTimeStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class AudioLibraryViewModel(
    private val audioRepository: AudioRepository,
    private val audioDecoder: AudioDecoder,
    private val storage: MediaStorageManager
) : ViewModel() {

    val clips: StateFlow<List<AudioClip>> = audioRepository.allClips
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val player = AudioPreviewPlayer()
    private val _playingClipId = MutableStateFlow<String?>(null)
    val playingClipId: StateFlow<String?> = _playingClipId.asStateFlow()

    fun saveRecordedBuffer(
        buffer: PcmBuffer,
        effectParams: VoiceEffectParams = VoiceEffectParams(),
        label: String = "Voice Recording"
    ) {
        viewModelScope.launch {
            _busy.value = true
            runCatching {
                withContext(Dispatchers.IO) {
                    val processed = if (effectParams.isActive) {
                        VoiceEffectProcessor.apply(buffer, effectParams)
                    } else {
                        buffer
                    }
                    val outFile = storage.createAudioFile("rec", "wav")
                    WavCodec.write(processed, outFile)
                    val peaks = AudioProcessor.extractWaveformPeaks(processed, 64)
                    val now = System.currentTimeMillis()
                    val effectSuffix = if (effectParams.isActive) " (${effectParams.preset.shortLabel})" else ""
                    val clip = AudioClip(
                        id = "aud_${UUID.randomUUID().toString().replace("-", "").take(10)}",
                        name = "$label$effectSuffix ${TimeFormat.formatPrecise(processed.durationMs)}",
                        filePath = outFile.absolutePath,
                        durationMs = processed.durationMs,
                        sampleRate = processed.sampleRate,
                        sizeBytes = outFile.length(),
                        sourceType = "RECORDED",
                        trimStartMs = 0L,
                        trimEndMs = processed.durationMs.coerceAtMost(TimeFormat.MAX_AUDIO_DURATION_MS),
                        volume = 1f,
                        fadeInMs = 0L,
                        fadeOutMs = 0L,
                        normalize = false,
                        removeSilence = false,
                        waveformPeaksCsv = peaks.joinToString(",") { "%.2f".format(java.util.Locale.US, it) },
                        createdAt = now
                    )
                    audioRepository.save(clip)
                }
            }.onSuccess {
                _message.value = "Saved recording to Audio Library."
            }.onFailure { err ->
                _message.value = err.message ?: "Could not save recording."
            }
            _busy.value = false
        }
    }

    fun importAudioUri(uri: Uri) {
        viewModelScope.launch {
            _busy.value = true
            runCatching {
                withContext(Dispatchers.IO) {
                    val displayName = storage.resolveDisplayName(uri)?.substringBeforeLast('.') ?: "Imported Audio"
                    val pcm = audioDecoder.decodeUri(uri, maxDecodeSeconds = 60).getOrThrow()
                    val outFile = storage.createAudioFile("imp", "wav")
                    WavCodec.write(pcm, outFile)
                    val peaks = AudioProcessor.extractWaveformPeaks(pcm, 64)
                    val now = System.currentTimeMillis()
                    val clip = AudioClip(
                        id = "aud_${UUID.randomUUID().toString().replace("-", "").take(10)}",
                        name = displayName.take(36),
                        filePath = outFile.absolutePath,
                        durationMs = pcm.durationMs,
                        sampleRate = pcm.sampleRate,
                        sizeBytes = outFile.length(),
                        sourceType = "IMPORTED",
                        trimStartMs = 0L,
                        trimEndMs = pcm.durationMs.coerceAtMost(TimeFormat.MAX_AUDIO_DURATION_MS),
                        volume = 1f,
                        fadeInMs = 0L,
                        fadeOutMs = 0L,
                        normalize = false,
                        removeSilence = false,
                        waveformPeaksCsv = peaks.joinToString(",") { "%.2f".format(java.util.Locale.US, it) },
                        createdAt = now
                    )
                    audioRepository.save(clip)
                    pcm.durationMs > TimeFormat.MAX_AUDIO_DURATION_MS
                }
            }.onSuccess { needsTrim ->
                _message.value = if (needsTrim) {
                    "Imported! Audio exceeds 10s — trim inside the Voice Sticker Editor before exporting."
                } else {
                    "Audio imported to library."
                }
            }.onFailure { err ->
                _message.value = err.message ?: "Unsupported or corrupted audio file."
            }
            _busy.value = false
        }
    }

    fun togglePlayback(clip: AudioClip, volume: Float = 1f) {
        if (_playingClipId.value == clip.id && player.state.value.isPlaying) {
            player.stop()
            _playingClipId.value = null
            return
        }
        viewModelScope.launch {
            val buf = withContext(Dispatchers.IO) {
                val f = File(clip.filePath)
                if (!f.exists()) null
                else audioDecoder.decodeFile(f).getOrNull()
            } ?: run {
                _message.value = "Audio file is unavailable."
                return@launch
            }
            _playingClipId.value = clip.id
            player.play(viewModelScope, buf, volume) {
                _playingClipId.value = null
            }
        }
    }

    fun deleteClip(clip: AudioClip) {
        if (_playingClipId.value == clip.id) {
            player.stop()
            _playingClipId.value = null
        }
        viewModelScope.launch {
            audioRepository.delete(clip.id)
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    override fun onCleared() {
        player.stop()
        super.onCleared()
    }
}

@Composable
fun AudioLibraryScreen(
    viewModel: AudioLibraryViewModel,
    previewVolume: Float = 1f,
    onCreateStickerWithAudio: ((String) -> Unit)? = null,
    onBack: () -> Unit
) {
    val clips by viewModel.clips.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val playingId by viewModel.playingClipId.collectAsStateWithLifecycle()
    val playState by viewModel.player.state.collectAsStateWithLifecycle()
    var showRecorder by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importAudioUri(uri)
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.player.stop() }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StudioTopBar(
            title = "Audio Library",
            subtitle = "${clips.size} clips stored locally",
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
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StudioPrimaryButton(
                            label = "Record Voice",
                            icon = Icons.Rounded.Mic,
                            onClick = { showRecorder = true },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("audio_lib_record_button")
                        )
                        OutlinedButton(
                            onClick = { importLauncher.launch(AudioDecoder.AUDIO_IMPORT_MIME_TYPES) },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("audio_lib_import_button"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Import MP3/WAV")
                        }
                    }
                }

                if (busy) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("Processing audio locally...", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                if (!message.isNullOrBlank()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = message.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp)
                            )
                        }
                    }
                }

                if (clips.isEmpty()) {
                    item {
                        EmptyStudioCard(
                            title = "No audio clips yet",
                            message = "Record up to 10 seconds directly from your microphone, or import MP3, WAV, AAC, M4A, OGG, FLAC, or MP4 audio tracks.",
                            icon = Icons.Rounded.GraphicEq,
                            actionLabel = "Record First Clip",
                            onAction = { showRecorder = true }
                        )
                    }
                } else {
                    items(clips, key = { it.id }) { clip ->
                        val isPlaying = playingId == clip.id && playState.isPlaying
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = { viewModel.togglePlayback(clip, previewVolume) }
                                    ) {
                                        Icon(
                                            if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                            contentDescription = if (isPlaying) "Stop" else "Play",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = clip.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = TimeFormat.formatWithLimit(clip.durationMs),
                                                style = MonoTimeStyle,
                                                color = if (clip.durationMs > TimeFormat.MAX_AUDIO_DURATION_MS) {
                                                    MaterialTheme.colorScheme.error
                                                } else {
                                                    MaterialTheme.colorScheme.primary
                                                }
                                            )
                                            MetricBadge(
                                                label = TimeFormat.formatBytes(clip.sizeBytes),
                                                color = MaterialTheme.colorScheme.tertiary
                                            )
                                        }
                                    }
                                    IconButton(onClick = { viewModel.deleteClip(clip) }) {
                                        Icon(
                                            Icons.Rounded.Delete,
                                            contentDescription = "Delete clip",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                InteractiveWaveformCanvas(
                                    peaks = clip.waveformPeaks,
                                    totalDurationMs = clip.durationMs.coerceAtLeast(1L),
                                    trimStartMs = clip.trimStartMs,
                                    trimEndMs = clip.trimEndMs.coerceAtMost(clip.durationMs),
                                    playheadMs = if (isPlaying) playState.positionMs else 0L,
                                    modifier = Modifier.height(54.dp)
                                )
                                if (clip.durationMs > TimeFormat.MAX_AUDIO_DURATION_MS) {
                                    Text(
                                        text = "Exceeds 10.00s WhatsApp cap — trim inside the editor before export.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                if (onCreateStickerWithAudio != null) {
                                    OutlinedButton(
                                        onClick = { onCreateStickerWithAudio(clip.id) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Use in Voice Sticker")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRecorder) {
        AudioRecorderSheet(
            previewVolume = previewVolume,
            onUseRecording = { buffer, effectParams ->
                showRecorder = false
                viewModel.saveRecordedBuffer(buffer, effectParams)
            },
            onDismiss = { showRecorder = false }
        )
    }
}
