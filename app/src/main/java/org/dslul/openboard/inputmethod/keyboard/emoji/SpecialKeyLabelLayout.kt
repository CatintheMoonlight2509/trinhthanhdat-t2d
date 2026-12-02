package org.dslul.openboard.inputmethod.keyboard.emoji

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** Pure layout math for the long labels in the special-character emoji page. */
object SpecialKeyLabelLayout {
    const val MAX_LABEL_WIDTH_RATIO = 0.90f
    const val MAX_LABEL_HEIGHT_RATIO = 0.82f
    const val MIN_READABLE_SCALE = 0.42f
    const val MARQUEE_SPEED_PX_PER_SECOND = 42f
    const val MARQUEE_START_DELAY_MS = 850L
    const val MARQUEE_END_PAUSE_MS = 650L
    const val MARQUEE_RESET_PAUSE_MS = 350L
    const val MARQUEE_GAP_PX = 28f

    @JvmStatic
    fun availableWidth(keyWidth: Float): Float = max(1f, keyWidth * MAX_LABEL_WIDTH_RATIO)

    @JvmStatic
    fun fitScale(
        labelWidth: Float,
        labelHeight: Float,
        availableWidth: Float,
        availableHeight: Float
    ): Float {
        if (labelWidth <= 0f || labelHeight <= 0f
            || availableWidth <= 0f || availableHeight <= 0f) return 1f
        val widthScale = availableWidth / labelWidth
        val heightScale = availableHeight / labelHeight
        val widthClamped = min(1f, max(MIN_READABLE_SCALE, widthScale))
        return min(heightScale, widthClamped)
    }

    @JvmStatic
    fun needsMarquee(
        labelWidth: Float,
        labelHeight: Float,
        availableWidth: Float,
        availableHeight: Float
    ): Boolean {
        if (labelWidth <= 0f || labelHeight <= 0f
            || availableWidth <= 0f || availableHeight <= 0f) return false
        return widthRatio(labelWidth, availableWidth) < MIN_READABLE_SCALE
            && availableHeight / labelHeight >= MIN_READABLE_SCALE
    }

    private fun widthRatio(labelWidth: Float, availableWidth: Float): Float =
        if (labelWidth <= 0f) 1f else availableWidth / labelWidth

    @JvmStatic
    @JvmOverloads
    fun marqueeOffset(
        elapsedMs: Long,
        loopWidth: Float,
        speedPxPerSecond: Float = MARQUEE_SPEED_PX_PER_SECOND,
        startDelayMs: Long = MARQUEE_START_DELAY_MS
    ): Float {
        if (elapsedMs < startDelayMs || loopWidth <= 0f || speedPxPerSecond <= 0f) return 0f
        val travelMs = max(1L, (loopWidth / speedPxPerSecond * 1000f).roundToLong())
        val phase = (elapsedMs - startDelayMs) % travelMs
        return -loopWidth * phase.toFloat() / travelMs.toFloat()
    }
}
