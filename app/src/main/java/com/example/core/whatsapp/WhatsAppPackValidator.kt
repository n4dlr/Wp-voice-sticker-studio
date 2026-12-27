package com.example.core.whatsapp

import com.example.core.audio.Mp4EdtsStripper
import com.example.core.audio.OggOpusMuxer
import com.example.core.common.FileUtils
import com.example.core.common.TimeFormat
import java.io.File

enum class ValidationIssueCode {
    PACK_TOO_FEW_STICKERS,
    PACK_TOO_MANY_STICKERS,
    MIXED_STATIC_AND_ANIMATED,
    INVALID_PACK_METADATA,
    MISSING_TRAY_ICON,
    TRAY_ICON_TOO_LARGE,
    MISSING_STICKER_FILE,
    STICKER_FILE_TOO_LARGE,
    STICKER_NOT_WEBP,
    INVALID_STICKER_DIMENSIONS,
    UNSUPPORTED_AUDIO_FORMAT,
    AUDIO_EXCEEDS_10_SECONDS,
    AUDIO_TOO_LARGE,
    AUDIO_M4A_CONTAINS_EDTS,
    INVALID_SOUND_FILENAME,
    MISSING_AUDIO_FILE,
    CORRUPTED_MEDIA_FILE
}

data class ValidationIssue(
    val code: ValidationIssueCode,
    val message: String,
    val isBlocking: Boolean = true,
    val stickerName: String? = null
)

data class PackValidationReport(
    val isValid: Boolean,
    val issues: List<ValidationIssue>
) {
    val blockingIssues: List<ValidationIssue> get() = issues.filter { it.isBlocking }
    val warnings: List<ValidationIssue> get() = issues.filter { !it.isBlocking }
}

data class PackStickerSpecInput(
    val name: String,
    val fileName: String,
    val file: File?,
    val widthPx: Int,
    val heightPx: Int,
    val isAnimated: Boolean,
    val emojis: List<String>,
    val soundFileName: String? = null,
    val soundFile: File? = null,
    val soundDurationMs: Long = 0L
)

data class PackSpecInput(
    val identifier: String,
    val name: String,
    val publisher: String,
    val trayIconFile: File?,
    val isAnimated: Boolean,
    val stickers: List<PackStickerSpecInput>
)

/**
 * Pure Kotlin validator enforcing every official WhatsApp sticker pack and Sound Sticker constraint.
 * Remember: if ANY sound file in a pack fails validation, WhatsApp rejects the entire pack.
 */
object WhatsAppPackValidator {

