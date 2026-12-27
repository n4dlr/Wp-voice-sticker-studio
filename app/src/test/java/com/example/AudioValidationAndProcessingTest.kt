package com.example

import com.example.core.audio.AudioEditParams
import com.example.core.audio.AudioProcessor
import com.example.core.audio.DurationValidationResult
import com.example.core.audio.PcmBuffer
import com.example.core.audio.WavCodec
import com.example.core.common.TimeFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class AudioValidationAndProcessingTest {

    private fun sineWave(durationMs: Long, sampleRate: Int = 16_000, amplitude: Float = 0.5f): PcmBuffer {
        val count = ((durationMs * sampleRate) / 1000L).toInt()
        val samples = ShortArray(count) { i ->
            (sin(2.0 * PI * 440.0 * i / sampleRate) * Short.MAX_VALUE * amplitude).toInt().toShort()
        }
        return PcmBuffer(samples, sampleRate)
    }

    @Test
    fun durationValidation_enforcesExactTenSecondCap() {
        assertTrue(AudioProcessor.validateDuration(0L) is DurationValidationResult.Empty)
        assertTrue(AudioProcessor.validateDuration(7_350L) is DurationValidationResult.Valid)
        assertTrue(AudioProcessor.validateDuration(10_000L) is DurationValidationResult.Valid)
        val over = AudioProcessor.validateDuration(10_001L)
        assertTrue(over is DurationValidationResult.ExceedsLimit)
        assertEquals("00:07.35 / 00:10.00", TimeFormat.formatWithLimit(7_350L))
    }

    @Test
    fun trimAndFades_produceExactDurationAndTaperedEdges() {
        val src = sineWave(durationMs = 5_000L, sampleRate = 16_000)
        val trimmed = AudioProcessor.applyEdits(
            src,
            AudioEditParams(trimStartMs = 1_000L, trimEndMs = 3_500L, fadeInMs = 200L, fadeOutMs = 200L)
        )
        assertEquals(2_500L, trimmed.durationMs)
        assertEquals(0, trimmed.samples.first().toInt())
        assertTrue(abs(trimmed.samples.last().toInt()) < 10)
    }

    @Test
    fun normalizeAndSilenceRemoval_workAccurately() {
        val sr = 16_000
        val pad = ShortArray(sr / 2) // 0.5s silence
        val quiet = sineWave(durationMs = 1_000L, sampleRate = sr, amplitude = 0.1f).samples
        val combined = PcmBuffer(pad + quiet + pad, sr)

        val cleaned = AudioProcessor.trimSilence(combined)
        assertTrue("Expected trimmed silence duration < 1.2s, got ${cleaned.durationMs}", cleaned.durationMs < 1_200L)

        val normalized = AudioProcessor.normalizePeak(cleaned, targetPeak = 0.9f)
        val maxAmp = normalized.samples.maxOf { abs(it.toInt()) }
        assertTrue("Expected peak near 90% FS, got $maxAmp", maxAmp > 25_000)
    }

    @Test
    fun wavCodec_roundTripsLosslessly() {
        val original = sineWave(durationMs = 500L, sampleRate = 16_000, amplitude = 0.4f)
        val tmp = File.createTempFile("vss_wav_test_", ".wav")
        try {
            WavCodec.write(original, tmp)
            assertTrue(WavCodec.isWavHeader(tmp))
            val decoded = WavCodec.read(tmp)
            assertEquals(original.sampleRate, decoded.sampleRate)
            assertEquals(original.samples.size, decoded.samples.size)
            assertEquals(original.samples[100], decoded.samples[100])
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun waveformPeaks_normalizedAndBounded() {
        val buf = sineWave(durationMs = 1_000L, sampleRate = 16_000)
        val peaks = AudioProcessor.extractWaveformPeaks(buf, 64)
        assertEquals(64, peaks.size)
        assertTrue(peaks.all { it in 0.0f..1.0f })
        assertTrue(peaks.maxOrNull() == 1.0f)
    }

    @Test
    fun clampTrimWindow_autoClampsBothHandlesToTenSecondsWithAlert() {
        // Dragging END past 10s
        val endClamp = AudioProcessor.clampTrimWindow(
            proposedStartMs = 2_000L,
            proposedEndMs = 15_000L,
            totalDurationMs = 20_000L,
            activeHandle = com.example.core.audio.TrimHandle.END,
            autoClampToLimit = true
        )
        assertTrue(endClamp.wasClamped)
        assertEquals(2_000L, endClamp.startMs)
        assertEquals(12_000L, endClamp.endMs)
        assertEquals(10_000L, endClamp.selectedDurationMs)
        assertTrue(endClamp.alertMessage?.contains("Auto-clamped") == true)

        // Dragging START left past 10s
        val startClamp = AudioProcessor.clampTrimWindow(
            proposedStartMs = 1_000L,
            proposedEndMs = 14_000L,
            totalDurationMs = 20_000L,
            activeHandle = com.example.core.audio.TrimHandle.START,
            autoClampToLimit = true
        )
        assertTrue(startClamp.wasClamped)
        assertEquals(4_000L, startClamp.startMs)
        assertEquals(14_000L, startClamp.endMs)
        assertEquals(10_000L, startClamp.selectedDurationMs)

        // Auto-clamp off still alerts user
        val warnOnly = AudioProcessor.clampTrimWindow(
            proposedStartMs = 0L,
            proposedEndMs = 13_000L,
            totalDurationMs = 20_000L,
            autoClampToLimit = false
        )
        assertEquals(13_000L, warnOnly.selectedDurationMs)
        assertTrue(warnOnly.alertMessage?.contains("exceeds") == true)

        // dBFS readout
        assertEquals("-∞ dB", AudioProcessor.formatDbfs(0f))
        assertEquals("0.0 dB", AudioProcessor.formatDbfs(1f))
    }
}
