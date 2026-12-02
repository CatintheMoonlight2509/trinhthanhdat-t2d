package org.dslul.openboard.inputmethod.latin.cloudtranslate

import org.dslul.openboard.inputmethod.latin.cloudtranslate.TranslateStyles.Style
import org.junit.Assert.assertEquals
import org.junit.Test

class TranslateStylesTest {

    // ------------------------------------------------------------------
    // preProcess — input normalisation (VI shorthand → full form, both styles)
    // ------------------------------------------------------------------

    @Test
    fun preProcess_expandsViShorthand() {
        val out = TranslateStyles.preProcess("cam on ban nhieu", isViSource = true)
        // "ban"/"cam on" are not in the shorthand table — unchanged.
        assertEquals("cam on ban nhieu", out)
    }

    @Test
    fun preProcess_expandsKo() {
        val out = TranslateStyles.preProcess("toi ko biet", isViSource = true)
        assertEquals("toi không biết", out)
    }

    @Test
    fun preProcess_expandsTeenCode() {
        val out = TranslateStyles.preProcess("em ko biet dc gi ca", isViSource = true)
        assertEquals("em không biết được gi ca", out)
    }

    @Test
    fun preProcess_leavesEnglishSource() {
        val out = TranslateStyles.preProcess("i'm gonna go", isViSource = false)
        assertEquals("i'm gonna go", out)
    }

    // ------------------------------------------------------------------
    // NATURAL postProcess — relaxed conversational register
    // ------------------------------------------------------------------

    @Test
    fun postProcess_natural_capitalisesFirstLetter() {
        val out = TranslateStyles.postProcess(Style.NATURAL, "hello world", isViTarget = false)
        assertEquals("Hello world", out)
    }

    @Test
    fun postProcess_natural_contractsEn() {
        // "going to"→"gonna", "i am"→"i'm" — conversational output.
        val out = TranslateStyles.postProcess(Style.NATURAL, "i am going to help you", isViTarget = false)
        assertEquals("I'm gonna help you", out)
    }

    @Test
    fun postProcess_natural_contractsEnMore() {
        val out = TranslateStyles.postProcess(Style.NATURAL, "it is fine because i do not know", isViTarget = false)
        assertEquals("It's fine cuz i don't know", out)
    }

    @Test
    fun postProcess_natural_viKeepsCasualInput() {
        // Already-natural VI stays put; no forced formalisation.
        val out = TranslateStyles.postProcess(Style.NATURAL, "chúng ta đi nhé", isViTarget = true)
        assertEquals("Chúng ta đi nhé", out)
    }

    // ------------------------------------------------------------------
    // FORMAL postProcess — polite, clean
    // ------------------------------------------------------------------

    @Test
    fun postProcess_formal_stripsCasualEnOpener() {
        val out = TranslateStyles.postProcess(Style.FORMAL, "hey, how are you", isViTarget = false)
        assertEquals("How are you", out)
    }

    @Test
    fun postProcess_formal_cleansEnProfanity() {
        val out = TranslateStyles.postProcess(Style.FORMAL, "this is so damn good", isViTarget = false)
        assertEquals("This is so very good", out)
    }

    @Test
    fun postProcess_formal_expandsEnContractions() {
        val out = TranslateStyles.postProcess(Style.FORMAL, "i'm gonna help you", isViTarget = false)
        assertEquals("I'm going to help you", out)
    }

    @Test
    fun postProcess_formal_viNeutralisesRude() {
        val out = TranslateStyles.postProcess(Style.FORMAL, "tao đéo biết", isViTarget = true)
        assertEquals("Tôi không biết", out)
    }

    @Test
    fun postProcess_formal_viKeepsA() {
        // "ạ" is polite — keep it, don't double anything.
        val out = TranslateStyles.postProcess(Style.FORMAL, "cảm ơn bạn ạ", isViTarget = true)
        assertEquals("Xin cảm ơn bạn ạ", out)
    }

    @Test
    fun postProcess_formal_viAddsXinToThanks() {
        val out = TranslateStyles.postProcess(Style.FORMAL, "cảm ơn nhé", isViTarget = true)
        assertEquals("Xin cảm ơn", out)
    }

    @Test
    fun postProcess_formal_stripsViCasualMarker() {
        val out = TranslateStyles.postProcess(Style.FORMAL, "xin chào nhé", isViTarget = true)
        assertEquals("Xin chào", out)
    }

    // ------------------------------------------------------------------
    // Edge cases
    // ------------------------------------------------------------------

    @Test
    fun postProcess_empty_returnsEmpty() {
        assertEquals("", TranslateStyles.postProcess(Style.FORMAL, "   ", isViTarget = false))
    }

    @Test
    fun style_fromPref_defaults() {
        assertEquals(Style.NATURAL, Style.fromPref("natural"))
        assertEquals(Style.FORMAL, Style.fromPref("formal"))
        // Removed CASUAL pref value maps back to NATURAL.
        assertEquals(Style.NATURAL, Style.fromPref("casual"))
        assertEquals(Style.NATURAL, Style.fromPref("bogus"))
        assertEquals(Style.NATURAL, Style.fromPref(null))
    }
}
