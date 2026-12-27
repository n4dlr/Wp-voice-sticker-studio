package com.example.core.audio

import com.example.core.common.TimeFormat
import java.io.File

enum class ExportAudioFormat(val extension: String, val label: String, val description: String) {
    OPUS("opus", "Opus (.opus)", "Recommended by WhatsApp — best cross-platform support & tiny size"),
    M4A("m4a", "AAC (.m4a)", "Broad Android compatibility with automatic edit-list removal");

    companion object {
        fun fromExt(ext: String): ExportAudioFormat =
            entries.firstOrNull { it.extension.equals(ext, ignoreCase = true) } ?: OPUS
    }
}

data class EncodedAudioResult(
    val file: File,
    val format: ExportAudioFormat,
    val durationMs: Long,
    val sizeBytes: Long,
    val bitrateBps: Int,
    val fallbackNote: String? = null
)

/**
 * Encodes edited PCM audio into a WhatsApp Sound Sticker asset guaranteed to be:
 * - ≤ 10.00 seconds duration
 * - ≤ 256 KB hard file-size ceiling (adaptive bitrate retry)
 * - Valid `.opus` (Ogg/Opus) or `.m4a` (AAC-LC without `edts` edit list)
 */
object AudioEncoder {
    const val HARD_MAX_BYTES: Long = 262_144L // 256 KB hard WhatsApp ceiling
    const val RECOMMENDED_MAX_BYTES: Long = 102_400L // 100 KB target

    fun encodeForWhatsApp(
        buffer: PcmBuffer,
        outputDir: File,
        baseName: String,
        preferredFormat: ExportAudioFormat = ExportAudioFormat.OPUS
    ): Result<EncodedAudioResult> = runCatching {
        val durationCheck = AudioProcessor.validateDuration(buffer.durationMs)
        when (durationCheck) {
            is DurationValidationResult.Empty -> error("Audio clip is empty.")
            is DurationValidationResult.ExceedsLimit ->
                error("Audio exceeds 10 seconds (${TimeFormat.formatPrecise(durationCheck.durationMs)}). Trim it before exporting.")
            is DurationValidationResult.Valid -> Unit
        }

        val bitrates = intArrayOf(32_000, 24_000, 16_000)
        var usedFormat = preferredFormat
        var note: String? = null

        val tryOpus = preferredFormat == ExportAudioFormat.OPUS && OggOpusMuxer.isDeviceOpusEncoderAvailable()
        if (preferredFormat == ExportAudioFormat.OPUS && !tryOpus) {
            usedFormat = ExportAudioFormat.M4A
            note = "Opus encoder unavailable on this device; exported clean AAC (.m4a) with no edts edit list."
        }

        if (tryOpus) {
            for (bps in bitrates) {
                val target = File(outputDir, "$baseName.opus")
                val res = OggOpusMuxer.encode(buffer, target, bitrateBps = bps)
                if (res.isSuccess) {
                    val file = res.getOrThrow()
                    if (file.length() <= HARD_MAX_BYTES) {
                        return@runCatching EncodedAudioResult(
                            file = file,
                            format = ExportAudioFormat.OPUS,
                            durationMs = buffer.durationMs,
                            sizeBytes = file.length(),
                            bitrateBps = bps
                        )
                    }
                } else {
                    target.delete()
                    usedFormat = ExportAudioFormat.M4A
                    note = "Opus encoding fell back to clean AAC (.m4a) on this device."
                    break
                }
            }
        }

        // Encode M4A AAC-LC with adaptive bitrate fallback
        for (bps in bitrates) {
            val target = File(outputDir, "$baseName.m4a")
            val file = M4aAacEncoder.encode(buffer, target, bitrateBps = bps).getOrThrow()
            if (file.length() <= HARD_MAX_BYTES) {
                return@runCatching EncodedAudioResult(
                    file = file,
                    format = ExportAudioFormat.M4A,
                    durationMs = buffer.durationMs,
                    sizeBytes = file.length(),
                    bitrateBps = bps,
                    fallbackNote = note
                )
            }
        }
        error("Encoded audio exceeded WhatsApp's 256 KB maximum file size even at 16 kbps.")
    }
}
