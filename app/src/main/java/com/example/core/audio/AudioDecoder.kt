package com.example.core.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import java.io.File
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Decodes MP3, WAV, AAC, M4A, OGG, FLAC, and MP4 audio tracks into mono 16-bit PCM.
 * Caps decoded input duration to protect memory on mid-range devices (default 60s import cap
 * so users can pick a segment and trim down to the strict 10s final limit).
 */
class AudioDecoder(private val context: Context) {

    companion object {
        val AUDIO_IMPORT_MIME_TYPES = arrayOf(
            "audio/mpeg",
            "audio/mp3",
            "audio/wav",
            "audio/x-wav",
            "audio/wave",
            "audio/vnd.wave",
            "audio/*",
            "video/mp4"
        )
        private const val MAX_WAV_BYTES = 64L * 1024L * 1024L
        private const val MAX_EMPTY_POLLS = 500
    }

    fun decodeFile(file: File, maxDecodeSeconds: Int = 60): Result<PcmBuffer> = runCatching {
        require(file.exists() && file.length() > 0L) { "Selected audio file is empty or missing." }
        if (WavCodec.isWavHeader(file)) {
            val wav = WavCodec.read(file)
            val maxSamples = wav.sampleRate * maxDecodeSeconds
            return@runCatching if (wav.samples.size > maxSamples) {
                PcmBuffer(wav.samples.copyOf(maxSamples), wav.sampleRate)
            } else {
                wav
            }
        }
        decodeWithExtractor(maxDecodeSeconds) { extractor ->
            extractor.setDataSource(file.absolutePath)
        }
    }

    fun decodeUri(uri: Uri, maxDecodeSeconds: Int = 60): Result<PcmBuffer> = runCatching {
        // Fast-path: detect RIFF/WAVE directly so 8/16/24/32-bit & float WAV files decode cleanly on all devices
        val header = ByteArray(12)
        val headerRead = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.read(header) } ?: 0
        }.getOrDefault(0)
        if (headerRead >= 12 && WavCodec.isWavHeaderBytes(header)) {
            val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    total += n
                    require(total <= MAX_WAV_BYTES) { "WAV file exceeds 64 MB safety limit." }
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            } ?: error("Could not read selected WAV file.")
            val wav = WavCodec.readBytes(bytes)
            val maxSamples = wav.sampleRate * maxDecodeSeconds
            return@runCatching if (wav.samples.size > maxSamples) {
                PcmBuffer(wav.samples.copyOf(maxSamples), wav.sampleRate)
            } else {
                wav
            }
        }

        // Standard MediaExtractor path (MP3, AAC, M4A, OGG, FLAC, MP4)
        val direct = runCatching {
            decodeWithExtractor(maxDecodeSeconds) { extractor ->
                extractor.setDataSource(context, uri, null)
            }
        }
        if (direct.isSuccess) return@runCatching direct.getOrThrow()

        // Fallback: copy SAF URI (e.g., Downloads/third-party file managers) to a temp cache file
        val tempFile = File.createTempFile("imp_aud_", ".audio", context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 16 * 1024)
                }
            } ?: error("Cannot open selected audio file.")
            decodeFile(tempFile, maxDecodeSeconds).getOrThrow()
        } finally {
            tempFile.delete()
        }
    }

    private fun decodeWithExtractor(
        maxDecodeSeconds: Int,
        setSource: (MediaExtractor) -> Unit
    ): PcmBuffer {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            setSource(extractor)
            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val trackFormat = extractor.getTrackFormat(i)
                val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = trackFormat
                    break
                }
            }
            require(audioTrackIndex >= 0 && format != null) {
                "No supported audio track was found in this file."
            }
            val mime = format.getString(MediaFormat.KEY_MIME)
                ?: error("Unsupported audio format metadata.")
            val sampleRate = format.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 48_000)
            val channels = format.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 1).coerceAtLeast(1)
            val maxSamples = sampleRate.toLong() * maxDecodeSeconds.toLong()

            extractor.selectTrack(audioTrackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val outputChunks = ArrayList<ShortArray>()
            var totalMonoSamples = 0L
            var inputDone = false
            var outputDone = false
            var actualSampleRate = sampleRate
            var actualChannels = channels
            var emptyPolls = 0

            while (!outputDone && totalMonoSamples < maxSamples) {
                var madeProgress = false
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000L)
                    if (inIndex >= 0) {
                        madeProgress = true
                        val inBuffer = codec.getInputBuffer(inIndex)
                        if (inBuffer != null) {
                            val read = extractor.readSampleData(inBuffer, 0)
                            if (read < 0) {
                                codec.queueInputBuffer(
                                    inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(
                                    inIndex, 0, read, extractor.sampleTime.coerceAtLeast(0L), 0
                                )
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIndex >= 0 -> {
                        madeProgress = true
                        val outBuffer = codec.getOutputBuffer(outIndex)
                        if (outBuffer != null && bufferInfo.size > 0) {
                            outBuffer.position(bufferInfo.offset)
                            outBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            val pcmEncoding = codec.outputFormat.getIntegerOrDefault(
                                MediaFormat.KEY_PCM_ENCODING,
                                android.media.AudioFormat.ENCODING_PCM_16BIT
                            )
                            val isFloat = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                                pcmEncoding == android.media.AudioFormat.ENCODING_PCM_FLOAT
                            val monoChunk = decodePcmChunk(outBuffer, actualChannels, isFloat)
                            val remaining = (maxSamples - totalMonoSamples).toInt().coerceAtLeast(0)
                            val kept = if (monoChunk.size > remaining) monoChunk.copyOf(remaining) else monoChunk
                            if (kept.isNotEmpty()) {
                                outputChunks.add(kept)
                                totalMonoSamples += kept.size
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        madeProgress = true
                        val newFormat = codec.outputFormat
                        actualSampleRate = newFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, actualSampleRate)
                        actualChannels = newFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, actualChannels).coerceAtLeast(1)
                    }
                }
                if (madeProgress) {
                    emptyPolls = 0
                } else {
                    emptyPolls++
                    check(emptyPolls <= MAX_EMPTY_POLLS) { "Audio decoder timed out on corrupted media." }
                }
            }

            require(totalMonoSamples > 0L) { "Unable to decode audio samples from this file." }
            val merged = ShortArray(totalMonoSamples.toInt())
            var cursor = 0
            for (chunk in outputChunks) {
                val len = min(chunk.size, merged.size - cursor)
                chunk.copyInto(merged, cursor, 0, len)
                cursor += len
            }
            return PcmBuffer(merged, actualSampleRate)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun decodePcmChunk(
        buffer: java.nio.ByteBuffer,
        channels: Int,
        isFloat: Boolean
    ): ShortArray {
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        if (isFloat) {
            val floatCount = buffer.remaining() / 4
            val frameCount = floatCount / channels
            val mono = ShortArray(frameCount)
            for (i in 0 until frameCount) {
                var sum = 0f
                for (c in 0 until channels) {
                    sum += buffer.float
                }
                val avg = (sum / channels).coerceIn(-1f, 1f)
                mono[i] = (avg * Short.MAX_VALUE).toInt().toShort()
            }
            return mono
        }
        val shortCount = buffer.remaining() / 2
        val frameCount = shortCount / channels
        val mono = ShortArray(frameCount)
        for (i in 0 until frameCount) {
            var sum = 0
            for (c in 0 until channels) {
                sum += buffer.short.toInt()
            }
            mono[i] = (sum / channels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return mono
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, default: Int): Int {
        return if (containsKey(key)) getInteger(key) else default
    }
}
