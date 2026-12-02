package org.dslul.openboard.inputmethod.latin

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Đặc tả [PunctuationJoiner.append]: dấu user gõ luôn thắng, không bao giờ kép.
 * Hồi quy cho bug "??" — engine (nhất là Google gtx) tự thêm "?" cho câu hỏi,
 * nối vô điều kiện cũ ra "What??".
 */
class TranslationPunctuationTest {

    @Test
    fun questionMark_engineAlreadyHasIt_noDouble() {
        assertEquals("What?", PunctuationJoiner.append("What?", "?"))
    }

    @Test
    fun questionMark_replacesWrongEnginePeriod() {
        assertEquals("What?", PunctuationJoiner.append("What.", "?"))
    }

    @Test
    fun questionMark_collapsesMixedEngineTail() {
        assertEquals("What?", PunctuationJoiner.append("What?!", "?"))
    }

    @Test
    fun period_appendsWhenMissing() {
        assertEquals("Hello.", PunctuationJoiner.append("Hello", "."))
    }

    @Test
    fun period_engineAlreadyHasIt_noDouble() {
        assertEquals("Hello.", PunctuationJoiner.append("Hello.", "."))
    }

    @Test
    fun bang_respectsUserMark_overEngineBang() {
        assertEquals("Wow.", PunctuationJoiner.append("Wow!", "."))
    }

    @Test
    fun emptyTranslation_returnsPunct() {
        assertEquals("?", PunctuationJoiner.append("", "?"))
    }

    @Test
    fun emptyPunct_returnsTranslated() {
        assertEquals("Hello", PunctuationJoiner.append("Hello", ""))
    }

    @Test
    fun trailingSpaceEngineTail_handled() {
        assertEquals("Hi?", PunctuationJoiner.append("Hi ", "?"))
    }

    @Test
    fun ellipsis_doesNotGrow() {
        assertEquals("...", PunctuationJoiner.append("...", "."))
    }

    @Test
    fun nonSentencePunct_passesThroughUntouched() {
        // Space / newline giữ nguyên behavior cũ — không strip gì.
        assertEquals("Hello  ", PunctuationJoiner.append("Hello ", " "))
        assertEquals("Hello\n", PunctuationJoiner.append("Hello", "\n"))
    }
}
