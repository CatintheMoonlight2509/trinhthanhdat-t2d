package org.dslul.openboard.inputmethod.latin

import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import java.text.Normalizer

/**
 * Biến vùng chọn thành IN ĐẬM / IN NGHIÊNG khi người dùng vuốt trên phím ⌫ / dấu Chấm.
 *
 * Ba chiến lược, tự chọn theo app đang gõ (xem [modeFor]):
 *  - [Mode.MARKDOWN]: app tự render cú pháp markdown → bọc dấu, GIỮ NGUYÊN ký tự nên tiếng Việt
 *    hoàn hảo 100%. Đây là đường duy nhất không có khuyết điểm. Mỗi app một dialect riêng.
 *  - [Mode.RICH_TEXT]: app nhận Spannable qua InputConnection.commitText → StyleSpan(BOLD/ITALIC),
 *    cũng hoàn hảo 100% vì dùng font gốc của hệ thống.
 *  - [Mode.UNICODE_MATH]: app plain-text → thay ký tự sang khối Mathematical Alphanumeric.
 *    Dùng khối SANS-SERIF (không phải serif) vì hai lẽ: (1) khối sans đủ 52 chữ, khối serif italic
 *    bị khoét lỗ chữ 'h' (U+1D455 để trống, phải mượn ℎ U+210E Planck); (2) chữ nào phải fallback
 *    về font hệ thống (Roboto = sans) thì đặt cạnh 𝗮 sans hoà hơn cạnh 𝑎 serif nhiều.
 *
 * Chữ Việt có dấu: NFD tách dấu ra sau chữ nền, map CHỮ NỀN sang Math rồi ghép lại dấu tổ hợp.
 * NFD đã tự sắp canonical order (nặng U+0323 ccc=220 trước mũ U+0302 ccc=230) nên không cần
 * sắp tay. Điều này quan trọng vì base là Math (font Noto Sans Math) còn dấu là combining
 * (font Roboto) → run bị tách hai font, HarfBuzz không normalize xuyên qua chỗ tách, thứ tự
 * emit ra chính là thứ tự được vẽ.
 *
 * GIỚI HẠN không sửa được ở Mode.UNICODE_MATH: dấu neo lệch, vì glyph Math và glyph dấu ở hai
 * font khác nhau nên không có GPOS mark-attachment anchor, engine phải canh giữa theo advance
 * width một cách thô. Không API IME nào chạm tới được. Muốn dấu hoàn hảo thì phải MARKDOWN,
 * RICH_TEXT, hoặc render ảnh.
 */
object StyleEngine {

    enum class Mode { MARKDOWN, RICH_TEXT, UNICODE_MATH }

    // ---- Bảng Math sans-serif (đủ 52 chữ, không lỗ) ----
    private const val SANS_BOLD_UPPER = 0x1D5D4
    private const val SANS_BOLD_LOWER = 0x1D5EE
    private const val SANS_BOLD_DIGIT = 0x1D7EC
    private const val SANS_ITALIC_UPPER = 0x1D608
    private const val SANS_ITALIC_LOWER = 0x1D622
    // Math sans-serif italic KHÔNG có chữ số → giữ nguyên số khi in nghiêng.

    /**
     * Cú pháp markdown của từng app. Mỗi app một dialect, KHÔNG dùng chung được:
     * WhatsApp/Slack đậm là `*x*` còn Telegram/Discord `*x*` chỉ ra nghiêng.
     * Bảng này cần verify lại theo version thực tế — nó đổi theo bản cập nhật của app.
     */
    private data class Md(val bold: String, val italic: String)

    private val MARKDOWN_APPS = mapOf(
        // Telegram: **đậm** __nghiêng__
        "org.telegram.messenger" to Md("**", "__"),
        "org.telegram.messenger.web" to Md("**", "__"),
        "org.thunderdog.challegram" to Md("**", "__"),   // Telegram X
        // Discord: **đậm** *nghiêng*
        "com.discord" to Md("**", "*"),
        // WhatsApp: *đậm* _nghiêng_
        "com.whatsapp" to Md("*", "_"),
        "com.whatsapp.w4b" to Md("*", "_"),              // WhatsApp Business
        // Slack: *đậm* _nghiêng_
        "com.Slack" to Md("*", "_"),
        // GitHub: **đậm** _nghiêng_
        "com.github.android" to Md("**", "_"),
        // Facebook Messenger: hỗ trợ *đậm* _nghiêng_ trong ô soạn (fallback harmless nếu không render).
        "com.facebook.orca" to Md("*", "_"),
        // Zalo: không render markdown/rich trong tin nhắn → để UNICODE_MATH (precomposed accent fix).
        // (com.zing.zalo intentionally absent — literal ** would show as text)
    )

