package org.dslul.openboard.inputmethod.latin.cloudtranslate

/**
 * Target-language table for CMkey translation mode.
 *
 * Pure data — one row per supported output language. The translation engine
 * (Google gtx / Bing / DeepL free, see [CloudTranslator]) already accepts any
 * BCP-47 `tl`, so widening output is only a matter of listing the codes here.
 *
 * [deepl] is the DeepL storefront language code, or null when DeepL does not
 * support the language — [deeplCode] then returns null so [CloudTranslator]
 * falls through to Bing/Google (the existing rotation already tolerates a
 * per-engine null).
 */
object TranslateLanguages {

    data class TargetLang(
        val code: String,      // BCP-47 sent to the engines ("en", "zh-CN", "ja", ...)
        val deepl: String?,    // DeepL storefront code ("EN-US", "PT-BR", null = unsupported)
        val tag: String,       // short label in the toolbar "VI ➔ XX"
        val name: String,      // international display name
        val flag: String       // flag emoji shown at the start of the picker row
    )

    /**
     * Picker order: VI → EN → AR đầu (giữ UX quen thuộc), rồi A→Z theo display name.
     * Mở rộng ~80 lang để match SOURCES; các lang mà engine dịch không hỗ trợ
     * sẽ fail gracefully qua mock fallback trong TranslationManager.
     */
    val TARGETS = listOf(
        TargetLang("vi", "VI", "VI", "Vietnamese", "🇻🇳"),
        TargetLang("en", "EN-US", "EN", "English", "🇬🇧"),
        TargetLang("ar", "AR", "AR", "Arabic", "🇸🇦"),
        // —— A→Z theo display name ——
        TargetLang("af", "AF", "AF", "Afrikaans", "🇿🇦"),
        TargetLang("hy", "HY", "HY", "Armenian", "🇦🇲"),
        TargetLang("az", "AZ", "AZ", "Azerbaijani", "🇦🇿"),
        TargetLang("eu", "EU", "EU", "Basque", "🇪🇸"),
        TargetLang("be", "BE", "BE", "Belarusian", "🇧🇾"),
        TargetLang("bn", "BN", "BN", "Bengali", "🇧🇩"),
        TargetLang("bg", "BG", "BG", "Bulgarian", "🇧🇬"),
        TargetLang("ca", "CA", "CA", "Catalan", "🇪🇸"),
        TargetLang("zh-CN", "ZH", "ZH", "Chinese 简体", "🇨🇳"),
        TargetLang("zh-TW", "ZH", "ZH", "Chinese 繁體", "🇹🇼"),
        TargetLang("hr", "HR", "HR", "Croatian", "🇭🇷"),
        TargetLang("cs", "CS", "CS", "Czech", "🇨🇿"),
        TargetLang("da", "DA", "DA", "Danish", "🇩🇰"),
        TargetLang("nl", "NL", "NL", "Dutch", "🇳🇱"),
        TargetLang("en-AU", "EN-AU", "EN", "English (Australia)", "🇦🇺"),
        TargetLang("en-GB", "EN-GB", "EN", "English (UK)", "🇬🇧"),
        TargetLang("en-IN", "EN", "EN", "English (India)", "🇮🇳"),
        TargetLang("eo", "EO", "EO", "Esperanto", "🏳"),
        TargetLang("et", "ET", "ET", "Estonian", "🇪🇪"),
        TargetLang("tl", "TL", "TL", "Filipino", "🇵🇭"),
        TargetLang("fi", "FI", "FI", "Finnish", "🇫🇮"),
        TargetLang("fr", "FR", "FR", "French", "🇫🇷"),
        TargetLang("fr-CA", "FR", "FR", "French (Canada)", "🇨🇦"),
        TargetLang("fr-CH", "FR", "FR", "French (Switzerland)", "🇨🇭"),
        TargetLang("gl", "GL", "GL", "Galician", "🇪🇸"),
        TargetLang("ka", "KA", "KA", "Georgian", "🇬🇪"),
        TargetLang("de", "DE", "DE", "German", "🇩🇪"),
        TargetLang("de-CH", "DE", "DE", "German (Switzerland)", "🇨🇭"),
        TargetLang("el", "EL", "EL", "Greek", "🇬🇷"),
        TargetLang("iw", "HE", "HE", "Hebrew", "🇮🇱"),
        TargetLang("hi", null, "HI", "Hindi", "🇮🇳"),
        TargetLang("hu", "HU", "HU", "Hungarian", "🇭🇺"),
        TargetLang("is", "IS", "IS", "Icelandic", "🇮🇸"),
        TargetLang("id", "ID", "ID", "Indonesian", "🇮🇩"),
        TargetLang("it", "IT", "IT", "Italian", "🇮🇹"),
        TargetLang("it-CH", "IT", "IT", "Italian (Switzerland)", "🇨🇭"),
        TargetLang("ja", "JA", "JA", "Japanese", "🇯🇵"),
        TargetLang("kn", "KN", "KN", "Kannada", "🇮🇳"),
        TargetLang("kk", "KK", "KK", "Kazakh", "🇰🇿"),
        TargetLang("km", null, "KM", "Khmer", "🇰🇭"),
        TargetLang("ko", "KO", "KO", "Korean", "🇰🇷"),
        TargetLang("ky", "KY", "KY", "Kyrgyz", "🇰🇬"),
        TargetLang("lo", null, "LO", "Lao", "🇱🇦"),
        TargetLang("lv", "LV", "LV", "Latvian", "🇱🇻"),
        TargetLang("lt", "LT", "LT", "Lithuanian", "🇱🇹"),
        TargetLang("lb", "LB", "LB", "Luxembourgish", "🇱🇺"),
        TargetLang("mk", "MK", "MK", "Macedonian", "🇲🇰"),
        TargetLang("ms", "MS", "MS", "Malay", "🇲🇾"),
        TargetLang("ml", "ML", "ML", "Malayalam", "🇮🇳"),
        TargetLang("mr", "MR", "MR", "Marathi", "🇮🇳"),
        TargetLang("mn", "MN", "MN", "Mongolian", "🇲🇳"),
        TargetLang("ne", "NE", "NE", "Nepali", "🇳🇵"),
        TargetLang("nl-BE", "NL", "NL", "Dutch (Belgium)", "🇧🇪"),
        TargetLang("nb", "NB", "NB", "Norwegian Bokmål", "🇳🇴"),
        TargetLang("fa", "FA", "FA", "Persian", "🇮🇷"),
        TargetLang("pl", "PL", "PL", "Polish", "🇵🇱"),
        TargetLang("pt", "PT-BR", "PT", "Portuguese", "🇵🇹"),
        TargetLang("pt-PT", "PT", "PT", "Portuguese (Portugal)", "🇵🇹"),
        TargetLang("ro", "RO", "RO", "Romanian", "🇷🇴"),
        TargetLang("ru", "RU", "RU", "Russian", "🇷🇺"),
        TargetLang("sr", "SR", "SR", "Serbian", "🇷🇸"),
        TargetLang("sk", "SK", "SK", "Slovak", "🇸🇰"),
        TargetLang("sl", "SL", "SL", "Slovenian", "🇸🇮"),
        TargetLang("es", "ES", "ES", "Spanish", "🇪🇸"),
        TargetLang("es-419", "ES", "ES", "Spanish (Latin America)", "🌎"),
        TargetLang("es-US", "ES", "ES", "Spanish (US)", "🇺🇸"),
        TargetLang("sw", "SW", "SW", "Swahili", "🇰🇪"),
        TargetLang("sv", "SV", "SV", "Swedish", "🇸🇪"),
        TargetLang("ta", "TA", "TA", "Tamil", "🇮🇳"),
        TargetLang("ta-SG", "TA", "TA", "Tamil (Singapore)", "🇸🇬"),
        TargetLang("te", "TE", "TE", "Telugu", "🇮🇳"),
        TargetLang("th", null, "TH", "Thai", "🇹🇭"),
        TargetLang("tr", "TR", "TR", "Turkish", "🇹🇷"),
        TargetLang("uk", "UK", "UK", "Ukrainian", "🇺🇦"),
        TargetLang("uz", "UZ", "UZ", "Uzbek", "🇺🇿"),
        TargetLang("zu", "ZU", "ZU", "Zulu", "🇿🇦"),
    )

    /** English is the default *target* even though Vietnamese sits at index 0. */
    val DEFAULT: TargetLang = TARGETS.first { it.code == "en" }

    fun byCode(code: String?): TargetLang =
        TARGETS.firstOrNull { it.code == code }
            // Back-compat: legacy pref stored bare "zh" before the CN/TW split.
            ?: if (code == "zh") TARGETS.first { it.code == "zh-CN" }
            else DEFAULT

    /**
     * Map a BCP-47 tag to the DeepL storefront code, or null when DeepL has no
     * such target (Thai, Hindi, ...). Returning null lets the caller skip the
     * DeepL attempt entirely and fall back to Bing/Google.
     */
    fun deeplCode(tl: String): String? = byCode(tl).deepl
}
