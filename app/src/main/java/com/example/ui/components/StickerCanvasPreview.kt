package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.core.common.CanvasDimensions
import com.example.ui.theme.CheckerDarkDark
import com.example.ui.theme.CheckerDarkLight
import com.example.ui.theme.CheckerLightDark
import com.example.ui.theme.CheckerLightLight
import com.example.ui.theme.MonoBadgeStyle

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.getValue

/**
 * Tactile transparency-checkerboard preview canvas displaying the rendered sticker bitmap
 * with smooth aspect ratio morphing, optional drag/pinch-to-zoom gestures, and WhatsApp 512×512 badge.
 */
@Composable
fun StickerCanvasPreview(
    bitmap: Bitmap?,
    canvasDimensions: CanvasDimensions,
    showWhatsAppSquareGuide: Boolean = false,
    onGestureTransform: ((scaleDelta: Float, panX: Float, panY: Float) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.red < 0.2f
    val lightTile = if (isDark) CheckerLightDark else CheckerLightLight
    val darkTile = if (isDark) CheckerDarkDark else CheckerDarkLight
    val targetRatio = if (showWhatsAppSquareGuide) {
        1f
    } else {
        (canvasDimensions.widthPx.toFloat() / canvasDimensions.heightPx.toFloat().coerceAtLeast(1f))
            .coerceIn(0.4f, 2.5f)
    }
    val animatedRatio by animateFloatAsState(
        targetValue = targetRatio,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f),
        label = "canvas_aspect_ratio"
    )
    val guideColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)

    val gestureMod = if (onGestureTransform != null) {
        Modifier.pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
                val dx = if (size.width > 0) (pan.x / size.width) * 2f else 0f
                val dy = if (size.height > 0) (pan.y / size.height) * 2f else 0f
                onGestureTransform(zoom, dx, dy)
            }
        }
    } else Modifier

    Box(
        modifier = modifier
            .widthIn(max = 360.dp)
            .aspectRatio(animatedRatio)
            .clip(RoundedCornerShape(20.dp))
            .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
            .semantics { contentDescription = "Sticker canvas preview ${canvasDimensions.label()}" }
            .then(gestureMod),
        contentAlignment = Alignment.Center
    ) {
        // Transparency checkerboard
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cellSize = 14.dp.toPx()
            val cols = (size.width / cellSize).toInt() + 1
            val rows = (size.height / cellSize).toInt() + 1
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val color = if ((r + c) % 2 == 0) lightTile else darkTile
                    drawRect(
                        color = color,
                        topLeft = Offset(c * cellSize, r * cellSize),
                        size = Size(cellSize, cellSize)
                    )
                }
            }
            if (showWhatsAppSquareGuide) {
                val inset = 12.dp.toPx()
                drawRect(
                    color = guideColor,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2f, size.height - inset * 2f),
                    style = Stroke(
                        width = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                    )
                )
            }
        }

        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Edited sticker preview",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = "Import image, GIF, or video",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
            )
        }

        // Dimensions overlay chip
        MetricBadge(
            label = if (showWhatsAppSquareGuide) "WA 512×512" else canvasDimensions.label(),
            color = if (showWhatsAppSquareGuide) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
        )
    }
}
