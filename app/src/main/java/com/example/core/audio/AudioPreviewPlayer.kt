package com.example.core.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

data class PlaybackState(
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

/**
 * Low-latency AudioTrack PCM player for exact trim-region & synchronized sticker preview.
 */
class AudioPreviewPlayer {

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val playingFlag = AtomicBoolean(false)
    private val trackLock = Any()
    private var playJob: Job? = null
    private var activeTrack: AudioTrack? = null

    fun play(
        scope: CoroutineScope,
        buffer: PcmBuffer,
        volume: Float = 1.0f,
        onComplete: () -> Unit = {}
    ) {
        stop()
        if (buffer.isEmpty || buffer.sampleRate <= 0) {
            onComplete()
            return
        }
        val minBuf = AudioTrack.getMinBufferSize(
            buffer.sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(buffer.sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull() ?: run {
            onComplete()
            return
        }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            onComplete()
            return
        }

        val clampedVol = volume.coerceIn(0f, 1f)
        runCatching { track.setVolume(clampedVol) }
        synchronized(trackLock) {
            activeTrack = track
        }
        playingFlag.set(true)
        val totalDuration = buffer.durationMs
        _state.value = PlaybackState(isPlaying = true, positionMs = 0L, durationMs = totalDuration)

        playJob = scope.launch(Dispatchers.IO) {
            val chunkSize = (buffer.sampleRate / 25).coerceAtLeast(512) // ~40ms updates
            var offset = 0
            try {
                track.play()
                while (isActive && playingFlag.get() && offset < buffer.samples.size) {
                    val count = minOf(chunkSize, buffer.samples.size - offset)
                    val written = track.write(buffer.samples, offset, count)
                    if (written <= 0) break
                    offset += written
                    val posMs = (offset.toLong() * 1000L) / buffer.sampleRate.toLong()
                    _state.value = PlaybackState(
                        isPlaying = true,
                        positionMs = posMs.coerceAtMost(totalDuration),
                        durationMs = totalDuration
                    )
                }
            } finally {
                playingFlag.set(false)
                releaseTrack(track)
                _state.value = PlaybackState(isPlaying = false, positionMs = 0L, durationMs = totalDuration)
                launch(Dispatchers.Main) { onComplete() }
            }
        }
    }

    fun stop() {
        playingFlag.set(false)
        playJob?.cancel()
        playJob = null
        releaseTrack(null)
        _state.value = _state.value.copy(isPlaying = false, positionMs = 0L)
    }

    private fun releaseTrack(expected: AudioTrack?) {
        val toRelease = synchronized(trackLock) {
            val current = activeTrack ?: return
            if (expected != null && current !== expected) return
            activeTrack = null
            current
        }
        runCatching { toRelease.pause() }
        runCatching { toRelease.flush() }
        runCatching { toRelease.stop() }
        runCatching { toRelease.release() }
    }
}
