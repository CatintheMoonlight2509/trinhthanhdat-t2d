package org.dslul.openboard.inputmethod.latin.telexengine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Smoke test for the ported viettelex TelexEngine — feed chars, read composed,
 *  and verify English-collision restore at commit. */
class EngineSmokeTest {
    private lateinit var e: TelexEngine
    @Before fun up() {
        e = TelexEngine()
        e.englishWordRestore = true
        e.collisionPrefersVietnamese = false
        e.liveSpellCheck = true
    }
    private fun feed(w: String){ for(c in w) e.feed(c) }
    private fun commit(): String { val t=e.commitText(true); e.reset(); return t }
    private fun type(w: String): String { feed(w); return commit() }
    private fun typeFree(w: String): String { e.freeMarking = true; return type(w) }

    @Test fun vietnameseBasics() {
        assertEquals("thương", type("thuowng"))
        assertEquals("tôi", type("tooi"))
        assertEquals("được", type("dduwocj"))
        assertEquals("lúa", type("luas"))
        assertEquals("trường", type("truowfng"))
        assertEquals("giữa", type("giuwax"))
        assertEquals("giữa", typeFree("giuwax"))
    }
    @Test fun englishCollisions() {
        assertEquals("google", type("gooogle"))
        assertEquals("cheese", type("cheese"))
        assertEquals("geese", type("geese"))
        assertEquals("see", type("see"))
        assertEquals("aa", type("aaa"))
        assertEquals("of", type("off"))
        // "his" is a function word — restores only in an English *run* (contextual).
        // Standalone it folds like UniKey: his → hí.
        assertEquals("hí", type("his"))
    }
    @Test fun ambiguousKeptLiteral() {
        // silent fold English -> stays literal at boundary
        assertEquals("soon", type("soon"))
        assertEquals("meet", type("meet"))
        assertEquals("saw", type("saw"))
        // "own" is not in the collision table → UniKey folds to ơn.
        assertEquals("ơn", type("own"))
    }

    /**
     * Bug-#3 probe: khi nguồn dịch là non-VI (romaji/pinyin/English), ký tự gõ vào
     * ô phụ vẫn đi qua TelexEngine → composed/commitText méo chữ Latin. In ra để
     * xác nhận trước khi khắc phục — không assert cứng vì mục tiêu là *quan sát*.
     * Sau fix, ô phụ non-VI bypass engine nên test này chỉ mô tả hành vi engine.
     */
    @Test fun uoCluster() {
        // uoo → uô; uow → uơ; ouw → ươ (UniKey: glide horn u + horn o)
        assertEquals("uô", type("uoo"))
        assertEquals("muố", type("muoos"))   // uo+o→uô, s applies tone to ô (UniKey)
        assertEquals("luô", type("luoo"))
        assertEquals("thuô", type("thuoo"))
        assertEquals("ươ", type("uow"))
        assertEquals("mươ", type("muow"))
        assertEquals("ươ", type("ouw"))
        assertEquals("mươ", type("mouw"))
        assertEquals("thươ", type("thouw"))
        // ươ + coda
        assertEquals("mươn", type("muown"))
        assertEquals("thươn", type("thuown"))
        assertEquals("trươn", type("truown"))
        assertEquals("mướn", type("muowns"))
        assertEquals("mượn", type("muownj"))
        // uo + coda stays literal (no horn)
        assertEquals("muon", type("muon"))
        assertEquals("thuon", type("thuon"))
        assertEquals("truong", type("truong"))
        // iuo: the leading 'i' is a semivowel — uo still folds to uô
        assertEquals("iuô", type("iuoo"))
        assertEquals("giuô", type("giuoo"))
        assertEquals("hiuô", type("hiuoo"))
        // uw → ư alone (w horns the u, no second vowel needed)
        assertEquals("ư", type("uw"))
        // English untouched
        assertEquals("tour", type("tour"))
        assertEquals("coupon", type("coupon"))
        assertEquals("soup", type("soup"))
    }

    @Test fun iaPairTakesBreve() {
        // w after the i+a pair puts the breve on a: iaw → iă (same family as oaw → oă).
        assertEquals("iă", type("iaw"))
        assertEquals("iă", typeFree("iaw"))
        assertEquals("oă", type("oaw"))
        assertEquals("oă", typeFree("oaw"))
        assertEquals("ă", type("aw"))
        // Semivowel glide and coda forms keep working.
        assertEquals("giă", type("giaw"))
        assertEquals("iăn", type("iawn"))
        // A tone lands on the breve vowel: iă + s → iắ.
        assertEquals("iắ", type("iaws"))
        // A third w is surplus: it stays literal, exactly like oaww → oaww.
        assertEquals("iaww", type("iaww"))
        assertEquals("oaww", type("oaww"))
    }

    @Test fun freeMarkingEndOfWord() {
        // Trailing vowel doubles the circumflex: e + e → ê, o + o → ô.
        assertEquals("mê", typeFree("mee"))
        assertEquals("mô", typeFree("moo"))
        // Trailing "w" after the horned vowel: h-ơ-w → hơi.
        assertEquals("hơi", typeFree("howi"))
    }

    @Test fun freeMarkingStillComposeNormal() {
        // Free marking keeps composing correctly at word start too.
        assertEquals("thương", typeFree("thuowng"))
        assertEquals("được", typeFree("dduwocj"))
        assertEquals("tôi", typeFree("tooi"))
        assertEquals("lúa", typeFree("luas"))
    }

    @Test fun romajiGetsMangledByTelex() {
        // "wa" đứng riêng → Telex gập w→ư (horn) nếu không có english-run context.
        println("'wa' -> '${type("wa")}'")
        println("'konnichiwa' -> '${type("konnichiwa")}'")
        println("'watashi' -> '${type("watashi")}'")
        println("'anata' -> '${type("anata")}'")
        // Đây là những chuỗi mà người gõ romaji mong đợi nguyên vẹn —
        // Telex không được phép biến chúng thành dấu thanh VI.
        assertEquals("konnichiwa", type("konnichiwa"))
        assertEquals("watashi", type("watashi"))
        assertEquals("anata", type("anata"))
    }
}
