package com.example

import com.example.core.audio.AudioProcessor
import com.example.core.audio.Mp4EdtsStripper
import com.example.core.audio.OggOpusMuxer
import com.example.core.audio.PcmBuffer
import com.example.core.audio.WavCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OggOpusAndAudioHardeningTest {

    @Test
    fun writeOggOpus_producesRfc7845CompliantPagesWithValidCrcAndDurations() {
        val durationsMs = listOf(100L, 1_000L, 3_000L, 9_900L, 10_000L, 10_100L)
        for (ms in durationsMs) {
            val packetCount = (ms / 20L).toInt()
            val packets = List(packetCount) { byteArrayOf(0x08, 0x01, 0x02, 0x03) } // 20ms SILK
            val file = File.createTempFile("vss_opus_${ms}_", ".opus")
            try {
                OggOpusMuxer.writeOggOpus(
                    outFile = file,
                    packets = packets,
                    serial = 0x7A6B5C4D,
                    preSkip = 312,
                    totalSamples48k = (ms * 48L)
                )
                assertTrue("Expected valid Ogg/Opus for ${ms}ms", OggOpusMuxer.isValidOggOpusFile(file))
                val readDuration = OggOpusMuxer.readOggOpusDurationMs(file)
                assertEquals("Duration mismatch for ${ms}ms", ms, readDuration)

                val pages = OggOpusMuxer.parseOggPages(file.readBytes())
                assertNotNull(pages)
                assertTrue(pages!!.size >= 3)
                assertEquals(OggOpusMuxer.OGG_HEADER_BOS, pages.first().flags and OggOpusMuxer.OGG_HEADER_BOS)
                assertEquals(OggOpusMuxer.OGG_HEADER_EOS, pages.last().flags and OggOpusMuxer.OGG_HEADER_EOS)
                pages.forEachIndexed { idx, p ->
                    assertEquals("Sequence mismatch", idx, p.sequenceNumber)
                    assertEquals("Serial mismatch", 0x7A6B5C4D, p.serial)
                    assertTrue("RFC 3533 segment overflow: ${p.segmentCount}", p.segmentCount in 1..255)
                }
            } finally {
                file.delete()
            }
        }
    }

    @Test
    fun writeOggOpus_trimsNon20msAlignedDurationViaEosGranule() {
        val exactMs = 3_333L
        val exactSamples = exactMs * 48L
        val packetCount = 167 // 167 * 20ms = 3340ms > 3333ms
        val packets = List(packetCount) { byteArrayOf(0x08, 0x05) }
        val file = File.createTempFile("vss_non20_", ".opus")
        try {
            OggOpusMuxer.writeOggOpus(
                outFile = file,
                packets = packets,
                serial = 42,
                preSkip = 312,
                totalSamples48k = exactSamples
            )
            assertTrue(OggOpusMuxer.isValidOggOpusFile(file))
            assertEquals(exactMs, OggOpusMuxer.readOggOpusDurationMs(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun writeOggOpus_handlesMoreThan255SegmentsAndContinuationPages() {
        // Case 1: 300 small packets (300 segments total > 255)
        val manyFile = File.createTempFile("vss_many_", ".opus")
        // Case 2: Single giant packet (70,000 bytes -> 275 segments > 255)
        val giantFile = File.createTempFile("vss_giant_", ".opus")
        try {
            val manyPackets = List(300) { byteArrayOf(0x08, 0x11, 0x22) }
            OggOpusMuxer.writeOggOpus(manyFile, manyPackets, serial = 100)
            val manyPages = OggOpusMuxer.parseOggPages(manyFile.readBytes())!!
            assertTrue(manyPages.all { it.segmentCount <= 255 })
            assertEquals(6_000L, OggOpusMuxer.readOggOpusDurationMs(manyFile))

            val giantPacket = ByteArray(70_000) { idx -> if (idx == 0) 0x08 else (idx and 0x7F).toByte() }
            OggOpusMuxer.writeOggOpus(giantFile, listOf(giantPacket), serial = 101)
            val giantPages = OggOpusMuxer.parseOggPages(giantFile.readBytes())!!
            assertTrue("Giant packet must span continuation page", giantPages.size >= 4)
            assertTrue(giantPages.all { it.segmentCount <= 255 })
            assertEquals(-1L, giantPages[2].granulePosition)
            assertTrue((giantPages[3].flags and OggOpusMuxer.OGG_HEADER_CONT) != 0)
            assertTrue((giantPages.last().flags and OggOpusMuxer.OGG_HEADER_EOS) != 0)
        } finally {
            manyFile.delete()
            giantFile.delete()
        }
    }

    @Test
    fun isValidOggOpusFile_rejectsCorruptedCrcAndFakeHeaders() {
        val valid = File.createTempFile("vss_ok_", ".opus")
        val badCrc = File.createTempFile("vss_crc_", ".opus")
        val fake = File.createTempFile("vss_fake_", ".opus")
        try {
            OggOpusMuxer.writeOggOpus(valid, List(5) { byteArrayOf(0x08, 1) }, serial = 7)
            assertTrue(OggOpusMuxer.isValidOggOpusFile(valid))

            val flipped = valid.readBytes().also { it[it.lastIndex] = (it.last().toInt() xor 0xFF).toByte() }
            badCrc.writeBytes(flipped)
            assertFalse(OggOpusMuxer.isValidOggOpusFile(badCrc))
            assertNull(OggOpusMuxer.readOggOpusDurationMs(badCrc))

            fake.writeBytes("OggS".toByteArray() + ByteArray(24) + "OpusHead".toByteArray())
            assertFalse(OggOpusMuxer.isValidOggOpusFile(fake))
        } finally {
            listOf(valid, badCrc, fake).forEach { it.delete() }
        }
    }

    @Test
    fun wavCodec_handlesSilentAudioMultiRatesAndRejectsCorruptHeaders() {
        // Silent 48kHz audio roundtrip
        val silent = PcmBuffer(ShortArray(48_000), 48_000)
        val wavFile = File.createTempFile("vss_silent_", ".wav")
        try {
            WavCodec.write(silent, wavFile)
            val decoded = WavCodec.read(wavFile)
            assertEquals(48_000, decoded.sampleRate)
            assertEquals(1_000L, decoded.durationMs)
            assertEquals(0f, AudioProcessor.computePeakLevel(decoded), 0.0001f)
        } finally {
            wavFile.delete()
        }

        // Corrupted WAV with huge unsigned chunk size must not crash or hang
        val badBytes = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(56)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(1) // mono
            putInt(0) // invalid sample rate!
            putInt(0)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(-1) // 0xFFFFFFFF unsigned
        }.array()
        val failed = runCatching { WavCodec.readBytes(badBytes) }.isFailure
        assertTrue(failed)
    }

    @Test
    fun mp4EdtsStripper_handlesNegativeStcoAndMagicBytes() {
        val good = File.createTempFile("vss_m4a_", ".m4a")
        val bad = File.createTempFile("vss_bad_", ".m4a")
        try {
            good.writeBytes(byteArrayOf(0, 0, 0, 16, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 'M'.code.toByte(), '4'.code.toByte(), 'A'.code.toByte(), ' '.code.toByte()))
            bad.writeBytes("NOT_MP4_DATA_12345".toByteArray())
            assertTrue(Mp4EdtsStripper.hasM4aMagicBytes(good))
            assertFalse(Mp4EdtsStripper.hasM4aMagicBytes(bad))
        } finally {
            good.delete()
            bad.delete()
        }

        // Crafted stco with negative entry count inside moov+edts must not throw
        fun box(type: String, payload: ByteArray): ByteArray {
            val out = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.BIG_ENDIAN)
            out.putInt(8 + payload.size)
            out.put(type.toByteArray(Charsets.US_ASCII))
            out.put(payload)
            return out.array()
        }
        val stcoPayload = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putInt(0).putInt(-5).array()
        val moov = box("moov", box("edts", ByteArray(4)) + box("stco", stcoPayload))
        val mdat = box("mdat", ByteArray(8))
        val stripped = Mp4EdtsStripper.stripEdts(moov + mdat)
        assertFalse(Mp4EdtsStripper.containsEdts(stripped))
    }
}
