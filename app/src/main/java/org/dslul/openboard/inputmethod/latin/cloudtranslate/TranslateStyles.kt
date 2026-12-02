package org.dslul.openboard.inputmethod.latin.cloudtranslate

/**
 * Translation "styles" for CMkey — a light rule layer around the cloud engines
 * (Google gtx / Bing / DeepL), which accept no style parameter.
 *
 * Two registers:
 *   NATURAL — conversational. Vietnamese shorthand is expanded on the input so
 *             the engine sees clean text; the output is relaxed a little (EN
 *             contractions like "going to"→"gonna", VI light colloquialisms)
 *             so it reads like something a person would actually type.
 *   FORMAL  — polite and clean. Slang/crude words are neutralised, VI
 *             shorthand is expanded on the input, and the output picks up
 *             "xin" before thanks/hello plus a softer register.
 *
 * All rules are local regex/phrase swaps — fast, deterministic, and safe to
 * run on every keystroke. No model download and no extra network call.
 */
object TranslateStyles {

    enum class Style(val prefValue: String) {
        NATURAL("natural"),
        FORMAL("formal");

        companion object {
            @JvmStatic
            fun fromPref(value: String?): Style =
                values().firstOrNull { it.prefValue == value } ?: NATURAL
        }
    }

    // ------------------------------------------------------------------
    // Vietnamese phrase tables
    // ------------------------------------------------------------------

    /** VI shorthand → full form (input normalisation for clean engine input). */
    private val VI_SHORTHAND = linkedMapOf(
        "ko" to "không", "k" to "không", "kh" to "không", "hok" to "không",
        "khong" to "không",
        "dc" to "được", "đc" to "được",
        "biet" to "biết", "bjt" to "biết", "bt" to "biết",
        "cx" to "cũng", "vs" to "với", "v" to "vậy",
        "tl" to "trả lời", "ms" to "mới",
        "ntn" to "như thế nào", "nv" to "như vậy",
        "j" to "gì", "wa" to "quá", "r" to "rồi",
        "mn" to "mọi người", "ng" to "người", "ngta" to "người ta",
        "mk" to "mình", "mik" to "mình", "bn" to "bạn", "b" to "bạn",
        "ae" to "anh em", "bme" to "bố mẹ", "ny" to "người yêu",
        "vk" to "vợ", "ck" to "chồng",
        "cnay" to "hôm nay", "hqua" to "hôm qua", "ngmai" to "ngày mai",
        "lun" to "luôn", "h" to "giờ", "oy" to "rồi", "uj" to "rồi",
        "okela" to "được", "oke" to "được", "okê" to "được"
    )

    /** VI casual markers softened under FORMAL. "ạ" is intentionally absent. */
    private val VI_CASUAL_MARKERS = listOf("vậy", "nhé", "nha", "đấy", "nè")

    /** VI rude/crude table — ĐÃ GỠ theo yêu cầu user: formal KHÔNG sanitize thô tục
     *  nữa (giữ nguyên văn). Để trống để không phá call-sites. */
    private val VI_RUDE_TO_NEUTRAL = linkedMapOf<String, String>()

    /**
     * Neutral VI phrases → politer equivalents (FORMAL).
     * Entries that only ADD a prefix ("cảm ơn"→"xin cảm ơn") live in
     * [formaliseVietnamese] with a lookbehind so already-polite output never
     * doubles to "xin xin cảm ơn".
     */
    private val VI_FORMAL_POLISH = linkedMapOf(
        "cám ơn" to "cảm ơn", "thanks" to "cảm ơn",
        "ok" to "được", "okay" to "được",
        "bye" to "tạm biệt",
        "hey" to "xin chào", "hi" to "xin chào"
    )

    /**
     * (formal VI, casual VI) pairs — NATURAL light colloquial swaps.
     * Kept deliberately mild and same-language so the output stays natural
     * Vietnamese, not teen-code: only soften a few stiff connectors/closers,
     * never rewrite common words like "không"/"được" (that would read as
     * texting shorthand, which is a different register than "natural").
     */
    private val VI_FORMAL_TO_CASUAL = listOf(
        "xin chào" to "chào",
        "cảm ơn bạn" to "cảm ơn"
    )