    fun validatePack(input: PackSpecInput): PackValidationReport {
        val issues = mutableListOf<ValidationIssue>()

        if (input.identifier.isBlank() || input.name.isBlank() || input.publisher.isBlank()) {
            issues.add(
                ValidationIssue(
                    ValidationIssueCode.INVALID_PACK_METADATA,
                    "Pack ID, name, and publisher are required."
                )
            )
        } else {
            if (!FileUtils.isSafeFileName(input.identifier) || input.identifier.contains(' ')) {
                issues.add(
                    ValidationIssue(
                        ValidationIssueCode.INVALID_PACK_METADATA,
                        "Pack ID '${input.identifier}' contains invalid characters."
                    )
                )
            }
            if (input.identifier.length > 128 || input.name.length > 128 || input.publisher.length > 128) {
                issues.add(
                    ValidationIssue(
                        ValidationIssueCode.INVALID_PACK_METADATA,
                        "Pack ID, name, and publisher must each be 128 characters or fewer."
                    )
                )
            }
        }

        if (input.stickers.size < WhatsAppSpec.MIN_STICKERS_PER_PACK) {
            issues.add(
                ValidationIssue(
                    ValidationIssueCode.PACK_TOO_FEW_STICKERS,
                    "WhatsApp requires at least ${WhatsAppSpec.MIN_STICKERS_PER_PACK} stickers per pack (currently ${input.stickers.size})."
                )
            )
        }
        if (input.stickers.size > WhatsAppSpec.MAX_STICKERS_PER_PACK) {
            issues.add(
                ValidationIssue(
                    ValidationIssueCode.PACK_TOO_MANY_STICKERS,
                    "WhatsApp allows at most ${WhatsAppSpec.MAX_STICKERS_PER_PACK} stickers per pack (currently ${input.stickers.size})."
                )
            )
        }

        val tray = input.trayIconFile
        if (tray == null || !tray.exists() || tray.length() <= 0L) {
            issues.add(
                ValidationIssue(
                    ValidationIssueCode.MISSING_TRAY_ICON,
                    "Pack tray icon (96×96 PNG/WebP) is missing."
                )
            )
        } else {
            if (tray.length() > WhatsAppSpec.MAX_TRAY_ICON_BYTES) {
                issues.add(
                    ValidationIssue(
                        ValidationIssueCode.TRAY_ICON_TOO_LARGE,
                        "Tray icon is ${TimeFormat.formatBytes(tray.length())} (max 50 KB)."
                    )
                )
            }
            if (!hasPngMagicBytes(tray) && !hasWebpMagicBytes(tray)) {
                issues.add(
                    ValidationIssue(
                        ValidationIssueCode.CORRUPTED_MEDIA_FILE,
                        "Tray icon is not a valid PNG or WebP image."
                    )
                )
            } else {
                val trayDims = readImageDimensions(tray)
                if (trayDims != null && (trayDims.first != WhatsAppSpec.TRAY_ICON_WIDTH_PX || trayDims.second != WhatsAppSpec.TRAY_ICON_HEIGHT_PX)) {
                    issues.add(
                        ValidationIssue(
                            ValidationIssueCode.INVALID_STICKER_DIMENSIONS,
                            "Tray icon must be ${WhatsAppSpec.TRAY_ICON_WIDTH_PX}×${WhatsAppSpec.TRAY_ICON_HEIGHT_PX} px (got ${trayDims.first}×${trayDims.second})."
                        )
                    )
                }
            }
        }

        val hasMixed = input.stickers.any { it.isAnimated != input.isAnimated }
        if (hasMixed) {
            issues.add(
                ValidationIssue(
                    ValidationIssueCode.MIXED_STATIC_AND_ANIMATED,
                    "A WhatsApp sticker pack cannot mix static and animated stickers."
                )
            )
        }

        val seenImages = mutableSetOf<String>()
        val seenSounds = mutableSetOf<String>()
        for (sticker in input.stickers) {
            if (sticker.fileName.isNotBlank() && !seenImages.add(sticker.fileName)) {
                issues.add(
                    ValidationIssue(
                        ValidationIssueCode.INVALID_PACK_METADATA,
                        "Duplicate sticker filename '${sticker.fileName}' in pack.",
                        stickerName = sticker.name
                    )
                )
            }
            if (!sticker.soundFileName.isNullOrBlank() && !seenSounds.add(sticker.soundFileName)) {
                issues.add(
                    ValidationIssue(
                        ValidationIssueCode.INVALID_SOUND_FILENAME,
                        "Duplicate sound filename '${sticker.soundFileName}' in pack.",
                        stickerName = sticker.name
                    )
                )
            }
            issues.addAll(validateSticker(sticker))
        }

        return PackValidationReport(
            isValid = issues.none { it.isBlocking },
            issues = issues
        )
    }

    fun validateSticker(sticker: PackStickerSpecInput): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        val file = sticker.file
        if (file == null || !file.exists() || file.length() <= 0L) {
            issues.add(
                ValidationIssue(
                    ValidationIssueCode.MISSING_STICKER_FILE,
                    "Sticker image file is missing.",
                    stickerName = sticker.name
                )
            )
        } else {
            val ext = FileUtils.extractExtension(sticker.fileName)
            if (ext != "webp") {
                issues.add(
                    ValidationIssue(
                        ValidationIssueCode.STICKER_NOT_WEBP,
                        "Sticker must be WebP format (got .$ext).",
                        stickerName = sticker.name
                    )
                )
            } else if (!hasWebpMagicBytes(file)) {
                issues.add(
                    ValidationIssue(
                        ValidationIssueCode.STICKER_NOT_WEBP,
                        "Sticker file does not contain valid WebP image data.",
                        stickerName = sticker.name
                    )
                )
            }
            val limit = if (sticker.isAnimated) WhatsAppSpec.MAX_ANIMATED_STICKER_BYTES else WhatsAppSpec.MAX_STATIC_STICKER_BYTES
            if (file.length() > limit) {
                issues.add(
                    ValidationIssue(
                        ValidationIssueCode.STICKER_FILE_TOO_LARGE,
                        "Sticker file is ${TimeFormat.formatBytes(file.length())} (max ${TimeFormat.formatBytes(limit)}).",
                        stickerName = sticker.name
                    )
                )
            }
        }

        if (sticker.widthPx != WhatsAppSpec.STICKER_WIDTH_PX || sticker.heightPx != WhatsAppSpec.STICKER_HEIGHT_PX) {
            issues.add(
                ValidationIssue(
                    ValidationIssueCode.INVALID_STICKER_DIMENSIONS,
                    "WhatsApp output must be exactly 512×512 px (got ${sticker.widthPx}×${sticker.heightPx}).",
                    stickerName = sticker.name
                )
            )
        }

