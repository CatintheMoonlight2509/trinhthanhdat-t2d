package org.dslul.openboard.inputmethod.latin

import android.content.res.Configuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Only the key derivation is unit-testable without an Android runtime; the getters/setters
 * are thin SharedPreferences wrappers.
 */
class ImeSafeAreaCacheTest {

    @Test
    fun keySeparatesPortraitFromLandscapeForTheSameApp() {
        val portrait = ImeSafeAreaCache.keyFor("com.example.chat",
                Configuration.ORIENTATION_PORTRAIT)
        val landscape = ImeSafeAreaCache.keyFor("com.example.chat",
                Configuration.ORIENTATION_LANDSCAPE)

        assertNotEquals(portrait, landscape)
    }

    @Test
    fun keySeparatesDifferentAppsInTheSameOrientation() {
        val chat = ImeSafeAreaCache.keyFor("com.example.chat",
                Configuration.ORIENTATION_LANDSCAPE)
        val game = ImeSafeAreaCache.keyFor("com.example.game",
                Configuration.ORIENTATION_LANDSCAPE)

        assertNotEquals(chat, game)
    }

    @Test
    fun keyIsStableAcrossCallsSoACachedValueIsFoundAgain() {
        val first = ImeSafeAreaCache.keyFor("com.example.chat",
                Configuration.ORIENTATION_LANDSCAPE)
        val second = ImeSafeAreaCache.keyFor("com.example.chat",
                Configuration.ORIENTATION_LANDSCAPE)

        assertEquals(first, second)
    }

    @Test
    fun missingPackageNameStillYieldsAUsableKey() {
        val unknownPortrait = ImeSafeAreaCache.keyFor(null,
                Configuration.ORIENTATION_PORTRAIT)
        val unknownLandscape = ImeSafeAreaCache.keyFor(null,
                Configuration.ORIENTATION_LANDSCAPE)

        assertEquals("unknown|port", unknownPortrait)
        assertEquals("unknown|land", unknownLandscape)
    }
}
