package com.example.core.common

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

enum class AspectRatioPreset(
    val id: String,
    val label: String,
    val widthUnits: Int,
    val heightUnits: Int,
    val category: String
) {
    SQUARE("1:1", "1:1", 1, 1, "Square"),
    FOUR_THREE("4:3", "4:3", 4, 3, "Landscape"),
    THREE_FOUR("3:4", "3:4", 3, 4, "Portrait"),
    SIXTEEN_NINE("16:9", "16:9", 16, 9, "Wide"),
    NINE_SIXTEEN("9:16", "9:16", 9, 16, "Tall"),
    THREE_TWO("3:2", "3:2", 3, 2, "Landscape"),
    TWO_THREE("2:3", "2:3", 2, 3, "Portrait"),
    TWENTYONE_NINE("21:9", "21:9", 21, 9, "Ultra-Wide"),
    CUSTOM("custom", "Custom", 1, 1, "Custom");

    val ratio: Float get() = widthUnits.toFloat() / heightUnits.toFloat().coerceAtLeast(1f)

    companion object {
        fun fromId(id: String): AspectRatioPreset =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: SQUARE
    }
}

enum class FitMode(val id: String, val label: String, val description: String) {
    FIT("fit", "Fit", "Keep entire image visible with transparent padding"),
    FILL("fill", "Fill", "Scale to cover canvas, cropping excess edges"),
    ORIGINAL("original", "Original", "Preserve source aspect ratio inside canvas"),
    STRETCH("stretch", "Stretch", "Explicitly stretch image to fill canvas bounds");

    companion object {
        fun fromId(id: String): FitMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: FIT
    }
}

data class CanvasDimensions(
    val widthPx: Int,
    val heightPx: Int
) {
    val ratio: Float get() = widthPx.toFloat() / heightPx.toFloat().coerceAtLeast(1f)
    val isSquare: Boolean get() = abs(widthPx - heightPx) <= 1

    fun label(): String = "$widthPx × $heightPx"
}

data class RectFCompat(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/**
 * Pure Kotlin geometry calculator for the Advanced Aspect Ratio Engine.
 * Clearly separates internal editor canvas dimensions from WhatsApp's required 512×512 output.
 */
object AspectRatioEngine {
    const val WHATSAPP_STICKER_SIZE = 512
    const val WHATSAPP_TRAY_SIZE = 96
    const val MIN_CUSTOM_DIM = 64
    const val MAX_CUSTOM_DIM = 2048

    fun computeCanvasDimensions(
        preset: AspectRatioPreset,
        customWidth: Int = 512,
        customHeight: Int = 512,
        baseEdge: Int = 512
    ): CanvasDimensions {
        if (preset == AspectRatioPreset.CUSTOM) {
            return CanvasDimensions(
                widthPx = customWidth.coerceIn(MIN_CUSTOM_DIM, MAX_CUSTOM_DIM),
                heightPx = customHeight.coerceIn(MIN_CUSTOM_DIM, MAX_CUSTOM_DIM)
            )
        }
        val r = preset.ratio
        return if (r >= 1f) {
            CanvasDimensions(
                widthPx = baseEdge,
                heightPx = (baseEdge / r).roundToInt().coerceAtLeast(MIN_CUSTOM_DIM)
            )
        } else {
            CanvasDimensions(
                widthPx = (baseEdge * r).roundToInt().coerceAtLeast(MIN_CUSTOM_DIM),
                heightPx = baseEdge
            )
        }
    }

    /**
     * Computes where the source image should be drawn inside [targetWidth]×[targetHeight]
     * without silent distortion. Distortion only occurs when [fitMode] == [FitMode.STRETCH].
     */
    fun computeDrawRect(
        sourceWidth: Int,
        sourceHeight: Int,
        targetWidth: Int,
        targetHeight: Int,
        fitMode: FitMode,
        scale: Float = 1f,
        offsetXFraction: Float = 0f,
        offsetYFraction: Float = 0f,
        marginPx: Float = 0f
    ): RectFCompat {
        val safeSrcW = sourceWidth.coerceAtLeast(1).toFloat()
        val safeSrcH = sourceHeight.coerceAtLeast(1).toFloat()
        val availW = (targetWidth - marginPx * 2f).coerceAtLeast(1f)
        val availH = (targetHeight - marginPx * 2f).coerceAtLeast(1f)

        val (drawW, drawH) = when (fitMode) {
            FitMode.STRETCH -> availW to availH
            FitMode.FILL -> {
                val factor = max(availW / safeSrcW, availH / safeSrcH)
                (safeSrcW * factor) to (safeSrcH * factor)
            }
            FitMode.FIT, FitMode.ORIGINAL -> {
                val factor = minOf(availW / safeSrcW, availH / safeSrcH)
                (safeSrcW * factor) to (safeSrcH * factor)
            }
        }

        val scaledW = drawW * scale.coerceIn(0.25f, 4.0f)
        val scaledH = drawH * scale.coerceIn(0.25f, 4.0f)
        val cx = targetWidth / 2f + offsetXFraction * targetWidth * 0.5f
        val cy = targetHeight / 2f + offsetYFraction * targetHeight * 0.5f
        return RectFCompat(
            left = cx - scaledW / 2f,
            top = cy - scaledH / 2f,
            right = cx + scaledW / 2f,
            bottom = cy + scaledH / 2f
        )
    }

    /**
     * Maps an internal editor canvas of arbitrary aspect ratio cleanly onto
     * WhatsApp's strict 512×512 square canvas using transparent padding (default) or crop.
     */
    fun computeWhatsAppPlacement(
        canvas: CanvasDimensions,
        cropToSquare: Boolean,
        recommendedMarginPx: Int = 16
    ): RectFCompat {
        val mode = if (cropToSquare) FitMode.FILL else FitMode.FIT
        val margin = if (cropToSquare) 0f else recommendedMarginPx.toFloat()
        return computeDrawRect(
            sourceWidth = canvas.widthPx,
            sourceHeight = canvas.heightPx,
            targetWidth = WHATSAPP_STICKER_SIZE,
            targetHeight = WHATSAPP_STICKER_SIZE,
            fitMode = mode,
            marginPx = margin
        )
    }
}