        // Validate optional sound attachment strictly
        val soundName = sticker.soundFileName
        if (!soundName.isNullOrBlank()) {
            if (!FileUtils.isSafeFileName(soundName) || soundName.length > WhatsAppSpec.MAX_SOUND_FILENAME_LENGTH) {
                issues.add(
                    ValidationIssue(
                        ValidationIssueCode.INVALID_SOUND_FILENAME,
                        "Sound filename '$soundName' is invalid (max 128 chars, no path separators).",
                        stickerName = sticker.name
                    )
                )
            }
            val ext = FileUtils.extractExtension(soundName)
            if (ext !in WhatsAppSpec.ALLOWED_SOUND_EXTENSIONS) {
                val hint = if (ext == "ogg") " Plain .ogg is rejected by WhatsApp; use .opus or .m4a." else ""
                issues.add(
                    ValidationIssue(
                        ValidationIssueCode.UNSUPPORTED_AUDIO_FORMAT,
                        "Unsupported audio extension '.$ext'.$hint",
                        stickerName = sticker.name
                    )
                )
            }
            if (sticker.soundDurationMs > WhatsAppSpec.MAX_SOUND_DURATION_MS) {
                issues.add(
                    ValidationIssue(
                        ValidationIssueCode.AUDIO_EXCEEDS_10_SECONDS,
                        "Audio duration is ${TimeFormat.formatPrecise(sticker.soundDurationMs)} (max 00:10.00).",
                        stickerName = sticker.name
                    )
                )
            }
            val soundFile = sticker.soundFile
            if (soundFile == null || !soundFile.exists() || soundFile.length() <= 0L) {
                issues.add(
                    ValidationIssue(
                        ValidationIssueCode.MISSING_AUDIO_FILE,
                        "Referenced sound file '$soundName' is missing.",
                        stickerName = sticker.name
                    )
                )
            } else {
                if (soundFile.length() > WhatsAppSpec.MAX_SOUND_FILE_BYTES) {
                    issues.add(
                        ValidationIssue(
                            ValidationIssueCode.AUDIO_TOO_LARGE,
                            "Sound file is ${TimeFormat.formatBytes(soundFile.length())} (max 256 KB).",
                            stickerName = sticker.name
                        )
                    )
                }
                if (ext == "opus") {
                    if (!OggOpusMuxer.isValidOggOpusFile(soundFile)) {
                        issues.add(
                            ValidationIssue(
                                ValidationIssueCode.CORRUPTED_MEDIA_FILE,
                                "Opus audio file does not have a valid Ogg/Opus structure or CRC.",
                                stickerName = sticker.name
                            )
                        )
                    } else {
                        val realDuration = OggOpusMuxer.readOggOpusDurationMs(soundFile)
                        if (realDuration != null && realDuration > WhatsAppSpec.MAX_SOUND_DURATION_MS &&
                            sticker.soundDurationMs <= WhatsAppSpec.MAX_SOUND_DURATION_MS
                        ) {
                            issues.add(
                                ValidationIssue(
                                    ValidationIssueCode.AUDIO_EXCEEDS_10_SECONDS,
                                    "Actual Opus audio stream duration is ${TimeFormat.formatPrecise(realDuration)} (max 00:10.00).",
                                    stickerName = sticker.name
                                )
                            )
                        }
                    }
                }
                if (ext == "m4a") {
                    if (!Mp4EdtsStripper.hasM4aMagicBytes(soundFile)) {
                        issues.add(
                            ValidationIssue(
                                ValidationIssueCode.CORRUPTED_MEDIA_FILE,
                                "M4A file does not contain a valid MP4 'ftyp' container header.",
                                stickerName = sticker.name
                            )
                        )
                    } else if (Mp4EdtsStripper.containsEdts(soundFile)) {
                        issues.add(
                            ValidationIssue(
                                ValidationIssueCode.AUDIO_M4A_CONTAINS_EDTS,
                                "M4A file contains a forbidden 'edts' edit list atom. Re-encode cleanly before importing.",
                                stickerName = sticker.name
                            )
                        )
                    }
                }
                if (soundFile.length() > WhatsAppSpec.RECOMMENDED_SOUND_FILE_BYTES) {
                    issues.add(
                        ValidationIssue(
                            ValidationIssueCode.AUDIO_TOO_LARGE,
                            "Sound file exceeds recommended 100 KB target (${TimeFormat.formatBytes(soundFile.length())}), though still under the 256 KB hard limit.",
                            isBlocking = false,
                            stickerName = sticker.name
                        )
                    )
                }
            }
        }