    /**
     * App nhận Spannable qua commitText và GIỮ format lúc gửi/lưu.
     * Chỉ whitelist app đã test tay — không có cách detect tự động nào đáng tin.
     *
     * Vì sao phải whitelist: commitText(CharSequence) parcel span qua TextUtils.writeToParcel,
     * StyleSpan là ParcelableSpan nên nó SỐNG SÓT qua IPC vào Editable của app đích. Nhưng gần
     * như mọi app chat khi bấm Gửi đều gọi getText().toString() → format bay ngay lúc đó. Chữ
     * hiện đậm lúc gõ rồi mất khi gửi thì TỆ HƠN là không làm, vì user tưởng đã thành công.
     */
    private val RICH_TEXT_APPS = setOf(
        "com.google.android.gm",              // Gmail
        "com.google.android.keep",            // Keep
        "com.google.android.apps.docs.editors.docs",
        "com.google.android.apps.docs.editors.sheets",
        "com.google.android.apps.docs.editors.slides",
        "cn.wps.moffice_eng",                  // WPS Office
        "com.microsoft.office.word",
        "com.microsoft.office.outlook",
        "notion.id"                           // Notion
    )

    @JvmStatic
    fun modeFor(pkg: String?): Mode = when {
        pkg == null -> Mode.UNICODE_MATH
        MARKDOWN_APPS.containsKey(pkg) -> Mode.MARKDOWN
        RICH_TEXT_APPS.contains(pkg) -> Mode.RICH_TEXT
        else -> Mode.UNICODE_MATH
    }

