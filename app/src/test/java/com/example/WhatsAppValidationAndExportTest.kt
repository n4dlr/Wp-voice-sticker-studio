package com.example

import com.example.core.audio.Mp4EdtsStripper
import com.example.core.audio.OggOpusMuxer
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

    private fun tempFile(name: String, bytes: Int, header: ByteArray = ByteArray(0)): File {
        val f = File.createTempFile("vss_wa_", "_$name")
        val data = ByteArray(bytes)
        header.copyInto(data, 0, 0, minOf(header.size, data.size))
        f.writeBytes(data)
        return f
    }

    private fun pngHeader(): ByteArray =
        byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A)

    private fun webpHeader(): ByteArray =
        byteArrayOf(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            0, 0, 0, 0,
            'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte()
        )

    private fun oggOpusHeader(): ByteArray {
        val prefix = "OggS".toByteArray(Charsets.US_ASCII) + ByteArray(24) + "OpusHead".toByteArray(Charsets.US_ASCII)
        return prefix
    }

    @Test
    fun packValidator_enforcesMinMaxAndSoundConstraints() {
        val tray = tempFile("tray.png", 10_000, pngHeader())
        val webp = tempFile("s.webp", 20_000, webpHeader())
        val sound = tempFile("s.opus", 40_000, oggOpusHeader())
        val badOgg = tempFile("s.ogg", 20_000, oggOpusHeader())
        val hugeSound = tempFile("big.opus", 300_000, oggOpusHeader())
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
    fun packValidator_rejectsCorruptedHeaders() {
        val fakeTray = tempFile("tray.png", 5_000)
        val fakeWebp = tempFile("s.webp", 5_000)
        val fakeOpus = tempFile("s.opus", 5_000)
        try {
            val report = WhatsAppPackValidator.validatePack(
                PackSpecInput("p_bad", "Bad", "Author", fakeTray, false, (1..3).map {
                    PackStickerSpecInput("S$it", "s$it.webp", fakeWebp, 512, 512, false, listOf("🎙️"), "s$it.opus", fakeOpus, 2_000L)
                })
            )
            assertFalse(report.isValid)
            val codes = report.blockingIssues.map { it.code }.toSet()
            assertTrue(ValidationIssueCode.CORRUPTED_MEDIA_FILE in codes)
            assertTrue(ValidationIssueCode.STICKER_NOT_WEBP in codes)
        } finally {
            listOf(fakeTray, fakeWebp, fakeOpus).forEach { it.delete() }
        }
    }

    @Test
    fun opusPacketDuration_parsesRfc6716TocByteAccurately() {
        // config=0 (SILK 10ms), code=0 (1 frame) -> 480 samples
        assertEquals(480, OggOpusMuxer.computeOpusPacketDurationSamples(byteArrayOf(0x00)))
        // config=1 (SILK 20ms), code=0 (1 frame) -> 960 samples
        assertEquals(960, OggOpusMuxer.computeOpusPacketDurationSamples(byteArrayOf(0x08)))
        // config=3 (SILK 60ms), code=1 (2 frames) -> 5760 samples
        assertEquals(5760, OggOpusMuxer.computeOpusPacketDurationSamples(byteArrayOf(0x19)))
        // config=14 (Hybrid 10ms), code=0 -> 480 samples
        assertEquals(480, OggOpusMuxer.computeOpusPacketDurationSamples(byteArrayOf((14 shl 3).toByte())))
        // config=16 (CELT 2.5ms), code=0 -> 120 samples
        assertEquals(120, OggOpusMuxer.computeOpusPacketDurationSamples(byteArrayOf((16 shl 3).toByte())))
        // config=19 (CELT 20ms), code=3 (3 frames in byte[1]) -> 2880 samples
        assertEquals(2880, OggOpusMuxer.computeOpusPacketDurationSamples(byteArrayOf(((19 shl 3) or 3).toByte(), 3)))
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
