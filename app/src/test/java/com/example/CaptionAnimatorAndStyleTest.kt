package com.example

import com.example.core.image.BadgePosition
import com.example.core.image.BadgePresetStyle
import com.example.core.image.BorderFrameStyle
import com.example.core.image.CaptionAnimationStyle
import com.example.core.image.CaptionAnimator
import com.example.core.image.CaptionPosition
import com.example.core.image.StickerShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionAnimatorAndStyleTest {

    @Test
    fun enumRoundTrips_fallbackSafely() {
        assertEquals(StickerShape.CIRCLE, StickerShape.fromId("circle"))
        assertEquals(StickerShape.NONE, StickerShape.fromId("unknown"))

        assertEquals(BorderFrameStyle.NEON_GLOW, BorderFrameStyle.fromId("neon_glow"))
        assertEquals(BorderFrameStyle.SOLID, BorderFrameStyle.fromId("unknown"))

        assertEquals(BadgePresetStyle.OMG, BadgePresetStyle.fromId("omg"))
        assertEquals(BadgePresetStyle.NONE, BadgePresetStyle.fromId("unknown"))

        assertEquals(BadgePosition.BOTTOM_CENTER, BadgePosition.fromId("bottom_center"))
        assertEquals(CaptionAnimationStyle.KARAOKE, CaptionAnimationStyle.fromId("karaoke"))
        assertEquals(CaptionPosition.TOP, CaptionPosition.fromId("top"))
    }

    @Test
    fun badgePreset_resolvesDefaultAndCustomLabels() {
        assertEquals("", BadgePresetStyle.NONE.resolvedText("ignored"))
        assertEquals("LOL", BadgePresetStyle.LOL.resolvedText(""))
        assertEquals("HAHA", BadgePresetStyle.LOL.resolvedText("HAHA"))
        assertEquals("MEME", BadgePresetStyle.CUSTOM.resolvedText("   "))
        assertEquals("WAIT WHAT", BadgePresetStyle.CUSTOM.resolvedText("WAIT WHAT"))
    }

    @Test
    fun captionAnimator_noneAndBlankProduceEmptyFrame() {
        val off = CaptionAnimator.computeFrame("Hello world", CaptionAnimationStyle.NONE, 500L, 2_000L)
        assertEquals("", off.visibleText)
        assertEquals(0f, off.alpha, 0.001f)

        val blank = CaptionAnimator.computeFrame("   ", CaptionAnimationStyle.POP, 500L, 2_000L)
        assertEquals("", blank.visibleText)
    }

    @Test
    fun captionAnimator_karaokeAdvancesActiveWordAcrossDuration() {
        val start = CaptionAnimator.computeFrame("One two three four", CaptionAnimationStyle.KARAOKE, 0L, 4_000L)
        val mid = CaptionAnimator.computeFrame("One two three four", CaptionAnimationStyle.KARAOKE, 2_500L, 4_000L)

        assertEquals(0, start.activeWordIndex)
        assertEquals(2, mid.activeWordIndex)
        assertEquals(4, mid.words.size)
    }

    @Test
    fun captionAnimator_typewriterRevealsProgressively() {
        val early = CaptionAnimator.computeFrame("Voice Sticker Studio!", CaptionAnimationStyle.TYPEWRITER, 200L, 2_000L)
        val late = CaptionAnimator.computeFrame("Voice Sticker Studio!", CaptionAnimationStyle.TYPEWRITER, 1_850L, 2_000L)

        assertTrue(early.visibleText.isNotEmpty())
        assertTrue(early.visibleText.length < late.visibleText.length)
        assertEquals("Voice Sticker Studio!", late.visibleText)
    }

    @Test
    fun captionAnimator_popAndBounceStayWithinSafeVisualBounds() {
        val pop = CaptionAnimator.computeFrame("Oh no!", CaptionAnimationStyle.POP, 200L, 2_000L)
        assertTrue(pop.scale in 1.0f..1.2f)

        val slide = CaptionAnimator.computeFrame("Incoming!", CaptionAnimationStyle.SLIDE_UP, 100L, 2_000L)
        assertTrue(slide.alpha in 0.25f..1.0f)
        assertTrue(slide.offsetYFraction >= 0f)

        val bounce = CaptionAnimator.computeFrame("Let's go!", CaptionAnimationStyle.BOUNCE, 400L, 2_000L)
        assertTrue(bounce.offsetYFraction <= 0f)
    }
}
