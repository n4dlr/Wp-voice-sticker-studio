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
        val segments = uri.pathSegments
        if (segments.size < 3) throw FileNotFoundException("Invalid sticker asset URI: $uri")
        val identifier = segments[segments.size - 2]
        val fileName = segments[segments.size - 1]
        if (!FileUtils.isSafeFileName(identifier) || !FileUtils.isSafeFileName(fileName)) {
            throw SecurityException("Rejected unsafe sticker asset path.")
        }
        val packsRoot = File(context?.filesDir ?: return null, "packs")
        val rootPrefix = packsRoot.canonicalPath + File.separator
        val assetFile = File(File(packsRoot, identifier), fileName)
        if (!assetFile.exists() || !assetFile.isFile || assetFile.length() <= 0L ||
            !assetFile.canonicalPath.startsWith(rootPrefix)
        ) {
            throw FileNotFoundException("Asset not found: $identifier/$fileName")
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
                val ext = FileUtils.extractExtension(uri.lastPathSegment.orEmpty())
                when (ext) {
                    "webp" -> "image/webp"
                    "png" -> "image/png"
                    "opus" -> "audio/ogg"
                    "m4a" -> "audio/mp4"
                    else -> "application/octet-stream"
                }
            }
            else -> throw IllegalArgumentException("Unknown URI: $uri")
        }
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
            arrayOf(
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
        return root.listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { dir ->
                val manifest = File(dir, "contents.json")
                if (!manifest.exists()) null
                else runCatching { JSONObject(manifest.readText()) }.getOrNull()
            }
            .orEmpty()
    }

    private fun readPackJson(identifier: String): JSONObject? {
        if (!FileUtils.isSafeFileName(identifier)) return null
        val root = File(context?.filesDir ?: return null, "packs")
        val manifest = File(File(root, identifier), "contents.json")
        if (!manifest.exists()) return null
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
