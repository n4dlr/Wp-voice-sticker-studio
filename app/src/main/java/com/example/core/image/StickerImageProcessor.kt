package com.example.core.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.media.ExifInterface
import com.example.core.common.AspectRatioEngine
import com.example.core.common.AspectRatioPreset
import com.example.core.common.CanvasDimensions
import com.example.core.common.FitMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class VisualTransform(
    val aspectPreset: AspectRatioPreset = AspectRatioPreset.SQUARE,
    val customWidth: Int = 512,
    val customHeight: Int = 512,
    val fitMode: FitMode = FitMode.FIT,
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val rotationDegrees: Float = 0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val transparentCanvas: Boolean = true,
    val backgroundColorArgb: Int = Color.TRANSPARENT,
    val removeBackground: Boolean = false,
    val bgTolerance: Float = 0.16f,
    val borderWidthPx: Int = 0,
    val borderColorArgb: Int = Color.WHITE,
    val cropToSquareOnExport: Boolean = false,
    val stickerShape: StickerShape = StickerShape.NONE,
    val borderFrameStyle: BorderFrameStyle = BorderFrameStyle.SOLID,
    val badgePreset: BadgePresetStyle = BadgePresetStyle.NONE,
    val badgeCustomText: String = "",
    val badgePosition: BadgePosition = BadgePosition.TOP_RIGHT,
    val captionText: String = "",
    val captionAnimation: CaptionAnimationStyle = CaptionAnimationStyle.NONE,
    val captionPosition: CaptionPosition = CaptionPosition.BOTTOM,
    val captionColorArgb: Int = Color.WHITE
) {
    fun internalCanvas(): CanvasDimensions =
        AspectRatioEngine.computeCanvasDimensions(aspectPreset, customWidth, customHeight, baseEdge = 512)
}

/**
 * Memory-safe Bitmap processing engine:
 * - Downsampled decoding with EXIF orientation support
 * - Rotate / flip / scale / pan / Fit / Fill / Original / Stretch (no silent distortion)
 * - Local corner flood-fill background removal with tolerance
 * - Optional white sticker die-cut outline stroke
 * - Exact 512×512 transparent WebP compression loop (≤ 100 KB)
 * - Exact 96×96 tray icon PNG compression (≤ 50 KB)
 */
object StickerImageProcessor {

    const val MAX_STATIC_WEBP_BYTES = 100 * 1024
    const val MAX_TRAY_ICON_BYTES = 50 * 1024

    fun decodeSampled(file: File, maxDimension: Int = 1024): Result<Bitmap> = runCatching {
        require(file.exists() && file.length() > 0L) { "Image file is missing or empty." }
        require(hasSupportedImageHeader(file)) { "Unsupported or corrupted image file." }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) {
            "Unsupported or corrupted image file."
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeFile(file.absolutePath, opts)
            ?: error("Could not decode image data.")
        applyExifOrientation(raw, file.absolutePath)
    }

