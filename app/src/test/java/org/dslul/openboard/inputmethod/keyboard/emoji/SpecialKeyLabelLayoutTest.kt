package org.dslul.openboard.inputmethod.keyboard.emoji

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpecialKeyLabelLayoutTest {
    @Test
    fun fitsShortAndModerateLabels() {
        assertEquals(1f, SpecialKeyLabelLayout.fitScale(40f, 12f, 100f, 30f), 0.001f)
        assertEquals(0.5f, SpecialKeyLabelLayout.fitScale(200f, 20f, 100f, 50f), 0.001f)
        assertFalse(SpecialKeyLabelLayout.needsMarquee(200f, 20f, 100f, 50f))
    }

    @Test
    fun clampsLongLabelsAndEnablesMarquee() {
        assertEquals(
            SpecialKeyLabelLayout.MIN_READABLE_SCALE,
            SpecialKeyLabelLayout.fitScale(1000f, 20f, 100f, 50f),
            0.001f
        )
        assertTrue(SpecialKeyLabelLayout.needsMarquee(1000f, 20f, 100f, 50f))
    }

    @Test
    fun heightLimitsScaleWithoutEnablingMarquee() {
        assertEquals(0.25f, SpecialKeyLabelLayout.fitScale(100f, 200f, 100f, 50f), 0.001f)
        assertFalse(SpecialKeyLabelLayout.needsMarquee(100f, 200f, 100f, 50f))
    }

    @Test
    fun marqueeScrollsAndLoopsContinuously() {
        val start = SpecialKeyLabelLayout.marqueeOffset(0L, 128f)
        val moving = SpecialKeyLabelLayout.marqueeOffset(1_000L, 128f)
        val atEnd = SpecialKeyLabelLayout.marqueeOffset(3_800L, 128f)
        val nextCycle = SpecialKeyLabelLayout.marqueeOffset(3_900L, 128f)
        assertEquals(0f, start, 0.001f)
        assertTrue(moving < 0f)
        assertTrue(atEnd < 0f)
        assertTrue(nextCycle > -128f)
    }
}
