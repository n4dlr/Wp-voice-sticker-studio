package com.example

import com.example.core.audio.AudioEditParams
import com.example.core.audio.AudioProcessor
import com.example.core.audio.PcmBuffer
import com.example.core.audio.VoiceEffectParams
import com.example.core.audio.VoiceEffectPreset
import com.example.core.audio.VoiceEffectProcessor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceEffectProcessorTest {

    private fun makeSineBuffer(
        sampleRate: Int = 48_000,
        durationMs: Int = 1_000,
        freqHz: Double = 440.0,
        amplitude: Double = 0.65
    ): PcmBuffer {
        val count = (sampleRate * durationMs) / 1000
        val samples = ShortArray(count) { i ->
            val v = sin(2.0 * PI * freqHz * i / sampleRate) * amplitude * Short.MAX_VALUE
            v.toInt().toShort()
        }
        return PcmBuffer(samples, sampleRate)
    }

    private fun rms(samples: ShortArray, from: Int = 0, to: Int = samples.size): Double {
        if (to <= from) return 0.0
        var sumSq = 0.0
        for (i in from until to) {
            val v = samples[i].toDouble() / Short.MAX_VALUE.toDouble()
            sumSq += v * v
        }
        return kotlin.math.sqrt(sumSq / (to - from))
    }

    @Test
    fun presetNone_returnsOriginalBufferUnchanged() {
        val src = makeSineBuffer(durationMs = 500)
        val params = VoiceEffectPreset.NONE.toParams()
        assertFalse(params.isActive)

        val out = VoiceEffectProcessor.apply(src, params)
        assertEquals(src.sampleRate, out.sampleRate)
        assertArrayEquals(src.samples, out.samples)
    }

    @Test
    fun pitchShiftPresets_preserveLengthAndAlterSignal() {
        val src = makeSineBuffer(durationMs = 600, freqHz = 330.0)

        for (preset in listOf(VoiceEffectPreset.CHIPMUNK, VoiceEffectPreset.DEEP)) {
            val out = VoiceEffectProcessor.apply(src, preset.toParams())
            assertEquals("Length must match for ${preset.name}", src.samples.size, out.samples.size)
            assertEquals(src.sampleRate, out.sampleRate)
            assertTrue("Output must be audible for ${preset.name}", rms(out.samples) > 0.1)

            var diffCount = 0
            for (i in src.samples.indices) {
                if (abs(src.samples[i] - out.samples[i]) > 200) diffCount++
                assertTrue(abs(out.samples[i].toInt()) <= Short.MAX_VALUE.toInt())
            }
            assertTrue("Effect ${preset.name} should materially alter samples", diffCount > src.samples.size / 3)
        }
    }

    @Test
    fun echo_addsDelayedEnergyTailWithinOriginalDuration() {
        val sampleRate = 48_000
        val totalSamples = sampleRate // 1.0 s
        val burstSamples = sampleRate / 5 // 200 ms tone followed by 800 ms silence
        val samples = ShortArray(totalSamples) { i ->
            if (i < burstSamples) {
                (sin(2.0 * PI * 440.0 * i / sampleRate) * 0.7 * Short.MAX_VALUE).toInt().toShort()
            } else {
                0
            }
        }
        val src = PcmBuffer(samples, sampleRate)
        val params = VoiceEffectPreset.ECHO.toParams()
        val out = VoiceEffectProcessor.apply(src, params)

        assertEquals(src.samples.size, out.samples.size)
        // Original silence region around 210ms–400ms should now contain delayed echo energy
        val tailStart = (0.21 * sampleRate).toInt()
        val tailEnd = (0.40 * sampleRate).toInt()
        assertTrue("Expected echo tail energy in silent region", rms(out.samples, tailStart, tailEnd) > 0.05)
    }

    @Test
    fun robotMegaphoneAndReverb_modifySignalWithoutClipping() {
        val src = makeSineBuffer(durationMs = 500, freqHz = 520.0, amplitude = 0.85)
        val presets = listOf(
            VoiceEffectPreset.ROBOT,
            VoiceEffectPreset.MEGAPHONE,
            VoiceEffectPreset.REVERB
        )
        for (preset in presets) {
            val out = VoiceEffectProcessor.apply(src, preset.toParams())
            assertEquals(src.samples.size, out.samples.size)
            assertTrue("Output must remain audible for ${preset.name}", rms(out.samples) > 0.08)

            var maxAbs = 0
            var totalDiff = 0L
            for (i in src.samples.indices) {
                val a = abs(out.samples[i].toInt())
                if (a > maxAbs) maxAbs = a
                totalDiff += abs(src.samples[i] - out.samples[i])
            }
            assertTrue("Peak must stay within limiter headroom for ${preset.name}", maxAbs <= Short.MAX_VALUE)
            assertTrue("Effect ${preset.name} must alter signal", totalDiff > 100_000L)
        }
    }

    @Test
    fun audioProcessorApplyEdits_appliesStackedEffectsWithinTenSecondLimit() {
        val src = makeSineBuffer(sampleRate = 48_000, durationMs = 10_000, freqHz = 300.0)
        val customEffect = VoiceEffectParams(
            preset = VoiceEffectPreset.CUSTOM,
            pitchSemitones = 4f,
            echoMix = 0.45f,
            echoDelayMs = 240,
            echoFeedback = 0.5f,
            robotMix = 0.5f,
            reverbMix = 0.35f,
            megaphone = true
        )
        val params = AudioEditParams(
            trimStartMs = 0L,
            trimEndMs = 10_000L,
            normalize = true,
            voiceEffect = customEffect
        )
        val out = AudioProcessor.applyEdits(src, params, targetRate = 48_000)

        assertTrue("Duration must stay <= 10s", out.durationMs <= 10_000L)
        assertEquals(src.samples.size, out.samples.size)
        assertTrue("Processed output must be audible", rms(out.samples) > 0.05)
    }

    @Test
    fun emptyBuffer_returnsSafely() {
        val empty = PcmBuffer(ShortArray(0), 48_000)
        val out = VoiceEffectProcessor.apply(empty, VoiceEffectPreset.ROBOT.toParams())
        assertTrue(out.isEmpty)
    }
}