    fun decodeSampledFromUri(context: Context, uri: Uri, maxDimension: Int = 1024): Result<Bitmap> =
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            } ?: error("Cannot open selected image.")
            require(bounds.outWidth > 0 && bounds.outHeight > 0) {
                "Unsupported or corrupted image."
            }
            val orientation = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: error("Could not decode selected image.")
            applyExifMatrix(raw, orientation)
        }

    fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        while (width / inSampleSize > maxDim * 2 || height / inSampleSize > maxDim * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    internal fun hasSupportedImageHeader(file: File): Boolean {
        val header = ByteArray(12)
        val read = runCatching {
            file.inputStream().use { it.read(header) }
        }.getOrDefault(-1)
        if (read < 3) return false
        // JPEG: FF D8 FF
        if ((header[0].toInt() and 0xFF) == 0xFF &&
            (header[1].toInt() and 0xFF) == 0xD8 &&
            (header[2].toInt() and 0xFF) == 0xFF
        ) return true
        // BMP: BM
        if (header[0] == 'B'.code.toByte() && header[1] == 'M'.code.toByte()) return true
        // ICO: 00 00 01 00
        if (read >= 4 && header[0] == 0.toByte() && header[1] == 0.toByte() &&
            header[2] == 1.toByte() && header[3] == 0.toByte()
        ) return true
        // GIF: GIF87a / GIF89a
        if (read >= 6) {
            val sig6 = String(header, 0, 6, Charsets.US_ASCII)
            if (sig6 == "GIF87a" || sig6 == "GIF89a") return true
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (read >= 8 &&
            (header[0].toInt() and 0xFF) == 0x89 &&
            header[1] == 'P'.code.toByte() &&
            header[2] == 'N'.code.toByte() &&
            header[3] == 'G'.code.toByte() &&
            header[4] == 0x0D.toByte() &&
            header[5] == 0x0A.toByte() &&
            header[6] == 0x1A.toByte() &&
            header[7] == 0x0A.toByte()
        ) return true
        // HEIF / HEIC / AVIF: bytes 4..7 == "ftyp"
        if (read >= 12 &&
            header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        ) return true
        // WebP: RIFF....WEBP
        if (read >= 12 &&
            header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
        ) return true
        return false
    }

    private fun applyExifOrientation(bitmap: Bitmap, path: String): Bitmap {
        val orientation = runCatching {
            ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        return applyExifMatrix(bitmap, orientation)
    }

    private fun applyExifMatrix(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            .also { if (it !== bitmap) bitmap.recycle() }
    }

    /**
     * Renders the user's edited sticker onto its internal canvas dimensions
     * (supporting arbitrary ratios like 16:9, 9:16, 21:9, or custom WxH).
     */
    fun renderInternalCanvas(
        source: Bitmap,
        transform: VisualTransform,
        includeStaticCaption: Boolean = true
    ): Bitmap {
        val canvasDims = transform.internalCanvas()
        val working = transformSourceBitmap(source, transform)
        val w = canvasDims.widthPx
        val h = canvasDims.heightPx
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

        val clipInset = if (transform.stickerShape != StickerShape.NONE && transform.borderWidthPx > 0) {
            (transform.borderWidthPx * 0.85f + 4f).coerceAtMost(minOf(w, h) * 0.14f)
        } else {
            0f
        }
        val clipPath = StickerOverlayRenderer.buildShapePath(transform.stickerShape, w.toFloat(), h.toFloat(), clipInset)

        canvas.save()
        if (clipPath != null) {
            canvas.clipPath(clipPath)
        }

        if (!transform.transparentCanvas && transform.backgroundColorArgb != Color.TRANSPARENT) {
            canvas.drawColor(transform.backgroundColorArgb)
        }

        val drawRect = AspectRatioEngine.computeDrawRect(
            sourceWidth = working.width,
            sourceHeight = working.height,
            targetWidth = w,
            targetHeight = h,
            fitMode = transform.fitMode,
            scale = transform.scale,
            offsetXFraction = transform.offsetX,
            offsetYFraction = transform.offsetY,
            marginPx = if (transform.borderWidthPx > 0) transform.borderWidthPx.toFloat() else 0f
        )
        val dst = RectF(drawRect.left, drawRect.top, drawRect.right, drawRect.bottom)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(working, null, dst, paint)
        canvas.restore()
        if (working !== source) working.recycle()

        val framed = if (transform.stickerShape == StickerShape.NONE &&
            transform.borderFrameStyle == BorderFrameStyle.SOLID &&
            transform.borderWidthPx > 0 &&
            transform.transparentCanvas &&
            transform.removeBackground
        ) {
            // Die-cut subject outline for transparent cutout stickers
            applyStickerOutline(result, transform.borderWidthPx, transform.borderColorArgb)
                .also { if (it !== result) result.recycle() }
        } else {
            if (transform.borderWidthPx > 0 || transform.borderFrameStyle == BorderFrameStyle.POLAROID) {
                StickerOverlayRenderer.drawFrameBorder(
                    canvas = canvas,
                    width = w.toFloat(),
                    height = h.toFloat(),
                    shape = transform.stickerShape,
                    frameStyle = transform.borderFrameStyle,
                    borderWidthPx = transform.borderWidthPx,
                    borderColorArgb = transform.borderColorArgb
                )
            }
            result
        }

        val finalCanvas = Canvas(framed)
        StickerOverlayRenderer.drawBadge(
            canvas = finalCanvas,
            width = framed.width.toFloat(),
            height = framed.height.toFloat(),
            preset = transform.badgePreset,
            customText = transform.badgeCustomText,
            position = transform.badgePosition
        )

        if (includeStaticCaption && transform.captionText.isNotBlank()) {
            StickerOverlayRenderer.drawStaticCaption(
                canvas = finalCanvas,
                width = framed.width.toFloat(),
                height = framed.height.toFloat(),
                text = transform.captionText,
                position = transform.captionPosition,
                colorArgb = transform.captionColorArgb
            )
        }
        return framed
    }

    /**
     * Renders the final WhatsApp-compliant 512×512 transparent square sticker bitmap.
     */
    fun renderWhatsAppSticker(
        source: Bitmap,
        transform: VisualTransform,
        includeStaticCaption: Boolean = true
    ): Bitmap {
        val internal = renderInternalCanvas(source, transform, includeStaticCaption = includeStaticCaption)
        val size = AspectRatioEngine.WHATSAPP_STICKER_SIZE
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

        val placement = AspectRatioEngine.computeWhatsAppPlacement(
            canvas = CanvasDimensions(internal.width, internal.height),
            cropToSquare = transform.cropToSquareOnExport,
            recommendedMarginPx = if (transform.fitMode == FitMode.FILL || transform.cropToSquareOnExport) 0 else 16
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(internal, null, RectF(placement.left, placement.top, placement.right, placement.bottom), paint)
        internal.recycle()
        return output
    }

    private fun transformSourceBitmap(source: Bitmap, transform: VisualTransform): Bitmap {
        var current = source
        val needsMatrix = transform.rotationDegrees != 0f || transform.flipHorizontal || transform.flipVertical
        if (needsMatrix) {
            val matrix = Matrix().apply {
                if (transform.flipHorizontal || transform.flipVertical) {
                    postScale(
                        if (transform.flipHorizontal) -1f else 1f,
                        if (transform.flipVertical) -1f else 1f
                    )
                }
                if (transform.rotationDegrees != 0f) {
                    postRotate(transform.rotationDegrees)
                }
            }
            val rotated = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
            current = rotated
        }
        if (transform.removeBackground) {
            val removed = removeEdgeBackground(current, transform.bgTolerance)
            if (current !== source) current.recycle()
            current = removed
        }
        return current
    }

    /**
     * Local edge-connected flood-fill background remover using the four corner pixels
     * as background color seeds. Preserves interior details of the same color.
     */
    fun removeEdgeBackground(source: Bitmap, tolerance: Float = 0.16f): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val visited = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var head = 0
        var tail = 0

        val maxDist = (tolerance.coerceIn(0.03f, 0.55f) * 441.67f)
        val softBand = maxDist * 0.25f

        val seeds = intArrayOf(0, w - 1, (h - 1) * w, h * w - 1)
        val seedColors = seeds.map { pixels[it] }.filter { Color.alpha(it) > 20 }.distinct()
        if (seedColors.isEmpty()) {
            return source.copy(Bitmap.Config.ARGB_8888, false)
        }

        fun minColorDistance(c: Int): Float {
            if (Color.alpha(c) < 16) return 0f
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            var best = Float.MAX_VALUE
            for (sc in seedColors) {
                val dr = (r - Color.red(sc)).toFloat()
                val dg = (g - Color.green(sc)).toFloat()
                val db = (b - Color.blue(sc)).toFloat()
                val d = sqrt(dr * dr + dg * dg + db * db)
                if (d < best) best = d
            }
            return best
        }

        // Seed border pixels
        for (x in 0 until w) {
            val topIdx = x
            val botIdx = (h - 1) * w + x
            if (!visited[topIdx] && minColorDistance(pixels[topIdx]) <= maxDist) {
                visited[topIdx] = true; queue[tail++] = topIdx
            }
            if (!visited[botIdx] && minColorDistance(pixels[botIdx]) <= maxDist) {
                visited[botIdx] = true; queue[tail++] = botIdx
            }
        }
        for (y in 0 until h) {
            val leftIdx = y * w
            val rightIdx = y * w + (w - 1)
            if (!visited[leftIdx] && minColorDistance(pixels[leftIdx]) <= maxDist) {
                visited[leftIdx] = true; queue[tail++] = leftIdx
            }
            if (!visited[rightIdx] && minColorDistance(pixels[rightIdx]) <= maxDist) {
                visited[rightIdx] = true; queue[tail++] = rightIdx
            }
        }

        while (head < tail) {
            val idx = queue[head++]
            val dist = minColorDistance(pixels[idx])
            if (dist <= maxDist - softBand) {
                pixels[idx] = Color.TRANSPARENT
            } else {
                val alphaFactor = ((dist - (maxDist - softBand)) / softBand.coerceAtLeast(1f)).coerceIn(0f, 1f)
                val oldAlpha = Color.alpha(pixels[idx])
                val newAlpha = (oldAlpha * alphaFactor).roundToInt()
                pixels[idx] = Color.argb(newAlpha, Color.red(pixels[idx]), Color.green(pixels[idx]), Color.blue(pixels[idx]))
            }

            val x = idx % w
            val y = idx / w
            if (x > 0) {
                val n = idx - 1
                if (!visited[n] && minColorDistance(pixels[n]) <= maxDist) {
                    visited[n] = true; queue[tail++] = n
                }
            }
            if (x < w - 1) {
                val n = idx + 1
                if (!visited[n] && minColorDistance(pixels[n]) <= maxDist) {
                    visited[n] = true; queue[tail++] = n
                }
            }
            if (y > 0) {
                val n = idx - w
                if (!visited[n] && minColorDistance(pixels[n]) <= maxDist) {
                    visited[n] = true; queue[tail++] = n
                }
            }
            if (y < h - 1) {
                val n = idx + w
                if (!visited[n] && minColorDistance(pixels[n]) <= maxDist) {
                    visited[n] = true; queue[tail++] = n
                }
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /** Adds a crisp die-cut sticker outline behind non-transparent regions. */
    fun applyStickerOutline(source: Bitmap, strokePx: Int, colorArgb: Int): Bitmap {
        val radius = strokePx.coerceIn(1, 24)
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val silhouette = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val silCanvas = Canvas(silhouette)
        silCanvas.drawBitmap(source, 0f, 0f, null)
        val tintPaint = Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            color = colorArgb
        }
        silCanvas.drawRect(0f, 0f, silhouette.width.toFloat(), silhouette.height.toFloat(), tintPaint)

        val steps = 16
        for (i in 0 until steps) {
            val angle = (2.0 * Math.PI * i) / steps
            val dx = (kotlin.math.cos(angle) * radius).toFloat()
            val dy = (kotlin.math.sin(angle) * radius).toFloat()
            canvas.drawBitmap(silhouette, dx, dy, null)
        }
        silhouette.recycle()
        canvas.drawBitmap(source, 0f, 0f, null)
        return out
    }

    /** Compresses a 512×512 bitmap to WebP guaranteed ≤ 100 KB for WhatsApp static stickers. */
    @Suppress("DEPRECATION")
    fun saveWhatsAppWebP(bitmap: Bitmap, outFile: File, initialQuality: Int = 90): Result<File> =
        runCatching {
            val exact = if (bitmap.width == 512 && bitmap.height == 512) {
                bitmap
            } else {
                Bitmap.createScaledBitmap(bitmap, 512, 512, true)
            }
            val webpFormat = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.WEBP
            }
            var quality = initialQuality.coerceIn(30, 95)
            var bytes = ByteArray(0)
            while (quality >= 20) {
                val stream = ByteArrayOutputStream()
                exact.compress(webpFormat, quality, stream)
                bytes = stream.toByteArray()
                if (bytes.size <= MAX_STATIC_WEBP_BYTES) break
                quality -= 10
            }
            if (exact !== bitmap) exact.recycle()
            require(bytes.isNotEmpty() && bytes.size <= MAX_STATIC_WEBP_BYTES) {
                "Could not compress sticker below WhatsApp's 100 KB limit."
            }
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { it.write(bytes) }
            outFile
        }

    /** Generates a 96×96 PNG tray icon guaranteed ≤ 50 KB for WhatsApp sticker packs. */
    fun saveTrayIconPng(bitmap: Bitmap, outFile: File): Result<File> = runCatching {
        val tray = Bitmap.createScaledBitmap(bitmap, AspectRatioEngine.WHATSAPP_TRAY_SIZE, AspectRatioEngine.WHATSAPP_TRAY_SIZE, true)
        val stream = ByteArrayOutputStream()
        tray.compress(Bitmap.CompressFormat.PNG, 100, stream)
        tray.recycle()
        val bytes = stream.toByteArray()
        require(bytes.size <= MAX_TRAY_ICON_BYTES) {
            "Tray icon exceeds WhatsApp's 50 KB limit."
        }
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { it.write(bytes) }
        outFile
    }

    /** Saves a lossless PNG copy for high-res local editor preview / source retention. */
    fun savePng(bitmap: Bitmap, outFile: File): Result<File> = runCatching {
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        outFile
    }
}