        return issues
    }

    fun hasWebpMagicBytes(file: File): Boolean {
        if (!file.exists() || file.length() < 12L) return false
        return runCatching {
            val h = ByteArray(12)
            file.inputStream().use { if (it.read(h) < 12) return false }
            h[0] == 'R'.code.toByte() &&
                h[1] == 'I'.code.toByte() &&
                h[2] == 'F'.code.toByte() &&
                h[3] == 'F'.code.toByte() &&
                h[8] == 'W'.code.toByte() &&
                h[9] == 'E'.code.toByte() &&
                h[10] == 'B'.code.toByte() &&
                h[11] == 'P'.code.toByte()
        }.getOrDefault(false)
    }

    fun hasPngMagicBytes(file: File): Boolean {
        if (!file.exists() || file.length() < 8L) return false
        return runCatching {
            val h = ByteArray(8)
            file.inputStream().use { if (it.read(h) < 8) return false }
            (h[0].toInt() and 0xFF) == 0x89 &&
                h[1] == 'P'.code.toByte() &&
                h[2] == 'N'.code.toByte() &&
                h[3] == 'G'.code.toByte() &&
                (h[4].toInt() and 0xFF) == 0x0D &&
                (h[5].toInt() and 0xFF) == 0x0A &&
                (h[6].toInt() and 0xFF) == 0x1A &&
                (h[7].toInt() and 0xFF) == 0x0A
        }.getOrDefault(false)
    }

    /** Pure-Kotlin header dimension parser for PNG (IHDR) and WebP (VP8X/VP8/VP8L). */
    internal fun readImageDimensions(file: File): Pair<Int, Int>? = runCatching {
        if (!file.exists() || file.length() < 24L) return null
        val h = ByteArray(30)
        val read = file.inputStream().use { it.read(h) }
        if (read >= 24 &&
            (h[0].toInt() and 0xFF) == 0x89 && h[1] == 'P'.code.toByte() &&
            h[2] == 'N'.code.toByte() && h[3] == 'G'.code.toByte() &&
            h[12] == 'I'.code.toByte() && h[13] == 'H'.code.toByte() &&
            h[14] == 'D'.code.toByte() && h[15] == 'R'.code.toByte()
        ) {
            val w = ((h[16].toInt() and 0xFF) shl 24) or ((h[17].toInt() and 0xFF) shl 16) or
                ((h[18].toInt() and 0xFF) shl 8) or (h[19].toInt() and 0xFF)
            val ht = ((h[20].toInt() and 0xFF) shl 24) or ((h[21].toInt() and 0xFF) shl 16) or
                ((h[22].toInt() and 0xFF) shl 8) or (h[23].toInt() and 0xFF)
            return if (w > 0 && ht > 0) w to ht else null
        }
        if (read >= 30 &&
            h[0] == 'R'.code.toByte() && h[1] == 'I'.code.toByte() &&
            h[2] == 'F'.code.toByte() && h[3] == 'F'.code.toByte() &&
            h[8] == 'W'.code.toByte() && h[9] == 'E'.code.toByte() &&
            h[10] == 'B'.code.toByte() && h[11] == 'P'.code.toByte()
        ) {
            val chunk = String(h, 12, 4, Charsets.US_ASCII)
            when (chunk) {
                "VP8X" -> {
                    val w = 1 + ((h[24].toInt() and 0xFF) or ((h[25].toInt() and 0xFF) shl 8) or ((h[26].toInt() and 0xFF) shl 16))
                    val ht = 1 + ((h[27].toInt() and 0xFF) or ((h[28].toInt() and 0xFF) shl 8) or ((h[29].toInt() and 0xFF) shl 16))
                    return if (w > 0 && ht > 0) w to ht else null
                }
                "VP8L" -> {
                    val bits = (h[21].toInt() and 0xFF) or ((h[22].toInt() and 0xFF) shl 8) or
                        ((h[23].toInt() and 0xFF) shl 16) or ((h[24].toInt() and 0xFF) shl 24)
                    val w = (bits and 0x3FFF) + 1
                    val ht = ((bits ushr 14) and 0x3FFF) + 1
                    return if (w > 0 && ht > 0) w to ht else null
                }
                "VP8 " -> {
                    val w = ((h[26].toInt() and 0xFF) or ((h[27].toInt() and 0xFF) shl 8)) and 0x3FFF
                    val ht = ((h[28].toInt() and 0xFF) or ((h[29].toInt() and 0xFF) shl 8)) and 0x3FFF
                    return if (w > 0 && ht > 0) w to ht else null
                }
            }
        }
        null
    }.getOrNull()
}
