package com.example.core.image

import android.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class StickerShape(val id: String, val label: String) {
    NONE("none", "Original"),
    CIRCLE("circle", "Circle"),
    SQUIRCLE("squircle", "Rounded"),
    HEXAGON("hexagon", "Hexagon"),
    HEART("heart", "Heart"),
    STAR("star", "Star"),
    SPEECH_BUBBLE("speech_bubble", "Bubble"),
    COMIC_BURST("comic_burst", "Burst");

    companion object {
        fun fromId(id: String): StickerShape = entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class BorderFrameStyle(val id: String, val label: String) {
    SOLID("solid", "Solid"),
    DASHED("dashed", "Dashed"),
    DOUBLE("double", "Double"),
    POLAROID("polaroid", "Polaroid"),
    NEON_GLOW("neon_glow", "Neon"),
    COMIC("comic", "Comic"),
    GRADIENT("gradient", "Sunset");

    companion object {
        fun fromId(id: String): BorderFrameStyle = entries.firstOrNull { it.id == id } ?: SOLID
    }
}

enum class BadgePresetStyle(
    val id: String,
    val label: String,
    val defaultText: String,
    val bgColorArgb: Int,
    val textColorArgb: Int
) {
    NONE("none", "None", "", Color.TRANSPARENT, Color.WHITE),
    LOL("lol", "LOL", "LOL", 0xFFFFD166.toInt(), 0xFF14181F.toInt()),
    OMG("omg", "OMG?!", "OMG?!", 0xFFFF595E.toInt(), Color.WHITE),
    SUS("sus", "SUS", "SUS", 0xFF8338EC.toInt(), Color.WHITE),
    FIRE("fire", "FIRE", "FIRE", 0xFFFF6B35.toInt(), Color.WHITE),
    GG("gg", "GG", "GG", 0xFF10D9A0.toInt(), 0xFF0A1F18.toInt()),
    BRUH("bruh", "BRUH", "BRUH", 0xFF2B2D42.toInt(), Color.WHITE),
    NOPE("nope", "NOPE", "NOPE", 0xFFE63946.toInt(), Color.WHITE),
    VOICE("voice", "VOICE", "VOICE", 0xFF3A86FF.toInt(), Color.WHITE),
    LIVE("live", "LIVE", "LIVE", 0xFFD90429.toInt(), Color.WHITE),
    CUSTOM("custom", "Custom", "MEME", 0xFF10D9A0.toInt(), 0xFF0B1C16.toInt());

    fun resolvedText(customText: String): String = when {
        this == NONE -> ""
        this == CUSTOM -> customText.trim().ifBlank { defaultText }
        else -> customText.trim().ifBlank { defaultText }
    }

    companion object {
        fun fromId(id: String): BadgePresetStyle = entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class BadgePosition(val id: String, val label: String) {
    TOP_LEFT("top_left", "Top L"),
    TOP_RIGHT("top_right", "Top R"),
    BOTTOM_LEFT("bottom_left", "Bot L"),
    BOTTOM_RIGHT("bottom_right", "Bot R"),
    BOTTOM_CENTER("bottom_center", "Center");

    companion object {
        fun fromId(id: String): BadgePosition = entries.firstOrNull { it.id == id } ?: TOP_RIGHT
    }
}

enum class CaptionAnimationStyle(val id: String, val label: String) {
    NONE("none", "Off"),
    POP("pop", "Pop"),
    KARAOKE("karaoke", "Karaoke"),
    TYPEWRITER("typewriter", "Type"),
    SLIDE_UP("slide_up", "Slide"),
    BOUNCE("bounce", "Bounce");

    companion object {
        fun fromId(id: String): CaptionAnimationStyle = entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class CaptionPosition(val id: String, val label: String) {
    TOP("top", "Top"),
    CENTER("center", "Center"),
    BOTTOM("bottom", "Bottom");

    companion object {
        fun fromId(id: String): CaptionPosition = entries.firstOrNull { it.id == id } ?: BOTTOM
    }
}

data class CaptionFrame(
    val visibleText: String,
    val words: List<String>,
    val activeWordIndex: Int,
    val scale: Float,
    val alpha: Float,
    val offsetYFraction: Float
)

/**
 * Pure Kotlin deterministic animation calculator for sticker voice captions.
 * Keeps live preview overlays synchronized with audio playback position.
 */
object CaptionAnimator {
    fun computeFrame(
        text: String,
        style: CaptionAnimationStyle,
        positionMs: Long,
        durationMs: Long
    ): CaptionFrame {
        val cleaned = text.trim()
        if (cleaned.isEmpty() || style == CaptionAnimationStyle.NONE) {
            return CaptionFrame("", emptyList(), -1, 1f, 0f, 0f)
        }
        val words = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val safeDur = durationMs.coerceAtLeast(1_500L).toFloat()
        val progress = ((positionMs.coerceAtLeast(0L) % safeDur.toLong()).toFloat() / safeDur).coerceIn(0f, 1f)

        return when (style) {
            CaptionAnimationStyle.NONE -> CaptionFrame("", emptyList(), -1, 1f, 0f, 0f)
            CaptionAnimationStyle.POP -> {
                val activeIdx = (progress * words.size).toInt().coerceIn(0, words.lastIndex)
                val wordPhase = ((progress * words.size) - activeIdx).coerceIn(0f, 1f)
                val popBoost = if (wordPhase < 0.25f) {
                    1f + 0.16f * sin((wordPhase / 0.25f) * PI).toFloat()
                } else {
                    1f
                }
                CaptionFrame(cleaned, words, activeIdx, popBoost, 1f, 0f)
            }
            CaptionAnimationStyle.KARAOKE -> {
                val activeIdx = (progress * words.size).toInt().coerceIn(0, words.lastIndex)
                CaptionFrame(cleaned, words, activeIdx, 1f, 1f, 0f)
            }
            CaptionAnimationStyle.TYPEWRITER -> {
                val revealFraction = (progress / 0.85f).coerceIn(0f, 1f)
                val chars = (cleaned.length * revealFraction).toInt().coerceIn(1, cleaned.length)
                val visible = cleaned.substring(0, chars)
                CaptionFrame(visible, visible.split(Regex("\\s+")).filter { it.isNotEmpty() }, -1, 1f, 1f, 0f)
            }
            CaptionAnimationStyle.SLIDE_UP -> {
                val enter = min(1f, progress / 0.2f)
                val eased = 1f - (1f - enter) * (1f - enter)
                val offsetY = (1f - eased) * 0.28f
                CaptionFrame(cleaned, words, (progress * words.size).toInt().coerceIn(0, words.lastIndex), 1f, eased.coerceIn(0.25f, 1f), offsetY)
            }
            CaptionAnimationStyle.BOUNCE -> {
                val activeIdx = (progress * words.size).toInt().coerceIn(0, words.lastIndex)
                val bounce = -kotlin.math.abs(sin(progress * PI * 4.0)).toFloat() * 0.08f
                val scale = 1f + kotlin.math.abs(cos(progress * PI * 4.0)).toFloat() * 0.05f
                CaptionFrame(cleaned, words, activeIdx, scale, 1f, bounce)
            }
        }
    }
}
