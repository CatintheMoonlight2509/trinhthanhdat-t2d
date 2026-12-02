package org.dslul.openboard.inputmethod.latin

import android.content.Context
import org.dslul.openboard.inputmethod.latin.cloudtranslate.TranslateLanguages
import org.dslul.openboard.inputmethod.latin.utils.DeviceProtectedUtils

/**
 * Nguồn dịch cho Translate Mode — độc lập với [TypingModeResolver].
 *
 * TypingModeResolver vẫn điều khiển Telex/VNI/English của BÀN PHÍM CHÍNH;
 * TranslateSourceState chỉ quyết "ngôn ngữ nguồn đưa cho engine dịch".
 *
 * Khi user chọn source trong ⚙ menu:
 *   - Telex/VNI/English → cả typing-mode + source cùng đổi (couple).
 *   - FR/DE/…           → chỉ source đổi, typing-mode giữ nguyên (không ảnh hưởng
 *                         vì translate mode bypass combiner).
 */
object TranslateSourceState {

    const val LANG_AUTO = "auto"

    data class SourceChoice(
        /** stable id trong pref — "telex", "vni", "en", "fr", ..., "zh-CN" */
        val id: String,
        /** label hiển thị — "Telex (VI)", "French", "Japanese" */
        val label: String,
        /** BCP-47 gửi engine — "vi", "en", "fr", ..., "ja" */
        val sourceCode: String,
        /**
         * locale trong method.xml để switchInputMethodSubtype, hoặc null
         * khi không có subtype phù hợp → layout bàn phím giữ nguyên, gõ Latin.
         * (method.xml dùng locale code Java-legacy "in" thay vì "id", đã map.)
         */
        val layoutLocale: String?,
        val flag: String,
        /** chỉ voice/paste, gõ trực tiếp không sinh nghĩa (JA/KO/zh — không có IME) */
        val voicePasteOnly: Boolean,
    )