    /**
     * Trả về đoạn text đã style, sẵn sàng commit. Có thể là [SpannableString] ở Mode.RICH_TEXT
     * nên kiểu trả về là CharSequence — người gọi phải commit nguyên vẹn, ĐỪNG toString().
     */
    @JvmStatic
    fun style(text: CharSequence, pkg: String?, italic: Boolean): CharSequence {
        // Nếu vùng chọn đã mang Math chars (đã styled) thì chuẩn hoá về ASCII trước,
        // tránh nhét Math vào trong Math / markdown bọc quanh ký tự Math.
        val s = normalizeMath(text.toString())
        return when (modeFor(pkg)) {
            Mode.MARKDOWN -> {
                val md = MARKDOWN_APPS.getValue(pkg!!)
                val tag = if (italic) md.italic else md.bold
                "$tag$s$tag"
            }
            Mode.RICH_TEXT -> SpannableString(s).apply {
                val style = if (italic) Typeface.ITALIC else Typeface.BOLD
                setSpan(StyleSpan(style), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            Mode.UNICODE_MATH -> {
                // Chữ ASCII map sang Math (đậm/nghiêng thật). Chữ Việt có dấu emit PRECOMPOSED
                // (dấu đúng vị trí, font app) VÀ bọc StyleSpan lên CHỈ chữ đó — app giữ span thì
                // chữ có dấu vừa đậm/nghiêng vừa đúng dấu; app bỏ span thì vẫn đúng dấu (không đậm).
                val span = SpannableString(mapMath(s, italic))
                val style = if (italic) Typeface.ITALIC else Typeface.BOLD
                // Đánh dấu từng chữ Việt precomposed (Latin-1 Extended / bộ đậm tiếng Việt)
                // để đặt StyleSpan — Math-range chars đã là glyph đậm nên không cần span.
                val text = span.toString()
                var i = 0
                while (i < text.length) {
                    val cp = Character.codePointAt(text, i)
                    if (isPrecomposedVietnamese(cp)) {
                        span.setSpan(StyleSpan(style), i, i + Character.charCount(cp),
                                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    i += Character.charCount(cp)
                }
                span
            }
        }
    }

    @JvmStatic
    fun toBold(text: CharSequence, pkg: String?): CharSequence = style(text, pkg, italic = false)

    @JvmStatic
    fun toItalic(text: CharSequence, pkg: String?): CharSequence = style(text, pkg, italic = true)

    /**
     * Map từng ký tự nền sang Math sans-serif.
     *
     * ACCENT ALIGNMENT FIX: chữ Việt có dấu KHÔNG được tách thành "Math base + combining mark"
     * (chữ Math render bằng Noto Sans Math, dấu bằng font app → không có neo GPOS → dấu trôi
     * lệch). Thay vào đó mỗi cụm "base + marks" được đóng gói lại thành chữ tiếng Việt PRECOMPOSED
     * (NFC) — render bằng font app gốc → dấu nằm đúng vị trí tuyệt đối, chỉ là không in đậm.
     * Chữ không dấu vẫn map sang Math để giữ kiểu in đậm/nghiêng cho phần còn lại.
     *
     * Kết quả: "tiếng việt" đậm -> "𝘁𝗶ế𝗻𝗴 𝘃𝗶ệ𝘁" — dấu chuẩn, chữ thường vẫn đậm.
     */
    /** Visible for unit tests — the String-mapping half of UNICODE_MATH (span wrap is UI-only). */
    internal fun mapMath(input: String, italic: Boolean): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length * 2)
        var i = 0
        while (i < decomposed.length) {
            val cp = decomposed.codePointAt(i)
            if (isCombiningMark(cp)) {
                // Combining mark with no preceding base — pass through unchanged.
                sb.appendCodePoint(cp)
                i += Character.charCount(cp)
                continue
            }
            // Look ahead: does this base carry combining marks? If so, emit the NFC-precomposed
            // Vietnamese char (perfect accent, normal weight) instead of Math base + loose marks.
            var j = i + Character.charCount(cp)
            val hasMark = j < decomposed.length && isCombiningMark(decomposed.codePointAt(j))
            if (hasMark) {
                // Collect the whole base+marks run and recompose it via NFC so accents land right.
                val runStart = i
                var end = j
                while (end < decomposed.length && isCombiningMark(decomposed.codePointAt(end))) {
                    end += Character.charCount(decomposed.codePointAt(end))
                }
                val run = decomposed.substring(runStart, end)
                sb.append(Normalizer.normalize(run, Normalizer.Form.NFC))
                i = end
            } else {
                sb.append(mapCodePoint(cp, italic))
                i += Character.charCount(cp)
            }
        }
        return sb.toString()
    }

    /**
     * U+0300..U+036F là khối Combining Diacritical Marks — chứa mọi dấu tiếng Việt cần dùng:
     * huyền U+0300, sắc U+0301, ngã U+0303, hỏi U+0309, nặng U+0323, mũ U+0302, á U+0306,
     * và râu U+031B của ơ/ư.
     */
    private fun isCombiningMark(cp: Int): Boolean = cp in 0x0300..0x036F

    // ------------------------------------------------------------------
    // "Nhận biết" ký tự đã in đậm/nghiêng (Mathematical Alphanumeric).
    // Cho phép: chuẩn hoá vùng chọn về chữ thường trước khi định dạng lại,
    // phát hiện text đã-styled, và bỏ định dạng (unformat).
    // ------------------------------------------------------------------

    /**
     * Codepoint này có phải chữ/số Mathematical Alphanumeric (đậm/nghiêng/đôi/đơn...) không.
     * Bao phủ cả bốn khối: bold/italic serif & sans, script, fraktur, double-struck, mono, digits.
     */
    @JvmStatic
    fun isMathAlpha(cp: Int): Boolean = cp in 0x1D400..0x1D7FF

    /**
     * Chuẩn hoá một chuỗi: mọi ký tự Mathematical Alphanumeric → chữ/số ASCII tương ứng.
     * Dùng để gỡ format trước khi áp style mới (tránh lồng Math trong Math) và để "bỏ đậm/nghiêng".
     * Ký tự thường, precomposed Việt, combining marks, dấu câu → giữ nguyên.
     */
    @JvmStatic
    fun normalizeMath(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val cp = input.codePointAt(i)
            val ascii = mathToAscii(cp)
            if (ascii != null) sb.append(ascii) else sb.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return sb.toString()
    }

    /** Text này có chứa ký tự Math (đã styled) không. */
    @JvmStatic
    fun containsMath(input: CharSequence): Boolean {
        var i = 0
        val s = input.toString()
        while (i < s.length) {
            val cp = Character.codePointAt(s, i)
            if (isMathAlpha(cp)) return true
            i += Character.charCount(cp)
        }
        return false
    }

    /** Map một codepoint Math về ASCII; null nếu không phải Math hoặc không có tương đương. */
    private fun mathToAscii(cp: Int): String? {
        if (!isMathAlpha(cp)) return null
        // Các khối ASCII-letter/digit của Math alphanumeric, theo thứ tự đặt trong Unicode.
        // Mỗi dải 26 (hoa) / 26 (thường) / 10 (số). Một vài chữ bị "khoét" (đã có sẵn ở
        // Letterlike Symbols như ℎ, ℬ...) — những chữ đó không nằm trong dải liền nên cp
        // tính ra vẫn map đúng theo offset.
        data class R(val start: Int, val base: Char)   // base = 'A' | 'a' | '0'
        val ranges = arrayOf(
            // Serif: bold, italic, bold-italic
            R(0x1D400, 'A'), R(0x1D41A, 'a'),
            R(0x1D434, 'A'), R(0x1D44E, 'a'),
            R(0x1D468, 'A'), R(0x1D482, 'a'),
            // Sans: regular, bold, italic, bold-italic
            R(0x1D5A0, 'A'), R(0x1D5BA, 'a'),
            R(0x1D5D4, 'A'), R(0x1D5EE, 'a'),
            R(0x1D608, 'A'), R(0x1D622, 'a'),
            R(0x1D63C, 'A'), R(0x1D656, 'a'),
            // Script, bold script, fraktur, double-struck, bold fraktur, mono
            R(0x1D49C, 'A'), R(0x1D4B6, 'a'),
            R(0x1D4D0, 'A'), R(0x1D4EA, 'a'),
            R(0x1D504, 'A'), R(0x1D51E, 'a'),
            R(0x1D538, 'A'), R(0x1D552, 'a'),
            R(0x1D56C, 'A'), R(0x1D586, 'a'),
            R(0x1D670, 'A'), R(0x1D68A, 'a'),
            // Digits: bold, double-struck, sans, sans-bold, mono
            R(0x1D7CE, '0'), R(0x1D7D8, '0'),
            R(0x1D7E2, '0'), R(0x1D7EC, '0'), R(0x1D7F6, '0')
        )
        for (r in ranges) {
            val off = cp - r.start
            if (off in 0..25 && r.base != '0') return (r.base + off).toString()
            if (off in 0..9 && r.base == '0') return ('0' + off).toString()
        }
        return null
    }

    // ------------------------------------------------------------------
    // Clipboard / HTML path — cho phép đưa rich-text vào field như "paste từ Word".
    // ------------------------------------------------------------------

    /**
     * Sinh HTML tối thiểu cho text đã style (để đặt vào ClipData làm text/html).
     * `styled` là CharSequence thường do [style] trả về: ở UNICODE_MATH nó mang
     * StyleSpan + Math chars, ở RICH_TEXT mang StyleSpan, MARKDOWN là string có dấu bọc.
     * Ta đọc span để biết đoạn nào đậm/nghiêng; Math chars suy ra đậm/nghiêng theo dải.
     * Ký tự HTML-unsafe được escape.
     */
    @JvmStatic
    fun toHtml(styled: CharSequence): String {
        // Chuẩn hoá Math → ASCII để HTML chỉ chứa chữ thường + <b>/<i>, app đích tự render.
        val plain = normalizeMath(styled.toString())
        val sp = styled as? android.text.Spanned

        // Thu thập khoảng bold/italic: từ StyleSpan và từ dải Math (sans bold/italic).
        val bold = BooleanArray(plain.length)
        val ital = BooleanArray(plain.length)
        if (sp != null) {
            for (s in sp.getSpans(0, sp.length, StyleSpan::class.java)) {
                val a = sp.getSpanStart(s).coerceIn(0, sp.length)
                val b = sp.getSpanEnd(s).coerceIn(0, sp.length)
                val on = s.style == Typeface.BOLD || s.style == Typeface.BOLD_ITALIC
                val it = s.style == Typeface.ITALIC || s.style == Typeface.BOLD_ITALIC
                for (k in a until b) {
                    if (on) bold[k] = true
                    if (it) ital[k] = true
                }
            }
        }
        // Math-derived style: quét TRÊN plain (đã normalize về ASCII) không còn Math nữa,
        // nên không cần map lại — cờ Math chỉ còn ý nghĩa trên chuỗi gốc. Đánh theo src nhưng
        // khớp index bằng cách đếm char plain (Math cp → 1 char plain, non-math → giữ nguyên).
        run {
            var pi = 0   // con trỏ char trong plain
            var i = 0    // con trỏ char trong src
            val src = styled.toString()
            while (i < src.length && pi < plain.length) {
                val cp = src.codePointAt(i)
                val isMath = isMathAlpha(cp)
                if (isMath) {
                    if (isBoldMath(cp)) bold[pi] = true
                    if (isItalicMath(cp)) ital[pi] = true
                    pi += 1                       // 1 Math cp -> 1 ASCII char
                } else {
                    // non-math giữ nguyên số char (kể cả surrogate pair)
                    pi += Character.charCount(cp)
                }
                i += Character.charCount(cp)
            }
        }

        // Build HTML với thẻ lồng đúng. Ta emit run-length trên bộ cờ (bold,ital).
        val sb = StringBuilder(plain.length + 16)
        var curB = false
        var curI = false
        fun closeTags() {
            if (curI) { sb.append("</i>"); curI = false }
            if (curB) { sb.append("</b>"); curB = false }
        }
        fun openTags(b: Boolean, it: Boolean) {
            if (b) { sb.append("<b>"); curB = true }
            if (it) { sb.append("<i>"); curI = true }
        }
        var idx = 0
        while (idx < plain.length) {
            val b = bold[idx]
            val it = ital[idx]
            if (b != curB || it != curI) {
                closeTags()
                openTags(b, it)
            }
            when (val c = plain[idx]) {
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '&' -> sb.append("&amp;")
                '"' -> sb.append("&quot;")
                else -> sb.append(c)
            }
            idx++
        }
        closeTags()
        return sb.toString()
    }

    private fun isBoldMath(cp: Int): Boolean =
        cp in 0x1D400..0x1D433 ||   // serif bold
        cp in 0x1D468..0x1D49B ||   // serif bold-italic
        cp in 0x1D5D4..0x1D607 ||   // sans bold
        cp in 0x1D63C..0x1D66F ||   // sans bold-italic
        cp in 0x1D7CE..0x1D7D7      // digits bold

    private fun isItalicMath(cp: Int): Boolean =
        cp in 0x1D434..0x1D467 ||   // serif italic
        cp in 0x1D468..0x1D49B ||   // serif bold-italic
        cp in 0x1D608..0x1D63B ||   // sans italic
        cp in 0x1D63C..0x1D66F      // sans bold-italic

    /**
     * Chữ tiếng Việt PRECOMPOSED (Latin-1 Supplement + Latin Extended-A/B + Vietnamese block).
     * Bao phủ: à-ỹ (U+00E0..U+00FD), Ă-ữ (U+0102..U+01B0), Ạ-ỹ (U+1EA0..U+1EF9), Đ/đ (U+0110/111),
     * và các chữ hoa tương ứng. Đây là các chữ có dấu nguyên bản — cần StyleSpan để đậm/nghiêng
     * trên app giữ span (Math không có biến thể có dấu nên đây là cách duy nhất đậm được chúng).
     */
    private fun isPrecomposedVietnamese(cp: Int): Boolean =
        cp in 0x00C0..0x00FF ||   // À-ÿ (À,Á,Â,Ã,È,É,Ê,Ì,Í,Ò,Ó,Ô,Õ,Ù,Ú,Ý,à,á,â,ã,è,é,ê,ì,í,ò,ó,ô,õ,ù,ú,ý,ÿ)
        cp in 0x0102..0x01B0 ||   // Ă-ữ (Ă,ă,Đ,đ,Ĩ,ĩ,Ũ,ũ,Ơ,ơ,Ư,ư)
        cp in 0x1EA0..0x1EF9      // Ạ-ỹ (toàn bộ dấu tiếng Việt tổ hợp sẵn)

    private fun mapCodePoint(cp: Int, italic: Boolean): String {
        if (cp > 0xFFFF) return String(Character.toChars(cp))
        val c = cp.toChar()
        return when {
            c in 'A'..'Z' -> {
                val base = if (italic) SANS_ITALIC_UPPER else SANS_BOLD_UPPER
                String(Character.toChars(base + (c - 'A')))
            }
            c in 'a'..'z' -> {
                val base = if (italic) SANS_ITALIC_LOWER else SANS_BOLD_LOWER
                String(Character.toChars(base + (c - 'a')))
            }
            c in '0'..'9' ->
                if (italic) c.toString()     // sans italic không có chữ số
                else String(Character.toChars(SANS_BOLD_DIGIT + (c - '0')))
            // 'đ'/'Đ' là chữ tiếng Việt đặc biệt (dấu gạch tích hợp, không tách NFD được).
            // Giữ nguyên chữ gốc để gạch ngang không bị lệch font — nhất quán với nguyên tắc
            // "chữ có dấu giữ precomposed" ở mapMath. Chỉ chữ KHÔNG dấu mới map sang Math.
            c == 'đ' || c == 'Đ' -> c.toString()
            else -> c.toString()   // dấu câu, khoảng trắng, ký tự khác... giữ nguyên
        }
    }
}
