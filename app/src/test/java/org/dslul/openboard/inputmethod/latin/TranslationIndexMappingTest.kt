package org.dslul.openboard.inputmethod.latin

import org.dslul.openboard.inputmethod.latin.telexengine.TelexRender
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Đặc tả ánh xạ caret raw↔processed của [TelexIndexMapper] cho ô nhập liệu phụ.
 * Chỉ để PHÁT HIỆN lệch mapping — chưa khẳng định thuật toán hiện tại là đúng
 * ở mọi case Telex phức tạp. ASCII thuần phải 1:1 (không Telex biến đổi).
 */
class TranslationIndexMappingTest {

    // --- ASCII thuần: raw == processed, phải 1:1 ở mọi điểm ---

    @Test
    fun ascii_rawIndex_identity() {
        val s = "xin chao"
        for (i in 0..s.length) {
            assertEquals(i, TelexIndexMapper.getRawIndex(s, s, i))
        }
    }

    @Test
    fun ascii_processedIndex_identity() {
        val s = "xin chao"
        for (i in 0..s.length) {
            assertEquals(i, TelexIndexMapper.getProcessedIndex(s, s, i))
        }
    }

    // --- Endpoint guards: luôn đúng dù thuật toán giữa thế nào ---

    @Test
    fun rawIndex_clampsEdges() {
        assertEquals(0, TelexIndexMapper.getRawIndex("abc", "abc", -1))
        assertEquals(3, TelexIndexMapper.getRawIndex("abc", "abc", 99))
    }

    @Test
    fun processedIndex_clampsEdges() {
        assertEquals(0, TelexIndexMapper.getProcessedIndex("abc", "abc", -1))
        assertEquals(3, TelexIndexMapper.getProcessedIndex("abc", "abc", 99))
    }

    // --- Telex: raw dài hơn processed (chuỗi Telex co lại thành ký tự có dấu) ---

    @Test
    fun telex_endpoint_roundTrip() {
        // "thuowng" (7 ký tự raw) → "thương" (6 ký tự processed, "uo"→"ươ").
        val raw = "thuowng"
        val processed = TelexRender.process(raw, false)
        // 2 đầu mút phải đúng tuyệt đối.
        assertEquals(0, TelexIndexMapper.getRawIndex(raw, processed, 0))
        assertEquals(raw.length, TelexIndexMapper.getRawIndex(raw, processed, processed.length))
        assertEquals(0, TelexIndexMapper.getProcessedIndex(raw, processed, 0))
        assertEquals(processed.length, TelexIndexMapper.getProcessedIndex(raw, processed, raw.length))
    }

    @Test
    fun telex_processedIndex_monotonic() {
        // Ánh xạ phải không-giảm khi raw tăng dần — caret không nhảy lùi.
        val raw = "thuowng"
        val processed = TelexRender.process(raw, false)
        var prev = 0
        for (i in 0..raw.length) {
            val idx = TelexIndexMapper.getProcessedIndex(raw, processed, i)
            assert(idx >= prev) { "monotonic fail at raw $i: $idx < $prev" }
            assert(idx <= processed.length) { "index out of range at raw $i: $idx" }
            prev = idx
        }
    }
}
