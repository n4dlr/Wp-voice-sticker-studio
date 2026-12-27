package com.example

import com.example.core.audio.Mp4EdtsStripper
import com.example.core.whatsapp.PackSpecInput
import com.example.core.whatsapp.PackStickerSpecInput
import com.example.core.whatsapp.ValidationIssueCode
import com.example.core.whatsapp.WhatsAppExportManager
import com.example.core.whatsapp.WhatsAppPackValidator
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WhatsAppValidationAndExportTest {

    private fun tempFile(name: String, bytes: Int): File {
        val f = File.createTempFile("vss_wa_", "_$name")
        f.writeBytes(ByteArray(bytes))
        return f
    }

    @Test
    fun packValidator_enforcesMinMaxAndSoundConstraints() {
        val tray = tempFile("tray.png", 10_000)
        val webp = tempFile("s.webp", 20_000)
        val sound = tempFile("s.opus", 40_000)
        val badOgg = tempFile("s.ogg", 20_000)
        val hugeSound = tempFile("big.opus", 300_000)
        try {
            // Too few stickers (<3)
            val tooFew = WhatsAppPackValidator.validatePack(
                PackSpecInput("p1", "Pack", "Author", tray, false, listOf(
                    PackStickerSpecInput("S1", "s1.webp", webp, 512, 512, false, listOf("😀"))
                ))
            )
            assertFalse(tooFew.isValid)
            assertTrue(tooFew.blockingIssues.any { it.code == ValidationIssueCode.PACK_TOO_FEW_STICKERS })

            // Valid 3-sticker Sound Sticker pack
            val valid = WhatsAppPackValidator.validatePack(
                PackSpecInput("p2", "Sound Pack", "Author", tray, false, (1..3).map {
                    PackStickerSpecInput("S$it", "s$it.webp", webp, 512, 512, false, listOf("🎙️"), "s$it.opus", sound, 4_500L)
                })
            )
            assertTrue("Expected valid pack, issues: ${valid.blockingIssues}", valid.isValid)

            // Rejects plain .ogg, >10s duration, and >256KB file
            val badAudio = WhatsAppPackValidator.validatePack(
                PackSpecInput("p3", "Bad Audio", "Author", tray, false, listOf(
                    PackStickerSpecInput("S1", "s1.webp", webp, 512, 512, false, listOf("🎙️"), "a.ogg", badOgg, 2_000L),
                    PackStickerSpecInput("S2", "s2.webp", webp, 512, 512, false, listOf("🎙️"), "b.opus", sound, 11_000L),
                    PackStickerSpecInput("S3", "s3.webp", webp, 512, 512, false, listOf("🎙️"), "c.opus", hugeSound, 5_000L)
                ))
            )
            assertFalse(badAudio.isValid)
            val codes = badAudio.blockingIssues.map { it.code }.toSet()
            assertTrue(ValidationIssueCode.UNSUPPORTED_AUDIO_FORMAT in codes)
            assertTrue(ValidationIssueCode.AUDIO_EXCEEDS_10_SECONDS in codes)
            assertTrue(ValidationIssueCode.AUDIO_TOO_LARGE in codes)

            // Rejects mixed static & animated
            val mixed = WhatsAppPackValidator.validatePack(
                PackSpecInput("p4", "Mixed", "Author", tray, false, listOf(
                    PackStickerSpecInput("S1", "s1.webp", webp, 512, 512, false, listOf("😀")),
                    PackStickerSpecInput("S2", "s2.webp", webp, 512, 512, true, listOf("😀")),
                    PackStickerSpecInput("S3", "s3.webp", webp, 512, 512, false, listOf("😀"))
                ))
            )
            assertFalse(mixed.isValid)
            assertTrue(mixed.blockingIssues.any { it.code == ValidationIssueCode.MIXED_STATIC_AND_ANIMATED })
        } finally {
            listOf(tray, webp, sound, badOgg, hugeSound).forEach { it.delete() }
        }
    }

    @Test
    fun contentsJson_includesOptionalSoundFileField() {
        val stickers = JSONArray().apply {
            put(JSONObject().apply {
                put("image_file", "sticker_1.webp")
                put("emojis", JSONArray(listOf("🎙️")))
                put("sound_file", "sound_1.opus")
            })
        }
        val jsonStr = WhatsAppExportManager.buildContentsJson(
            identifier = "pack_demo",
            name = "Demo Pack",
            publisher = "Studio",
            trayFileName = "tray_icon.png",
            imageDataVersion = 2,
            isAnimated = false,
            stickers = stickers
        )
        val parsed = JSONObject(jsonStr)
        assertEquals("pack_demo", parsed.getString("identifier"))
        assertEquals("sound_1.opus", parsed.getJSONArray("stickers").getJSONObject(0).getString("sound_file"))
    }

    @Test
    fun mp4EdtsStripper_detectsAndRemovesEdtsBox() {
        fun box(type: String, payload: ByteArray): ByteArray {
            val out = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.BIG_ENDIAN)
            out.putInt(8 + payload.size)
            out.put(type.toByteArray(Charsets.US_ASCII))
            out.put(payload)
            return out.array()
        }

        val edts = box("edts", ByteArray(12) { 1 })
        val mdia = box("mdia", ByteArray(8) { 2 })
        val trak = box("trak", edts + mdia)
        val moov = box("moov", trak)
        val mdat = box("mdat", ByteArray(16) { 3 })
        val sampleMp4 = ByteArrayOutputStream().apply { write(moov); write(mdat) }.toByteArray()

        assertTrue(Mp4EdtsStripper.containsEdts(sampleMp4))
        val stripped = Mp4EdtsStripper.stripEdts(sampleMp4)
        assertFalse(Mp4EdtsStripper.containsEdts(stripped))
        assertEquals(sampleMp4.size - edts.size, stripped.size)
    }
}
