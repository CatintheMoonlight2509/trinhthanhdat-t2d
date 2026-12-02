package org.dslul.openboard.inputmethod.latin

import androidx.core.graphics.Insets
import org.junit.Assert.assertEquals
import org.junit.Test

class ImeSafeAreaInsetsTest {
    @Test
    fun mergeKeepsZeroForDevicesWithoutSystemArea() {
        assertEquals(Insets.NONE, ImeSafeAreaInsets.merge(Insets.NONE, Insets.NONE))
    }

    @Test
    fun mergeUsesNavigationAreaWhenCaptionIsAbsent() {
        val navigation = Insets.of(1, 2, 3, 40)

        assertEquals(navigation, ImeSafeAreaInsets.merge(navigation, Insets.NONE))
    }

    @Test
    fun mergeUsesCaptionAreaWhenNavigationIsAbsent() {
        val caption = Insets.of(4, 5, 6, 32)

        assertEquals(caption, ImeSafeAreaInsets.merge(Insets.NONE, caption))
    }

    @Test
    fun mergeUsesMaximumPerEdgeInsteadOfAddingOverlappingAreas() {
        val navigation = Insets.of(8, 2, 30, 48)
        val caption = Insets.of(12, 6, 20, 32)

        assertEquals(Insets.of(12, 6, 30, 48),
                ImeSafeAreaInsets.merge(navigation, caption))
    }
}
