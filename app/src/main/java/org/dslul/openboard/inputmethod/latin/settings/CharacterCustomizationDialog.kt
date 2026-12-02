/*
 * Copyright (C) 2025 T2D Team
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.dslul.openboard.inputmethod.latin.settings

import android.app.Dialog
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.dslul.openboard.inputmethod.latin.GhostEngine
import org.dslul.openboard.inputmethod.latin.R

/**
 * Cá nhân hóa ký tự (Premium): mỗi chữ gốc A-Z + Đ có hai dãy biến thể riêng,
 * một cho dạng IN HOA và một cho dạng in thường. Danh sách biến thể do người dùng
 * tự tuyển chọn — KHÔNG tự ý thêm ký tự ngoài danh sách này.
 *
 * Mỗi biến thể mang theo tên định danh Unicode; ấn giữ vào ô biến thể sẽ hiện tên
 * để biết ký tự "làm từ gì".
 *
 * Lựa chọn lưu vào SharedPreferences rồi nạp vào [GhostEngine] để áp dụng khi gõ
 * (chỉ có tác dụng khi Funny Mode đang bật).
 *
 * Biến thể lưu dạng String vì một số ký tự nằm ngoài BMP (surrogate pair).
 */
object CharacterCustomizationDialog {

    private const val PREFS_NAME = "character_customization"
    private const val KEY_UPPER = "upper_"
    private const val KEY_LOWER = "lower_"
    private const val KEY_PRESET = "preset"
    private const val PRESET_DEFAULT_1 = "default_1"
    private const val PRESET_DEFAULT_2 = "default_2"

    // Mặc định 2 giữ nguyên bản đồ IN HOA của GhostEngine và thay ASCII thường bằng small caps.
    // q tạm dùng U+1A3E TAI THAM LETTER MA; x -> x là entry chủ ý để chặn x -> Cyrillic х.
    private val DEFAULT_2_LOWERCASE = mapOf(
        'a' to "ᴀ", 'b' to "ʙ", 'c' to "ᴄ", 'd' to "ᴅ", 'e' to "ᴇ",
        'f' to "ꜰ", 'g' to "ɢ", 'h' to "ʜ", 'i' to "ɪ", 'j' to "ᴊ",
        'k' to "ᴋ", 'l' to "ʟ", 'm' to "ᴍ", 'n' to "ɴ", 'o' to "ᴏ",
        'p' to "ᴘ", 'q' to "ᨾ", 'r' to "ʀ", 's' to "ꜱ", 't' to "ᴛ",
        'u' to "ᴜ", 'v' to "ᴠ", 'w' to "ᴡ", 'x' to "x", 'y' to "ʏ",
        'z' to "ᴢ"
    )

    private val DEFAULT_2_UPPERCASE = mapOf(
        'E' to "Ԑ"
    )

    /** Một biến thể: ký tự thật + tên định danh Unicode. */
    private class V(val s: String, val name: String)

    /** Một chữ gốc với hai dãy biến thể: dạng hoa và dạng thường. */
    private class LetterSpec(
        val upper: Char,
        val lower: Char,
        val upperVariants: List<V>,
        val lowerVariants: List<V>,
        val defaultUpper: String? = null,
        val defaultLower: String? = null
    )

