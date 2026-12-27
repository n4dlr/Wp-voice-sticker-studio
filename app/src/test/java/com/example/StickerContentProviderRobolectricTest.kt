package com.example

import android.content.Context
import android.content.pm.ProviderInfo
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.core.whatsapp.StickerContentProvider
import com.example.core.whatsapp.WhatsAppExportManager
import com.example.core.whatsapp.WhatsAppSpec
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StickerContentProviderRobolectricTest {

    private lateinit var context: Context
    private lateinit var provider: StickerContentProvider
    private val authority = BuildConfig.CONTENT_PROVIDER_AUTHORITY

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        val info = ProviderInfo().apply {
            this.authority = this@StickerContentProviderRobolectricTest.authority
            exported = true
        }
        provider = Robolectric.buildContentProvider(StickerContentProvider::class.java)
            .create(info)
            .get()
        File(context.filesDir, "packs").deleteRecursively()
    }

    private fun stagePack(packId: String, includeSound: Boolean) {
        val dir = File(File(context.filesDir, "packs"), packId).apply { mkdirs() }
        File(dir, "tray_icon.png").writeBytes(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A))
        File(dir, "sticker_1.webp").writeBytes("RIFF1234WEBP".toByteArray(Charsets.US_ASCII))
        if (includeSound) {
            File(dir, "sound_1.opus").writeBytes("OggS1234OpusHead".toByteArray(Charsets.US_ASCII))
        }
        val stickers = JSONArray().apply {
            put(
                JSONObject().apply {
                    put("image_file", "sticker_1.webp")
                    put("emojis", JSONArray(listOf("happy", "🔥", "😂")))
                    put("accessibility_text", "Test Sticker")
                    if (includeSound) put("sound_file", "sound_1.opus")
                }
            )
        }
        val manifest = WhatsAppExportManager.buildContentsJson(
            identifier = packId,
            name = "Test Pack",
            publisher = "Studio",
            trayFileName = "tray_icon.png",
            imageDataVersion = 3,
            isAnimated = false,
            stickers = stickers
        )
        File(dir, "contents.json").writeText(manifest)
    }

    @Test
    fun visualOnlyPack_omitsSoundColumnFromStickersCursor() {
        stagePack("pack_visual", includeSound = false)
        val uri = Uri.parse("content://$authority/${WhatsAppSpec.STICKERS_PATH}/pack_visual")
        val cursor = provider.query(uri, null, null, null, null)
        assertNotNull(cursor)
        cursor!!.use {
            assertEquals(1, it.count)
            assertEquals(-1, it.getColumnIndex(WhatsAppSpec.COL_STICKER_SOUND_FILE_NAME))
            assertTrue(it.moveToFirst())
            assertEquals("sticker_1.webp", it.getString(it.getColumnIndexOrThrow(WhatsAppSpec.COL_STICKER_FILE_NAME)))
            // Plain word "happy" stripped; valid emojis preserved
            assertEquals("🔥,😂", it.getString(it.getColumnIndexOrThrow(WhatsAppSpec.COL_STICKER_EMOJI)))
        }
    }

    @Test
    fun soundPack_exposesSoundColumnAndServesAssetBytes() {
        stagePack("pack_sound", includeSound = true)

        val metaUri = Uri.parse("content://$authority/${WhatsAppSpec.METADATA_PATH}/pack_sound")
        provider.query(metaUri, null, null, null, null)!!.use {
            assertEquals(1, it.count)
            assertTrue(it.moveToFirst())
            assertEquals("pack_sound", it.getString(it.getColumnIndexOrThrow(WhatsAppSpec.COL_PACK_IDENTIFIER)))
            assertEquals("3", it.getString(it.getColumnIndexOrThrow(WhatsAppSpec.COL_IMAGE_DATA_VERSION)))
            assertEquals(0, it.getInt(it.getColumnIndexOrThrow(WhatsAppSpec.COL_AVOID_CACHE)))
        }

        val stickersUri = Uri.parse("content://$authority/${WhatsAppSpec.STICKERS_PATH}/pack_sound")
        provider.query(stickersUri, null, null, null, null)!!.use {
            assertEquals(1, it.count)
            assertTrue(it.getColumnIndex(WhatsAppSpec.COL_STICKER_SOUND_FILE_NAME) >= 0)
            assertTrue(it.moveToFirst())
            assertEquals("sound_1.opus", it.getString(it.getColumnIndexOrThrow(WhatsAppSpec.COL_STICKER_SOUND_FILE_NAME)))
        }

        val assetUri = Uri.parse("content://$authority/${WhatsAppSpec.STICKERS_ASSET_PATH}/pack_sound/sticker_1.webp")
        assertEquals("image/webp", provider.getType(assetUri))
        val afd = provider.openAssetFile(assetUri, "r")
        assertNotNull(afd)
        afd!!.createInputStream().use { input ->
            assertEquals("RIFF1234WEBP", String(input.readBytes(), Charsets.US_ASCII))
        }
    }

    @Test
    fun sanitizeEmojis_stripsWordsAndClampsToThree() {
        val result = StickerContentProvider.sanitizeEmojis(listOf("hello world", "😀", "🔥, 😂", "🎉", "❤️"))
        assertEquals(listOf("😀", "🔥", "😂"), result)
        assertFalse(result.contains("hello"))
        assertEquals(listOf("🎙️"), StickerContentProvider.sanitizeEmojis(listOf("plain_text", "")))
    }

    @Test(expected = SecurityException::class)
    fun openAssetFile_rejectsPathTraversal() {
        stagePack("pack_safe", includeSound = false)
        val evil = Uri.parse("content://$authority/${WhatsAppSpec.STICKERS_ASSET_PATH}/pack_safe/..%2Fsecret.txt")
        provider.openAssetFile(evil, "r")
    }
}
