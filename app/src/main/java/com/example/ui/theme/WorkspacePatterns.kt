package com.example.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

enum class WorkspaceWavePattern(val id: String, val label: String) {
    NONE("none", "Clean"),
    SINE_WAVES("sine_waves", "Sine Flow"),
    EQUALIZER_BARS("equalizer_bars", "EQ Bars"),
    CONCENTRIC_RIPPLES("concentric_ripples", "Sound Rings"),
    OSCILLOSCOPE_GRID("oscilloscope_grid", "Scope Grid");

    companion object {
        fun fromId(id: String): WorkspaceWavePattern =
            entries.firstOrNull { it.id == id } ?: SINE_WAVES
    }
}

/**
 * Subtle decorative sound-wave workspace backdrop adapting automatically to active light/dark themes.
 */
@Composable
fun WorkspaceWaveBackdrop(
    pattern: WorkspaceWavePattern,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val outline = MaterialTheme.colorScheme.outlineVariant

    Box(modifier = modifier) {
        if (pattern != WorkspaceWavePattern.NONE) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                when (pattern) {
                    WorkspaceWavePattern.NONE -> Unit
                    WorkspaceWavePattern.SINE_WAVES -> {
                        val layers = listOf(
                            Triple(primary.copy(alpha = 0.14f), 0.24f, 1.8),
                            Triple(tertiary.copy(alpha = 0.12f), 0.52f, 2.4),
                            Triple(secondary.copy(alpha = 0.10f), 0.78f, 1.4)
                        )
                        layers.forEachIndexed { idx, (color, baseYFrac, freq) ->
                            val path = Path()
                            val amp = h * (0.045f + idx * 0.012f)
                            val baseY = h * baseYFrac
                            val steps = 72
                            for (i in 0..steps) {
                                val t = i.toFloat() / steps
                                val x = t * w
                                val y = baseY + sin(t * PI * 2.0 * freq + idx * 1.1).toFloat() * amp
                                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(
                                path = path,
                                color = color,
                                style = Stroke(width = (2.2f + idx * 0.6f).dp.toPx())
                            )
                        }
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    primary.copy(alpha = 0.06f),
                                    androidx.compose.ui.graphics.Color.Transparent,
                                    tertiary.copy(alpha = 0.05f)
                                )
                            )
                        )
                    }
                    WorkspaceWavePattern.EQUALIZER_BARS -> {
                        val barCount = 28
                        val gap = w / (barCount * 1.8f)
                        val barW = ((w - gap * (barCount + 1)) / barCount).coerceAtLeast(3f)
                        for (i in 0 until barCount) {
                            val norm = abs(sin(i * 0.55 + 0.4)).toFloat() * 0.75f + 0.15f
                            val barH = h * (0.14f + norm * 0.36f)
                            val x = gap + i * (barW + gap)
                            val top = h - barH
                            val tint = when (i % 3) {
                                0 -> primary.copy(alpha = 0.12f)
                                1 -> tertiary.copy(alpha = 0.10f)
                                else -> secondary.copy(alpha = 0.09f)
                            }
                            drawRoundRect(
                                color = tint,
                                topLeft = Offset(x, top),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f)
                            )
                        }
                    }
                    WorkspaceWavePattern.CONCENTRIC_RIPPLES -> {
                        val center = Offset(w * 0.5f, h * 0.36f)
                        val maxR = maxOf(w, h) * 0.78f
                        val ringCount = 7
                        for (i in 1..ringCount) {
                            val frac = i.toFloat() / ringCount
                            val r = maxR * frac
                            val tint = if (i % 2 == 0) primary else tertiary
                            drawCircle(
                                color = tint.copy(alpha = (0.16f * (1f - frac * 0.65f)).coerceAtLeast(0.04f)),
                                radius = r,
                                center = center,
                                style = Stroke(width = 1.6.dp.toPx())
                            )
                        }
                    }
                    WorkspaceWavePattern.OSCILLOSCOPE_GRID -> {
                        val cell = 28.dp.toPx()
                        val gridColor = outline.copy(alpha = 0.35f)
                        var x = cell
                        while (x < w) {
                            drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                            x += cell
                        }
                        var y = cell
                        while (y < h) {
                            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                            y += cell
                        }
                        val midY = h * 0.42f
                        val trace = Path()
                        val steps = 96
                        for (i in 0..steps) {
                            val t = i.toFloat() / steps
                            val env = sin(t * PI).toFloat()
                            val wave = sin(t * PI * 10.0).toFloat() * env * (h * 0.14f)
                            val px = t * w
                            val py = midY + wave
                            if (i == 0) trace.moveTo(px, py) else trace.lineTo(px, py)
                        }
                        drawPath(
                            path = trace,
                            color = primary.copy(alpha = 0.22f),
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                }
            }
        }
        content()
    }
}
