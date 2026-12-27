package com.example.core.audio

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure Kotlin 16-bit RIFF/WAVE reader & writer for lossless local editing and deterministic tests.
 */
object WavCodec {

    fun write(buffer: PcmBuffer, outFile: File): File {
        outFile.parentFile?.mkdirs()
        val dataSize = buffer.samples.size * 2
        val totalSize = 36 + dataSize
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put('R'.code.toByte()); put('I'.code.toByte()); put('F'.code.toByte()); put('F'.code.toByte())
            putInt(totalSize)
            put('W'.code.toByte()); put('A'.code.toByte()); put('V'.code.toByte()); put('E'.code.toByte())
            put('f'.code.toByte()); put('m'.code.toByte()); put('t'.code.toByte()); put(' '.code.toByte())
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // Mono
            putInt(buffer.sampleRate)
            putInt(buffer.sampleRate * 2) // Byte rate
            putShort(2) // Block align
            putShort(16) // Bits per sample
            put('d'.code.toByte()); put('a'.code.toByte()); put('t'.code.toByte()); put('a'.code.toByte())
            putInt(dataSize)
        }
        FileOutputStream(outFile).use { fos ->
            fos.write(header.array())
            val pcmBytes = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
            for (sample in buffer.samples) {
                pcmBytes.putShort(sample)
            }
            fos.write(pcmBytes.array())
        }
        return outFile
    }

    fun read(file: File): PcmBuffer {
        val bytes = FileInputStream(file).use { it.readBytes() }
        return readBytes(bytes)
    }

    fun readBytes(bytes: ByteArray): PcmBuffer {
        require(bytes.size >= 44) { "Invalid WAV file: header too short." }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val wave = String(bytes, 8, 4, Charsets.US_ASCII)
        require(riff == "RIFF" && wave == "WAVE") { "Unsupported file: not a valid RIFF WAVE file." }

        var offset = 12
        var channels = 1
        var sampleRate = 48000
        var bitsPerSample = 16
        var audioFormat = 1
        var dataOffset = -1
        var dataSize = 0

        while (offset + 8 <= bytes.size) {
            val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(offset + 4)
            if (chunkSize < 0) break
            val contentStart = offset + 8
            if (chunkId == "fmt " && chunkSize >= 16 && contentStart + 16 <= bytes.size) {
                audioFormat = buf.getShort(contentStart).toInt() and 0xFFFF
                channels = buf.getShort(contentStart + 2).toInt() and 0xFFFF
                sampleRate = buf.getInt(contentStart + 4)
                bitsPerSample = buf.getShort(contentStart + 14).toInt() and 0xFFFF
            } else if (chunkId == "data") {
                dataOffset = contentStart
                dataSize = minOf(chunkSize, bytes.size - contentStart)
                break
            }
            offset = contentStart + chunkSize + (chunkSize and 1)
        }

        require(audioFormat == 1) { "Only uncompressed PCM WAV files are supported directly." }
        require(bitsPerSample == 16) { "Only 16-bit PCM WAV files are supported directly." }
        require(channels >= 1 && sampleRate > 0 && dataOffset >= 0) { "Corrupted WAV structure." }

        val frameSize = channels * 2
        val frameCount = dataSize / frameSize
        val mono = ShortArray(frameCount)
        var pos = dataOffset
        for (i in 0 until frameCount) {
            var sum = 0
            for (c in 0 until channels) {
                sum += buf.getShort(pos + c * 2).toInt()
            }
            mono[i] = (sum / channels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            pos += frameSize
        }
        return PcmBuffer(mono, sampleRate)
    }

    /** Fast check without decoding the entire file. */
    fun isWavHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 44) return false
        return runCatching {
            val header = ByteArray(12)
            FileInputStream(file).use { it.read(header) }
            String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(header, 8, 4, Charsets.US_ASCII) == "WAVE"
        }.getOrDefault(false)
    }
}
