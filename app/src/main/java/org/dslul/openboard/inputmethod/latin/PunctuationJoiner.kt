package org.dslul.openboard.inputmethod.latin

/**
 * Joins the sentence-ending punctuation the user typed onto the translated
 * output without duplicating it.
 *
 * The cloud translation engines (especially Google gtx) often APPEND their own
 * sentence-ending punctuation: a Vietnamese question like "Mày đang làm gì" is
 * frequently returned as "What are you doing?" — already ending with "?".  The
 * old unconditional `cased + appendPunctuation` then produced "What??".
 *
 * Deliberately an android-free object so plain JVM unit tests can load it
 * (TranslationManager carries a Handler field that crashes outside Android).
 */
object PunctuationJoiner {

    private val SENTENCE_ENDERS = charArrayOf('.', '?', '!')

    /**
     * Append [punct] (the key the user pressed: ".", "?", "!", "\n", " ", ...)
     * to [translated] (the engine output, already trimmed and cased).
     *
     * The user's punctuation always wins, and there is never a doubled mark:
     *   "What?" + "?" → "What?"      (engine already had it)
     *   "What." + "?" → "What?"      (user's mark replaces engine's)
     *   "What?!" + "?" → "What?"     (mixed engine tail collapsed)
     *   "Hello" + "." → "Hello."     (plain append, nothing to dedup)
     * Non-sentence punct (" ", "\n", ...) passes through untouched.
     */
    @JvmStatic
    fun append(translated: String, punct: String): String {
        if (punct.isEmpty()) return translated
        if (translated.isEmpty()) return punct
        // Only sentence-ending keys get dedup treatment; anything else (space,
        // newline, ...) appends exactly as before to avoid touching those paths.
        if (punct.length != 1 || punct[0] !in SENTENCE_ENDERS) {
            return translated + punct
        }
        val trimmed = translated.trimEnd()
        if (trimmed.isEmpty()) return punct
        // Fast path: engine tail already matches the user's mark.
        if (trimmed.endsWith(punct)) return translated
        // Collapse any engine ".?!" tail, then attach exactly one user mark.
        return trimmed.trimEnd { it in SENTENCE_ENDERS } + punct
    }
}