    private val LETTERS: List<LetterSpec> = listOf(
        LetterSpec('A', 'a', listOf(
            V("Α", "GREEK CAPITAL LETTER ALPHA"),
            V("ᗅ", "CANADIAN SYLLABICS CARRIER GHO"),
            V("Λ", "GREEK CAPITAL LETTER LAMDA"),
            V("ᗋ", "CANADIAN SYLLABICS CARRIER RO"),
            V("Ꭿ", "CHEROKEE LETTER HI"),
            V("ᗩ", "CANADIAN SYLLABICS CARRIER PO"),
            V("₳", "AUSTRAL SIGN")
        ), listOf(
            V("а", "CYRILLIC SMALL LETTER A"),
            V("ɑ", "LATIN SMALL LETTER ALPHA"),
            V("𝔞", "MATHEMATICAL FRAKTUR SMALL A"),
            V("ᥑ", "TAI LE LETTER XA"),
            V("⩜", "LOGICAL AND WITH HORIZONTAL DASH")
        ), defaultUpper = "Α", defaultLower = "а"),
        LetterSpec('B', 'b', listOf(
            V("Β", "GREEK CAPITAL LETTER BETA"),
            V("В", "CYRILLIC CAPITAL LETTER VE"),
            V("₿", "BITCOIN SIGN"),
            V("β", "GREEK SMALL LETTER BETA"),
            V("Ᏸ", "CHEROKEE LETTER YE"),
            V("ᗷ", "CANADIAN SYLLABICS CARRIER KHE"),
            V("ദ", "MALAYALAM LETTER DA"),
            V("ß", "LATIN SMALL LETTER SHARP S")
        ), listOf(
            V("ხ", "GEORGIAN LETTER XAN"),
            V("ᏸ", "CHEROKEE SMALL LETTER YE"),
            V("ᑲ", "CANADIAN SYLLABICS KA"),
            V("Ь", "CYRILLIC CAPITAL LETTER SOFT SIGN"),
            V("ь", "CYRILLIC SMALL LETTER SOFT SIGN"),
            V("в", "CYRILLIC SMALL LETTER VE"),
            V("ⲃ", "COPTIC SMALL LETTER VIDA"),
            V("ᏼ", "CHEROKEE SMALL LETTER YV")
        ), defaultUpper = "β", defaultLower = "ხ"),
        LetterSpec('C', 'c', listOf(
            V("Ϲ", "GREEK CAPITAL LUNATE SIGMA SYMBOL"),
            V("С", "CYRILLIC CAPITAL LETTER ES"),
            V("Ⅽ", "ROMAN NUMERAL ONE HUNDRED"),
            V("Ҫ", "CYRILLIC CAPITAL LETTER ES WITH DESCENDER")
        ), listOf(
            V("ϲ", "GREEK LUNATE SIGMA SYMBOL"),
            V("с", "CYRILLIC SMALL LETTER ES"),
            V("ᥴ", "TAI LE LETTER TONE-6"),
            V("ⅽ", "SMALL ROMAN NUMERAL ONE HUNDRED")
        ), defaultUpper = "С", defaultLower = "с"),
        LetterSpec('D', 'd', listOf(
            V("D", "LATIN CAPITAL LETTER D"),
            V("ᗪ", "CANADIAN SYLLABICS CARRIER PE"),
            V("ᗞ", "CANADIAN SYLLABICS CARRIER THE")
        ), listOf(
            V("Ԁ", "CYRILLIC CAPITAL LETTER KOMI DE"),
            V("ԁ", "CYRILLIC SMALL LETTER KOMI DE"),
            V("ᑯ", "CANADIAN SYLLABICS KO"),
            V("𐓰", "OSAGE SMALL LETTER TA"),
            V("ძ", "GEORGIAN LETTER JIL"),
            V("ժ", "ARMENIAN SMALL LETTER ZHE")
        ), defaultUpper = "D", defaultLower = "Ԁ"),
        LetterSpec('Đ', 'đ', listOf(
            V("Ɖ", "LATIN CAPITAL LETTER AFRICAN D")
        ), listOf(
            V("ᵭ", "LATIN SMALL LETTER D WITH MIDDLE TILDE"),
            V("₫", "DONG SIGN"),
            V("ƌ", "LATIN SMALL LETTER D WITH TOPBAR"),
            V("𐓱", "OSAGE SMALL LETTER EHTA"),
            V("ᴆ", "LATIN LETTER SMALL CAPITAL ETH"),
            V("Ꮷ", "CHEROKEE LETTER TSU"),
            V("ð", "LATIN SMALL LETTER ETH")
        )),
        LetterSpec('E', 'e', listOf(
            V("Ԑ", "CYRILLIC CAPITAL LETTER REVERSED ZE"),
            V("Ε", "GREEK CAPITAL LETTER EPSILON"),
            V("€", "EURO SIGN"),
            V("Ҽ", "CYRILLIC CAPITAL LETTER ABKHASIAN CHE"),
            V("Ꮛ", "CHEROKEE LETTER QUV")
        ), listOf(
            V("ϵ", "GREEK LUNATE EPSILON SYMBOL"),
            V("ᥱ", "TAI LE LETTER TONE-3"),
            V("ᧉ", "NEW TAI LUE TONE MARK-2"),
            V("ԑ", "CYRILLIC SMALL LETTER REVERSED ZE"),
            V("ε", "GREEK SMALL LETTER EPSILON"),
            V("є", "CYRILLIC SMALL LETTER UKRAINIAN IE")
        ), defaultUpper = "Ԑ", defaultLower = "ϵ"),
        LetterSpec('F', 'f', listOf(
            V("Ϝ", "GREEK LETTER DIGAMMA"),
            V("Ғ", "CYRILLIC CAPITAL LETTER GHE WITH STROKE"),
            V("ᖴ", "CANADIAN SYLLABICS BLACKFOOT WE"),
            V("Բ", "ARMENIAN CAPITAL LETTER BEN")
        ), listOf(
            V("𑫚", "PAU CIN HAU LETTER UA"),
            V("ϝ", "GREEK SMALL LETTER DIGAMMA"),
            V("ғ", "CYRILLIC SMALL LETTER GHE WITH STROKE")
        ), defaultUpper = "Ғ", defaultLower = "ғ"),
        LetterSpec('G', 'g', listOf(
            V("Ԍ", "CYRILLIC CAPITAL LETTER KOMI SJE"),
            V("Ⴚ", "GEORGIAN CAPITAL LETTER CAN"),
            V("Ᏽ", "CHEROKEE LETTER MV"),
            V("Ꮐ", "CHEROKEE LETTER NAH"),
            V("₲", "GUARANI SIGN")
        ), listOf(
            V("ԍ", "CYRILLIC SMALL LETTER KOMI SJE"),
            V("ց", "ARMENIAN SMALL LETTER CO"),
            V("𝔤", "MATHEMATICAL FRAKTUR SMALL G"),
            V("ᏽ", "CHEROKEE SMALL LETTER MV")
        ), defaultUpper = "Ԍ", defaultLower = "ԍ"),
        LetterSpec('H', 'h', listOf(
            V("Η", "GREEK CAPITAL LETTER ETA"),
            V("Н", "CYRILLIC CAPITAL LETTER EN"),
            V("Ң", "CYRILLIC CAPITAL LETTER EN WITH DESCENDER"),
            V("Ҥ", "CYRILLIC CAPITAL LIGATURE EN GHE"),
            V("ዘ", "ETHIOPIC SYLLABLE ZA")
        ), listOf(
            V("н", "CYRILLIC SMALL LETTER EN"),
            V("ң", "CYRILLIC SMALL LETTER EN WITH DESCENDER"),
            V("ҥ", "CYRILLIC SMALL LIGATURE EN GHE"),
            V("ⲏ", "COPTIC SMALL LETTER HATE"),
            V("Ꮒ", "CHEROKEE LETTER NI"),
            V("ዞ", "ETHIOPIC SYLLABLE ZO"),
            V("ի", "ARMENIAN SMALL LETTER INI")
        ), defaultUpper = "Ң", defaultLower = "н"),
        LetterSpec('I', 'i', listOf(
            V("Ι", "GREEK CAPITAL LETTER IOTA"),
            V("Ⲓ", "COPTIC CAPITAL LETTER IAUDA"),
            V("l", "LATIN SMALL LETTER L")
        ), listOf(
            V("Ꭵ", "CHEROKEE LETTER V"),
            V("ι", "GREEK SMALL LETTER IOTA"),
            V("ɩ", "LATIN SMALL LETTER IOTA"),
            V("ї", "CYRILLIC SMALL LETTER YI"),
            V("і", "CYRILLIC SMALL LETTER BYELORUSSIAN-UKRAINIAN I"),
            V("ⲓ", "COPTIC SMALL LETTER IAUDA"),
            V("𝜄", "MATHEMATICAL ITALIC SMALL IOTA"),
            V("เ", "THAI CHARACTER SARA E")
        ), defaultUpper = "l", defaultLower = "Ꭵ"),
        LetterSpec('J', 'j', listOf(
            V("Ј", "CYRILLIC CAPITAL LETTER JE"),
            V("յ", "ARMENIAN SMALL LETTER YI"),
            V("Ϳ", "GREEK CAPITAL LETTER YOT"),
            V("Ꭻ", "CHEROKEE LETTER GU")
        ), listOf(
            V("ϳ", "GREEK LETTER YOT"),
            V("ј", "CYRILLIC SMALL LETTER JE"),
            V("յ", "ARMENIAN SMALL LETTER YI")
        ), defaultUpper = "Ꭻ", defaultLower = "ј"),
        LetterSpec('K', 'k', listOf(
            V("Κ", "GREEK CAPITAL LETTER KAPPA"),
            V("Қ", "CYRILLIC CAPITAL LETTER KA WITH DESCENDER"),
            V("₭", "KIP SIGN"),
            V("Ⲕ", "COPTIC CAPITAL LETTER KAPA"),
            V("Ꮶ", "CHEROKEE LETTER TSO")
        ), listOf(
            V("к", "CYRILLIC SMALL LETTER KA"),
            V("ⲕ", "COPTIC SMALL LETTER KAPA"),
            V("κ", "GREEK SMALL LETTER KAPPA"),
            V("қ", "CYRILLIC SMALL LETTER KA WITH DESCENDER")
        ), defaultUpper = "₭", defaultLower = "к"),
        LetterSpec('L', 'l', listOf(
            V("ᒪ", "CANADIAN SYLLABICS MA"),
            V("Ꮮ", "CHEROKEE LETTER TLE"),
            V("ᥨ", "TAI LE LETTER OO"),
            V("Լ", "ARMENIAN CAPITAL LETTER LIWN"),
            V("Ⅼ", "ROMAN NUMERAL FIFTY"),
            V("ட", "TAMIL LETTER TTA")
        ), listOf(
            V("ℓ", "SCRIPT SMALL L"),
            V("ւ", "ARMENIAN SMALL LETTER YIWN"),
            V("𝔩", "MATHEMATICAL FRAKTUR SMALL L"),
            V("ⅼ", "SMALL ROMAN NUMERAL FIFTY"),
            V("І", "CYRILLIC CAPITAL LETTER BYELORUSSIAN-UKRAINIAN I")
        ), defaultUpper = "Լ", defaultLower = "ℓ"),
        LetterSpec('M', 'm', listOf(
            V("Μ", "GREEK CAPITAL LETTER MU"),
            V("Ϻ", "GREEK CAPITAL LETTER SAN"),
            V("Ⲙ", "COPTIC CAPITAL LETTER MI"),
            V("ᙏ", "CANADIAN SYLLABICS CARRIER SO"),
            V("៣", "KHMER DIGIT THREE")
        ), listOf(
            V("ϻ", "GREEK SMALL LETTER SAN"),
            V("ʍ", "LATIN SMALL LETTER TURNED W"),
            V("ⲙ", "COPTIC SMALL LETTER MI"),
            V("ꪔ", "TAI VIET LETTER LOW TO"),
            V("៣", "KHMER DIGIT THREE")
        ), defaultUpper = "Ϻ", defaultLower = "ϻ"),
        LetterSpec('N', 'n', listOf(
            V("Ν", "GREEK CAPITAL LETTER NU"),
            V("Ͷ", "GREEK CAPITAL LETTER PAMPHYLIAN DIGAMMA"),
            V("𑪾", "CANADIAN SYLLABICS SPO"),
            V("Ⲛ", "COPTIC CAPITAL LETTER NI")
        ), listOf(
            V("ⲛ", "COPTIC SMALL LETTER NI"),
            V("ͷ", "GREEK SMALL LETTER PAMPHYLIAN DIGAMMA"),
            V("ո", "ARMENIAN SMALL LETTER VO"),
            V("η", "GREEK SMALL LETTER ETA"),
            V("ռ", "ARMENIAN SMALL LETTER RA"),
            V("ⴖ", "GEORGIAN SMALL LETTER GHAN"),
            V("ᥒ", "TAI LE LETTER NGA"),
            V("ท", "THAI CHARACTER THO THAHAN"),
            V("ຖ", "LAO LETTER THO SUNG"),
            V("ກ", "LAO LETTER KO"),
            V("ր", "ARMENIAN SMALL LETTER REH")
        ), defaultUpper = "Ν", defaultLower = "ⴖ"),
        LetterSpec('O', 'o', listOf(
            V("ϴ", "GREEK CAPITAL THETA SYMBOL"),
            V("Ο", "GREEK CAPITAL LETTER OMICRON"),
            V("Օ", "ARMENIAN CAPITAL LETTER OH"),
            V("θ", "GREEK SMALL LETTER THETA"),
            V("Ѻ", "CYRILLIC CAPITAL LETTER ROUND OMEGA")
        ), listOf(
            V("ο", "GREEK SMALL LETTER OMICRON"),
            V("օ", "ARMENIAN SMALL LETTER OH"),
            V("σ", "GREEK SMALL LETTER SIGMA"),
            V("ᦞ", "NEW TAI LUE LETTER LOW VA"),
            V("ѻ", "CYRILLIC SMALL LETTER ROUND OMEGA"),
            V("໐", "LAO DIGIT ZERO")
        ), defaultUpper = "Ο", defaultLower = "ο"),
        LetterSpec('P', 'p', listOf(
            V("Ρ", "GREEK CAPITAL LETTER RHO"),
            V("Р", "CYRILLIC CAPITAL LETTER ER"),
            V("ᑭ", "CANADIAN SYLLABICS KI"),
            V("Ҏ", "CYRILLIC CAPITAL LETTER ER WITH TICK")
        ), listOf(
            V("𝜌", "MATHEMATICAL ITALIC SMALL RHO"),
            V("ҏ", "CYRILLIC SMALL LETTER ER WITH TICK"),
            V("ρ", "GREEK SMALL LETTER RHO"),
            V("ᑭ", "CANADIAN SYLLABICS KI"),
            V("թ", "ARMENIAN SMALL LETTER TO")
        ), defaultUpper = "Р", defaultLower = "ρ"),
        LetterSpec('Q', 'q', listOf(
            V("Ԛ", "CYRILLIC CAPITAL LETTER QA"),
            V("ⵕ", "TIFINAGH LETTER YARR")
        ), listOf(
            V("ᤚ", "LIMBU LETTER SSA"),
            V("ᨾ", "TAI THAM LETTER MA"),
            V("ᑫ", "CANADIAN SYLLABICS KE"),
            V("ԛ", "CYRILLIC SMALL LETTER QA"),
            V("գ", "ARMENIAN SMALL LETTER GIM")
        ), defaultUpper = "Ԛ", defaultLower = "ԛ"),
        LetterSpec('R', 'r', listOf(
            V("Я", "CYRILLIC CAPITAL LETTER YA"),
            V("R", "LATIN CAPITAL LETTER R"),
            V("Ʀ", "LATIN LETTER YR"),
            V("Ꮢ", "CHEROKEE LETTER SV"),
            V("ᖇ", "CANADIAN SYLLABICS TLHI"),
            V("Ꭱ", "CHEROKEE LETTER E")
        ), listOf(
            V("я", "CYRILLIC SMALL LETTER YA"),
            V("ʀ", "LATIN LETTER SMALL CAPITAL R"),
            V("г", "CYRILLIC SMALL LETTER GHE")
        ), defaultUpper = "Ʀ", defaultLower = "я"),
        LetterSpec('S', 's', listOf(
            V("Ѕ", "CYRILLIC CAPITAL LETTER DZE"),
            V("Տ", "ARMENIAN CAPITAL LETTER TIWN"),
            V("ჽ", "GEORGIAN LETTER AEN"),
            V("Ꮪ", "CHEROKEE LETTER DU"),
            V("ട", "MALAYALAM LETTER TTA"),
            V("$", "DOLLAR SIGN")
        ), listOf(
            V("ѕ", "CYRILLIC SMALL LETTER DZE"),
            V("᥉", "LIMBU DIGIT THREE"),
            V("ട", "MALAYALAM LETTER TTA"),
            V("ຣ", "LAO LETTER LO LING"),
            V("ຮ", "LAO LETTER HO SUNG")
        ), defaultUpper = "Տ", defaultLower = "ѕ"),
        LetterSpec('T', 't', listOf(
            V("Ͳ", "GREEK CAPITAL LETTER ARCHAIC SAMPI"),
            V("Т", "CYRILLIC CAPITAL LETTER TE"),
            V("Τ", "GREEK CAPITAL LETTER TAU"),
            V("Ꭲ", "CHEROKEE LETTER I"),
            V("₸", "TENGE SIGN"),
            V("Ҭ", "CYRILLIC CAPITAL LETTER TE WITH DESCENDER")
        ), listOf(
            V("τ", "GREEK SMALL LETTER TAU"),
            V("ϯ", "COPTIC SMALL LETTER DEI"),
            V("ꚍ", "CYRILLIC SMALL LETTER TWE"),
            V("ҭ", "CYRILLIC SMALL LETTER TE WITH DESCENDER")
        ), defaultUpper = "Ͳ", defaultLower = "τ"),
        LetterSpec('U', 'u', listOf(
            V("Ա", "ARMENIAN CAPITAL LETTER AYB"),
            V("Ս", "ARMENIAN CAPITAL LETTER SEH"),
            V("ᥩ", "TAI LE LETTER O"),
            V("ᙀ", "CANADIAN SYLLABICS CARRIER ZU"),
            V("𝈈", "GREEK VOCAL NOTATION SYMBOL-9")
        ), listOf(
            V("υ", "GREEK SMALL LETTER UPSILON"),
            V("ᥙ", "TAI LE LETTER PA"),
            V("ս", "ARMENIAN SMALL LETTER SEH"),
            V("ບ", "LAO LETTER BO")
        ), defaultUpper = "Ս", defaultLower = "υ"),
        LetterSpec('V', 'v', listOf(
            V("Ѵ", "CYRILLIC CAPITAL LETTER IZHITSA"),
            V("𝈍", "GREEK VOCAL NOTATION SYMBOL-14"),
            V("Ꮴ", "CHEROKEE LETTER TSE")
        ), listOf(
            V("ν", "GREEK SMALL LETTER NU"),
            V("𝜈", "MATHEMATICAL ITALIC SMALL NU"),
            V("ѵ", "CYRILLIC SMALL LETTER IZHITSA"),
            V("᥎", "LIMBU DIGIT EIGHT"),
            V("ꪚ", "TAI VIET LETTER LOW BO")
        ), defaultUpper = "Ѵ", defaultLower = "ѵ"),
        LetterSpec('W', 'w', listOf(
            V("Ԝ", "CYRILLIC CAPITAL LETTER WE"),
            V("ᗯ", "CANADIAN SYLLABICS CARRIER GU"),
            V("Ꮃ", "CHEROKEE LETTER LA"),
            V("Ꮤ", "CHEROKEE LETTER TA"),
            V("ᙎ", "CANADIAN SYLLABICS CARRIER SU")
        ), listOf(
            V("ꪝ", "TAI VIET LETTER HIGH PO"),
            V("ԝ", "CYRILLIC SMALL LETTER WE"),
            V("ѡ", "CYRILLIC SMALL LETTER OMEGA"),
            V("ω", "GREEK SMALL LETTER OMEGA"),
            V("ധ", "MALAYALAM LETTER DHA"),
            V("𝈢", "GREEK INSTRUMENTAL NOTATION SYMBOL-8"),
            V("ພ", "LAO LETTER PHO SUNG")
        ), defaultUpper = "Ԝ", defaultLower = "ω"),
        LetterSpec('X', 'x', listOf(
            V("Χ", "GREEK CAPITAL LETTER CHI"),
            V("Х", "CYRILLIC CAPITAL LETTER HA"),
            V("Ӽ", "CYRILLIC CAPITAL LETTER HA WITH HOOK"),
            V("Ⲭ", "COPTIC CAPITAL LETTER KHI"),
            V("ⵋ", "TIFINAGH LETTER AHAGGAR YAZH"),
            V("χ", "GREEK SMALL LETTER CHI")
        ), listOf(
            V("х", "CYRILLIC SMALL LETTER HA"),
            V("ӽ", "CYRILLIC SMALL LETTER HA WITH HOOK"),
            V("᥊", "LIMBU DIGIT FOUR"),
            V("ⲭ", "COPTIC SMALL LETTER KHI"),
            V("ꪎ", "TAI VIET LETTER LOW SO"),
            V("ӿ", "CYRILLIC SMALL LETTER HA WITH STROKE")
        ), defaultUpper = "Х", defaultLower = "х"),
        LetterSpec('Y', 'y', listOf(
            V("Υ", "GREEK CAPITAL LETTER UPSILON"),
            V("У", "CYRILLIC CAPITAL LETTER U"),
            V("ϒ", "GREEK UPSILON WITH HOOK SYMBOL"),
            V("Ⲩ", "COPTIC CAPITAL LETTER UA"),
            V("ⲩ", "COPTIC SMALL LETTER UA")
        ), listOf(
            V("γ", "GREEK SMALL LETTER GAMMA"),
            V("у", "CYRILLIC SMALL LETTER U"),
            V("ყ", "GEORGIAN LETTER QAR"),
            V("ⴘ", "GEORGIAN SMALL LETTER SHIN")
        ), defaultUpper = "ϒ", defaultLower = "γ"),
        LetterSpec('Z', 'z', listOf(
            V("Ζ", "GREEK CAPITAL LETTER ZETA"),
            V("Ⴭ", "GEORGIAN CAPITAL LETTER AEN"),
            V("𝛧", "MATHEMATICAL ITALIC CAPITAL ZETA"),
            V("𑪽", "CANADIAN SYLLABICS SPI")
        ), listOf(
            V("ⲍ", "COPTIC SMALL LETTER ZATA"),
            V("ⴭ", "GEORGIAN SMALL LETTER AEN"),
            V("ᤏ", "LIMBU LETTER NA"),
            V("ƶ", "LATIN SMALL LETTER Z WITH STROKE")
        ), defaultUpper = "Ζ", defaultLower = "ƶ")
    )

