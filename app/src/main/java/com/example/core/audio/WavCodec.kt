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

    private const val MAX_WAV_FILE_BYTES = 64L * 1024L * 1024L

    fun read(file: File): PcmBuffer {
        require(file.exists() && file.length() <= MAX_WAV_FILE_BYTES) {
            "WAV file is missing or exceeds 64 MB safety limit."
        }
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
            val chunkSize = buf.getInt(offset + 4).toLong() and 0xFFFFFFFFL
            val contentStart = offset + 8
            if (chunkId == "fmt " && chunkSize >= 16L && contentStart + 16 <= bytes.size) {
                audioFormat = buf.getShort(contentStart).toInt() and 0xFFFF
                channels = buf.getShort(contentStart + 2).toInt() and 0xFFFF
                sampleRate = buf.getInt(contentStart + 4)
                bitsPerSample = buf.getShort(contentStart + 14).toInt() and 0xFFFF
            } else if (chunkId == "data") {
                dataOffset = contentStart
                dataSize = minOf(chunkSize, (bytes.size - contentStart).toLong()).toInt()
                break
            }
            val next = contentStart.toLong() + chunkSize + (chunkSize and 1L)
            if (next <= offset.toLong() || next > bytes.size.toLong()) break
            offset = next.toInt()
        }

        val isPcm = audioFormat == 1
        val isFloat = audioFormat == 3
        require(isPcm || isFloat) { "Unsupported WAV encoding (format $audioFormat)." }
        require(
            (isPcm && bitsPerSample in setOf(8, 16, 24, 32)) ||
                (isFloat && bitsPerSample == 32)
        ) { "Unsupported WAV bit depth ($bitsPerSample-bit)." }
        require(channels in 1..16 && sampleRate in 1..384_000 && dataOffset >= 0) { "Corrupted WAV structure." }

        val bytesPerSample = bitsPerSample / 8
        val frameSize = channels * bytesPerSample
        val frameCount = dataSize / frameSize
        require(frameCount > 0) { "WAV file contains no audio samples." }

        val mono = ShortArray(frameCount)
        var pos = dataOffset
        if (isPcm && bitsPerSample == 16 && channels == 1) {
            for (i in 0 until frameCount) {
                mono[i] = buf.getShort(pos)
                pos += 2
            }
        } else {
            for (i in 0 until frameCount) {
                var sum = 0.0
                for (c in 0 until channels) {
                    val sampleOffset = pos + c * bytesPerSample
                    val normalized = when {
                        isFloat -> buf.getFloat(sampleOffset).toDouble().coerceIn(-1.0, 1.0)
                        bitsPerSample == 8 -> ((bytes[sampleOffset].toInt() and 0xFF) - 128) / 128.0
                        bitsPerSample == 16 -> buf.getShort(sampleOffset).toDouble() / 32768.0
                        bitsPerSample == 24 -> {
                            val b0 = bytes[sampleOffset].toInt() and 0xFF
                            val b1 = bytes[sampleOffset + 1].toInt() and 0xFF
                            val b2 = bytes[sampleOffset + 2].toInt() // sign-extended
                            val raw = (b2 shl 16) or (b1 shl 8) or b0
                            raw / 8388608.0
                        }
                        else -> buf.getInt(sampleOffset).toDouble() / 2147483648.0
                    }
                    sum += normalized
                }
                val avg = (sum / channels).coerceIn(-1.0, 1.0)
                mono[i] = (avg * Short.MAX_VALUE).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
                pos += frameSize
            }
        }
        return PcmBuffer(mono, sampleRate)
    }

    /** Fast header check from raw bytes. */
    fun isWavHeaderBytes(header: ByteArray): Boolean {
        if (header.size < 12) return false
        return String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(header, 8, 4, Charsets.US_ASCII) == "WAVE"
    }

    /** Fast check without decoding the entire file. */
    fun isWavHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 44) return false
        return runCatching {
            val header = ByteArray(12)
            FileInputStream(file).use { it.read(header) }
            isWavHeaderBytes(header)
        }.getOrDefault(false)
    }
}
