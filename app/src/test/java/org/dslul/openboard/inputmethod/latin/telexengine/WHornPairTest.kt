package org.dslul.openboard.inputmethod.latin.telexengine

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Cặp `ươ` — hồi quy của lỗ "w nửa-móc":
 *  - gõ `w` cho TỪNG chữ (thuwowng / dduwowc / nguwowi) từng để lại `w` lạc;
 *  - hệ quả kéo theo: seed() fail cho mọi từ chứa ươ ⇒ sửa-giữa-từ trong panel
 *    dịch chèn literal ("ngươif").
 * Cả hai đều do nhánh pair trong `w` handler không hoàn tất cặp khi `u` đã móc.
 */
class WHornPairTest {
    private fun type(raw: String): String {
        val e = TelexEngine(); for (c in raw) e.feed(c); return e.composed
    }
    private fun commit(raw: String): String {
        val e = TelexEngine(); for (c in raw) e.feed(c); return e.commitText(true)
    }
    @Test fun allOrders() {
        // cả hai thứ tự gõ w đều phải cho cùng kết quả
        assertEquals(type("thuowng"), type("thuwowng"))
        assertEquals(type("dduwoc"), type("dduwowc"))
        assertEquals(type("nguowi"), type("nguwowi"))
        assertEquals(type("cuowif"), type("cuwoif"))
        assertEquals(type("tuowi"), type("tuwoi"))
        // real words both orders
        assertEquals("thương", commit("thuowng"))
        assertEquals("thương", commit("thuwowng"))
        assertEquals("được", commit("dduwowcj"))
        assertEquals("người", commit("nguwowif"))
        assertEquals("mười", commit("muwowif"))
        assertEquals("trường", commit("truwowfng"))
        assertEquals("nước", commit("nuwowcs"))
        assertEquals("tưởng", commit("tuwowngr"))
        // qu glide: chỉ 'o' móc, w thứ hai không được kéo móc sang 'u'
        assertEquals("quơ", commit("quow"))
        // toggle-off vẫn nguyên: ươ + w → gỡ cả cặp
        assertEquals("tuow", type("tuoww"))
        assertEquals("muow", type("muoww"))
        // ư/ơ đơn lẻ
        assertEquals("tư", commit("tuw"))
        assertEquals("mơ", commit("mow"))
        assertEquals("thơ", commit("thow"))
        // các ca WMarkTest cũ
        assertEquals("tuew", commit("tuew"))
        assertEquals("thoew", commit("thoew"))
    }
}