    // ------------------------------------------------------------------
    // English phrase tables
    // ------------------------------------------------------------------

    /** EN contractions expanded under FORMAL (stiff polite register). */
    private val EN_CONTRACTION_EXPANSIONS = linkedMapOf(
        "gonna" to "going to", "wanna" to "want to", "gotta" to "have to",
        "gimme" to "give me", "lemme" to "let me", "dunno" to "do not know",
        "kinda" to "rather", "sorta" to "somewhat",
        "yeah" to "yes", "yep" to "yes", "nope" to "no",
        "c'mon" to "come on", "cuz" to "because", "'cause" to "because",
        "ain't" to "is not",
        "bro" to "friend", "dude" to "friend",
        "damn" to "very", "hella" to "very"
    )

    /** EN rude/crude table — ĐÃ GỠ theo yêu cầu user: formal KHÔNG sanitize thô tục
     *  nữa (giữ nguyên văn). Để trống để không phá call-sites. */
    private val EN_RUDE_TO_NEUTRAL = linkedMapOf<String, String>()

    /**
     * (formal EN, casual EN) pairs — NATURAL conversational contractions.
     * This is the heart of "Tự nhiên": everyday spoken English/Vietnamese,
     * not the stiff written form engines tend to emit.
     */
    private val EN_FORMAL_TO_CASUAL = listOf(
        "going to" to "gonna", "want to" to "wanna", "have to" to "gotta",
        "give me" to "gimme", "let me" to "lemme",
        "because" to "cuz",
        "do not" to "don't", "does not" to "doesn't",
        "cannot" to "can't", "will not" to "won't",
        "it is" to "it's", "that is" to "that's",
        "you are" to "you're", "we are" to "we're", "they are" to "they're",
        "i am" to "i'm", "i have" to "i've",
        "did not" to "didn't", "are not" to "aren't",
        "is not" to "isn't", "was not" to "wasn't",
        "were not" to "weren't", "has not" to "hasn't",
        "have not" to "haven't", "had not" to "hadn't",
        "would not" to "wouldn't", "could not" to "couldn't",
        "should not" to "shouldn't", "must not" to "mustn't"
    )

    // ------------------------------------------------------------------
    // Entry points
    // ------------------------------------------------------------------

    /**
     * Pre-process the source before sending to the engine.
     * [isViSource] tells whether the buffer is Vietnamese (VI→EN) or English.
     * Vietnamese shorthand is always expanded — cleaner engine input helps
     * every register equally.
     */
    fun preProcess(text: String, isViSource: Boolean): String {
        var t = text.trim()
        if (t.isEmpty()) return t
        if (!isViSource) return t
        t = expandViShorthand(t)
        return t
    }

    /**
     * Post-process the translated output toward the chosen register.
     * [isViTarget] = output language is Vietnamese.
     */
    fun postProcess(style: Style, translated: String, isViTarget: Boolean): String {
        var t = translated.trim()
        if (t.isEmpty()) return t
        when (style) {
            Style.FORMAL -> t = formalTouchUp(t, isViTarget)
            Style.NATURAL -> t = naturalTouchUp(t, isViTarget)
        }
        return capitaliseFirst(t)
    }

    // ------------------------------------------------------------------
    // VI shorthand expansion (input side)
    // ------------------------------------------------------------------

    /** Expand common VI texting shorthand to full words. */
    private fun expandViShorthand(text: String): String =
        text.split(" ").joinToString(" ") { token ->
            // Keep trailing punctuation attached to the word (e.g. "ko," → "không,").
            val m = Regex("^([\\p{L}0-9]+)(\\W*)$").matchEntire(token)
            if (m != null) {
                val word = m.groupValues[1]
                val punct = m.groupValues[2]
                val expanded = VI_SHORTHAND[word.lowercase()]
                if (expanded != null) matchCase(word, expanded) + punct else token
            } else token
        }

