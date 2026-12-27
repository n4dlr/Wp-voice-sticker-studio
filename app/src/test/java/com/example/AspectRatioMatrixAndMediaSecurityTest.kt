package com.example

import android.content.Context
import android.content.pm.ProviderInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.AspectRatioPreset
import com.example.core.common.FileUtils
import com.example.core.image.StickerImageProcessor
import com.example.core.image.VisualTransform
import com.example.core.whatsapp.StickerContentProvider
import com.example.core.whatsapp.WhatsAppCompatibility
import com.example.core.whatsapp.WhatsAppSpec
import com.example.widget.VoiceStickerWidgetProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AspectRatioMatrixAndMediaSecurityTest {

    @Test
    fun renderWhatsAppSticker_allAspectRatiosOutput512x512WithAlpha() {
        val src = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.RED)
        }
        val presets = listOf(
            AspectRatioPreset.SQUARE,
            AspectRatioPreset.FOUR_THREE,
            AspectRatioPreset.THREE_FOUR,
            AspectRatioPreset.SIXTEEN_NINE,
            AspectRatioPreset.NINE_SIXTEEN,
            AspectRatioPreset.THREE_TWO,
            AspectRatioPreset.TWO_THREE,
            AspectRatioPreset.TWENTYONE_NINE,
            AspectRatioPreset.CUSTOM
        )
        for (preset in presets) {
            val out = StickerImageProcessor.renderWhatsAppSticker(
                src,
                VisualTransform(
                    aspectPreset = preset,
                    customWidth = 900,
                    customHeight = 300,
                    transparentCanvas = true
                )
            )
            assertEquals("Width for $preset", 512, out.width)
            assertEquals("Height for $preset", 512, out.height)
            // Corner pixel remains transparent (padded, not distorted opaque stretch)
            assertEquals("Corner alpha for $preset", 0, Color.alpha(out.getPixel(0, 0)))
            out.recycle()
        }
        src.recycle()
    }

    @Test
    fun decodeSampled_rejectsCorruptFile() {
        val corrupt = File.createTempFile("vss_corrupt_", ".png").apply {
            writeBytes("not a valid image".toByteArray())
        }
        try {
            assertTrue(StickerImageProcessor.decodeSampled(corrupt).isFailure)
        } finally {
            corrupt.delete()
        }
    }

    @Test
    fun contentProvider_rejectsWriteModeAndDetectsMagicByteMime() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val authority = BuildConfig.CONTENT_PROVIDER_AUTHORITY
        val info = ProviderInfo().apply {
            this.authority = authority
            exported = true
        }
        val provider = Robolectric.buildContentProvider(StickerContentProvider::class.java)
            .create(info)
            .get()

        val packDir = File(File(context.filesDir, "packs"), "sec_pack").apply { mkdirs() }
        // Intentionally misnamed PNG bytes inside .webp extension to verify magic-byte MIME detection
        val pngBytes = byteArrayOf(
            0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(),
            0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13
        )
        File(packDir, "misnamed.webp").writeBytes(pngBytes)

        val uri = Uri.parse("content://$authority/${WhatsAppSpec.STICKERS_ASSET_PATH}/sec_pack/misnamed.webp")
        assertEquals("image/png", provider.getType(uri))

        val writeRejected = runCatching { provider.openAssetFile(uri, "rw") }.exceptionOrNull()
        assertTrue(writeRejected is SecurityException)

        packDir.deleteRecursively()
    }

    @Test
    fun widgetConfinementAndSafeFileNames() {
        val root = java.nio.file.Files.createTempDirectory("vss_root_").toFile()
        val audioDir = File(root, "audio").apply { mkdirs() }
        val insideFile = File(audioDir, "clip.opus").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val outsideFile = File(root, "secret.opus").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        try {
            assertTrue(VoiceStickerWidgetProvider.isConfinedToDir(insideFile.absolutePath, audioDir))
            assertFalse(VoiceStickerWidgetProvider.isConfinedToDir(outsideFile.absolutePath, audioDir))
            assertFalse(VoiceStickerWidgetProvider.isConfinedToDir("${audioDir.absolutePath}/../secret.opus", audioDir))
            assertFalse(VoiceStickerWidgetProvider.isConfinedToDir(audioDir.absolutePath, audioDir))
        } finally {
            root.deleteRecursively()
        }

        assertFalse(FileUtils.isSafeFileName("."))
        assertFalse(FileUtils.isSafeFileName(".."))
        assertFalse(FileUtils.isSafeFileName(".hidden"))
        assertFalse(FileUtils.isSafeFileName("bad\u0007name"))
        assertFalse(FileUtils.isSafeFileName("a/b"))
        assertTrue(FileUtils.isSafeFileName("sticker_1.webp"))
    }

    @Test
    fun whatsAppCompatibility_compareVersions() {
        assertTrue(WhatsAppCompatibility.compareVersions("2.25.9.77", "2.25.9.78") < 0)
        assertEquals(0, WhatsAppCompatibility.compareVersions("2.25.9.78", "2.25.9.78"))
        assertTrue(WhatsAppCompatibility.compareVersions("2.25.10.1", "2.25.9.78") > 0)
    }
}
