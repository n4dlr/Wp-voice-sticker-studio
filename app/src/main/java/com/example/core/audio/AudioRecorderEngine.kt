package com.example.core.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.example.core.common.TimeFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

enum class RecordingPhase { IDLE, RECORDING, PAUSED, COMPLETED, ERROR }

data class RecorderState(
    val phase: RecordingPhase = RecordingPhase.IDLE,
    val elapsedMs: Long = 0L,
    val maxDurationMs: Long = TimeFormat.MAX_AUDIO_DURATION_MS,
    val livePeaks: List<Float> = emptyList(),
    val currentLevel: Float = 0f,
    val rmsLevel: Float = 0f,
    val peakHoldLevel: Float = 0f,
    val isClipping: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Real microphone AudioRecord engine supporting Pause, Resume, Stop, Cancel,
 * live waveform visualization, and hard 10.00-second enforcement.
 */
class AudioRecorderEngine {

    private val _state = MutableStateFlow(RecorderState())
    val state: StateFlow<RecorderState> = _state.asStateFlow()

    private val isRecording = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)
    private var recordingJob: Job? = null
    @Volatile
    private var activeRecorder: AudioRecord? = null
    private val capturedChunks = mutableListOf<ShortArray>()
    @Volatile
    private var sampleRate: Int = 48_000
    @Volatile
    private var totalSamplesCaptured: Long = 0L
    private val chunkLock = Any()
    private val recorderLock = Any()

    @SuppressLint("MissingPermission")
    fun startRecording(scope: CoroutineScope, maxDurationMs: Long = TimeFormat.MAX_AUDIO_DURATION_MS) {
        if (isRecording.get()) return
        val safeMaxDurationMs = maxDurationMs.coerceIn(1L, TimeFormat.MAX_AUDIO_DURATION_MS)
        synchronized(chunkLock) {
            capturedChunks.clear()
            totalSamplesCaptured = 0L
        }
        val selected = findSupportedSampleRate()
        if (selected == null) {
            _state.value = RecorderState(
                phase = RecordingPhase.ERROR,
                errorMessage = "Microphone is unavailable or busy on this device."
            )
            return
        }
        val (rate, minBufSize) = selected
        sampleRate = rate
        val bufferSize = maxOf(minBufSize * 2, rate / 5 * 2)

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
        }.getOrNull()

        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder?.release() }
            _state.value = RecorderState(
                phase = RecordingPhase.ERROR,
                errorMessage = "Could not initialize microphone recorder."
            )
            return
        }

        synchronized(recorderLock) {
            activeRecorder = recorder
        }
        isRecording.set(true)
        isPaused.set(false)
        _state.value = RecorderState(phase = RecordingPhase.RECORDING, maxDurationMs = safeMaxDurationMs)

        recordingJob = scope.launch(Dispatchers.IO) {
            val readBuf = ShortArray((rate / 30).coerceAtLeast(256)) // ~33ms slices (30 fps real-time waveform)
            val maxSamples = (safeMaxDurationMs * rate) / 1000L
            val peaks = ArrayList<Float>(120)
            var peakHold = 0f
            try {
                recorder.startRecording()
                while (isActive && isRecording.get() && totalSamplesCaptured < maxSamples) {
                    if (isPaused.get()) {
                        Thread.sleep(25L)
                        continue
                    }
                    val count = recorder.read(readBuf, 0, readBuf.size)
                    if (count > 0) {
                        val remaining = (maxSamples - totalSamplesCaptured).toInt().coerceAtLeast(0)
                        val kept = minOf(count, remaining)
                        if (kept > 0) {
                            val slice = readBuf.copyOf(kept)
                            synchronized(chunkLock) {
                                capturedChunks.add(slice)
                                totalSamplesCaptured += kept
                            }
                            var localPeak = 0
                            var sumSq = 0.0
                            for (i in 0 until kept) {
                                val s = slice[i].toInt()
                                val a = abs(s)
                                if (a > localPeak) localPeak = a
                                sumSq += s.toDouble() * s.toDouble()
                            }
                            val norm = (localPeak.toFloat() / 24_000f).coerceIn(0.04f, 1f)
                            val rms = (kotlin.math.sqrt(sumSq / kept.toDouble()).toFloat() / 16_000f).coerceIn(0.02f, 1f)
                            peakHold = maxOf(norm, peakHold * 0.94f)
                            peaks.add(norm)
                            if (peaks.size > 96) peaks.removeAt(0)
                            val elapsed = (totalSamplesCaptured * 1000L) / rate
                            _state.value = RecorderState(
                                phase = RecordingPhase.RECORDING,
                                elapsedMs = elapsed.coerceAtMost(safeMaxDurationMs),
                                maxDurationMs = safeMaxDurationMs,
                                livePeaks = peaks.toList(),
                                currentLevel = norm,
                                rmsLevel = rms,
                                peakHoldLevel = peakHold,
                                isClipping = localPeak >= 30_000
                            )
                        }
                    } else if (count < 0) {
                        _state.value = RecorderState(
                            phase = RecordingPhase.ERROR,
                            errorMessage = "Audio recording interrupted (code $count)."
                        )
                        break
                    }
                }
            } finally {
                isRecording.set(false)
                isPaused.set(false)
                releaseRecorder(recorder)
                if (_state.value.phase != RecordingPhase.ERROR) {
                    val elapsed = (totalSamplesCaptured * 1000L) / sampleRate
                    _state.value = _state.value.copy(
                        phase = if (totalSamplesCaptured > 0) RecordingPhase.COMPLETED else RecordingPhase.IDLE,
                        elapsedMs = elapsed.coerceAtMost(safeMaxDurationMs),
                        currentLevel = 0f
                    )
                }
            }
        }
    }

    fun pauseRecording() {
        if (isRecording.get() && !isPaused.get()) {
            isPaused.set(true)
            _state.value = _state.value.copy(phase = RecordingPhase.PAUSED, currentLevel = 0f)
        }
    }

    fun resumeRecording() {
        if (isRecording.get() && isPaused.get()) {
            isPaused.set(false)
            _state.value = _state.value.copy(phase = RecordingPhase.RECORDING)
        }
    }

    fun stopAndBuildBuffer(): PcmBuffer? {
        isRecording.set(false)
        isPaused.set(false)
        val job = recordingJob
        recordingJob = null
        synchronized(recorderLock) {
            runCatching { activeRecorder?.stop() }
        }
        job?.cancel()
        return synchronized(chunkLock) {
            if (totalSamplesCaptured <= 0L) return@synchronized null
            val merged = ShortArray(totalSamplesCaptured.toInt())
            var offset = 0
            for (chunk in capturedChunks) {
                chunk.copyInto(merged, offset)
                offset += chunk.size
            }
            capturedChunks.clear()
            totalSamplesCaptured = 0L
            PcmBuffer(merged, sampleRate)
        }
    }

    fun consumeLastBuffer(): PcmBuffer? {
        return synchronized(chunkLock) {
            if (totalSamplesCaptured <= 0L) return@synchronized null
            val merged = ShortArray(totalSamplesCaptured.toInt())
            var offset = 0
            for (chunk in capturedChunks) {
                chunk.copyInto(merged, offset)
                offset += chunk.size
            }
            capturedChunks.clear()
            totalSamplesCaptured = 0L
            PcmBuffer(merged, sampleRate)
        }
    }

    fun cancelAndReset() {
        isRecording.set(false)
        isPaused.set(false)
        recordingJob?.cancel()
        recordingJob = null
        releaseRecorder(null)
        synchronized(chunkLock) {
            capturedChunks.clear()
            totalSamplesCaptured = 0L
        }
        _state.value = RecorderState()
    }

    private fun releaseRecorder(expected: AudioRecord?) {
        val toRelease = synchronized(recorderLock) {
            val current = activeRecorder ?: return
            if (expected != null && current !== expected) return
            activeRecorder = null
            current
        }
        runCatching { toRelease.stop() }
        runCatching { toRelease.release() }
    }

    private fun findSupportedSampleRate(): Pair<Int, Int>? {
        val candidates = intArrayOf(48_000, 44_100, 32_000, 16_000)
        for (rate in candidates) {
            val minSize = AudioRecord.getMinBufferSize(
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minSize > 0) return rate to minSize
        }
        return null
    }
}