    /**
     * Thứ tự trong ⚙ picker:
     *   0-1: Telex / VNI — couple với TypingModeResolver (nguồn VI có kiểu gõ).
     *   2+:  TẤT CẢ nguồn-dịch còn lại, A→Z theo tên quốc tế — kể cả Voice/Paste
     *        (ja/ko/zh) và non-Latin (ar/…); ⭐ đánh dấu đã thay vai trò "ưu tiên".
     */
    @JvmStatic
    val SOURCES: List<SourceChoice> = listOf(
        // Auto-detect chỉ xuất hiện trong picker NGUỒN, không có trong TARGETS.
        SourceChoice(LANG_AUTO, "Auto-detect", LANG_AUTO, null, "🌐", false),
        // —— 2 mục Telex/VNI giữ nguyên vị trí đầu sau auto-detect ——
        SourceChoice("telex", "Telex (VI)", "vi", "vi", "🇻🇳", false),
        SourceChoice("vni",   "VNI (VI)",   "vi", "vi", "🇻🇳", false),
        // —— Mọi nguồn còn lại, A→Z theo display name ——
        SourceChoice("af", "Afrikaans",   "af", "af", "🇿🇦", false),
        SourceChoice("ar", "Arabic",     "ar", "ar", "🇸🇦", false),
        SourceChoice("hy", "Armenian",   "hy", "hy_AM", "🇦🇲", false),
        SourceChoice("az", "Azerbaijani", "az", "az_AZ", "🇦🇿", false),
        SourceChoice("eu", "Basque",      "eu", "eu_ES", "🇪🇸", false),
        SourceChoice("be", "Belarusian",  "be", "be_BY", "🇧🇾", false),
        SourceChoice("bn", "Bengali",    "bn", "bn_BD", "🇧🇩", false),
        SourceChoice("bg", "Bulgarian",  "bg", "bg", "🇧🇬", false),
        SourceChoice("ca", "Catalan",     "ca", "ca", "🇪🇸", false),
        SourceChoice("zh-CN", "Chinese 简体", "zh-CN", null, "🇨🇳", true),
        SourceChoice("zh-TW", "Chinese 繁體", "zh-TW", null, "🇹🇼", true),
        SourceChoice("hr", "Croatian",    "hr", "hr", "🇭🇷", false),
        SourceChoice("cs", "Czech",       "cs", "cs", "🇨🇿", false),
        SourceChoice("da", "Danish",      "da", "da", "🇩🇰", false),
        SourceChoice("nl", "Dutch",       "nl", "nl", "🇳🇱", false),
        SourceChoice("en", "English",     "en", "en_US", "🇬🇧", false),
        SourceChoice("eo", "Esperanto",   "eo", "eo", "🏳", false),
        SourceChoice("et", "Estonian",    "et", "et_EE", "🇪🇪", false),
        SourceChoice("tl", "Filipino",    "tl", "tl", "🇵🇭", false),
        SourceChoice("fi", "Finnish",     "fi", "fi", "🇫🇮", false),
        SourceChoice("fr", "French",      "fr", "fr", "🇫🇷", false),
        SourceChoice("gl", "Galician",    "gl", "gl_ES", "🇪🇸", false),
        SourceChoice("ka", "Georgian",   "ka", "ka_GE", "🇬🇪", false),
        SourceChoice("de", "German",      "de", "de", "🇩🇪", false),
        SourceChoice("el", "Greek",      "el", "el", "🇬🇷", false),
        SourceChoice("iw", "Hebrew",     "he", "iw", "🇮🇱", false), // method.xml dùng "iw"
        SourceChoice("hi", "Hindi",      "hi", "hi", "🇮🇳", false),
        SourceChoice("hu", "Hungarian",   "hu", "hu", "🇭🇺", false),
        SourceChoice("is", "Icelandic",   "is", "is", "🇮🇸", false),
        SourceChoice("id", "Indonesian",  "id", "in", "🇮🇩", false), // method.xml dùng "in"
        SourceChoice("it", "Italian",     "it", "it", "🇮🇹", false),
        SourceChoice("ja",    "Japanese",       "ja",    null, "🇯🇵", true),
        SourceChoice("kn", "Kannada",    "kn", "kn_IN", "🇮🇳", false),
        SourceChoice("kk", "Kazakh",     "kk", "kk", "🇰🇿", false),
        SourceChoice("km", "Khmer",      "km", "km_KH", "🇰🇭", false),
        SourceChoice("ko",    "Korean",         "ko",    null, "🇰🇷", true),
        SourceChoice("ky", "Kyrgyz",     "ky", "ky", "🇰🇬", false),
        SourceChoice("lo", "Lao",        "lo", "lo_LA", "🇱🇦", false),
        SourceChoice("lv", "Latvian",     "lv", "lv", "🇱🇻", false),
        SourceChoice("lt", "Lithuanian",  "lt", "lt", "🇱🇹", false),
        SourceChoice("lb", "Luxembourgish","lb", "lb", "🇱🇺", false),
        SourceChoice("mk", "Macedonian", "mk", "mk", "🇲🇰", false),
        SourceChoice("ms", "Malay",       "ms", "ms_MY", "🇲🇾", false),
        SourceChoice("ml", "Malayalam",  "ml", "ml_IN", "🇮🇳", false),
        SourceChoice("mr", "Marathi",    "mr", "mr_IN", "🇮🇳", false),
        SourceChoice("mn", "Mongolian",  "mn", "mn_MN", "🇲🇳", false),
        SourceChoice("ne", "Nepali",     "ne", "ne_NP", "🇳🇵", false),
        SourceChoice("nb", "Norwegian Bokmål", "nb", "nb", "🇳🇴", false),
        SourceChoice("fa", "Persian",    "fa", "fa", "🇮🇷", false),
        SourceChoice("pl", "Polish",      "pl", "pl", "🇵🇱", false),
        SourceChoice("pt", "Portuguese",  "pt", "pt_BR", "🇵🇹", false),
        SourceChoice("ro", "Romanian",    "ro", "ro", "🇷🇴", false),
        SourceChoice("ru", "Russian",    "ru", "ru", "🇷🇺", false),
        SourceChoice("sr-Cyrl", "Serbian (Cyrillic)", "sr", "sr", "🇷🇸", false),
        SourceChoice("sr", "Serbian (Latin)","sr-Latn","sr_ZZ","🇷🇸", false),
        SourceChoice("sk", "Slovak",      "sk", "sk", "🇸🇰", false),
        SourceChoice("sl", "Slovenian",   "sl", "sl", "🇸🇮", false),
        SourceChoice("es", "Spanish",     "es", "es", "🇪🇸", false),
        SourceChoice("sw", "Swahili",     "sw", "sw", "🇰🇪", false),
        SourceChoice("sv", "Swedish",     "sv", "sv", "🇸🇪", false),
        SourceChoice("ta", "Tamil",      "ta", "ta_IN", "🇮🇳", false),
        SourceChoice("te", "Telugu",     "te", "te_IN", "🇮🇳", false),
        SourceChoice("th", "Thai",       "th", "th", "🇹🇭", false),
        SourceChoice("tr", "Turkish",     "tr", "tr", "🇹🇷", false),
        SourceChoice("uk", "Ukrainian",  "uk", "uk", "🇺🇦", false),
        SourceChoice("uz", "Uzbek",       "uz", "uz_UZ", "🇺🇿", false),
        SourceChoice("zu", "Zulu",        "zu", "zu", "🇿🇦", false),
    )

    private const val PREF_SOURCE = "pref_translate_source_lang"
    private const val PREF_LAST_VI_SOURCE = "pref_translate_last_vi_source"

    /**
     * Nguồn dịch hiện tại — id trong [SOURCES] (vd "fr", "ja"), không phải
     * BCP-47. Đọc lazy từ pref lần đầu; ghi lại mỗi lần set.
     */
    @JvmStatic
    var currentSourceId: String = "telex" // mặc định Telex cho user mới
        private set

    /**
     * Lựa chọn VI cuối cùng ("telex" hoặc "vni") — ghi lại mỗi khi user chọn
     * Telex/VNI (picker hoặc quick-switch) để swap về VI khôi phục đúng engine
     * bàn phím đã dùng. Mặc định "telex" cho user mới.
     */
    @JvmStatic
    var lastViSourceId: String = "telex"
        private set

