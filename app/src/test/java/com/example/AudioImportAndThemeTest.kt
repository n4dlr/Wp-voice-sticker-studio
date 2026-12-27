package com.example

import com.example.core.audio.AudioDecoder
import com.example.core.audio.WavCodec
import com.example.ui.theme.ThemePalette
import com.example.ui.theme.WorkspaceWavePattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudioImportAndThemeTest {

    private fun buildWav(
        audioFormat: Short,
        channels: Short,
        sampleRate: Int,
        bitsPerSample: Short,
        dataBytes: ByteArray
    ): ByteArray {
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = (channels * (bitsPerSample / 8)).toShort()
        return ByteBuffer.allocate(44 + dataBytes.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes.size)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(audioFormat)
            putShort(channels)
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign)
            putShort(bitsPerSample)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes.size)
            put(dataBytes)
        }.array()
    }

    @Test
    fun wavHeaderDetection_distinguishesRiffWaveFromMp3() {
        val wav = buildWav(1, 1, 16_000, 16, ByteArray(4))
        assertTrue(WavCodec.isWavHeaderBytes(wav))
        assertFalse(WavCodec.isWavHeaderBytes(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0, 0, 0, 0, 0, 0, 0)))
        assertFalse(WavCodec.isWavHeaderBytes(ByteArray(4)))
    }

    @Test
    fun wavCodec_decodes8Bit16Bit24BitAnd32BitFloat() {
        // 8-bit unsigned PCM: 128 ~ 0, 255 ~ +1
        val pcm8 = buildWav(1, 1, 16_000, 8, byteArrayOf(128.toByte(), 255.toByte()))
        val buf8 = WavCodec.readBytes(pcm8)
        assertEquals(2, buf8.samples.size)
        assertEquals(0, buf8.samples[0].toInt())
        assertTrue(buf8.samples[1] > 30_000)

        // 16-bit signed stereo PCM: (+16384, -16384) averages to 0
        val data16 = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(16384).putShort(-16384).array()
        val buf16 = WavCodec.readBytes(buildWav(1, 2, 44_100, 16, data16))
        assertEquals(1, buf16.samples.size)
        assertEquals(44_100, buf16.sampleRate)
        assertEquals(0, buf16.samples[0].toInt())

        // 24-bit signed PCM: 0x400000 (~ +0.5)
        val data24 = byteArrayOf(0x00, 0x00, 0x40)
        val buf24 = WavCodec.readBytes(buildWav(1, 1, 48_000, 24, data24))
        assertEquals(1, buf24.samples.size)
        assertTrue(buf24.samples[0] in 16_000..16_500)

        // 32-bit IEEE float PCM: +0.5f, -0.5f
        val dataFloat = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putFloat(0.5f).putFloat(-0.5f).array()
        val bufFloat = WavCodec.readBytes(buildWav(3, 1, 48_000, 32, dataFloat))
        assertEquals(2, bufFloat.samples.size)
        assertTrue(bufFloat.samples[0] in 16_000..16_500)
        assertTrue(bufFloat.samples[1] in -16_500..-16_000)
    }

    @Test
    fun audioImportMimeTypes_includeMp3AndWav() {
        val mimes = AudioDecoder.AUDIO_IMPORT_MIME_TYPES.toSet()
        assertTrue("audio/mpeg" in mimes)
        assertTrue("audio/mp3" in mimes)
        assertTrue("audio/wav" in mimes)
        assertTrue("audio/x-wav" in mimes)
    }

    @Test
    fun themePaletteAndWavePattern_lookupWithSafeFallbacks() {
        assertEquals(ThemePalette.entries.size, ThemePalette.entries.map { it.id }.toSet().size)
        assertEquals(ThemePalette.NEON_VIOLET, ThemePalette.fromId("neon_violet"))
        assertEquals(ThemePalette.MINT_STUDIO, ThemePalette.fromId("unknown_palette"))

        assertEquals(WorkspaceWavePattern.entries.size, WorkspaceWavePattern.entries.map { it.id }.toSet().size)
        assertEquals(WorkspaceWavePattern.OSCILLOSCOPE_GRID, WorkspaceWavePattern.fromId("oscilloscope_grid"))
        assertEquals(WorkspaceWavePattern.SINE_WAVES, WorkspaceWavePattern.fromId("unknown_pattern"))
    }
}
