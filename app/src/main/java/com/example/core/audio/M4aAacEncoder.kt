package com.example.core.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Encodes mono 16-bit PCM into WhatsApp-compatible AAC-LC `.m4a` with `edts` edit-list stripped.
 */
object M4aAacEncoder {

    private const val MAX_EMPTY_POLLS = 500
    private const val MAX_AUDIO_DURATION_MS = 10_000L

    fun encode(buffer: PcmBuffer, outFile: File, bitrateBps: Int = 32_000): Result<File> = runCatching {
        require(!buffer.isEmpty) { "Cannot encode empty audio buffer." }
        require(buffer.durationMs <= MAX_AUDIO_DURATION_MS) {
            "Audio exceeds 10 seconds (${buffer.durationMs} ms)."
        }
        outFile.parentFile?.mkdirs()
        if (outFile.exists()) outFile.delete()

        val targetRate = buffer.sampleRate.coerceIn(16_000, 48_000)
        val inputPcm = if (buffer.sampleRate == targetRate) {
            buffer
        } else {
            AudioProcessor.resample(buffer, targetRate)
        }
        val sampleRate = inputPcm.sampleRate
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var trackIndex = -1

        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            val pcmBytes = ByteBuffer.allocate(inputPcm.samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (s in inputPcm.samples) pcmBytes.putShort(s)
            val raw = pcmBytes.array()

            val info = MediaCodec.BufferInfo()
            var inputOffset = 0
            var inputDone = false
            var outputDone = false
            var presentationUs = 0L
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
                                    inIdx, 0, 0, presentationUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                val chunk = minOf(inBuf.remaining(), raw.size - inputOffset)
                                inBuf.put(raw, inputOffset, chunk)
                                codec.queueInputBuffer(inIdx, 0, chunk, presentationUs, 0)
                                inputOffset += chunk
                                val samplesWritten = (inputOffset / 2).toLong()
                                presentationUs = (samplesWritten * 1_000_000L) / sampleRate.toLong()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        madeProgress = true
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        madeProgress = true
                        val outBuf = codec.getOutputBuffer(outIdx)
                        val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (outBuf != null && info.size > 0 && !isConfig && muxerStarted) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            muxer.writeSampleData(trackIndex, outBuf, info)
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
                    check(emptyPolls <= MAX_EMPTY_POLLS) { "AAC encoder timed out before finishing." }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
        }

        require(outFile.exists() && outFile.length() > 0L) { "M4A encoding produced an empty file." }
        Mp4EdtsStripper.stripEdtsInPlace(outFile)
        outFile
    }
}