    private var appContext: Context? = null

    @JvmStatic
    fun init(context: Context) {
        appContext = context.applicationContext
        val prefs = DeviceProtectedUtils.getSharedPreferences(appContext)
        val saved = prefs?.getString(PREF_SOURCE, null)
        if (saved != null && SOURCES.any { it.id == saved }) {
            currentSourceId = saved
        }
        val savedVi = prefs?.getString(PREF_LAST_VI_SOURCE, null)
        if (savedVi == "telex" || savedVi == "vni") {
            lastViSourceId = savedVi
        }
    }

    /** BCP-47 code gửi engine — vd "vi", "en", "ja", "zh-CN". */
    @JvmStatic
    fun sourceLangCode(): String =
        SOURCES.firstOrNull { it.id == currentSourceId }?.sourceCode ?: "en"

    /** SourceChoice object tương ứng với currentSourceId (fallback = telex). */
    @JvmStatic
    fun current(): SourceChoice =
        SOURCES.firstOrNull { it.id == currentSourceId }
            ?: SOURCES.first { it.id == "telex" }

    /**
     * Chọn nguồn mới — ghi pref + trả về SourceChoice để caller quyết
     * typing-mode/subtype. Khi source là Telex/VNI/English, typing-mode
     * cũng đổi theo (couple); các lang khác chỉ thay source, typing-mode
     * của bàn phím chính giữ nguyên.
     */
    @JvmStatic
    fun setSource(id: String) {
        val choice = SOURCES.firstOrNull { it.id == id } ?: return
        currentSourceId = choice.id
        if (choice.id == "telex" || choice.id == "vni") {
            lastViSourceId = choice.id
        }
        appContext?.let {
            DeviceProtectedUtils.getSharedPreferences(it).edit()
                .putString(PREF_SOURCE, choice.id)
                .putString(PREF_LAST_VI_SOURCE, lastViSourceId)
                .apply()
        }
    }

    /**
     * Map một BCP-47 TARGET code về source id tương ứng cho đảo-chiều.
     * Thuần (không cần Context) để unit-test được.
     *
     * Quy tắc:
     *   - vi (kể cả biến thể vùng) → [lastViSourceId] (telex/vni đã nhớ).
     *   - Alias iw↔he, bare zh→zh-CN, sr→sr-Cyrl (Serbian Cyrillic là layout
     *     duy nhất có subtype; sr-Latn chỉ đạt được qua picker).
     *   - Fold vùng: en-AU/GB/IN→en, fr-CA/CH→fr, de-CH→de, it-CH→it,
     *     nl-BE→nl, pt-PT→pt, es-419/es-US→es, ta-SG→ta (strip -xx suffix).
     *   - Match SOURCES theo sourceCode trước rồi id; không khớp → "en" an toàn.
     */
    @JvmStatic
    fun resolveTargetCodeToSourceId(targetCode: String): String {
        val raw = targetCode.trim()
        if (raw.isEmpty()) return "en"
        // Fold alias/vùng về mã gốc trước khi tra SOURCES.
        val folded = when {
            raw == LANG_AUTO -> LANG_AUTO
            raw == "iw" || raw == "he" -> "iw"      // SOURCES id là "iw"
            raw == "zh" -> "zh-CN"                  // bare zh → simplified
            raw == "sr" -> "sr-Cyrl"                // chỉ có Cyrillic trong SOURCES
            raw.startsWith("sr-") -> if (raw == "sr-Latn") "sr-Latn" else "sr-Cyrl"
            raw.startsWith("zh-") -> raw            // zh-CN / zh-TW giữ nguyên
            else -> raw.substringBefore('-').substringBefore('_')
        }
        // vi → nhớ lựa chọn telex/vni gần nhất.
        if (folded == "vi") return lastViSourceId
        // Match SOURCES theo sourceCode trước, rồi id.
        SOURCES.firstOrNull { it.sourceCode == folded }?.let { return it.id }
        SOURCES.firstOrNull { it.id == folded }?.let { return it.id }
        // Fallback: match lỏng theo phần ngôn ngữ ("fr" khớp "fr-CA" → "fr").
        val lang = folded.split('-', '_')[0]
        SOURCES.firstOrNull { it.sourceCode == lang || it.id == lang }?.let { return it.id }
        return "en"
    }

    @JvmStatic
    fun localizedLabel(context: Context): String =
        if (currentSourceId == LANG_AUTO) context.getString(R.string.translate_source_auto)
        else current().label

    /**
     * Tag ngắn để hiển thị trên label "VI ➔ XX" — vd "VI", "EN", "JA".
     * Map từ sourceCode qua [TranslateLanguages.byCode] để reuse tag table;
     * các lang chưa có trong TARGETS (zh-CN/zh-TW) tự rút từ code.
     */
    @JvmStatic
    fun sourceTag(): String =
        if (sourceLangCode() == LANG_AUTO) "AUTO"
        else TranslateLanguages.byCode(sourceLangCode()).tag
}
