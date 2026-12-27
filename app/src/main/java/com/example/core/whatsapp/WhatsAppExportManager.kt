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

sealed class ExportPreparationResult {
    data class Ready(
        val packId: String,
        val packName: String,
        val stagedDir: File,
        val manifestJson: String,
        val validationReport: PackValidationReport,
        val warnings: List<String>,
        val soundStickerCount: Int
    ) : ExportPreparationResult()

    data class Failed(
        val message: String,
        val validationReport: PackValidationReport? = null
    ) : ExportPreparationResult()
}

/**
 * Stages, validates, and exports sticker packs with official WhatsApp Sound Stickers support.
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
        webpQuality: Int = 90
    ): ExportPreparationResult = withContext(Dispatchers.IO) {
        val safePackId = FileUtils.sanitizeId(pack.id, "pack")
        val packDir = storage.getPackExportDir(safePackId)
        // Clear previous staged files so removed stickers don't linger
        packDir.listFiles()?.forEach { it.deleteRecursively() }

        val warnings = mutableListOf<String>()
        val stickerInputs = mutableListOf<PackStickerSpecInput>()
        val stickersJson = JSONArray()
        var soundStickerCount = 0

        // Build tray icon (96×96 PNG ≤ 50 KB)
        val trayFile = File(packDir, "tray_icon.png")
        val traySourcePath = pack.trayIconPath ?: pack.stickers.firstOrNull()?.whatsappWebpPath
            ?: pack.stickers.firstOrNull()?.previewPath
        if (!traySourcePath.isNullOrBlank() && File(traySourcePath).exists()) {
            val bmp = BitmapFactory.decodeFile(traySourcePath)
            if (bmp != null) {
                StickerImageProcessor.saveTrayIconPng(bmp, trayFile)
                bmp.recycle()
            }
        }

        for ((index, sticker) in pack.stickers.withIndex()) {
            val webpName = "sticker_${index + 1}_${FileUtils.sanitizeId(sticker.id, "s").take(12)}.webp"
            val destWebp = File(packDir, webpName)

            val srcWebp = File(sticker.whatsappWebpPath)
            if (srcWebp.exists() && srcWebp.length() <= WhatsAppSpec.MAX_STATIC_STICKER_BYTES) {
                srcWebp.copyTo(destWebp, overwrite = true)
            } else {
                val preview = File(sticker.previewPath)
                if (preview.exists()) {
                    val bmp = BitmapFactory.decodeFile(preview.absolutePath)
                    if (bmp != null) {
                        StickerImageProcessor.saveWhatsAppWebP(bmp, destWebp, initialQuality = webpQuality)
                        bmp.recycle()
                    }
                }
            }

            // Encode optional audio clip into WhatsApp-compliant .opus or edts-free .m4a
            var soundFileName: String? = null
            var soundFile: File? = null
            var soundDurationMs = 0L

            if (sticker.hasAudio && !sticker.audioPath.isNullOrBlank()) {
                val audioSrc = File(sticker.audioPath)
                if (audioSrc.exists()) {
                    val ext = FileUtils.extractExtension(audioSrc.name)
                    if (ext in WhatsAppSpec.ALLOWED_SOUND_EXTENSIONS &&
                        audioSrc.length() <= WhatsAppSpec.MAX_SOUND_FILE_BYTES &&
                        sticker.audioDurationMs <= WhatsAppSpec.MAX_SOUND_DURATION_MS
                    ) {
                        val safeSound = "sound_${index + 1}_${FileUtils.sanitizeId(sticker.id, "s").take(12)}.$ext"
                        val destSound = File(packDir, safeSound)
                        audioSrc.copyTo(destSound, overwrite = true)
                        soundFileName = safeSound
                        soundFile = destSound
                        soundDurationMs = sticker.audioDurationMs
                        soundStickerCount++
                    } else {
                        val decoded = audioDecoder.decodeFile(audioSrc)
                        if (decoded.isSuccess) {
                            val pcm = decoded.getOrThrow()
                            val safeDuration = pcm.durationMs.coerceAtMost(WhatsAppSpec.MAX_SOUND_DURATION_MS)
                            val readyPcm = if (pcm.durationMs > WhatsAppSpec.MAX_SOUND_DURATION_MS) {
                                warnings.add("${sticker.name}: Audio exceeded 10s and was rejected from auto-truncation.")
                                pcm
                            } else {
                                AudioProcessor.applyEdits(
                                    pcm,
                                    AudioEditParams(trimStartMs = 0L, trimEndMs = safeDuration),
                                    targetRate = AudioProcessor.TARGET_SAMPLE_RATE
                                )
                            }
                            if (readyPcm.durationMs <= WhatsAppSpec.MAX_SOUND_DURATION_MS) {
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
                                    soundStickerCount++
                                    result.fallbackNote?.let { if (it !in warnings) warnings.add(it) }
                                } else {
                                    warnings.add("${sticker.name}: ${encoded.exceptionOrNull()?.message}")
                                }
                            } else {
                                soundFileName = "invalid_${index + 1}.m4a"
                                soundFile = audioSrc
                                soundDurationMs = pcm.durationMs
                            }
                        } else {
                            warnings.add("${sticker.name}: Could not decode attached audio (${decoded.exceptionOrNull()?.message}).")
                        }
                    }
                }
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (destWebp.exists()) BitmapFactory.decodeFile(destWebp.absolutePath, bounds)
            val widthPx = if (bounds.outWidth > 0) bounds.outWidth else AspectRatioEngine.WHATSAPP_STICKER_SIZE
            val heightPx = if (bounds.outHeight > 0) bounds.outHeight else AspectRatioEngine.WHATSAPP_STICKER_SIZE

            val clampedEmojis = sticker.emojis.take(WhatsAppSpec.MAX_EMOJIS_PER_STICKER).ifEmpty { listOf("🎙️") }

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
                    put("accessibility_text", sticker.name)
                    if (!soundFileName.isNullOrBlank()) {
                        put("sound_file", soundFileName)
                    }
                }
            )
        }

        val manifestJson = buildContentsJson(
            identifier = safePackId,
            name = pack.name,
            publisher = pack.publisher,
            trayFileName = "tray_icon.png",
            imageDataVersion = pack.imageDataVersion,
            isAnimated = pack.isAnimated,
            stickers = stickersJson
        )
        File(packDir, "contents.json").writeText(manifestJson)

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
            ExportPreparationResult.Failed(
                message = report.blockingIssues.firstOrNull()?.message ?: "Pack failed WhatsApp validation.",
                validationReport = report
            )
        } else {
            ExportPreparationResult.Ready(
                packId = safePackId,
                packName = pack.name,
                stagedDir = packDir,
                manifestJson = manifestJson,
                validationReport = report,
                warnings = warnings,
                soundStickerCount = soundStickerCount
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
