package com.example.core.whatsapp

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.core.audio.AudioDecoder
import com.example.core.audio.AudioEditParams
import com.example.core.audio.AudioEncoder
import com.example.core.audio.AudioProcessor
import com.example.core.audio.ExportAudioFormat
import com.example.core.audio.Mp4EdtsStripper
import com.example.core.audio.OggOpusMuxer
import com.example.core.common.AspectRatioEngine
import com.example.core.common.FileUtils
import com.example.core.image.StickerImageProcessor
import com.example.core.storage.MediaStorageManager
import com.example.domain.model.StickerPack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ExportDiagnostics(
    val packId: String,
    val authority: String,
    val imageDataVersion: Int,
    val includeAudio: Boolean,
    val stickerCount: Int,
    val soundStickerCount: Int,
    val trayBytes: Long,
    val maxWebpBytes: Long,
    val totalPackBytes: Long,
    val audioFormats: Set<String>
)

sealed class ExportPreparationResult {
    data class Ready(
        val packId: String,
        val packName: String,
        val stagedDir: File,
        val manifestJson: String,
        val validationReport: PackValidationReport,
        val warnings: List<String>,
        val soundStickerCount: Int,
        val includeAudio: Boolean,
        val diagnostics: ExportDiagnostics
    ) : ExportPreparationResult()

    data class Failed(
        val message: String,
        val validationReport: PackValidationReport? = null,
        val warnings: List<String> = emptyList(),
        val diagnostics: ExportDiagnostics? = null
    ) : ExportPreparationResult()
}

/**
 * Stages, validates, and exports sticker packs with official WhatsApp Sound Stickers support
 * AND a universally compatible Visual-Only mode (omits `sticker_sound_file_name`).
 * Also supports exporting a portable `.zip` archive as a transparent alternative workflow.
 */
