package com.example.core.audio

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Encodes mono 48 kHz PCM into WhatsApp-recommended Ogg/Opus (`.opus`) using Android MediaCodec
 * when an Opus hardware/software encoder is available (typically API 29+).
 * Writes valid OpusHead, OpusTags, and continuous-granule Ogg pages with CRC-32.
 */
object OggOpusMuxer {

    private const val OGG_HEADER_BOS: Int = 0x02
    private const val OGG_HEADER_EOS: Int = 0x04
    private const val OPUS_SAMPLE_RATE = 48_000
    private const val FRAME_SAMPLES_20MS = 960 // 20ms @ 48 kHz
    private const val PRE_SKIP = 312

    fun isDeviceOpusEncoderAvailable(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return runCatching {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            list.codecInfos.any { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_AUDIO_OPUS, ignoreCase = true) }
            }
        }.getOrDefault(false)
    }

    fun encode(buffer: PcmBuffer, outFile: File, bitrateBps: Int = 32_000): Result<File> = runCatching {
        require(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "Opus encoding requires Android 10 (API 29) or newer."
        }
        require(!buffer.isEmpty) { "Cannot encode empty audio buffer." }

        val pcm48k = if (buffer.sampleRate == OPUS_SAMPLE_RATE) {
            buffer
        } else {
            AudioProcessor.resample(buffer, OPUS_SAMPLE_RATE)
        }

        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, OPUS_SAMPLE_RATE, 1).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, FRAME_SAMPLES_20MS * 4)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        val packets = mutableListOf<ByteArray>()

        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            val pcmBytes = ByteBuffer.allocate(pcm48k.samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (s in pcm48k.samples) pcmBytes.putShort(s)
            val raw = pcmBytes.array()

            val info = MediaCodec.BufferInfo()
            var inputOffset = 0
            var inputDone = false
            var outputDone = false
            var ptsUs = 0L

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            if (inputOffset >= raw.size) {
                                codec.queueInputBuffer(
                                    inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                val chunk = minOf(FRAME_SAMPLES_20MS * 2, minOf(inBuf.remaining(), raw.size - inputOffset))
                                inBuf.put(raw, inputOffset, chunk)
                                codec.queueInputBuffer(inIdx, 0, chunk, ptsUs, 0)
                                inputOffset += chunk
                                ptsUs = ((inputOffset / 2).toLong() * 1_000_000L) / OPUS_SAMPLE_RATE.toLong()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (outBuf != null && info.size > 0 && !isConfig) {
                        val packet = ByteArray(info.size)
                        outBuf.position(info.offset)
                        outBuf.get(packet)
                        packets.add(packet)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }

        require(packets.isNotEmpty()) { "Opus encoder produced no audio packets." }
        outFile.parentFile?.mkdirs()
        writeOggOpus(outFile, packets, serial = 0x56535331)
        outFile
    }

    private fun writeOggOpus(outFile: File, packets: List<ByteArray>, serial: Int) {
        FileOutputStream(outFile).use { fos ->
            var pageSeq = 0
            // Page 0: OpusHead (BOS)
            fos.write(buildOggPage(buildOpusHead(channels = 1, preSkip = PRE_SKIP), 0L, serial, pageSeq++, OGG_HEADER_BOS))
            // Page 1: OpusTags
            fos.write(buildOggPage(buildOpusTags("VoiceStickerStudio"), 0L, serial, pageSeq++, 0))

            // Audio packets grouped into Ogg pages (exact RFC 7845 48 kHz granule positions)
            var granule = PRE_SKIP.toLong()
            val maxPacketsPerPage = 25
            var index = 0
            while (index < packets.size) {
                val end = minOf(index + maxPacketsPerPage, packets.size)
                val pagePackets = packets.subList(index, end)
                for (pkt in pagePackets) {
                    granule += computeOpusPacketDurationSamples(pkt).toLong()
                }
                val flags = if (end == packets.size) OGG_HEADER_EOS else 0
                fos.write(buildOggPageMulti(pagePackets, granule, serial, pageSeq++, flags))
                index = end
            }
        }
    }

    /**
     * Parses RFC 6716 Opus packet TOC byte to determine exact packet duration in 48 kHz samples.
     * Falls back to 960 samples (20 ms) if packet is empty or malformed.
     */
    fun computeOpusPacketDurationSamples(packet: ByteArray): Int {
        if (packet.isEmpty()) return FRAME_SAMPLES_20MS
        val toc = packet[0].toInt() and 0xFF
        val config = (toc ushr 3) and 0x1F
        val code = toc and 0x03
        val frameSamples = when {
            config < 12 -> when (config % 4) { // SILK-only: 10/20/40/60 ms
                0 -> 480
                1 -> 960
                2 -> 1920
                else -> 2880
            }
            config < 16 -> if (config % 2 == 0) 480 else 960 // Hybrid: 10/20 ms
            else -> when (config % 4) { // CELT-only: 2.5/5/10/20 ms
                0 -> 120
                1 -> 240
                2 -> 480
                else -> 960
            }
        }
        val frameCount = when (code) {
            0 -> 1
            1, 2 -> 2
            else -> if (packet.size >= 2) (packet[1].toInt() and 0x3F).coerceAtLeast(1) else 1
        }
        return frameSamples * frameCount
    }

    /** Quick magic-byte check confirming an `.opus` file is a real Ogg/Opus container. */
    fun isValidOggOpusFile(file: File): Boolean {
        if (!file.exists() || file.length() < 47L) return false
        return runCatching {
            val header = ByteArray(minOf(128, file.length().toInt()))
            file.inputStream().use { it.read(header) }
            val startsWithOggS = header[0] == 'O'.code.toByte() &&
                header[1] == 'g'.code.toByte() &&
                header[2] == 'g'.code.toByte() &&
                header[3] == 'S'.code.toByte()
            val text = String(header, Charsets.ISO_8859_1)
            startsWithOggS && text.contains("OpusHead")
        }.getOrDefault(false)
    }

    private fun buildOpusHead(channels: Int, preSkip: Int): ByteArray {
        return ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("OpusHead".toByteArray(Charsets.US_ASCII))
            put(1) // Version
            put(channels.toByte())
            putShort(preSkip.toShort())
            putInt(OPUS_SAMPLE_RATE) // Input sample rate
            putShort(0) // Output gain
            put(0) // Channel mapping family 0 (mono/stereo)
        }.array()
    }

    private fun buildOpusTags(vendor: String): ByteArray {
        val vendorBytes = vendor.toByteArray(Charsets.UTF_8)
        return ByteBuffer.allocate(8 + 4 + vendorBytes.size + 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("OpusTags".toByteArray(Charsets.US_ASCII))
            putInt(vendorBytes.size)
            put(vendorBytes)
            putInt(0) // No user comments
        }.array()
    }

    private fun buildOggPage(packet: ByteArray, granule: Long, serial: Int, seq: Int, flags: Int): ByteArray {
        return buildOggPageMulti(listOf(packet), granule, serial, seq, flags)
    }

    private fun buildOggPageMulti(
        packets: List<ByteArray>,
        granule: Long,
        serial: Int,
        seq: Int,
        flags: Int
    ): ByteArray {
        val lacing = ByteArrayOutputStream()
        val body = ByteArrayOutputStream()
        for (pkt in packets) {
            var remaining = pkt.size
            while (remaining >= 255) {
                lacing.write(255)
                remaining -= 255
            }
            lacing.write(remaining)
            body.write(pkt)
        }
        val lacingBytes = lacing.toByteArray()
        val bodyBytes = body.toByteArray()
        val pageSize = 27 + lacingBytes.size + bodyBytes.size
        val page = ByteBuffer.allocate(pageSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("OggS".toByteArray(Charsets.US_ASCII))
            put(0) // stream_structure_version
            put(flags.toByte())
            putLong(granule)
            putInt(serial)
            putInt(seq)
            putInt(0) // CRC placeholder
            put(lacingBytes.size.toByte())
            put(lacingBytes)
            put(bodyBytes)
        }.array()

        val crc = computeOggCrc32(page)
        page[22] = (crc and 0xFF).toByte()
        page[23] = ((crc ushr 8) and 0xFF).toByte()
        page[24] = ((crc ushr 16) and 0xFF).toByte()
        page[25] = ((crc ushr 24) and 0xFF).toByte()
        return page
    }

    /** Standard Ogg CRC-32 lookup table (polynomial 0x04C11DB7, non-reflected, init=0). */
    private val crcTable: IntArray = IntArray(256) { i ->
        var r = i shl 24
        repeat(8) {
            r = if ((r and Int.MIN_VALUE) != 0) (r shl 1) xor 0x04C11DB7 else r shl 1
        }
        r
    }

    fun computeOggCrc32(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            crc = (crc shl 8) xor crcTable[((crc ushr 24) xor (b.toInt() and 0xFF)) and 0xFF]
        }
        return crc
    }
}
