package com.example.core.storage

import android.content.Context
import android.net.Uri
import com.example.core.audio.AudioProcessor
import com.example.core.common.FileUtils
import com.example.data.repository.AudioRepository
import com.example.data.repository.PackRepository
import com.example.data.repository.StickerRepository
import com.example.domain.model.AudioClip
import com.example.domain.model.ExportStatus
import com.example.domain.model.Sticker
import com.example.domain.model.StickerPack
import com.example.domain.model.StickerTags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupExportSummary(
    val packCount: Int,
    val stickerCount: Int,
    val bytesWritten: Long
)

data class BackupImportSummary(
    val importedPacks: Int,
    val importedStickers: Int,
    val importedAudioClips: Int,
    val skippedFiles: Int
)

/**
 * Offline ZIP archive exporter/importer for sticker packs via Android SAF.
 * Enforces canonical path guards, size ceilings, and ID remapping on restore.
 */
class PackBackupManager(
    private val context: Context,
    private val storage: MediaStorageManager,
    private val packRepository: PackRepository,
    private val stickerRepository: StickerRepository,
    private val audioRepository: AudioRepository
) {
    companion object {
        const val MANIFEST_FILE = "manifest.json"
        const val FORMAT_VERSION = 1
        const val MAX_EXPANDED_BYTES = 150L * 1024L * 1024L
        const val MAX_ENTRIES = 1_500
    }

    suspend fun exportAllPacksToUri(uri: Uri): Result<BackupExportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val packs = packRepository.allPacks.first()
            require(packs.isNotEmpty()) { "Create a sticker pack before exporting a backup." }
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                writeArchive(packs, stream)
            } ?: error("Cannot write to selected location.")
        }
    }

    suspend fun exportSinglePackToUri(packId: String, uri: Uri): Result<BackupExportSummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                val pack = packRepository.getPackWithStickers(packId)
                    ?: error("Pack does not exist.")
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    writeArchive(listOf(pack), stream)
                } ?: error("Cannot write to selected location.")
            }
        }

    fun writeArchive(packs: List<StickerPack>, output: OutputStream): BackupExportSummary {
        require(packs.isNotEmpty()) { "At least one pack is required." }

        val stickersById = linkedMapOf<String, Sticker>()
        for (pack in packs) {
            for (stk in pack.stickers) {
                stickersById.putIfAbsent(stk.id, stk)
            }
        }

        val mediaMap = linkedMapOf<String, String>()
        fun stageFile(path: String?, tag: String): String {
            if (path.isNullOrBlank()) return ""
            val file = File(path)
            if (!file.exists() || !file.isFile || file.length() == 0L) return ""
            mediaMap[file.absolutePath]?.let { return it }
            val ext = FileUtils.extractExtension(file.name).ifBlank { "bin" }
            val entry = "media/${tag}_${mediaMap.size + 1}.$ext"
            mediaMap[file.absolutePath] = entry
            return entry
        }

        val stickerArray = JSONArray()
        for (s in stickersById.values) {
            stickerArray.put(stickerToJson(s, ::stageFile))
        }

        val packArray = JSONArray()
        for (pack in packs) {
            val obj = JSONObject()
            obj.put("id", pack.id)
            obj.put("name", pack.name)
            obj.put("publisher", pack.publisher)
            obj.put("trayIconEntry", stageFile(pack.trayIconPath, "tray"))
            obj.put("isAnimated", pack.isAnimated)
            obj.put("stickerIds", JSONArray(pack.stickers.map { it.id }))
            packArray.put(obj)
        }

        val root = JSONObject()
        root.put("format", "vss-backup")
        root.put("version", FORMAT_VERSION)
        root.put("exportedAt", System.currentTimeMillis())
        root.put("packs", packArray)
        root.put("stickers", stickerArray)

        val counter = ByteCountingStream(BufferedOutputStream(output))
        ZipOutputStream(counter).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST_FILE))
            zip.write(root.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            for ((absPath, entryName) in mediaMap) {
                val src = File(absPath)
                if (src.isFile) {
                    zip.putNextEntry(ZipEntry(entryName))
                    FileInputStream(src).use { it.copyTo(zip, 16 * 1024) }
                    zip.closeEntry()
                }
            }
        }
        return BackupExportSummary(packs.size, stickersById.size, counter.total)
    }

    suspend fun importBackupFromUri(uri: Uri): Result<BackupImportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                readArchive(stream)
            } ?: error("Cannot open selected backup archive.")
        }
    }

    suspend fun readArchive(input: InputStream): BackupImportSummary {
        val workDir = File(storage.tempDir, "imp_${UUID.randomUUID().toString().take(8)}")
        workDir.mkdirs()
        try {
            extractSafely(input, workDir)
            val manifestFile = File(workDir, MANIFEST_FILE)
            require(manifestFile.isFile) { "Invalid backup archive: missing manifest.json." }
            val manifest = JSONObject(manifestFile.readText(Charsets.UTF_8))
            val format = manifest.optString("format", "")
            require(format == "vss-backup") { "Invalid backup archive format: $format." }
            val version = manifest.optInt("version", 0)
            require(version in 1..FORMAT_VERSION) { "Unsupported backup version: $version." }

            val packsJson = manifest.optJSONArray("packs") ?: JSONArray()
            val stickersJson = manifest.optJSONArray("stickers") ?: JSONArray()
            require(packsJson.length() > 0) { "Backup contains no sticker packs." }

            val canonicalRoot = workDir.canonicalPath + File.separator
            val now = System.currentTimeMillis()
            val remappedIds = linkedMapOf<String, String>()
            var stickerCount = 0
            var audioCount = 0
            var skipped = 0

            fun restoreMedia(entry: String, dir: File, prefix: String): String? {
                if (entry.isBlank()) return null
                val normalized = entry.replace('\\', '/')
                if (normalized.startsWith("/") || normalized.contains("..") || normalized.any { it.code < 0x20 }) {
                    skipped++
                    return null
                }
                val candidate = File(workDir, normalized)
                if (!candidate.isFile || !candidate.canonicalPath.startsWith(canonicalRoot)) {
                    skipped++
                    return null
                }
                val ext = FileUtils.extractExtension(candidate.name).ifBlank { "bin" }
                val dest = File(dir, FileUtils.uniqueFileName(prefix, ext))
                candidate.copyTo(dest, overwrite = true)
                return dest.absolutePath
            }

            for (i in 0 until stickersJson.length()) {
                val obj = stickersJson.optJSONObject(i) ?: continue
                val origId = obj.optString("id")
                if (origId.isBlank()) continue
                val freshId = "stk_${UUID.randomUUID().toString().replace("-", "").take(10)}"

                val waPath = restoreMedia(obj.optString("webpEntry"), storage.stickersDir, "wa")
                val prevPath = restoreMedia(obj.optString("previewEntry"), storage.stickersDir, "prev")
                val srcPath = restoreMedia(obj.optString("sourceImageEntry"), storage.stickersDir, "src")

                val safePrev = prevPath ?: waPath ?: srcPath
                val safeWa = waPath ?: prevPath ?: srcPath
                val safeSrc = srcPath ?: prevPath ?: waPath
                if (safePrev == null || safeWa == null || safeSrc == null) {
                    skipped++
                    continue
                }

                val audPath = restoreMedia(obj.optString("audioEntry"), storage.audioDir, "aud")
                val audDuration = obj.optLong("audioDurationMs", 0L)
                val audExt = obj.optString("audioFormatExt").ifBlank {
                    audPath?.let { FileUtils.extractExtension(it) }
                }
                var audClipId: String? = null
                if (audPath != null && audDuration > 0L) {
                    val clipId = "aud_${UUID.randomUUID().toString().replace("-", "").take(10)}"
                    audioRepository.save(
                        AudioClip(
                            id = clipId,
                            name = obj.optString("name", "Imported Audio").take(32),
                            filePath = audPath,
                            durationMs = audDuration,
                            sampleRate = AudioProcessor.TARGET_SAMPLE_RATE,
                            sizeBytes = File(audPath).length(),
                            sourceType = "IMPORTED",
                            trimStartMs = 0L,
                            trimEndMs = audDuration.coerceAtMost(10_000L),
                            volume = 1f,
                            fadeInMs = 0L,
                            fadeOutMs = 0L,
                            normalize = false,
                            removeSilence = false,
                            waveformPeaksCsv = "",
                            createdAt = now
                        )
                    )
                    audClipId = clipId
                    audioCount++
                }

                stickerRepository.save(
                    stickerFromJson(obj, freshId, safeSrc, safePrev, safeWa, audClipId, audPath, audDuration, audExt, now)
                )
                remappedIds[origId] = freshId
                stickerCount++
            }

            var packCount = 0
            for (p in 0 until packsJson.length()) {
                val obj = packsJson.optJSONObject(p) ?: continue
                val packName = obj.optString("name", "Restored Pack").trim().ifBlank { "Restored Pack" }
                val publisher = obj.optString("publisher", "Voice Sticker Studio").trim()
                val created = packRepository.createPack(packName, publisher, obj.optBoolean("isAnimated", false))
                val trayPath = restoreMedia(obj.optString("trayIconEntry"), storage.stickersDir, "tray")
                if (trayPath != null) {
                    packRepository.setTrayIconPath(created.id, trayPath)
                }
                val ids = obj.optJSONArray("stickerIds")
                if (ids != null) {
                    for (idx in 0 until ids.length()) {
                        val mapped = remappedIds[ids.optString(idx)] ?: continue
                        packRepository.addStickerToPack(created.id, mapped)
                    }
                }
                packCount++
            }

            return BackupImportSummary(packCount, stickerCount, audioCount, skipped)
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun extractSafely(input: InputStream, destDir: File) {
        val rootPrefix = destDir.canonicalPath + File.separator
        var expanded = 0L
        var count = 0
        val buf = ByteArray(16 * 1024)
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                count++
                require(count <= MAX_ENTRIES) { "Backup contains too many files." }
                val clean = entry.name.replace('\\', '/')
                val isUnsafe = clean.isBlank() ||
                    clean.startsWith("/") ||
                    clean.contains("..") ||
                    clean.any { it.code < 0x20 }
                if (!entry.isDirectory && !isUnsafe) {
                    val outFile = File(destDir, clean)
                    require(outFile.canonicalPath.startsWith(rootPrefix)) {
                        "Unsafe path rejected inside backup archive."
                    }
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            val n = zip.read(buf)
                            if (n <= 0) break
                            expanded += n
                            require(expanded <= MAX_EXPANDED_BYTES) {
                                "Backup archive exceeds 150 MB safety limit."
                            }
                            fos.write(buf, 0, n)
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
    }

    private fun stickerToJson(s: Sticker, stage: (String?, String) -> String): JSONObject = JSONObject().apply {
        put("id", s.id)
        put("name", s.name)
        put("emojis", JSONArray(s.emojis))
        put("sourceImageEntry", stage(s.sourceImagePath, "src"))
        put("previewEntry", stage(s.previewPath, "prev"))
        put("webpEntry", stage(s.whatsappWebpPath, "wa"))
        put("audioEntry", stage(s.audioPath, "aud"))
        put("audioDurationMs", s.audioDurationMs)
        put("audioFormatExt", s.audioFormatExt.orEmpty())
        put("aspectRatioId", s.aspectRatioId)
        put("customWidth", s.customWidth)
        put("customHeight", s.customHeight)
        put("fitModeId", s.fitModeId)
        put("scale", s.scale.toDouble())
        put("offsetX", s.offsetX.toDouble())
        put("offsetY", s.offsetY.toDouble())
        put("rotationDegrees", s.rotationDegrees.toDouble())
        put("flipHorizontal", s.flipHorizontal)
        put("flipVertical", s.flipVertical)
        put("transparentCanvas", s.transparentCanvas)
        put("backgroundColorArgb", s.backgroundColorArgb)
        put("removeBackground", s.removeBackground)
        put("bgTolerance", s.bgTolerance.toDouble())
        put("borderWidthPx", s.borderWidthPx)
        put("borderColorArgb", s.borderColorArgb)
        put("cropToSquareOnExport", s.cropToSquareOnExport)
        put("isAnimated", s.isAnimated)
        put("stickerShapeId", s.stickerShapeId)
        put("borderFrameStyleId", s.borderFrameStyleId)
        put("badgePresetId", s.badgePresetId)
        put("badgeCustomText", s.badgeCustomText)
        put("badgePositionId", s.badgePositionId)
        put("captionText", s.captionText)
        put("captionAnimationId", s.captionAnimationId)
        put("captionPositionId", s.captionPositionId)
        put("captionColorArgb", s.captionColorArgb)
        put("isFavorite", s.isFavorite)
        put("tags", JSONArray(s.tags))
    }

    private fun stickerFromJson(
        obj: JSONObject,
        newId: String,
        srcPath: String,
        prevPath: String,
        waPath: String,
        audClipId: String?,
        audPath: String?,
        audDuration: Long,
        audExt: String?,
        now: Long
    ): Sticker {
        val emojisJson = obj.optJSONArray("emojis")
        val emojis = mutableListOf<String>()
        if (emojisJson != null) {
            for (i in 0 until emojisJson.length()) {
                val e = emojisJson.optString(i).trim()
                if (e.isNotEmpty() && emojis.size < 3) emojis.add(e)
            }
        }
        return Sticker(
            id = newId,
            name = obj.optString("name", "Imported Sticker").take(40),
            emojis = emojis.ifEmpty { listOf("🎙️") },
            sourceImagePath = srcPath,
            previewPath = prevPath,
            whatsappWebpPath = waPath,
            audioClipId = audClipId,
            audioPath = audPath,
            audioDurationMs = audDuration,
            audioFormatExt = audExt,
            aspectRatioId = obj.optString("aspectRatioId", "1_1"),
            customWidth = obj.optInt("customWidth", 512),
            customHeight = obj.optInt("customHeight", 512),
            fitModeId = obj.optString("fitModeId", "fit"),
            scale = finiteFloat(obj.optDouble("scale", 1.0), 1f).coerceIn(0.1f, 5f),
            offsetX = finiteFloat(obj.optDouble("offsetX", 0.0), 0f).coerceIn(-10f, 10f),
            offsetY = finiteFloat(obj.optDouble("offsetY", 0.0), 0f).coerceIn(-10f, 10f),
            rotationDegrees = finiteFloat(obj.optDouble("rotationDegrees", 0.0), 0f).coerceIn(-360f, 360f),
            flipHorizontal = obj.optBoolean("flipHorizontal", false),
            flipVertical = obj.optBoolean("flipVertical", false),
            transparentCanvas = obj.optBoolean("transparentCanvas", true),
            backgroundColorArgb = obj.optInt("backgroundColorArgb", 0),
            removeBackground = obj.optBoolean("removeBackground", false),
            bgTolerance = finiteFloat(obj.optDouble("bgTolerance", 0.16), 0.16f).coerceIn(0f, 1f),
            borderWidthPx = obj.optInt("borderWidthPx", 0).coerceIn(0, 64),
            borderColorArgb = obj.optInt("borderColorArgb", -1),
            cropToSquareOnExport = obj.optBoolean("cropToSquareOnExport", false),
            isAnimated = obj.optBoolean("isAnimated", false),
            exportStatus = ExportStatus.READY,
            createdAt = now,
            updatedAt = now,
            stickerShapeId = obj.optString("stickerShapeId", "none"),
            borderFrameStyleId = obj.optString("borderFrameStyleId", "solid"),
            badgePresetId = obj.optString("badgePresetId", "none"),
            badgeCustomText = obj.optString("badgeCustomText", ""),
            badgePositionId = obj.optString("badgePositionId", "top_right"),
            captionText = obj.optString("captionText", ""),
            captionAnimationId = obj.optString("captionAnimationId", "none"),
            captionPositionId = obj.optString("captionPositionId", "bottom"),
            captionColorArgb = obj.optInt("captionColorArgb", -1),
            isFavorite = obj.optBoolean("isFavorite", false),
            tags = buildList {
                val arr = obj.optJSONArray("tags")
                if (arr != null) {
                    for (t in 0 until arr.length()) {
                        val cleaned = StickerTags.normalizeTag(arr.optString(t))
                        if (cleaned.isNotEmpty() && size < StickerTags.MAX_TAGS) add(cleaned)
                    }
                }
            }
        )
    }

    private fun finiteFloat(value: Double, fallback: Float): Float =
        if (value.isFinite()) value.toFloat() else fallback

    private class ByteCountingStream(private val out: OutputStream) : OutputStream() {
        var total = 0L
        override fun write(b: Int) {
            out.write(b)
            total++
        }
        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            total += len
        }
        override fun flush() = out.flush()
        override fun close() = out.close()
    }
}
