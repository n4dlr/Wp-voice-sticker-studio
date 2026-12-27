package com.example

import com.example.core.audio.AudioEditParams
import com.example.core.audio.AudioProcessor
import com.example.core.audio.LoudnessStatus
import com.example.core.audio.NormalizationTarget
import com.example.core.audio.PcmBuffer
import com.example.core.audio.SoundEffectLibrary
import com.example.core.audio.SoundEffectMix
import com.example.core.audio.SoundEffectType
import com.example.core.common.TimeFormat
import com.example.domain.model.ExportStatus
import com.example.domain.model.Sticker
import com.example.domain.model.StickerTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class TagsSfxAndNormalizationTest {

    private fun sineBuffer(amp: Double, freqHz: Double = 440.0, durationMs: Long = 1_000L, rate: Int = 16_000): PcmBuffer {
        val len = ((durationMs * rate) / 1000L).toInt()
        val samples = ShortArray(len) { i ->
            (sin(2.0 * PI * freqHz * i / rate) * amp * Short.MAX_VALUE).toInt().toShort()
        }
        return PcmBuffer(samples, rate)
    }

    @Test
    fun stickerTags_normalizeDeduplicateAndMatchQueries() {
        val parsed = StickerTags.parseCsv("#Funny, funny, Meme;  Reaction , #A, B, C, D, E, F, G")
        assertEquals(StickerTags.MAX_TAGS, parsed.size)
        assertEquals("Funny", parsed[0])
        assertEquals("Meme", parsed[1])
        assertEquals("Reaction", parsed[2])

        val s = Sticker(
            id = "s1", name = "Monday Mood", emojis = listOf("😂"),
            sourceImagePath = "/src", previewPath = "/prev", whatsappWebpPath = "/wa.webp",
            audioClipId = null, audioPath = null, audioDurationMs = 0L, audioFormatExt = null,
            aspectRatioId = "1:1", customWidth = 512, customHeight = 512, fitModeId = "fit",
            scale = 1f, offsetX = 0f, offsetY = 0f, rotationDegrees = 0f,
            flipHorizontal = false, flipVertical = false, transparentCanvas = true,
            backgroundColorArgb = 0, removeBackground = false, bgTolerance = 0.16f,
            borderWidthPx = 4, borderColorArgb = -1, cropToSquareOnExport = false,
            isAnimated = false, exportStatus = ExportStatus.READY, createdAt = 0L, updatedAt = 0L,
            captionText = "Oh no bro", tags = listOf("Funny", "Work")
        )
        assertTrue(s.matchesQuery("#funny"))
        assertTrue(s.matchesQuery("work"))
        assertTrue(s.matchesQuery("😂"))
        assertTrue(s.matchesQuery("oh no"))
        assertFalse(s.matchesQuery("birthday"))
    }

    @Test
    fun soundEffectLibrary_synthesizesAllEmbeddedEffectsCleanly() {
        for (type in SoundEffectType.entries) {
            val buf = SoundEffectLibrary.synthesize(type, sampleRate = 16_000)
            assertTrue("${type.id} should not be empty", !buf.isEmpty)
            assertTrue("${type.id} duration should match spec", abs(buf.durationMs - type.durationMs) <= 40L)
            val peak = AudioProcessor.computePeakLevel(buf)
            assertTrue("${type.id} peak should be audible (> 0.3): $peak", peak > 0.3f)
            assertTrue("${type.id} peak should not clip (<= 0.96): $peak", peak <= 0.96f)
        }
    }

    @Test
    fun soundEffectLibrary_mixesAndCapsAtTenSecondsForWhatsApp() {
        val voice = sineBuffer(amp = 0.35, durationMs = 2_000L, rate = 16_000)
        val mixed = SoundEffectLibrary.mixOnto(
            base = voice,
            effects = listOf(
                SoundEffectMix(type = SoundEffectType.AIRHORN, offsetMs = 0L, gain = 0.9f),
                SoundEffectMix(type = SoundEffectType.RIMSHOT, offsetMs = 9_500L, gain = 0.9f)
            )
        )
        assertTrue("Mixed output must stay <= 10s", mixed.durationMs <= TimeFormat.MAX_AUDIO_DURATION_MS)
        val peak = AudioProcessor.computePeakLevel(mixed)
        assertTrue("Mixed peak should stay safely limited: $peak", peak <= 0.98f)
    }

    @Test
    fun autoNormalize_boostsQuietMicrophoneRecordingWithoutClipping() {
        val quiet = sineBuffer(amp = 0.04, durationMs = 1_000L, rate = 16_000)
        val before = AudioProcessor.analyzeLoudness(quiet, NormalizationTarget.PUNCHY)
        assertEquals(LoudnessStatus.VERY_QUIET, before.status)
        assertTrue("Quiet clip must request boost", before.needsBoost && before.recommendedGainDb > 10f)

        val balanced = AudioProcessor.autoNormalize(quiet, NormalizationTarget.PUNCHY)
        val after = AudioProcessor.analyzeLoudness(balanced, NormalizationTarget.PUNCHY)
        assertTrue("Auto-normalize must significantly increase RMS: ${before.rmsDbfs} -> ${after.rmsDbfs}", after.rmsDbfs > before.rmsDbfs + 10f)
        assertTrue("Auto-normalize must prevent clipping: ${after.peakLinear}", after.peakLinear <= 0.96f)

        val edited = AudioProcessor.applyEdits(
            quiet,
            AudioEditParams(
                trimStartMs = 0L,
                trimEndMs = 1_000L,
                normalize = true,
                normalizationTarget = NormalizationTarget.BALANCED,
                soundEffects = listOf(SoundEffectMix(type = SoundEffectType.LAUGH_TRACK, offsetMs = 200L, gain = 0.65f))
            )
        )
        assertTrue("Edited buffer with SFX must be audible and capped", edited.durationMs <= TimeFormat.MAX_AUDIO_DURATION_MS && !edited.isEmpty)
    }
}
