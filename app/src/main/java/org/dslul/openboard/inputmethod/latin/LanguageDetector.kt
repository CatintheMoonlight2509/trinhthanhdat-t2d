package org.dslul.openboard.inputmethod.latin

import java.util.Locale

/**
 * Heuristic + cloud hybrid source-language guesser for the translate secondary
 * input field. The fast path is a Unicode-script table — a text heavy in
 * Hangul/Hiragana/Katakana/CJK/Arabic/Hebrew/Cyrillic/Greek/Thai/Georgian/
 * Armenian/Devanagari/Bengali/Tamil/Telugu/Kannada/Malayalam/Khmer/Lao/Myanmar
 * is almost certainly that language. Latin-script text falls back to the cloud
 * detect endpoint (Google `sl=auto` / Bing `detectedLanguage`), wired through
 * [cloudDetect].
 *
 * Result is a BCP-47 code compatible with [TranslateSourceState] ids where one
 * exists, or a raw BCP-47 for languages not in the source list — callers decide
 * whether to auto-apply or just suggest.
 */
object LanguageDetector {

    /**
     * Cloud detector hook — injected by TranslationManager so this object stays
     * Android-free for JVM tests. Receives the raw text, returns a BCP-47 code
     * or null when detection failed/unsupported.
     */
    @JvmStatic
    var cloudDetect: ((String) -> String?)? = null

    /**
     * Guess the language of [text]. Tries the script heuristic first; falls back
     * to the cloud hook when the text is Latin-script or ambiguous. Returns null
     * when nothing can be determined.
     */
    @JvmStatic
    fun detect(text: String): String? {
        if (text.isBlank()) return null
        detectByScript(text)?.let { return it }
        return cloudDetect?.invoke(text)
    }

    /**
     * Script-only guess — never calls the cloud. Useful for a synchronous hint
     * (e.g. updating the source label live without a network call). Returns
     * null for Latin-script text (can't tell en/fr/de/vi apart by script).
     */
    @JvmStatic
    fun detectByScript(text: String): String? {
        val counts = HashMap<String, Int>()
        var latin = 0
        var total = 0
        for (cp in text.codePoints().toArray()) {
            val block = Character.UnicodeBlock.of(cp) ?: continue
            if (!Character.isLetter(cp) && block != Character.UnicodeBlock.HANGUL_SYLLABLES &&
                block != Character.UnicodeBlock.HIRAGANA && block != Character.UnicodeBlock.KATAKANA &&
                block != Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS) {
                continue
            }
            total++
            val key = when (block) {
                Character.UnicodeBlock.HANGUL_SYLLABLES -> "ko"
                Character.UnicodeBlock.HIRAGANA,
                Character.UnicodeBlock.KATAKANA -> "ja"
                Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS,
                Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A,
                Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B,
                Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS -> "zh-CN"
                Character.UnicodeBlock.ARABIC -> "ar"
                Character.UnicodeBlock.HEBREW -> "iw"
                Character.UnicodeBlock.CYRILLIC -> "ru"
                Character.UnicodeBlock.GREEK -> "el"
                Character.UnicodeBlock.THAI -> "th"
                Character.UnicodeBlock.GEORGIAN -> "ka"
                Character.UnicodeBlock.ARMENIAN -> "hy"
                Character.UnicodeBlock.DEVANAGARI -> "hi"
                Character.UnicodeBlock.BENGALI -> "bn"
                Character.UnicodeBlock.TAMIL -> "ta"
                Character.UnicodeBlock.TELUGU -> "te"
                Character.UnicodeBlock.KANNADA -> "kn"
                Character.UnicodeBlock.MALAYALAM -> "ml"
                Character.UnicodeBlock.KHMER -> "km"
                Character.UnicodeBlock.LAO -> "lo"
                Character.UnicodeBlock.MYANMAR -> "my"
                Character.UnicodeBlock.ETHIOPIC -> "am"
                Character.UnicodeBlock.SINHALA -> "si"
                Character.UnicodeBlock.GUJARATI -> "gu"
                Character.UnicodeBlock.GURMUKHI -> "pa"
                Character.UnicodeBlock.ORIYA -> "or"
                Character.UnicodeBlock.TIBETAN -> "bo"
                Character.UnicodeBlock.CHEROKEE -> "chr"
                Character.UnicodeBlock.MONGOLIAN -> "mn"
                Character.UnicodeBlock.TIFINAGH -> "zgh"
                Character.UnicodeBlock.BASIC_LATIN,
                Character.UnicodeBlock.LATIN_1_SUPPLEMENT,
                Character.UnicodeBlock.LATIN_EXTENDED_A,
                Character.UnicodeBlock.LATIN_EXTENDED_B -> { latin++; null }
                else -> null
            }
            if (key != null) counts.merge(key, 1, Int::plus)
        }
        if (total == 0) return null
        // Script-heavy text: pick the dominant non-Latin script if it clearly leads.
        val best = counts.entries.maxByOrNull { it.value } ?: return null
        return if (best.value * 3 >= total) best.key else null
    }

    /**
     * Map a detected BCP-47 code to a [TranslateSourceState] source id (falls
     * back to "en" when the language has no source entry).
     */
    @JvmStatic
    fun codeToSourceId(code: String): String =
        TranslateSourceState.resolveTargetCodeToSourceId(code)
}