    /**
     * Chữ số có map trong GhostEngine nhưng KHÔNG liệt kê trong dialog — user chỉ
     * tuyển biến thể cho chữ cái, không đụng số. Vẫn override vào engine để map
     * digit này thắng digitMap built-in của GhostEngine.
     */
    private val DIGIT_OVERRIDES = mapOf(
        '0' to "០",  // KHMER DIGIT ZERO
        '2' to "շ"   // ARMENIAN SMALL LETTER SHA
    )

    private fun keyFor(letter: Char, upper: Boolean) =
        (if (upper) KEY_UPPER else KEY_LOWER) + letter

    /**
     * Font của máy có vẽ được ký tự này không. Android KHÔNG bảo đảm phủ hết Unicode:
     * Roboto chỉ chắc chắn có Latin/Hy Lạp/Kirin, còn Lào, Khmer, Malayalam, Cherokee,
     * Canadian Syllabics, Tai Le/Tai Viet, Limbu, ký hiệu toán học... đều nằm ở font Noto
     * rời mà nhiều hãng cắt bớt khỏi ROM để tiết kiệm dung lượng. Thiếu font thì người
     * dùng thấy ô vuông ▯ (tofu) chứ không thấy ký tự.
     *
     * [Paint.hasGlyph] (API 23+) hỏi thẳng font trên MÁY ĐANG CHẠY nên trả lời chính xác
     * hơn mọi phỏng đoán. Máy API 21-22 không có API này → cho hiện hết (giữ hành vi cũ).
     */
    private val glyphCache = HashMap<String, Boolean>()

