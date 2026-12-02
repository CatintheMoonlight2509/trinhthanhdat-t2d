package org.dslul.openboard.inputmethod.latin.telexengine

import org.junit.Assert.assertEquals
import org.junit.Test

/** w-mark (horn ư/ơ) regression suite — the "móc biến mất / mô bị đổi thành ơ" bugs. */
class WMarkTest {
    private lateinit var e: TelexEngine
    private fun fresh() { e = TelexEngine() }
    private fun feed(w: String){ for(c in w) e.feed(c) }
    private fun commit(): String { val t=e.commitText(true); e.reset(); return t }
    private fun type(w: String): String { fresh(); feed(w); return commit() }

    // ---- baseline hành vi đúng phải giữ nguyên ----
    @Test fun baseline() {
        assertEquals("ưa", type("uwa"))
        assertEquals("ưa", typeFree("uwa"))
        assertEquals("ưa", type("uaw"))
        assertEquals("ưa", type("uwaw"))
        assertEquals("thương", type("thuowng"))
        assertEquals("mươ", type("muow"))
        assertEquals("ươ", type("ouw"))
        assertEquals("mươn", type("muown"))
        assertEquals("ư", type("uw"))
        assertEquals("hơi", typeFree("howi"))
        assertEquals("mơ", type("mow"))
        assertEquals("tư", type("tuw"))
        assertEquals("mư", type("muw"))
    }
    private fun typeFree(w: String): String { fresh(); e.freeMarking = true; feed(w); return commit() }

    @Test fun uiUaKeepHorn() {
        // tuw + i → tưi; gõ w lần nữa giữ horn, 'w' lọt literal → commit ra raw
        assertEquals("tuwiw", type("tuwiw"))
        assertEquals("tuwaw", type("tuwaw"))
        // nhưng ươ+w vẫn restore đúng (cả hai horned → gỡ móc cả run)
        assertEquals("tuow", type("tuoww"))
        assertEquals("thuow", type("thuoww"))
    }
    @Test fun uiUaLiveType() {
        // gõ tuần tự từng bước, kiểm giữa chừng — đúng scenario "đã có dấu rồi gõ tiếp"
        fresh(); feed("tuw"); assertEquals("tư", e.composed)
        feed("i"); assertEquals("tưi", e.composed)
        feed("w"); assertEquals("tưiw", e.composed)  // w literal, horn giữ
        feed("n"); assertEquals("tưiwn", e.composed) // từ lạ → sẽ restore raw ở commit
    }

    // ---- BUG 2: single-vowel scan trèo qua consonant/vowel-run trước (tue+w → tưe) ----
    @Test fun singleVowelNoReachBack() {
        // tue + w: run cuối chỉ có 'e' (không hợp pair nào) → w literal, không đụng 'u'
        assertEquals("tuew", type("tuew"))
        assertEquals("thoew", type("thoew"))
    }
    @Test fun singleVowelLiveType() {
        fresh(); feed("tue"); assertEquals("tue", e.composed)
        feed("w"); assertEquals("tuew", e.composed)  // KHÔNG được thành "tưe"
        feed("n"); assertEquals("tuewn", e.composed)
    }
}
