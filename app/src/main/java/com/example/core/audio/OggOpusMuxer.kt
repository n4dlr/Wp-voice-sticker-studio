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

import kotlin.random.Random

/**
 * Encodes mono 48 kHz PCM into WhatsApp-recommended Ogg/Opus (`.opus`) using Android MediaCodec
 * when an Opus hardware/software encoder is available (typically API 29+).
 * Writes RFC 7845 / RFC 3533 compliant OpusHead, OpusTags, continuation pages (<=255 segments/page),
 * continuous-granule timestamps, EOS end-trimming, and Ogg CRC-32 checksums.
 */
object OggOpusMuxer {

    internal const val OGG_HEADER_CONT: Int = 0x01
    internal const val OGG_HEADER_BOS: Int = 0x02
    internal const val OGG_HEADER_EOS: Int = 0x04
    internal const val OPUS_SAMPLE_RATE = 48_000
    internal const val FRAME_SAMPLES_20MS = 960 // 20ms @ 48 kHz
    internal const val DEFAULT_PRE_SKIP = 312
    private const val MAX_PAGE_SEGMENTS = 255
    private const val MAX_EMPTY_POLLS = 500
    private const val MAX_AUDIO_DURATION_MS = 10_000L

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
        require(buffer.durationMs <= MAX_AUDIO_DURATION_MS) {
            "Audio exceeds 10 seconds (${buffer.durationMs} ms)."
        }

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
        var preSkip = DEFAULT_PRE_SKIP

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
            var emptyPolls = 0

            while (!outputDone) {
                var madeProgress = false
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        madeProgress = true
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
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        madeProgress = true
                        codec.outputFormat.getByteBuffer("csd-1")?.let { csd1 ->
                            val copy = csd1.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                            if (copy.remaining() >= 8) {
                                val ns = copy.long
                                val derived = ((ns * OPUS_SAMPLE_RATE.toLong()) / 1_000_000_000L).toInt()
                                if (derived in 0..65_535) preSkip = derived
                            }
                        }
                    }
                    outIdx >= 0 -> {
                        madeProgress = true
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
                if (madeProgress) {
                    emptyPolls = 0
                } else {
                    emptyPolls++
                    check(emptyPolls <= MAX_EMPTY_POLLS) { "Opus encoder timed out before finishing." }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }

        require(packets.isNotEmpty()) { "Opus encoder produced no audio packets." }
        outFile.parentFile?.mkdirs()
        writeOggOpus(
            outFile = outFile,
            packets = packets,
            serial = Random.nextInt(),
            preSkip = preSkip,
            totalSamples48k = pcm48k.samples.size.toLong()
        )
        outFile
    }

