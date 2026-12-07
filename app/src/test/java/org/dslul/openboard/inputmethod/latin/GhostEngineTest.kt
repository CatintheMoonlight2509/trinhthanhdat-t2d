package org.dslul.openboard.inputmethod.latin

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class GhostEngineTest {
    @Before
    fun clearOverridesBefore() {
        GhostEngine.setCustomOverrides(emptyMap())
    }

    @After
    fun clearOverridesAfter() {
        GhostEngine.setCustomOverrides(emptyMap())
    }

    @Test
    fun unpersonalizedDefaultsUseRequestedCharacters() {
        assertEquals("ԐІⴖ", GhostEngine.applyGhostFilter("Eln"))
    }

    @Test
    fun customOverridesTakePriorityOverDefaults() {
        GhostEngine.setCustomOverrides(mapOf('E' to "X", 'l' to "Y"))

        assertEquals("XY", GhostEngine.applyGhostFilter("El"))
    }

    @Test
    fun clearingOverridesRestoresRequestedDefaults() {
        GhostEngine.setCustomOverrides(mapOf('E' to "X", 'l' to "Y"))
        GhostEngine.setCustomOverrides(emptyMap())

        assertEquals("ԐІⴖ", GhostEngine.applyGhostFilter("Eln"))
    }
}
