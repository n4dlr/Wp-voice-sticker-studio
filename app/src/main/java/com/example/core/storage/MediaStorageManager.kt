package com.example.core.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.core.common.FileUtils
import java.io.File
import java.io.FileOutputStream

/**
 * Manages all app-private media directories and temporary files.
 * Zero broad storage permissions required.
 */
class MediaStorageManager(private val context: Context) {

    val stickersDir: File get() = ensureDir(File(context.filesDir, "stickers"))
    val audioDir: File get() = ensureDir(File(context.filesDir, "audio"))
    val packsDir: File get() = ensureDir(File(context.filesDir, "packs"))
    val exportsDir: File get() = ensureDir(File(context.filesDir, "exports"))
    val tempDir: File get() = ensureDir(File(context.filesDir, "temp"))
    val cameraCacheDir: File get() = ensureDir(File(context.cacheDir, "camera"))
    val shareCacheDir: File get() = ensureDir(File(context.cacheDir, "share"))

    private fun ensureDir(dir: File): File {
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun createStickerFile(prefix: String = "sticker", ext: String = "webp"): File =
        File(stickersDir, FileUtils.uniqueFileName(prefix, ext))

    fun createSourceImageFile(prefix: String = "src", ext: String = "png"): File =
        File(stickersDir, FileUtils.uniqueFileName(prefix, ext))

    fun createAudioFile(prefix: String = "audio", ext: String = "wav"): File =
        File(audioDir, FileUtils.uniqueFileName(prefix, ext))

    fun createTempFile(prefix: String = "tmp", ext: String = "bin"): File =
        File(tempDir, FileUtils.uniqueFileName(prefix, ext))

    fun createCameraCaptureFile(): File =
        File(cameraCacheDir, FileUtils.uniqueFileName("cam", "jpg"))

    fun getPackExportDir(packId: String): File =
        ensureDir(File(packsDir, FileUtils.sanitizeId(packId, "pack")))

    fun copyUriToFile(uri: Uri, destination: File): Result<File> = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(destination).use { output ->
                input.copyTo(output, bufferSize = 16 * 1024)
            }
        } ?: error("Unable to open selected file stream.")
        destination
    }

    fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    fun resolveExtension(uri: Uri, fallback: String): String {
        val nameExt = resolveDisplayName(uri)?.let { FileUtils.extractExtension(it) }
        if (!nameExt.isNullOrBlank()) return nameExt
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
        return when {
            mime.contains("png") -> "png"
            mime.contains("webp") -> "webp"
            mime.contains("gif") -> "gif"
            mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
            mime.contains("mp4") -> "mp4"
            mime.contains("mpeg") || mime.contains("mp3") -> "mp3"
            mime.contains("wav") -> "wav"
            mime.contains("aac") -> "aac"
            mime.contains("m4a") || mime.contains("mp4a") -> "m4a"
            mime.contains("ogg") || mime.contains("opus") -> "ogg"
            mime.contains("flac") -> "flac"
            else -> fallback
        }
    }

    fun deleteQuietly(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching {
            val file = File(path)
            if (file.exists()) file.delete()
        }
    }

    fun duplicateFile(sourcePath: String, targetDir: File, prefix: String): String? {
        return runCatching {
            val src = File(sourcePath)
            if (!src.exists()) return null
            val ext = FileUtils.extractExtension(src.name).ifBlank { "bin" }
            val dest = File(targetDir, FileUtils.uniqueFileName(prefix, ext))
            src.copyTo(dest, overwrite = true)
            dest.absolutePath
        }.getOrNull()
    }

    fun clearTempFiles(): Long {
        var freed = 0L
        listOf(tempDir, cameraCacheDir, shareCacheDir).forEach { dir ->
            dir.listFiles()?.forEach { file ->
                val len = file.length()
                if (file.deleteRecursively()) freed += len
            }
        }
        return freed
    }

    fun computeStorageUsageBytes(): StorageBreakdown {
        return StorageBreakdown(
            stickersBytes = dirSize(stickersDir),
            audioBytes = dirSize(audioDir),
            packsBytes = dirSize(packsDir),
            exportsBytes = dirSize(exportsDir),
            tempBytes = dirSize(tempDir) + dirSize(cameraCacheDir) + dirSize(shareCacheDir)
        )
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}

data class StorageBreakdown(
    val stickersBytes: Long,
    val audioBytes: Long,
    val packsBytes: Long,
    val exportsBytes: Long,
    val tempBytes: Long
) {
    val totalBytes: Long get() = stickersBytes + audioBytes + packsBytes + exportsBytes + tempBytes
}