    internal fun writeOggOpus(
        outFile: File,
        packets: List<ByteArray>,
        serial: Int = Random.nextInt(),
        preSkip: Int = DEFAULT_PRE_SKIP,
        channels: Int = 1,
        totalSamples48k: Long = -1L
    ) {
        require(packets.isNotEmpty()) { "Cannot write Ogg/Opus without packets." }
        val safePreSkip = preSkip.coerceIn(0, 65_535)
        val safeChannels = channels.coerceIn(1, 2)
        val maxEndGranule = if (totalSamples48k >= 0L) safePreSkip.toLong() + totalSamples48k else Long.MAX_VALUE

        FileOutputStream(outFile).use { fos ->
            var pageSeq = 0
            // Page 0: OpusHead (BOS)
            fos.write(
                buildOggPageFromSegments(
                    lacingBytes = encodePacketLacing(buildOpusHead(safeChannels, safePreSkip).size),
                    bodyBytes = buildOpusHead(safeChannels, safePreSkip),
                    granule = 0L,
                    serial = serial,
                    seq = pageSeq++,
                    flags = OGG_HEADER_BOS
                )
            )
            // Page 1: OpusTags
            val tags = buildOpusTags("VoiceStickerStudio")
            fos.write(
                buildOggPageFromSegments(
                    lacingBytes = encodePacketLacing(tags.size),
                    bodyBytes = tags,
                    granule = 0L,
                    serial = serial,
                    seq = pageSeq++,
                    flags = 0
                )
            )

            // Audio packets strictly paginated so page_segments <= 255 (RFC 3533)
            var granule = safePreSkip.toLong()
            val pageLacing = ByteArrayOutputStream()
            val pageBody = ByteArrayOutputStream()
            var pageHasCompletedPacket = false
            var pageIsContinuation = false

            fun flushPage(isFinalPage: Boolean) {
                if (pageLacing.size() == 0) return
                val flags = (if (pageIsContinuation) OGG_HEADER_CONT else 0) or
                    (if (isFinalPage) OGG_HEADER_EOS else 0)
                val pageGranule = when {
                    isFinalPage -> minOf(granule, maxEndGranule)
                    pageHasCompletedPacket -> granule
                    else -> -1L
                }
                fos.write(
                    buildOggPageFromSegments(
                        lacingBytes = pageLacing.toByteArray(),
                        bodyBytes = pageBody.toByteArray(),
                        granule = pageGranule,
                        serial = serial,
                        seq = pageSeq++,
                        flags = flags
                    )
                )
                pageLacing.reset()
                pageBody.reset()
                pageHasCompletedPacket = false
                pageIsContinuation = false
            }

            for (pIdx in packets.indices) {
                val pkt = packets[pIdx]
                val isLastPacket = pIdx == packets.lastIndex
                val pktLacing = encodePacketLacing(pkt.size)

                // If adding this packet would exceed 255 segments and the page already has data, flush first
                if (pageLacing.size() > 0 && pageLacing.size() + pktLacing.size > MAX_PAGE_SEGMENTS) {
                    flushPage(isFinalPage = false)
                }

                // Write packet across 1+ pages if it alone requires > 255 lacing segments
                var offset = 0
                var segIdx = 0
                while (segIdx < pktLacing.size) {
                    val room = MAX_PAGE_SEGMENTS - pageLacing.size()
                    if (room <= 0) {
                        flushPage(isFinalPage = false)
                        pageIsContinuation = true
                        continue
                    }
                    val takeSegs = minOf(room, pktLacing.size - segIdx)
                    for (s in 0 until takeSegs) {
                        val segLen = pktLacing[segIdx + s].toInt() and 0xFF
                        pageLacing.write(segLen)
                        if (segLen > 0) {
                            pageBody.write(pkt, offset, segLen)
                            offset += segLen
                        }
                    }
                    segIdx += takeSegs
                    if (segIdx < pktLacing.size) {
                        // Packet continues onto the next Ogg page
                        flushPage(isFinalPage = false)
                        pageIsContinuation = true
                    } else {
                        granule += computeOpusPacketDurationSamples(pkt).toLong()
                        pageHasCompletedPacket = true
                        if (isLastPacket) {
                            flushPage(isFinalPage = true)
                        }
                    }
                }
            }
        }
    }

