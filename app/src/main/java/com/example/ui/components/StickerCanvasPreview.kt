package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.common.CanvasDimensions
import com.example.core.image.CaptionAnimationStyle
import com.example.core.image.CaptionAnimator
import com.example.core.image.CaptionPosition
import com.example.ui.theme.CheckerDarkDark
import com.example.ui.theme.CheckerDarkLight
import com.example.ui.theme.CheckerLightDark
import com.example.ui.theme.CheckerLightLight
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Tactile transparency-checkerboard preview canvas displaying the rendered sticker bitmap,
 * smooth aspect ratio morphing, optional drag/pinch-to-zoom gestures, and live animated caption overlay.
 */
@Composable
fun StickerCanvasPreview(
    bitmap: Bitmap?,
    canvasDimensions: CanvasDimensions,
    showWhatsAppSquareGuide: Boolean = false,
    captionText: String = "",
    captionAnimation: CaptionAnimationStyle = CaptionAnimationStyle.NONE,
    captionPosition: CaptionPosition = CaptionPosition.BOTTOM,
    captionColorArgb: Int = android.graphics.Color.WHITE,
    isAudioPlaying: Boolean = false,
    playheadMs: Long = 0L,
    audioDurationMs: Long = 3_000L,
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

    // Drive gentle looping animation when caption animation is active even before audio playback starts
    var idleClockMs by remember { mutableLongStateOf(0L) }
    val shouldLoopIdle = captionText.isNotBlank() &&
        captionAnimation != CaptionAnimationStyle.NONE &&
        !isAudioPlaying
    LaunchedEffect(shouldLoopIdle, captionAnimation, captionText) {
        if (!shouldLoopIdle) return@LaunchedEffect
        val start = System.currentTimeMillis()
        while (true) {
            idleClockMs = System.currentTimeMillis() - start
            delay(50L)
        }
    }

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

        // Animated caption overlay (synchronized with playback or gently looping preview)
        if (captionText.isNotBlank()) {
            val alignment = when (captionPosition) {
                CaptionPosition.TOP -> Alignment.TopCenter
                CaptionPosition.CENTER -> Alignment.Center
                CaptionPosition.BOTTOM -> Alignment.BottomCenter
            }
            AnimatedCaptionOverlay(
                text = captionText,
                animation = captionAnimation,
                colorArgb = captionColorArgb,
                positionMs = if (isAudioPlaying) playheadMs else idleClockMs,
                durationMs = if (isAudioPlaying) audioDurationMs.coerceAtLeast(800L) else 3_200L,
                modifier = Modifier
                    .align(alignment)
                    .padding(horizontal = 12.dp, vertical = 14.dp)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnimatedCaptionOverlay(
    text: String,
    animation: CaptionAnimationStyle,
    colorArgb: Int,
    positionMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier
) {
    val cleaned = text.trim()
    if (cleaned.isEmpty()) return

    val baseColor = Color(colorArgb)
    val highlightColor = Color(0xFFFFD166)

    if (animation == CaptionAnimationStyle.NONE) {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xC20E1218))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = cleaned,
                color = baseColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )
        }
        return
    }

    val frame = CaptionAnimator.computeFrame(cleaned, animation, positionMs, durationMs)
    if (frame.visibleText.isEmpty()) return

    Box(
        modifier = modifier
            .fillMaxWidth(0.92f)
            .offset { IntOffset(0, (frame.offsetYFraction * 120f).roundToInt()) }
            .graphicsLayer {
                scaleX = frame.scale
                scaleY = frame.scale
            }
            .alpha(frame.alpha),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xC70E1218))
                .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 7.dp)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                frame.words.forEachIndexed { idx, word ->
                    val isActive = idx == frame.activeWordIndex
                    val wordColor = when {
                        animation == CaptionAnimationStyle.KARAOKE && isActive -> highlightColor
                        animation == CaptionAnimationStyle.KARAOKE && idx < frame.activeWordIndex -> baseColor
                        animation == CaptionAnimationStyle.KARAOKE -> baseColor.copy(alpha = 0.55f)
                        isActive && animation == CaptionAnimationStyle.POP -> highlightColor
                        else -> baseColor
                    }
                    Text(
                        text = word,
                        color = wordColor,
                        fontSize = if (isActive && animation == CaptionAnimationStyle.POP) 17.sp else 15.sp,
                        fontWeight = if (isActive) FontWeight.Black else FontWeight.ExtraBold,
                        lineHeight = 18.sp
                    )
                }
            }
        }
    }
}