    private fun canRender(s: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        return glyphCache.getOrPut(s) { glyphPaint.hasGlyph(s) }
    }

    private val glyphPaint by lazy { Paint() }

    /**
     * Danh sách biến thể thủ công ĐÃ lọc bỏ những ký tự font máy không vẽ được.
     * Default 2 là base preset cố định nên không đi qua filter này: nếu font máy thiếu glyph,
     * người dùng vẫn nhận đúng mapping preset thay vì bị đổi âm thầm sang ký tự khác.
     */
    private fun variantsFor(spec: LetterSpec, upper: Boolean): List<V> =
        (if (upper) spec.upperVariants else spec.lowerVariants).filter { canRender(it.s) }

    private fun charOf(spec: LetterSpec, upper: Boolean): Char =
        if (upper) spec.upper else spec.lower

    private fun activePreset(prefs: SharedPreferences): String =
        if (prefs.getString(KEY_PRESET, PRESET_DEFAULT_1) == PRESET_DEFAULT_2) {
            PRESET_DEFAULT_2
        } else {
            PRESET_DEFAULT_1
        }

    /** Chỉ đọc override thủ công đã được kiểm tra trong danh sách user-curated hiện có. */
    private fun savedVariant(prefs: SharedPreferences, spec: LetterSpec, upper: Boolean): String? {
        val saved = prefs.getString(keyFor(charOf(spec, upper), upper), null) ?: return null
        return if (variantsFor(spec, upper).any { it.s == saved }) saved else null
    }

