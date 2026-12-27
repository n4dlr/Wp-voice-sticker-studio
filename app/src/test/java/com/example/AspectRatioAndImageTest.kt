package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.core.common.AspectRatioEngine
import com.example.core.common.AspectRatioPreset
import com.example.core.common.FitMode
import com.example.core.image.StickerImageProcessor
import com.example.core.image.VisualTransform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AspectRatioAndImageTest {

    @Test
    fun allPresetsAndCustomDimensions_computeExpectedRatios() {
        val wide = AspectRatioEngine.computeCanvasDimensions(AspectRatioPreset.SIXTEEN_NINE, baseEdge = 512)
        assertEquals(512, wide.widthPx)
        assertEquals(288, wide.heightPx)

        val tall = AspectRatioEngine.computeCanvasDimensions(AspectRatioPreset.NINE_SIXTEEN, baseEdge = 512)
        assertEquals(288, tall.widthPx)
        assertEquals(512, tall.heightPx)

        val ultra = AspectRatioEngine.computeCanvasDimensions(AspectRatioPreset.TWENTYONE_NINE, baseEdge = 512)
        assertEquals(512, ultra.widthPx)
        assertTrue(ultra.heightPx in 215..225)

        val custom = AspectRatioEngine.computeCanvasDimensions(AspectRatioPreset.CUSTOM, 800, 400)
        assertEquals(800, custom.widthPx)
        assertEquals(400, custom.heightPx)
    }

    @Test
    fun fitMode_preservesAspectRatioWithoutDistortion() {
        val srcW = 1000
        val srcH = 500
        val fit = AspectRatioEngine.computeDrawRect(srcW, srcH, 512, 512, FitMode.FIT)
        assertEquals(2.0f, fit.width / fit.height, 0.01f)

        val fill = AspectRatioEngine.computeDrawRect(srcW, srcH, 512, 512, FitMode.FILL)
        assertEquals(2.0f, fill.width / fill.height, 0.01f)
        assertTrue(fill.width >= 512f && fill.height >= 512f)

        val stretch = AspectRatioEngine.computeDrawRect(srcW, srcH, 512, 512, FitMode.STRETCH)
        assertEquals(1.0f, stretch.width / stretch.height, 0.01f)
    }

    @Test
    fun whatsappPlacement_padsNonSquareTransparently() {
        val wide = AspectRatioEngine.computeCanvasDimensions(AspectRatioPreset.SIXTEEN_NINE)
        val padded = AspectRatioEngine.computeWhatsAppPlacement(wide, cropToSquare = false, recommendedMarginPx = 16)
        assertTrue(abs(padded.width / padded.height - wide.ratio) < 0.05f)
        assertTrue(padded.left >= 15f && padded.right <= 497f)
    }

    @Test
    fun backgroundRemoval_and_512Export_preserveTransparency() {
        val src = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.WHITE)
        for (y in 35..85) {
            for (x in 35..85) {
                src.setPixel(x, y, Color.parseColor("#10D9A0"))
            }
        }
        val cleaned = StickerImageProcessor.removeEdgeBackground(src, tolerance = 0.12f)
        assertEquals(0, Color.alpha(cleaned.getPixel(0, 0)))
        assertEquals(255, Color.alpha(cleaned.getPixel(60, 60)))

        val wa = StickerImageProcessor.renderWhatsAppSticker(
            src,
            VisualTransform(aspectPreset = AspectRatioPreset.FOUR_THREE, removeBackground = true)
        )
        assertEquals(512, wa.width)
        assertEquals(512, wa.height)
        assertEquals(0, Color.alpha(wa.getPixel(5, 5)))

        val trayFile = File.createTempFile("vss_tray_", ".png")
        try {
            val trayRes = StickerImageProcessor.saveTrayIconPng(wa, trayFile)
            assertTrue(trayRes.isSuccess)
            assertTrue(trayFile.length() <= StickerImageProcessor.MAX_TRAY_ICON_BYTES)
        } finally {
            trayFile.delete()
            src.recycle(); cleaned.recycle(); wa.recycle()
        }
    }
}