    // ------------------------------------------------------------------
    // NATURAL output — relaxed, conversational
    // ------------------------------------------------------------------

    private fun naturalTouchUp(text: String, isViTarget: Boolean): String =
        if (isViTarget) naturaliseVietnamese(text) else naturaliseEnglish(text)

    private fun naturaliseEnglish(text: String): String {
        var t = " $text "
        for ((formal, casual) in EN_FORMAL_TO_CASUAL) {
            t = t.replaceWord(formal, casual)
        }
        t = t.trim().replace(Regex("\\s+"), " ")
        return t.ifBlank { text }
    }

    private fun naturaliseVietnamese(text: String): String {
        var t = " $text "
        for ((formal, casual) in VI_FORMAL_TO_CASUAL) {
            t = t.replaceWord(formal, casual)
        }
        t = t.trim().replace(Regex("\\s+"), " ")
        return t.ifBlank { text }
    }

    // ------------------------------------------------------------------
    // FORMAL output — polite, clean
    // ------------------------------------------------------------------

    private fun formalTouchUp(text: String, isViTarget: Boolean): String =
        if (isViTarget) formaliseVietnamese(text) else formaliseEnglish(text)

    private fun formaliseVietnamese(text: String): String {
        var t = " $text "
        t = replaceWordTable(t, VI_RUDE_TO_NEUTRAL)
        // Prefix "xin" to bare thanks/hello — lookbehind keeps already-polite
        // output ("xin cảm ơn") from doubling to "xin xin cảm ơn".
        t = t.replace(Regex("""(?<!xin\s)\b(cảm ơn|cam on|chào)\b""", RegexOption.IGNORE_CASE),
            "xin $1")
        t = replaceWordTable(t, VI_FORMAL_POLISH)
        for (m in VI_CASUAL_MARKERS) {
            t = t.replace(Regex("""\s+$m\b""", RegexOption.IGNORE_CASE), "")
        }
        t = t.trim().replace(Regex("\\s+"), " ")
        return t.ifBlank { text }
    }

    private fun formaliseEnglish(text: String): String {
        var t = " $text "
        t = replaceWordTable(t, EN_RUDE_TO_NEUTRAL)
        t = replaceWordTable(t, EN_CONTRACTION_EXPANSIONS)
        t = t.replace(Regex("""^\s*(hey|yo|hiya)[,\s]+""", RegexOption.IGNORE_CASE), " ")
        t = t.trim().replace(Regex("\\s+"), " ")
        return t.ifBlank { text }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Case-insensitive whole-word replacement over a " padded" buffer. */
    private fun String.replaceWord(from: String, to: String): String {
        if (to.isEmpty()) {
            return replace(Regex("""\b${Regex.escape(from)}\b""", RegexOption.IGNORE_CASE), " ")
        }
        val regex = Regex("""\b${Regex.escape(from)}\b""", RegexOption.IGNORE_CASE)
        return regex.replace(this) { m -> matchCase(m.value, to) }
    }

    private fun replaceWordTable(text: String, table: Map<String, String>): String {
        var t = text
        for ((from, to) in table) t = t.replaceWord(from, to)
        return t
    }

    /** Capitalise the first letter; never touch the rest of the casing. */
    private fun capitaliseFirst(text: String): String {
        var t = text
        if (t.isNotEmpty() && t.first().isLowerCase()) {
            t = t.replaceFirstChar { it.uppercase() }
        }
        return t
    }

    /** Apply the casing pattern of [pattern] onto [word]. */
    private fun matchCase(pattern: String, word: String): String = when {
        word.isEmpty() -> word
        pattern.all { it.isUpperCase() } && pattern.length > 1 -> word.uppercase()
        pattern.firstOrNull()?.isUpperCase() == true ->
            word.replaceFirstChar { it.uppercase() }
        else -> word
    }
}