    /** Mặc định từng chữ vốn đã tồn tại trước khi có hai base preset. */
    private fun builtInVariant(spec: LetterSpec, upper: Boolean): String? {
        val defaultVal = if (upper) spec.defaultUpper else spec.defaultLower
        return if (defaultVal != null && variantsFor(spec, upper).any { it.s == defaultVal }) {
            defaultVal
        } else null
    }

    /** Giá trị do base preset cung cấp, không đi qua lọc manual variants/Paint.hasGlyph. */
    private fun presetVariant(prefs: SharedPreferences, spec: LetterSpec, upper: Boolean): String? =
        if (activePreset(prefs) == PRESET_DEFAULT_2) {
            if (upper) DEFAULT_2_UPPERCASE[spec.upper] else DEFAULT_2_LOWERCASE[spec.lower]
        } else {
            null
        }

    /** Ưu tiên: override thủ công -> base preset -> mặc định cũ -> ký tự gốc. */
    private fun effectiveVariant(prefs: SharedPreferences, spec: LetterSpec, upper: Boolean): String? =
        savedVariant(prefs, spec, upper)
            ?: presetVariant(prefs, spec, upper)
            ?: builtInVariant(spec, upper)

    /** Giá trị trở lại khi người dùng bỏ override thủ công của một chữ. */
    private fun baseVariant(prefs: SharedPreferences, spec: LetterSpec, upper: Boolean): String? =
        presetVariant(prefs, spec, upper) ?: builtInVariant(spec, upper)

