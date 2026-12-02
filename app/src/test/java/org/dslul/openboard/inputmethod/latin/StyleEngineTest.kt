package org.dslul.openboard.inputmethod.latin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Accent alignment: in UNICODE_MATH mode, accented Vietnamese chars must come out as the
 * precomposed NFC char (correct anchor) — never as Math base + a floating combining mark.
 * Unaccented letters still map to Math bold/italic.
 */
class StyleEngineTest {

    // style() returns a SpannableString under UNICODE_MATH (unmockable on JVM); assert the
    // String mapping directly via the internal mapMath — the accent/layout logic lives there.
    private fun math(s: String, italic: Boolean): String = StyleEngine.mapMath(s, italic)

    private fun isMathBoldLetter(cp: Int): Boolean =
        cp in 0x1D5D4..0x1D607 || cp in 0x1D5EE..0x1D621  // sans bold upper/lower

    @Test
    fun accentedCharsStayPrecomposed() {
        for (vi in listOf("tiếng", "việt", "à", "ế", "ộ", "ử", "độ", "đất", "quốc", "xuyên")) {
            val out = math(vi, italic = false)
            // No loose combining mark may follow a Math glyph — every mark must be precomposed
            // into the accented char (font-anchored). Assert there are no combining marks at all
            // sitting right after a Math-range codepoint.
            var i = 0
            var prevWasMath = false
            var bad = false
            while (i < out.length) {
                val cp = out.codePointAt(i)
                val isMark = cp in 0x0300..0x036F
                if (isMark && prevWasMath) bad = true
                prevWasMath = isMathBoldLetter(cp)
                i += Character.charCount(cp)
            }
            assertTrue("accent leaked a combining mark after Math char in '$vi' -> '$out'", !bad)
        }
    }

    @Test
    fun accentedCharsRenderCorrectAccent() {
        // The precomposed accented char must equal the original char — accent never stripped.
        val out = math("tiếng việt", italic = false)
        assertTrue("'ế' must survive precomposed", out.contains('ế'))
        assertTrue("'ệ' must survive precomposed", out.contains('ệ'))
    }

    @Test
    fun unaccentedStillBold() {
        // Plain ASCII letters still map to Math bold (sans bold range).
        val out = math("abc", italic = false)
        val cp = out.codePointAt(0)
        assertTrue("plain letters should be Math bold", isMathBoldLetter(cp))
    }

    @Test
    fun dStaysLiteral() {
        // đ/Đ must not get the d+overlay approximation (it misaligns too) — stays literal.
        assertEquals("độ", math("độ", italic = false))
        assertTrue(math("Đất", italic = false).startsWith("Đ"))
    }

    @Test
    fun markdownModeUnchanged() {
        // Markdown apps still wrap, accents perfectly preserved (rendered by the app).
        assertEquals("**tiếng**", StyleEngine.toBold("tiếng", "com.discord").toString())
        assertEquals("*việt*", StyleEngine.toItalic("việt", "com.discord").toString())
        assertEquals("*x*", StyleEngine.toBold("x", "com.whatsapp").toString())
        assertEquals("_y_", StyleEngine.toItalic("y", "com.whatsapp").toString())
    }

    // ---- "Nhận biết" & chuẩn hoá ký tự đã styled (Math alphanumeric) ----

    @Test
    fun normalizeMathUnstylesBoldItalic() {
        // Math bold -> ASCII; Math italic -> ASCII; plain/Mn accents unchanged.
        val bold = math("abc", italic = false)
        assertEquals("abc", StyleEngine.normalizeMath(bold))
        val ital = math("xyz", italic = true)
        assertEquals("xyz", StyleEngine.normalizeMath(ital))
        // Accented precomposed chars are NOT math — left untouched.
        assertEquals("tiếng", StyleEngine.normalizeMath("tiếng"))
        // Mixed: bold + accent
        val mixed = math("cộng", italic = false)
        assertTrue(StyleEngine.containsMath(mixed))
        assertEquals("cộng", StyleEngine.normalizeMath(mixed))
    }

    @Test
    fun containsMathDetectsStyled() {
        assertTrue(StyleEngine.containsMath(math("bold", italic = false)))
        assertTrue(StyleEngine.containsMath(math("ital", italic = true)))
        assertTrue(!StyleEngine.containsMath("plain text"))
        assertTrue(!StyleEngine.containsMath("tiếng việt"))   // accents are not Math
        assertTrue(!StyleEngine.containsMath("độ đất"))        // đ/Đ literal, not Math
    }

    @Test
    fun styleNormalizesBeforeRestyling() {
        // Styling an already-styled selection must not nest Math-in-Math: output is plain
        // ASCII inside the new wrapper, not double-mapped codepoints.
        val once = StyleEngine.toBold("hello", "com.discord").toString()   // **hello**
        // Feed Math chars back through style (plain-text app path): normalizeMath strips
        // them first so mapMath sees ASCII, not Math codepoints.
        val mathBold = math("hi", italic = false)                        // 𝗵𝗶
        val reStyled = StyleEngine.toBold(StyleEngine.normalizeMath(mathBold), "com.discord").toString()
        assertEquals("**hi**", reStyled)
        // Directly on a String selection containing Math chars, style() normalizes first.
        val out = StyleEngine.toBold(mathBold, "com.discord").toString()
        assertTrue("should re-wrap ASCII not nested Math: $out", out.contains("hi"))
    }
}