    internal fun encodePacketLacing(packetSize: Int): ByteArray {
        require(packetSize >= 0) { "Packet size cannot be negative." }
        val lacing = ByteArrayOutputStream()
        var remaining = packetSize
        while (remaining >= 255) {
            lacing.write(255)
            remaining -= 255
        }
        lacing.write(remaining)
        return lacing.toByteArray()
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

    data class OggPageHeader(
        val offset: Int,
        val flags: Int,
        val granulePosition: Long,
        val serial: Int,
        val sequenceNumber: Int,
        val crc: Int,
        val segmentCount: Int,
        val headerSize: Int,
        val bodySize: Int,
        val nextOffset: Int
    )

    internal fun parseOggPages(bytes: ByteArray): List<OggPageHeader>? {
        val pages = mutableListOf<OggPageHeader>()
        var offset = 0
        while (offset < bytes.size) {
            if (offset + 27 > bytes.size) return null
            if (bytes[offset] != 'O'.code.toByte() ||
                bytes[offset + 1] != 'g'.code.toByte() ||
                bytes[offset + 2] != 'g'.code.toByte() ||
                bytes[offset + 3] != 'S'.code.toByte()
            ) {
                return null
            }
            if ((bytes[offset + 4].toInt() and 0xFF) != 0) return null
            val hdr = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val flags = bytes[offset + 5].toInt() and 0xFF
            val granule = hdr.getLong(offset + 6)
            val serial = hdr.getInt(offset + 14)
            val seq = hdr.getInt(offset + 18)
            val storedCrc = hdr.getInt(offset + 22)
            val segCount = bytes[offset + 26].toInt() and 0xFF
            val headerSize = 27 + segCount
            if (offset + headerSize > bytes.size) return null
            var bodySize = 0
            for (i in 0 until segCount) {
                bodySize += bytes[offset + 27 + i].toInt() and 0xFF
            }
            val nextOffset = offset + headerSize + bodySize
            if (nextOffset > bytes.size) return null

            // Verify CRC-32 with CRC field zeroed
            val pageCopy = bytes.copyOfRange(offset, nextOffset)
            pageCopy[22] = 0
            pageCopy[23] = 0
            pageCopy[24] = 0
            pageCopy[25] = 0
            val computedCrc = computeOggCrc32(pageCopy)
            if (computedCrc != storedCrc) return null

            pages.add(
                OggPageHeader(
                    offset = offset,
                    flags = flags,
                    granulePosition = granule,
                    serial = serial,
                    sequenceNumber = seq,
                    crc = storedCrc,
                    segmentCount = segCount,
                    headerSize = headerSize,
                    bodySize = bodySize,
                    nextOffset = nextOffset
                )
            )
            offset = nextOffset
        }
        return pages
    }

    /**
     * Validates an Ogg/Opus file strictly: capture pattern, page CRCs, BOS OpusHead (v1, 1-2 ch),
     * and OpusTags page present.
     */
    fun isValidOggOpusFile(file: File): Boolean {
        if (!file.exists() || file.length() < 47L || file.length() > 8L * 1024L * 1024L) return false
        return runCatching {
            val bytes = file.readBytes()
            val pages = parseOggPages(bytes) ?: return false
            if (pages.size < 2) return false
            val p0 = pages[0]
            if ((p0.flags and OGG_HEADER_BOS) == 0 || p0.bodySize < 19) return false
            val p0Body = p0.offset + p0.headerSize
            val headMagic = String(bytes, p0Body, 8, Charsets.US_ASCII)
            val version = bytes[p0Body + 8].toInt() and 0xFF
            val channels = bytes[p0Body + 9].toInt() and 0xFF
            if (headMagic != "OpusHead" || version != 1 || channels !in 1..2) return false

            val p1 = pages[1]
            if (p1.bodySize < 8) return false
            val p1Body = p1.offset + p1.headerSize
            val tagsMagic = String(bytes, p1Body, 8, Charsets.US_ASCII)
            tagsMagic == "OpusTags"
        }.getOrDefault(false)
    }

    /**
     * Reads the real playback duration (in ms) from an Ogg/Opus file using RFC 7845 granule math:
     * `(finalGranule - preSkip) * 1000 / 48000`. Returns null if the container is invalid.
     */
    fun readOggOpusDurationMs(file: File): Long? {
        if (!file.exists() || file.length() < 47L || file.length() > 8L * 1024L * 1024L) return null
        return runCatching {
            val bytes = file.readBytes()
            val pages = parseOggPages(bytes) ?: return null
            if (pages.size < 3) return null
            val p0 = pages[0]
            if ((p0.flags and OGG_HEADER_BOS) == 0 || p0.bodySize < 19) return null
            val p0Body = p0.offset + p0.headerSize
            if (String(bytes, p0Body, 8, Charsets.US_ASCII) != "OpusHead") return null
            val preSkip = ByteBuffer.wrap(bytes, p0Body + 10, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
            val lastGranule = pages.lastOrNull { it.granulePosition >= 0L }?.granulePosition ?: return null
            ((lastGranule - preSkip.toLong()).coerceAtLeast(0L) * 1000L) / OPUS_SAMPLE_RATE.toLong()
        }.getOrNull()
    }

    internal fun buildOpusHead(channels: Int, preSkip: Int): ByteArray {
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

    internal fun buildOpusTags(vendor: String): ByteArray {
        val vendorBytes = vendor.toByteArray(Charsets.UTF_8)
        return ByteBuffer.allocate(8 + 4 + vendorBytes.size + 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("OpusTags".toByteArray(Charsets.US_ASCII))
            putInt(vendorBytes.size)
            put(vendorBytes)
            putInt(0) // No user comments
        }.array()
    }

    private fun buildOggPageFromSegments(
        lacingBytes: ByteArray,
        bodyBytes: ByteArray,
        granule: Long,
        serial: Int,
        seq: Int,
        flags: Int
    ): ByteArray {
        require(lacingBytes.size <= MAX_PAGE_SEGMENTS) {
            "Ogg page segment count ${lacingBytes.size} exceeds RFC 3533 limit of 255."
        }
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