    private fun applyPreset(context: Context, preset: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, 0)
        val editor = prefs.edit().putString(KEY_PRESET, preset)
        for (key in prefs.all.keys) {
            if (key.startsWith(KEY_UPPER) || key.startsWith(KEY_LOWER)) editor.remove(key)
        }
        editor.apply()
        loadIntoEngine(context)
    }

    private fun saveVariant(context: Context, spec: LetterSpec, upper: Boolean, variant: String) {
        context.getSharedPreferences(PREFS_NAME, 0).edit()
            .putString(keyFor(charOf(spec, upper), upper), variant)
            .apply()
        loadIntoEngine(context)
    }

    private fun clearVariant(context: Context, spec: LetterSpec, upper: Boolean) {
        context.getSharedPreferences(PREFS_NAME, 0).edit()
            .remove(keyFor(charOf(spec, upper), upper))
            .apply()
        loadIntoEngine(context)
    }

    /**
     * Nạp base preset và các lựa chọn thủ công vào [GhostEngine]. Gọi khi khởi động IME
     * và mỗi lần người dùng đổi lựa chọn.
     *
     * KHÔNG còn gate Premium: bộ ký tự mặc định (Mặc định 1, lưu trong [LETTERS]) được
     * áp dụng sẵn cho mọi người dùng ngay từ khi cài app — kể cả khi họ chưa từng mở
     * Settings. Dialog cá nhân hóa vẫn là Premium-gated (xem chỗ mở dialog).
     *
     * [premiumActive] giữ lại để tương thích signature với các caller cũ — hiện tại
     * không còn dùng nữa.
     */
    @JvmStatic
    @JvmOverloads
    fun loadIntoEngine(context: Context, @Suppress("UNUSED_PARAMETER") premiumActive: Boolean = true) {
        val overrides = HashMap<Char, String>()
        val prefs = context.getSharedPreferences(PREFS_NAME, 0)
        for (spec in LETTERS) {
            effectiveVariant(prefs, spec, true)?.let { overrides[spec.upper] = it }
            effectiveVariant(prefs, spec, false)?.let { overrides[spec.lower] = it }
        }
        // Digit overrides không hiện trong dialog — luôn thắng digitMap của engine.
        overrides.putAll(DIGIT_OVERRIDES)
        GhostEngine.setCustomOverrides(overrides)
    }

    @JvmStatic
    fun show(context: Context) {
        val content = LayoutInflater.from(context)
            .inflate(R.layout.fragment_character_customization, null)
        val container = content.findViewById<LinearLayout>(R.id.character_list_container)
        val default1Button = content.findViewById<Button>(R.id.btn_default_1)
        val default2Button = content.findViewById<Button>(R.id.btn_default_2)

        fun refreshPresetButtons() {
            val preset = activePreset(context.getSharedPreferences(PREFS_NAME, 0))
            setPresetButtonState(default1Button, preset == PRESET_DEFAULT_1)
            setPresetButtonState(default2Button, preset == PRESET_DEFAULT_2)
        }

        fun rebuildRows() {
            container.removeAllViews()
            // Gộp chung theo chữ gốc: tiêu đề chỉ 1 chữ HOA ("A"), rồi 2 dòng HOA + thường.
            // Dòng nào không còn biến thể nào máy vẽ được thì ẩn luôn, khỏi bày ra dòng rỗng.
            for (spec in LETTERS) {
                val hasUpper = variantsFor(spec, true).isNotEmpty()
                val hasLower = variantsFor(spec, false).isNotEmpty()
                if (!hasUpper && !hasLower) continue
                container.addView(sectionHeader(context, container, spec.upper.toString()))
                if (hasUpper) {
                    container.addView(buildRow(context, container, spec, true) { refreshPresetButtons() })
                }
                if (hasLower) {
                    container.addView(buildRow(context, container, spec, false) { refreshPresetButtons() })
                }
            }
        }

        default1Button.setOnClickListener {
            applyPreset(context, PRESET_DEFAULT_1)
            rebuildRows()
            refreshPresetButtons()
        }
        default2Button.setOnClickListener {
            applyPreset(context, PRESET_DEFAULT_2)
            rebuildRows()
            refreshPresetButtons()
        }

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(content)
        dialog.window?.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT
        )

        rebuildRows()
        refreshPresetButtons()
        content.findViewById<View>(R.id.btn_close).setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    private fun setPresetButtonState(button: Button, selected: Boolean) {
        button.setBackgroundResource(
            if (selected) R.drawable.preset_button_selected else R.drawable.preset_button_unselected
        )
        button.setTextColor(if (selected) Color.WHITE else Color.BLACK)
    }

    private fun sectionHeader(context: Context, parent: ViewGroup, title: String): View {
        val view = LayoutInflater.from(context)
            .inflate(R.layout.item_character_section, parent, false)
        view.findViewById<TextView>(R.id.section_title).text = title
        return view
    }

    private fun buildRow(
        context: Context,
        parent: ViewGroup,
        spec: LetterSpec,
        upper: Boolean,
        onManualChange: () -> Unit
    ): View {
        val row = LayoutInflater.from(context)
            .inflate(R.layout.item_character_row, parent, false)
        val base = row.findViewById<TextView>(R.id.char_base)
        val current = row.findViewById<TextView>(R.id.char_main)
        val preview = row.findViewById<TextView>(R.id.char_preview)
        val letter = charOf(spec, upper)

        base.text = letter.toString()

        fun refresh() {
            val prefs = context.getSharedPreferences(PREFS_NAME, 0)
            current.text = effectiveVariant(prefs, spec, upper) ?: letter.toString()
            preview.text = variantsFor(spec, upper).joinToString(" ") { it.s }
        }
        refresh()

        val open = View.OnClickListener {
            showVariantPicker(context, spec, upper) {
                refresh()
                onManualChange()
            }
        }
        row.setOnClickListener(open)
        row.findViewById<View>(R.id.btn_edit).setOnClickListener(open)
        return row
    }

    private fun showVariantPicker(
        context: Context, spec: LetterSpec, upper: Boolean, onPicked: () -> Unit
    ) {
        val content = LayoutInflater.from(context)
            .inflate(R.layout.dialog_character_variant_selector, null)
        val grid = content.findViewById<GridLayout>(R.id.grid_variants)
        val letter = charOf(spec, upper)
        content.findViewById<TextView>(R.id.character_label).text = letter.toString()

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(content)
        // Nền trong suốt để dialog_rounded_white bo góc thật — không thì góc đen
        // của window mặc định lộ ra ngoài.
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT
        )

        val prefs = context.getSharedPreferences(PREFS_NAME, 0)
        val picked = savedVariant(prefs, spec, upper)
        val baseValue = baseVariant(prefs, spec, upper) ?: letter.toString()
        val baseName = when {
            !upper && activePreset(prefs) == PRESET_DEFAULT_2 && DEFAULT_2_LOWERCASE.containsKey(letter) ->
                "Dùng Mặc định 2"
            baseValue != letter.toString() -> "Dùng Mặc định 1"
            else -> "Giữ nguyên ký tự gốc"
        }

        // Ô đầu đưa chữ này về base preset hiện tại thay vì ghi một override mới.
        grid.addView(variantCell(context, grid, baseValue, baseName,
            picked == null || picked == baseValue) {
            clearVariant(context, spec, upper)
            onPicked()
            dialog.dismiss()
        })

        for (v in variantsFor(spec, upper)) {
            if (v.s == baseValue) continue
            grid.addView(variantCell(context, grid, v.s, v.name, v.s == picked) {
                saveVariant(context, spec, upper, v.s)
                onPicked()
                dialog.dismiss()
            })
        }

        content.findViewById<View>(R.id.btn_cancel).setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    private fun variantCell(
        context: Context, parent: ViewGroup, label: String, name: String,
        selected: Boolean, onClick: () -> Unit
    ): View {
        val cell = LayoutInflater.from(context)
            .inflate(R.layout.item_variant_key, parent, false)
        cell.findViewById<TextView>(R.id.variant_text).text = label
        cell.setBackgroundResource(
            if (selected) R.drawable.variant_key_selected else R.drawable.variant_key_normal
        )
        cell.setOnClickListener { onClick() }
        // Ấn giữ → hiện tên định danh Unicode để biết ký tự "làm từ gì".
        cell.setOnLongClickListener {
            Toast.makeText(context, "$label — $name", Toast.LENGTH_LONG).show()
            true
        }
        return cell
    }
}
