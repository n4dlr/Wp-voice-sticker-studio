package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.core.audio.AudioProcessor
import com.example.core.audio.TrimHandle
import com.example.core.common.TimeFormat
import com.example.ui.theme.MonoBadgeStyle
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning
import kotlin.math.abs

/**
 * Real-time studio audio waveform visualization canvas featuring:
 * - Accurate mirrored amplitude peaks (with clipping highlight for hot peaks >= 0.92f)
 * - Scrolling live microphone mode with pulsing level peak readout (dBFS)
 * - Time ruler with second ticks
 * - Draggable Start / End trim handles with haptic feedback & active-handle callback
 * - Visual 10.00s WhatsApp maximum bracket & fade envelope curve
 * - Live playback playhead
 */
@Composable
fun InteractiveWaveformCanvas(
    peaks: List<Float>,
    totalDurationMs: Long,
    trimStartMs: Long,
    trimEndMs: Long,
    playheadMs: Long = 0L,
    fadeInMs: Long = 0L,
    fadeOutMs: Long = 0L,
    liveInputLevel: Float = 0f,
    isRecording: Boolean = false,
    showRuler: Boolean = true,
    onTrimChanged: ((startMs: Long, endMs: Long, activeHandle: TrimHandle) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val activeColor = if (isRecording) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.24f)
    val handleColor = MaterialTheme.colorScheme.secondary
    val playheadColor = MaterialTheme.colorScheme.onSurface
    val surfaceBg = MaterialTheme.colorScheme.surfaceContainerLowest
    val envelopeColor = MaterialTheme.colorScheme.tertiary
    val rulerColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    val hotPeakColor = StatusError
    val limitBracketColor = StatusWarning
    val haptics = LocalHapticFeedback.current

    val safeTotal = totalDurationMs.coerceAtLeast(1L)
    var draggingTarget by remember { mutableStateOf<TrimHandle?>(null) }

    val dragModifier = if (onTrimChanged != null && totalDurationMs > 0L && !isRecording) {
        Modifier.pointerInput(safeTotal, trimStartMs, trimEndMs) {
            detectHorizontalDragGestures(
                onDragStart = { offset ->
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    val startX = (trimStartMs.toFloat() / safeTotal) * width
                    val endX = (trimEndMs.toFloat() / safeTotal) * width
                    draggingTarget = if (abs(offset.x - startX) <= abs(offset.x - endX)) {
                        TrimHandle.START
                    } else {
                        TrimHandle.END
                    }
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                onDragEnd = { draggingTarget = null },
                onDragCancel = { draggingTarget = null },
                onHorizontalDrag = { change, _ ->
                    change.consume()
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    val frac = (change.position.x / width).coerceIn(0f, 1f)
                    val newMs = (frac * safeTotal).toLong()
                    val handle = draggingTarget ?: TrimHandle.END
                    if (handle == TrimHandle.START) {
                        onTrimChanged(newMs, trimEndMs, TrimHandle.START)
                    } else {
                        onTrimChanged(trimStartMs, newMs, TrimHandle.END)
                    }
                }
            )
        }
    } else {
        Modifier
    }

    val selectedMs = (trimEndMs - trimStartMs).coerceAtLeast(0L)
    val overLimit = !isRecording && selectedMs > TimeFormat.MAX_AUDIO_DURATION_MS

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = if (isRecording) {
                    "Live audio waveform recording meter"
                } else {
                    "Interactive audio trim waveform, selected ${TimeFormat.formatPrecise(selectedMs)}"
                }
            },
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(114.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(surfaceBg)
                .then(dragModifier)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val rulerHeight = if (showRuler) 18.dp.toPx() else 0f
                val waveTop = 0f
                val waveHeight = (h - rulerHeight).coerceAtLeast(24f)
                val centerY = waveTop + waveHeight / 2f

                val bars = if (peaks.isEmpty()) List(56) { 0.06f } else peaks
                val barCount = bars.size
                val slotW = w / barCount.toFloat()
                val barW = (slotW * 0.60f).coerceAtLeast(2f)

                val startFrac = (trimStartMs.toFloat() / safeTotal).coerceIn(0f, 1f)
                val endFrac = (trimEndMs.toFloat() / safeTotal).coerceIn(startFrac, 1f)
                val startX = startFrac * w
                val endX = endFrac * w

                // Active trim region backdrop
                if (!isRecording) {
                    drawRect(
                        color = (if (overLimit) hotPeakColor else activeColor).copy(alpha = 0.10f),
                        topLeft = Offset(startX, waveTop),
                        size = Size((endX - startX).coerceAtLeast(0f), waveHeight)
                    )
                }

                // Baseline
                drawLine(
                    color = Color.White.copy(alpha = 0.10f),
                    start = Offset(0f, centerY),
                    end = Offset(w, centerY),
                    strokeWidth = 1.dp.toPx()
                )

                // Draw mirrored waveform bars with clipping awareness
                for (i in bars.indices) {
                    val x = i * slotW + (slotW - barW) / 2f
                    val amp = bars[i].coerceIn(0.05f, 1f)
                    val barH = amp * (waveHeight * 0.78f)
                    val inSelection = isRecording || (x + barW / 2f in startX..endX)
                    val barColor = when {
                        !inSelection -> inactiveColor
                        amp >= 0.92f -> hotPeakColor
                        overLimit -> hotPeakColor.copy(alpha = 0.85f)
                        else -> activeColor
                    }
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(x, centerY - barH / 2f),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                    )
                }

                // 10.00s WhatsApp cap marker if clip is longer than 10 seconds
                if (!isRecording && safeTotal > TimeFormat.MAX_AUDIO_DURATION_MS) {
                    val capX = (startX + (TimeFormat.MAX_AUDIO_DURATION_MS.toFloat() / safeTotal) * w)
                        .coerceIn(0f, w)
                    drawLine(
                        color = limitBracketColor.copy(alpha = 0.85f),
                        start = Offset(capX, waveTop),
                        end = Offset(capX, waveHeight),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    )
                }

                // Fade-in / Fade-out envelope overlay
                if (!isRecording && (fadeInMs > 0L || fadeOutMs > 0L) && endX > startX + 8f) {
                    val spanMs = selectedMs.coerceAtLeast(1L).toFloat()
                    val fadeInW = (fadeInMs / spanMs).coerceIn(0f, 0.5f) * (endX - startX)
                    val fadeOutW = (fadeOutMs / spanMs).coerceIn(0f, 0.5f) * (endX - startX)
                    val path = Path().apply {
                        moveTo(startX, waveHeight - 6.dp.toPx())
                        lineTo(startX + fadeInW, 8.dp.toPx())
                        lineTo(endX - fadeOutW, 8.dp.toPx())
                        lineTo(endX, waveHeight - 6.dp.toPx())
                    }
                    drawPath(
                        path,
                        color = envelopeColor.copy(alpha = 0.88f),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }

                // Draggable Start / End handles
                if (onTrimChanged != null && !isRecording) {
                    val handleW = 4.dp.toPx()
                    val knobR = 7.dp.toPx()
                    val startActive = draggingTarget == TrimHandle.START
                    val endActive = draggingTarget == TrimHandle.END

                    drawRoundRect(
                        color = handleColor,
                        topLeft = Offset((startX - handleW / 2f).coerceIn(0f, w - handleW), waveTop),
                        size = Size(handleW, waveHeight),
                        cornerRadius = CornerRadius(handleW, handleW)
                    )
                    drawCircle(
                        color = handleColor,
                        radius = if (startActive) knobR * 1.25f else knobR,
                        center = Offset(startX.coerceIn(knobR, w - knobR), waveTop + 14.dp.toPx())
                    )

                    drawRoundRect(
                        color = handleColor,
                        topLeft = Offset((endX - handleW / 2f).coerceIn(0f, w - handleW), waveTop),
                        size = Size(handleW, waveHeight),
                        cornerRadius = CornerRadius(handleW, handleW)
                    )
                    drawCircle(
                        color = handleColor,
                        radius = if (endActive) knobR * 1.25f else knobR,
                        center = Offset(endX.coerceIn(knobR, w - knobR), waveHeight - 14.dp.toPx())
                    )
                }

                // Active playhead cursor
                if (playheadMs > 0L && !isRecording) {
                    val playX = (startX + (playheadMs.toFloat() / safeTotal) * w).coerceIn(startX, endX)
                    drawLine(
                        color = playheadColor,
                        start = Offset(playX, waveTop),
                        end = Offset(playX, waveHeight),
                        strokeWidth = 2.dp.toPx()
                    )
                }

                // Bottom tick ruler
                if (showRuler) {
                    drawLine(
                        color = rulerColor.copy(alpha = 0.35f),
                        start = Offset(0f, waveHeight),
                        end = Offset(w, waveHeight),
                        strokeWidth = 1.dp.toPx()
                    )
                    val tickCount = ((safeTotal / 1000L).toInt()).coerceIn(2, 20)
                    for (t in 0..tickCount) {
                        val tx = (t.toFloat() / tickCount.toFloat()) * w
                        val isMajor = t % 2 == 0
                        drawLine(
                            color = rulerColor,
                            start = Offset(tx, waveHeight),
                            end = Offset(tx, waveHeight + if (isMajor) 10.dp.toPx() else 5.dp.toPx()),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                }
            }

            // Live dBFS peak indicator chip during recording
            if (isRecording) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = AudioProcessor.formatDbfs(liveInputLevel),
                        style = MonoBadgeStyle,
                        color = if (liveInputLevel >= 0.90f) hotPeakColor else activeColor
                    )
                }
            }
        }

        if (showRuler) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("00:00.00", style = MonoBadgeStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = if (isRecording) "Live peak meter • Max 00:10.00" else "Clip: ${TimeFormat.formatPrecise(safeTotal)}",
                    style = MonoBadgeStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(TimeFormat.formatPrecise(safeTotal), style = MonoBadgeStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
