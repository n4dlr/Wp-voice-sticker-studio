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

    private fun writeValidOpus(file: File, packetCount: Int = 100): File {
        // 20ms SILK packet TOC (config=1, code=0)
        val packets = List(packetCount) { byteArrayOf(0x08, 0x01, 0x02, 0x03) }
        OggOpusMuxer.writeOggOpus(file, packets, serial = 0x12345678)
        return file
    }

    private fun m4aHeader(): ByteArray =
        byteArrayOf(0, 0, 0, 20, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 'M'.code.toByte(), '4'.code.toByte(), 'A'.code.toByte(), ' '.code.toByte())

    @Test
    fun packValidator_enforcesMinMaxAndSoundConstraints() {
        val tray = tempFile("tray.png", 10_000, pngHeader())
        val webp = tempFile("s.webp", 20_000, webpHeader())
        val sound = writeValidOpus(File.createTempFile("vss_wa_", "_s.opus"), packetCount = 225) // 4.5s
        val badOgg = writeValidOpus(File.createTempFile("vss_wa_", "_s.ogg"), packetCount = 100)
        val hugeSound = tempFile("big.opus", 300_000, sound.readBytes())
        val fakeM4a = tempFile("fake.m4a", 4_000)
        val validM4a = tempFile("ok.m4a", 4_000, m4aHeader())
        val over10sOpus = writeValidOpus(File.createTempFile("vss_wa_", "_long.opus"), packetCount = 505) // 10.1s
        try {
            // Too few stickers (<3)
            val tooFew = WhatsAppPackValidator.validatePack(
                PackSpecInput("p1", "Pack", "Author", tray, false, listOf(
                    PackStickerSpecInput("S1", "s1.webp", webp, 512, 512, false, listOf("😀"))
                ))
            )
            assertFalse(tooFew.isValid)
            assertTrue(tooFew.blockingIssues.any { it.code == ValidationIssueCode.PACK_TOO_FEW_STICKERS })

            // Valid 3-sticker Sound Sticker pack (Opus + M4A)
            val valid = WhatsAppPackValidator.validatePack(
                PackSpecInput("p2", "Sound Pack", "Author", tray, false, listOf(
                    PackStickerSpecInput("S1", "s1.webp", webp, 512, 512, false, listOf("🎙️"), "s1.opus", sound, 4_500L),
                    PackStickerSpecInput("S2", "s2.webp", webp, 512, 512, false, listOf("🎙️"), "s2.opus", sound, 4_500L),
                    PackStickerSpecInput("S3", "s3.webp", webp, 512, 512, false, listOf("🎙️"), "s3.m4a", validM4a, 2_000L)
                ))
            )
            assertTrue("Expected valid pack, issues: ${valid.blockingIssues}", valid.isValid)

            // Rejects plain .ogg, >10s duration, >256KB file, and fake .m4a
            val badAudio = WhatsAppPackValidator.validatePack(
                PackSpecInput("p3", "Bad Audio", "Author", tray, false, listOf(
                    PackStickerSpecInput("S1", "s1.webp", webp, 512, 512, false, listOf("🎙️"), "a.ogg", badOgg, 2_000L),
                    PackStickerSpecInput("S2", "s2.webp", webp, 512, 512, false, listOf("🎙️"), "b.opus", over10sOpus, 2_000L), // lies about duration!
                    PackStickerSpecInput("S3", "s3.webp", webp, 512, 512, false, listOf("🎙️"), "c.opus", hugeSound, 5_000L),
                    PackStickerSpecInput("S4", "s4.webp", webp, 512, 512, false, listOf("🎙️"), "d.m4a", fakeM4a, 2_000L)
                ))
            )
            assertFalse(badAudio.isValid)
            val codes = badAudio.blockingIssues.map { it.code }.toSet()
            assertTrue(ValidationIssueCode.UNSUPPORTED_AUDIO_FORMAT in codes)
            assertTrue(ValidationIssueCode.AUDIO_EXCEEDS_10_SECONDS in codes)
            assertTrue(ValidationIssueCode.AUDIO_TOO_LARGE in codes)
            assertTrue(ValidationIssueCode.CORRUPTED_MEDIA_FILE in codes)

            // Rejects duplicate filenames and >128 char metadata
            val dupesAndLong = WhatsAppPackValidator.validatePack(
                PackSpecInput("p_long", "A".repeat(130), "Author", tray, false, listOf(
                    PackStickerSpecInput("S1", "same.webp", webp, 512, 512, false, listOf("😀"), "same.opus", sound, 2_000L),
                    PackStickerSpecInput("S2", "same.webp", webp, 512, 512, false, listOf("😀"), "same.opus", sound, 2_000L),
                    PackStickerSpecInput("S3", "s3.webp", webp, 512, 512, false, listOf("😀"))
                ))
            )
            assertFalse(dupesAndLong.isValid)
            assertTrue(dupesAndLong.blockingIssues.any { it.code == ValidationIssueCode.INVALID_PACK_METADATA })
            assertTrue(dupesAndLong.blockingIssues.any { it.code == ValidationIssueCode.INVALID_SOUND_FILENAME })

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
            listOf(tray, webp, sound, badOgg, hugeSound, fakeM4a, validM4a, over10sOpus).forEach { it.delete() }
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