class WhatsAppExportManager(
    private val context: Context,
    private val storage: MediaStorageManager,
    private val audioDecoder: AudioDecoder
) {

    suspend fun stageAndValidatePack(
        pack: StickerPack,
        preferredAudioFormat: ExportAudioFormat,
        webpQuality: Int = 90,
        includeAudio: Boolean = true,
        imageDataVersionOverride: Int? = null
    ): ExportPreparationResult = withContext(Dispatchers.IO) {
        val safePackId = FileUtils.sanitizeId(pack.id, "pack")
        val finalPackDir = storage.getPackExportDir(safePackId)
        val packDir = File(storage.tempDir, "stage_${safePackId}_${System.nanoTime()}")
        packDir.deleteRecursively()
        packDir.mkdirs()

        val warnings = mutableListOf<String>()
        val stickerInputs = mutableListOf<PackStickerSpecInput>()
        val stickersJson = JSONArray()
        val audioFormats = linkedSetOf<String>()
        var soundStickerCount = 0
        var maxWebpBytes = 0L

        // Build tray icon (96×96 PNG ≤ 50 KB) with reliable fallback across all stickers
        val trayFile = File(packDir, "tray_icon.png")
        val trayCandidates = buildList {
            if (!pack.trayIconPath.isNullOrBlank()) add(pack.trayIconPath)
            pack.stickers.forEach { s ->
                add(s.whatsappWebpPath)
                add(s.previewPath)
                add(s.sourceImagePath)
            }
        }.distinct()
        var trayWritten = false
        for (candidatePath in trayCandidates) {
            val candidateFile = File(candidatePath)
            if (!candidateFile.exists() || candidateFile.length() <= 0L) continue
            val bmp = StickerImageProcessor.decodeSampled(candidateFile, maxDimension = 1024).getOrNull() ?: continue
            val res = StickerImageProcessor.saveTrayIconPng(bmp, trayFile)
            bmp.recycle()
            if (res.isSuccess) {
                trayWritten = true
                break
            } else {
                warnings.add("Tray icon candidate failed: ${res.exceptionOrNull()?.message}")
            }
        }
        if (!trayWritten && pack.stickers.isNotEmpty()) {
            warnings.add("Could not generate a valid 96×96 tray icon from pack images.")
        }

        for ((index, sticker) in pack.stickers.withIndex()) {
            val webpName = "sticker_${index + 1}_${FileUtils.sanitizeId(sticker.id, "s").take(12)}.webp"
            val destWebp = File(packDir, webpName)

            val srcWebp = File(sticker.whatsappWebpPath)
            var webpReady = false
            if (srcWebp.exists() &&
                srcWebp.length() in 1L..WhatsAppSpec.MAX_STATIC_STICKER_BYTES &&
                WhatsAppPackValidator.hasWebpMagicBytes(srcWebp)
            ) {
                val srcBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(srcWebp.absolutePath, srcBounds)
                if (srcBounds.outWidth == WhatsAppSpec.STICKER_WIDTH_PX &&
                    srcBounds.outHeight == WhatsAppSpec.STICKER_HEIGHT_PX
                ) {
                    srcWebp.copyTo(destWebp, overwrite = true)
                    webpReady = true
                }
            }
            if (!webpReady) {
                val fallbackImage = listOf(sticker.whatsappWebpPath, sticker.previewPath, sticker.sourceImagePath)
                    .map { File(it) }
                    .firstOrNull { it.exists() && it.length() > 0L }
                if (fallbackImage != null) {
                    val bmp = StickerImageProcessor.decodeSampled(fallbackImage, maxDimension = 1024).getOrNull()
                    if (bmp != null) {
                        val saveRes = StickerImageProcessor.saveWhatsAppWebP(bmp, destWebp, initialQuality = webpQuality)
                        bmp.recycle()
                        if (saveRes.isFailure) {
                            warnings.add("${sticker.name}: WebP compression failed (${saveRes.exceptionOrNull()?.message}).")
                        }
                    } else {
                        warnings.add("${sticker.name}: Could not decode image file for WebP export.")
                    }
                } else {
                    warnings.add("${sticker.name}: Source image file is missing.")
                }
            }

            // Encode optional audio clip only when Sound Stickers mode is enabled
            var soundFileName: String? = null
            var soundFile: File? = null
            var soundDurationMs = 0L

            if (includeAudio && sticker.hasAudio && !sticker.audioPath.isNullOrBlank()) {
                val audioSrc = File(sticker.audioPath)
                if (!audioSrc.exists() || audioSrc.length() <= 0L) {
                    warnings.add("${sticker.name}: Attached audio file is missing on device and was skipped.")
                } else {
                    val ext = FileUtils.extractExtension(audioSrc.name)
                    val realOpusDuration = if (ext == "opus") OggOpusMuxer.readOggOpusDurationMs(audioSrc) else null
                    val isDirectOpusOk = ext == "opus" &&
                        OggOpusMuxer.isValidOggOpusFile(audioSrc) &&
                        realOpusDuration != null &&
                        realOpusDuration in 1L..WhatsAppSpec.MAX_SOUND_DURATION_MS
                    val isDirectM4aOk = ext == "m4a" &&
                        Mp4EdtsStripper.hasM4aMagicBytes(audioSrc) &&
                        !Mp4EdtsStripper.containsEdts(audioSrc) &&
                        sticker.audioDurationMs in 1L..WhatsAppSpec.MAX_SOUND_DURATION_MS
                    if ((isDirectOpusOk || isDirectM4aOk) &&
                        audioSrc.length() <= WhatsAppSpec.MAX_SOUND_FILE_BYTES
                    ) {
                        val safeSound = "sound_${index + 1}_${FileUtils.sanitizeId(sticker.id, "s").take(12)}.$ext"
                        val destSound = File(packDir, safeSound)
                        audioSrc.copyTo(destSound, overwrite = true)
                        if (destSound.length() <= WhatsAppSpec.MAX_SOUND_FILE_BYTES) {
                            soundFileName = safeSound
                            soundFile = destSound
                            soundDurationMs = realOpusDuration ?: sticker.audioDurationMs
                            audioFormats.add(ext)
                            soundStickerCount++
                        } else {
                            destSound.delete()
                            warnings.add("${sticker.name}: Audio exceeded 256 KB after copy and was skipped.")
                        }
                    } else {
                        val decoded = audioDecoder.decodeFile(audioSrc)
                        if (decoded.isSuccess) {
                            val pcm = decoded.getOrThrow()
                            if (pcm.durationMs > WhatsAppSpec.MAX_SOUND_DURATION_MS) {
                                warnings.add("${sticker.name}: Audio exceeds 10s (${pcm.durationMs / 1000.0}s). Trim it in the editor or switch to Visual-Only mode.")
                            } else {
                                val readyPcm = AudioProcessor.applyEdits(
                                    pcm,
                                    AudioEditParams(trimStartMs = 0L, trimEndMs = pcm.durationMs),
                                    targetRate = AudioProcessor.TARGET_SAMPLE_RATE
                                )
                                val base = "sound_${index + 1}_${FileUtils.sanitizeId(sticker.id, "s").take(12)}"
                                val encoded = AudioEncoder.encodeForWhatsApp(
                                    readyPcm,
                                    packDir,
                                    base,
                                    preferredFormat = preferredAudioFormat
                                )
                                if (encoded.isSuccess) {
                                    val result = encoded.getOrThrow()
                                    soundFileName = result.file.name
                                    soundFile = result.file
                                    soundDurationMs = result.durationMs
                                    audioFormats.add(result.format.extension)
                                    soundStickerCount++
                                    result.fallbackNote?.let { if (it !in warnings) warnings.add(it) }
                                } else {
                                    warnings.add("${sticker.name}: ${encoded.exceptionOrNull()?.message}")
                                }
                            }
                        } else {
                            warnings.add("${sticker.name}: Could not decode attached audio (${decoded.exceptionOrNull()?.message}).")
                        }
                    }
                }
            }

            // Read REAL decoded dimensions (never lie and default to 512)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (destWebp.exists()) BitmapFactory.decodeFile(destWebp.absolutePath, bounds)
            val widthPx = bounds.outWidth
            val heightPx = bounds.outHeight
            if (destWebp.exists() && destWebp.length() > maxWebpBytes) {
                maxWebpBytes = destWebp.length()
            }

            val clampedEmojis = StickerContentProvider.sanitizeEmojis(sticker.emojis)

            stickerInputs.add(
                PackStickerSpecInput(
                    name = sticker.name,
                    fileName = webpName,
                    file = if (destWebp.exists()) destWebp else null,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    isAnimated = sticker.isAnimated,
                    emojis = clampedEmojis,
                    soundFileName = soundFileName,
                    soundFile = soundFile,
                    soundDurationMs = soundDurationMs
                )
            )

            stickersJson.put(
                JSONObject().apply {
                    put("image_file", webpName)
                    put("emojis", JSONArray(clampedEmojis))
                    put("accessibility_text", sticker.name.ifBlank { "Sticker" })
                    if (!soundFileName.isNullOrBlank()) {
                        put("sound_file", soundFileName)
                    }
                }
            )
        }

        val version = imageDataVersionOverride ?: pack.imageDataVersion
        val manifestJson = buildContentsJson(
            identifier = safePackId,
            name = pack.name,
            publisher = pack.publisher,
            trayFileName = "tray_icon.png",
            imageDataVersion = version,
            isAnimated = pack.isAnimated,
            stickers = stickersJson
        )
        File(packDir, "contents.json").writeText(manifestJson)

        val totalPackBytes = packDir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
        val diagnostics = ExportDiagnostics(
            packId = safePackId,
            authority = BuildConfig.CONTENT_PROVIDER_AUTHORITY,
            imageDataVersion = version,
            includeAudio = includeAudio,
            stickerCount = pack.stickers.size,
            soundStickerCount = soundStickerCount,
            trayBytes = if (trayFile.exists()) trayFile.length() else 0L,
            maxWebpBytes = maxWebpBytes,
            totalPackBytes = totalPackBytes,
            audioFormats = audioFormats
        )

        val report = WhatsAppPackValidator.validatePack(
            PackSpecInput(
                identifier = safePackId,
                name = pack.name,
                publisher = pack.publisher,
                trayIconFile = if (trayFile.exists()) trayFile else null,
                isAnimated = pack.isAnimated,
                stickers = stickerInputs
            )
        )

        if (!report.isValid) {
            packDir.deleteRecursively()
            ExportPreparationResult.Failed(
                message = report.blockingIssues.firstOrNull()?.message ?: "Pack failed WhatsApp validation.",
                validationReport = report,
                warnings = warnings,
                diagnostics = diagnostics
            )
        } else {
            // Atomically replace previously staged pack only after validation succeeds
            finalPackDir.listFiles()?.forEach { it.deleteRecursively() }
            finalPackDir.mkdirs()
            packDir.listFiles()?.forEach { file ->
                if (file.isFile) {
                    file.copyTo(File(finalPackDir, file.name), overwrite = true)
                }
            }
            packDir.deleteRecursively()
            ExportPreparationResult.Ready(
                packId = safePackId,
                packName = pack.name,
                stagedDir = finalPackDir,
                manifestJson = manifestJson,
                validationReport = report,
                warnings = warnings,
                soundStickerCount = soundStickerCount,
                includeAudio = includeAudio,
                diagnostics = diagnostics
            )
        }
    }

    fun buildEnableStickerPackIntent(
        packId: String,
        packName: String,
        targetPackage: String? = null
    ): Intent {
        return Intent(WhatsAppSpec.ACTION_ENABLE_STICKER_PACK).apply {
            putExtra(WhatsAppSpec.EXTRA_STICKER_PACK_ID, packId)
            putExtra(WhatsAppSpec.EXTRA_STICKER_PACK_AUTHORITY, BuildConfig.CONTENT_PROVIDER_AUTHORITY)
            putExtra(WhatsAppSpec.EXTRA_STICKER_PACK_NAME, packName)
            if (!targetPackage.isNullOrBlank()) {
                `package` = targetPackage
            }
        }
    }

    suspend fun createZipArchive(packDir: File, packName: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val zipFile = File(storage.exportsDir, "${FileUtils.sanitizeId(packName, "pack")}_export.zip")
                ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                    packDir.listFiles()?.filter { it.isFile }?.forEach { file ->
                        zos.putNextEntry(ZipEntry(file.name))
                        FileInputStream(file).use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
                zipFile
            }
        }

    fun createShareFileIntent(file: File, mimeType: String): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    companion object {
        fun buildContentsJson(
            identifier: String,
            name: String,
            publisher: String,
            trayFileName: String,
            imageDataVersion: Int,
            isAnimated: Boolean,
            stickers: JSONArray
        ): String {
            return JSONObject().apply {
                put("identifier", identifier)
                put("name", name)
                put("publisher", publisher)
                put("tray_image_file", trayFileName)
                put("image_data_version", imageDataVersion.toString())
                put("avoid_cache", false)
                put("animated_sticker_pack", isAnimated)
                put("android_play_store_link", "")
                put("ios_app_store_link", "")
                put("publisher_email", "")
                put("publisher_website", "")
                put("privacy_policy_website", "")
                put("license_agreement_website", "")
                put("stickers", stickers)
            }.toString(2)
        }
    }
}
