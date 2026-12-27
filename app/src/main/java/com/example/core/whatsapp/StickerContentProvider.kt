package com.example.core.whatsapp

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.example.BuildConfig
import com.example.core.common.FileUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

/**
 * Official WhatsApp third-party StickerContentProvider.
 *
 * Serves staged sticker packs from app-private `files/packs/<pack_id>/contents.json`.
 * Includes the optional `sticker_sound_file_name` column so compatible WhatsApp versions
 * import real Sound Stickers (`.opus` / `.m4a` ≤ 10s, ≤ 256 KB), while older WhatsApp versions
 * gracefully ignore the sound column and keep the visual sticker.
 */
class StickerContentProvider : ContentProvider() {

    private lateinit var uriMatcher: UriMatcher

    override fun onCreate(): Boolean {
        val authority = BuildConfig.CONTENT_PROVIDER_AUTHORITY
        uriMatcher = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(authority, WhatsAppSpec.METADATA_PATH, METADATA_CODE)
            addURI(authority, "${WhatsAppSpec.METADATA_PATH}/*", METADATA_CODE_FOR_SINGLE_PACK)
            addURI(authority, "${WhatsAppSpec.STICKERS_PATH}/*", STICKERS_CODE)
            addURI(authority, "${WhatsAppSpec.STICKERS_ASSET_PATH}/*/*", STICKERS_ASSET_CODE)
        }
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        return when (uriMatcher.match(uri)) {
            METADATA_CODE -> getPackForAllStickerPacks(uri)
            METADATA_CODE_FOR_SINGLE_PACK -> getCursorForSingleStickerPack(uri)
            STICKERS_CODE -> getStickersForPack(uri)
            else -> throw IllegalArgumentException("Unknown URI: $uri")
        }
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
        if (uriMatcher.match(uri) != STICKERS_ASSET_CODE) return null
        if (mode != "r" && mode != "rt") {
            throw SecurityException("StickerContentProvider is strictly read-only.")
        }
        val assetFile = resolveSafeAssetFile(uri)
            ?: throw FileNotFoundException("Asset not found for URI: $uri")
        if (!assetFile.exists() || !assetFile.isFile || assetFile.length() <= 0L) {
            throw FileNotFoundException("Asset not found: ${assetFile.name}")
        }
        val pfd = ParcelFileDescriptor.open(assetFile, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0L, assetFile.length())
    }

    override fun getType(uri: Uri): String {
        val authority = BuildConfig.CONTENT_PROVIDER_AUTHORITY
        return when (uriMatcher.match(uri)) {
            METADATA_CODE -> "vnd.android.cursor.dir/vnd.$authority.${WhatsAppSpec.METADATA_PATH}"
            METADATA_CODE_FOR_SINGLE_PACK -> "vnd.android.cursor.item/vnd.$authority.${WhatsAppSpec.METADATA_PATH}"
            STICKERS_CODE -> "vnd.android.cursor.dir/vnd.$authority.${WhatsAppSpec.STICKERS_PATH}"
            STICKERS_ASSET_CODE -> {
                val file = runCatching { resolveSafeAssetFile(uri) }.getOrNull()
                if (file != null && file.isFile && file.length() >= 8L) {
                    detectMimeFromMagicBytes(file) ?: mimeFromExtension(uri.lastPathSegment.orEmpty())
                } else {
                    mimeFromExtension(uri.lastPathSegment.orEmpty())
                }
            }
            else -> throw IllegalArgumentException("Unknown URI: $uri")
        }
    }

    private fun resolveSafeAssetFile(uri: Uri): File? {
        val segments = uri.pathSegments
        if (segments.size != 3 || segments[0] != WhatsAppSpec.STICKERS_ASSET_PATH) {
            throw SecurityException("Invalid sticker asset URI structure.")
        }
        val identifier = segments[1]
        val fileName = segments[2]
        if (!FileUtils.isSafeFileName(identifier) || !FileUtils.isSafeFileName(fileName)) {
            throw SecurityException("Rejected unsafe sticker asset path.")
        }
        val packsRoot = File(context?.filesDir ?: return null, "packs")
        val rootPrefix = packsRoot.canonicalPath + File.separator
        val assetFile = File(File(packsRoot, identifier), fileName)
        if (!assetFile.canonicalPath.startsWith(rootPrefix)) {
            throw SecurityException("Rejected path outside staged sticker packs.")
        }
        return assetFile
    }

    private fun getPackForAllStickerPacks(uri: Uri): Cursor {
        val packs = readAllStagedPackJson()
        val cursor = buildMetadataCursor(uri)
        packs.forEach { addPackRow(cursor, it) }
        return cursor
    }

    private fun getCursorForSingleStickerPack(uri: Uri): Cursor {
        val id = uri.lastPathSegment ?: return buildMetadataCursor(uri)
        val cursor = buildMetadataCursor(uri)
        val json = readPackJson(id)
        if (json != null) addPackRow(cursor, json)
        return cursor
    }

    private fun buildMetadataCursor(uri: Uri): MatrixCursor {
        val cursor = MatrixCursor(
            arrayOf(
                WhatsAppSpec.COL_PACK_IDENTIFIER,
                WhatsAppSpec.COL_PACK_NAME,
                WhatsAppSpec.COL_PACK_PUBLISHER,
                WhatsAppSpec.COL_PACK_ICON,
                WhatsAppSpec.COL_ANDROID_PLAY_STORE_LINK,
                WhatsAppSpec.COL_IOS_APP_DOWNLOAD_LINK,
                WhatsAppSpec.COL_PUBLISHER_EMAIL,
                WhatsAppSpec.COL_PUBLISHER_WEBSITE,
                WhatsAppSpec.COL_PRIVACY_POLICY_WEBSITE,
                WhatsAppSpec.COL_LICENSE_AGREEMENT_WEBSITE,
                WhatsAppSpec.COL_IMAGE_DATA_VERSION,
                WhatsAppSpec.COL_AVOID_CACHE,
                WhatsAppSpec.COL_ANIMATED_STICKER_PACK
            )
        )
        context?.contentResolver?.let { cursor.setNotificationUri(it, uri) }
        return cursor
    }

    private fun addPackRow(cursor: MatrixCursor, json: JSONObject) {
        cursor.addRow(
            arrayOf<Any>(
                json.optString("identifier"),
                json.optString("name"),
                json.optString("publisher"),
                json.optString("tray_image_file"),
                json.optString("android_play_store_link", ""),
                json.optString("ios_app_store_link", ""),
                json.optString("publisher_email", ""),
                json.optString("publisher_website", ""),
                json.optString("privacy_policy_website", ""),
                json.optString("license_agreement_website", ""),
                json.optString("image_data_version", "1"),
                0, // avoid_cache deprecated by WhatsApp >= 2.25.9.78; always 0
                if (json.optBoolean("animated_sticker_pack", false)) 1 else 0
            )
        )
    }

    private fun getStickersForPack(uri: Uri): Cursor {
        val id = uri.lastPathSegment
        val json = id?.let { readPackJson(it) }
        val stickers = json?.optJSONArray("stickers") ?: JSONArray()

        // Only expose `sticker_sound_file_name` when at least one sticker actually attaches sound.
        // Visual-only packs stay 100% compatible with the classic WhatsApp stickers schema.
        var hasAnySound = false
        for (i in 0 until stickers.length()) {
            val s = stickers.optJSONObject(i) ?: continue
            if (s.optString("sound_file", "").isNotBlank()) {
                hasAnySound = true
                break
            }
        }

        val columns = if (hasAnySound) {
            arrayOf(
                WhatsAppSpec.COL_STICKER_FILE_NAME,
                WhatsAppSpec.COL_STICKER_EMOJI,
                WhatsAppSpec.COL_STICKER_ACCESSIBILITY_TEXT,
                WhatsAppSpec.COL_STICKER_SOUND_FILE_NAME
            )
        } else {
            arrayOf(
                WhatsAppSpec.COL_STICKER_FILE_NAME,
                WhatsAppSpec.COL_STICKER_EMOJI,
                WhatsAppSpec.COL_STICKER_ACCESSIBILITY_TEXT
            )
        }

        val cursor = MatrixCursor(columns)
        for (i in 0 until stickers.length()) {
            val item = stickers.optJSONObject(i) ?: continue
            val emojis = item.optJSONArray("emojis")
            val rawEmojis = buildList {
                if (emojis != null) {
                    for (j in 0 until emojis.length()) add(emojis.optString(j))
                }
            }
            val emojiCsv = sanitizeEmojis(rawEmojis).joinToString(",")
            val imageFile = item.optString("image_file")
            val accessibilityText = item.optString("accessibility_text", "Voice sticker").ifBlank { "Voice sticker" }
            if (hasAnySound) {
                val soundFile = item.optString("sound_file", "").ifBlank { null }
                cursor.addRow(arrayOf(imageFile, emojiCsv, accessibilityText, soundFile))
            } else {
                cursor.addRow(arrayOf(imageFile, emojiCsv, accessibilityText))
            }
        }
        context?.contentResolver?.let { cursor.setNotificationUri(it, uri) }
        return cursor
    }

    private fun readAllStagedPackJson(): List<JSONObject> {
        val root = File(context?.filesDir ?: return emptyList(), "packs")
        if (!root.exists()) return emptyList()
        val rootPrefix = root.canonicalPath + File.separator
        return root.listFiles()
            ?.filter { it.isDirectory && it.canonicalPath.startsWith(rootPrefix) }
            ?.mapNotNull { dir ->
                val manifest = File(dir, "contents.json")
                if (!manifest.isFile || !manifest.canonicalPath.startsWith(rootPrefix)) null
                else runCatching { JSONObject(manifest.readText()) }.getOrNull()
            }
            .orEmpty()
    }

    private fun readPackJson(identifier: String): JSONObject? {
        if (!FileUtils.isSafeFileName(identifier)) return null
        val root = File(context?.filesDir ?: return null, "packs")
        val rootPrefix = root.canonicalPath + File.separator
        val manifest = File(File(root, identifier), "contents.json")
        if (!manifest.isFile || !manifest.canonicalPath.startsWith(rootPrefix)) return null
        return runCatching { JSONObject(manifest.readText()) }.getOrNull()
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        private const val METADATA_CODE = 1
        private const val METADATA_CODE_FOR_SINGLE_PACK = 2
        private const val STICKERS_CODE = 3
        private const val STICKERS_ASSET_CODE = 4

        fun detectMimeFromMagicBytes(file: File): String? = runCatching {
            val header = ByteArray(36)
            val read = file.inputStream().use { it.read(header) }
            if (read >= 12 &&
                header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
                header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
                header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
                header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
            ) {
                return "image/webp"
            }
            if (read >= 8 &&
                (header[0].toInt() and 0xFF) == 0x89 &&
                header[1] == 'P'.code.toByte() && header[2] == 'N'.code.toByte() && header[3] == 'G'.code.toByte() &&
                (header[4].toInt() and 0xFF) == 0x0D && (header[5].toInt() and 0xFF) == 0x0A &&
                (header[6].toInt() and 0xFF) == 0x1A && (header[7].toInt() and 0xFF) == 0x0A
            ) {
                return "image/png"
            }
            if (read >= 4 &&
                header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() &&
                header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte()
            ) {
                return "audio/ogg"
            }
            if (read >= 8 &&
                header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() &&
                header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()
            ) {
                return "audio/mp4"
            }
            null
        }.getOrNull()

        private fun mimeFromExtension(name: String): String = when (FileUtils.extractExtension(name)) {
            "webp" -> "image/webp"
            "png" -> "image/png"
            "opus" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            else -> "application/octet-stream"
        }

        fun sanitizeEmojis(raw: List<String>): List<String> {
            val cleaned = raw
                .flatMap { it.split(",", " ", "\n") }
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.all { ch -> ch.isLetterOrDigit() || ch == '_' } }
                .distinct()
                .take(WhatsAppSpec.MAX_EMOJIS_PER_STICKER)
            return cleaned.ifEmpty { listOf("🎙️") }
        }
    }
}
