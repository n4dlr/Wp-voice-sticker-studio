package com.example.core.image

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure Android Canvas renderer for sticker shapes, decorative border frames,
 * meme/reaction badges, and static caption fallbacks baked into exported WebPs.
 */
object StickerOverlayRenderer {

    fun buildShapePath(shape: StickerShape, width: Float, height: Float, inset: Float): Path? {
        if (shape == StickerShape.NONE) return null
        val left = inset
        val top = inset
        val right = (width - inset).coerceAtLeast(left + 4f)
        val bottom = (height - inset).coerceAtLeast(top + 4f)
        val w = right - left
        val h = bottom - top
        val cx = left + w * 0.5f
        val cy = top + h * 0.5f
        val r = min(w, h) * 0.5f

        val path = Path()
        when (shape) {
            StickerShape.NONE -> return null
            StickerShape.CIRCLE -> {
                path.addCircle(cx, cy, r, Path.Direction.CW)
            }
            StickerShape.SQUIRCLE -> {
                val corner = min(w, h) * 0.24f
                path.addRoundRect(RectF(left, top, right, bottom), corner, corner, Path.Direction.CW)
            }
            StickerShape.HEXAGON -> {
                for (i in 0 until 6) {
                    val angle = (PI / 3.0 * i) - (PI / 2.0)
                    val x = cx + (r * cos(angle)).toFloat()
                    val y = cy + (r * sin(angle)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
            }
            StickerShape.HEART -> {
                val s = min(w, h) * 0.48f
                val topY = cy - s * 0.35f
                path.moveTo(cx, cy + s * 0.92f)
                path.cubicTo(cx - s * 1.15f, cy + s * 0.22f, cx - s * 1.05f, topY - s * 0.65f, cx, topY + s * 0.08f)
                path.cubicTo(cx + s * 1.05f, topY - s * 0.65f, cx + s * 1.15f, cy + s * 0.22f, cx, cy + s * 0.92f)
                path.close()
            }
            StickerShape.STAR -> {
                val outer = r * 0.98f
                val inner = r * 0.46f
                for (i in 0 until 10) {
                    val rad = if (i % 2 == 0) outer else inner
                    val angle = (PI / 5.0 * i) - (PI / 2.0)
                    val x = cx + (rad * cos(angle)).toFloat()
                    val y = cy + (rad * sin(angle)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
            }
            StickerShape.SPEECH_BUBBLE -> {
                val bubbleBottom = bottom - h * 0.14f
                val corner = min(w, h) * 0.16f
                path.addRoundRect(RectF(left, top, right, bubbleBottom), corner, corner, Path.Direction.CW)
                val tail = Path().apply {
                    moveTo(left + w * 0.24f, bubbleBottom - 4f)
                    lineTo(left + w * 0.15f, bottom)
                    lineTo(left + w * 0.44f, bubbleBottom - 4f)
                    close()
                }
                path.op(tail, Path.Op.UNION)
            }
            StickerShape.COMIC_BURST -> {
                val spikes = 16
                val outer = r * 0.98f
                val inner = r * 0.72f
                for (i in 0 until spikes * 2) {
                    val rad = if (i % 2 == 0) outer else inner
                    val angle = (PI / spikes * i) - (PI / 2.0)
                    val x = cx + (rad * cos(angle)).toFloat()
                    val y = cy + (rad * sin(angle)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
            }
        }
        return path
    }

    fun drawFrameBorder(
        canvas: Canvas,
        width: Float,
        height: Float,
        shape: StickerShape,
        frameStyle: BorderFrameStyle,
        borderWidthPx: Int,
        borderColorArgb: Int
    ) {
        if (borderWidthPx <= 0 && frameStyle != BorderFrameStyle.POLAROID) return
        val strokeW = borderWidthPx.coerceAtLeast(if (frameStyle == BorderFrameStyle.POLAROID) 8 else 1).toFloat()
        val inset = (strokeW * 0.85f + 4f).coerceAtMost(min(width, height) * 0.14f)

        val borderPath = buildShapePath(shape, width, height, inset) ?: Path().apply {
            val r = min(width, height) * 0.08f
            addRoundRect(RectF(inset, inset, width - inset, height - inset), r, r, Path.Direction.CW)
        }

        when (frameStyle) {
            BorderFrameStyle.SOLID -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strokeW
                    color = borderColorArgb
                    strokeJoin = Paint.Join.ROUND
                    strokeCap = Paint.Cap.ROUND
                }
                canvas.drawPath(borderPath, p)
            }
            BorderFrameStyle.DASHED -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strokeW
                    color = borderColorArgb
                    strokeJoin = Paint.Join.ROUND
                    strokeCap = Paint.Cap.ROUND
                    pathEffect = DashPathEffect(floatArrayOf(strokeW * 2.2f, strokeW * 1.4f), 0f)
                }
                canvas.drawPath(borderPath, p)
            }
            BorderFrameStyle.DOUBLE -> {
                val outer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strokeW
                    color = borderColorArgb
                    strokeJoin = Paint.Join.ROUND
                }
                val innerInset = inset + strokeW * 0.9f
                val innerPath = buildShapePath(shape, width, height, innerInset) ?: Path().apply {
                    val r = min(width, height) * 0.06f
                    addRoundRect(RectF(innerInset, innerInset, width - innerInset, height - innerInset), r, r, Path.Direction.CW)
                }
                val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = (strokeW * 0.42f).coerceAtLeast(2f)
                    color = Color.argb(220, Color.red(borderColorArgb), Color.green(borderColorArgb), Color.blue(borderColorArgb))
                    strokeJoin = Paint.Join.ROUND
                }
                canvas.drawPath(borderPath, outer)
                canvas.drawPath(innerPath, inner)
            }
            BorderFrameStyle.POLAROID -> {
                val frame = Path().apply {
                    fillType = Path.FillType.EVEN_ODD
                    addRect(0f, 0f, width, height, Path.Direction.CW)
                    val pad = min(width, height) * 0.06f
                    val botPad = min(width, height) * 0.20f
                    addRoundRect(RectF(pad, pad, width - pad, height - botPad), 10f, 10f, Path.Direction.CW)
                }
                val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = if (Color.alpha(borderColorArgb) > 0) borderColorArgb else Color.WHITE
                }
                canvas.drawPath(frame, cardPaint)
                val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 3f
                    color = 0x33000000
                }
                canvas.drawRect(2f, 2f, width - 2f, height - 2f, edge)
            }
            BorderFrameStyle.NEON_GLOW -> {
                val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strokeW * 1.9f
                    color = Color.argb(150, Color.red(borderColorArgb), Color.green(borderColorArgb), Color.blue(borderColorArgb))
                    strokeJoin = Paint.Join.ROUND
                    maskFilter = BlurMaskFilter((strokeW * 1.1f).coerceAtLeast(4f), BlurMaskFilter.Blur.NORMAL)
                }
                val core = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = (strokeW * 0.65f).coerceAtLeast(2.5f)
                    color = Color.WHITE
                    strokeJoin = Paint.Join.ROUND
                }
                canvas.drawPath(borderPath, glow)
                canvas.drawPath(borderPath, core)
            }
            BorderFrameStyle.COMIC -> {
                val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strokeW * 1.35f
                    color = 0xFF11151C.toInt()
                    strokeJoin = Paint.Join.ROUND
                }
                val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = (strokeW * 0.55f).coerceAtLeast(2f)
                    color = borderColorArgb
                    strokeJoin = Paint.Join.ROUND
                }
                canvas.drawPath(borderPath, ink)
                canvas.drawPath(borderPath, inner)
            }
            BorderFrameStyle.GRADIENT -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strokeW
                    strokeJoin = Paint.Join.ROUND
                    shader = LinearGradient(
                        0f, 0f, width, height,
                        intArrayOf(0xFF10D9A0.toInt(), 0xFFFFD166.toInt(), 0xFFFF6B4A.toInt(), 0xFF8B7CFF.toInt()),
                        null,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawPath(borderPath, p)
            }
        }
    }

    fun drawBadge(
        canvas: Canvas,
        width: Float,
        height: Float,
        preset: BadgePresetStyle,
        customText: String,
        position: BadgePosition
    ) {
        val label = preset.resolvedText(customText)
        if (preset == BadgePresetStyle.NONE || label.isEmpty()) return

        val safeText = label.uppercase().take(12)
        val textSize = min(width, height) * 0.088f
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = preset.textColorArgb
            this.textSize = textSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.06f
        }
        val textW = textPaint.measureText(safeText)
        val padH = textSize * 0.62f
        val padV = textSize * 0.34f
        val pillW = textW + padH * 2f
        val pillH = textSize + padV * 2f
        val margin = min(width, height) * 0.045f

        val left = when (position) {
            BadgePosition.TOP_LEFT, BadgePosition.BOTTOM_LEFT -> margin
            BadgePosition.TOP_RIGHT, BadgePosition.BOTTOM_RIGHT -> (width - pillW - margin).coerceAtLeast(margin)
            BadgePosition.BOTTOM_CENTER -> (width - pillW) * 0.5f
        }
        val top = when (position) {
            BadgePosition.TOP_LEFT, BadgePosition.TOP_RIGHT -> margin
            BadgePosition.BOTTOM_LEFT, BadgePosition.BOTTOM_RIGHT, BadgePosition.BOTTOM_CENTER ->
                (height - pillH - margin).coerceAtLeast(margin)
        }
        val rect = RectF(left, top, left + pillW, top + pillH)
        val radius = pillH * 0.48f

        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55000000
        }
        val offsetRect = RectF(rect).apply { offset(0f, 4f) }
        canvas.drawRoundRect(offsetRect, radius, radius, shadow)

        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = preset.bgColorArgb
            style = Paint.Style.FILL
        }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = (min(width, height) * 0.008f).coerceAtLeast(2.5f)
        }
        canvas.drawRoundRect(rect, radius, radius, bg)
        canvas.drawRoundRect(rect, radius, radius, outline)

        val fm = textPaint.fontMetrics
        val baseline = rect.centerY() - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(safeText, rect.left + padH, baseline, textPaint)
    }

    /** Renders a crisp outlined caption pill into the exported static WebP when enabled. */
    fun drawStaticCaption(
        canvas: Canvas,
        width: Float,
        height: Float,
        text: String,
        position: CaptionPosition,
        colorArgb: Int
    ) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        val maxTextW = (width * 0.84f).toInt().coerceAtLeast(64)
        val fontSize = (min(width, height) * 0.072f).coerceIn(18f, 44f)

        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorArgb
            textSize = fontSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val layout = StaticLayout.Builder
            .obtain(cleaned, 0, cleaned.length, tp, maxTextW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(2)
            .build()

        val boxW = (0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) } ?: maxTextW.toFloat()
        val padH = fontSize * 0.55f
        val padV = fontSize * 0.30f
        val pillW = (boxW + padH * 2f).coerceAtMost(width * 0.92f)
        val pillH = layout.height + padV * 2f
        val left = (width - pillW) * 0.5f
        val margin = min(width, height) * 0.055f
        val top = when (position) {
            CaptionPosition.TOP -> margin
            CaptionPosition.CENTER -> (height - pillH) * 0.5f
            CaptionPosition.BOTTOM -> (height - pillH - margin).coerceAtLeast(margin)
        }

        val bgRect = RectF(left, top, left + pillW, top + pillH)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xB80E1218.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(bgRect, fontSize * 0.55f, fontSize * 0.55f, bgPaint)

        canvas.save()
        canvas.translate((width - maxTextW) * 0.5f, top + padV)
        layout.draw(canvas)
        canvas.restore()
    }
}
