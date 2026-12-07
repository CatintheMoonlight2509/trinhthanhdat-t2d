package org.dslul.openboard.inputmethod.latin

object GhostEngine {
    @JvmStatic
    var isCombatModeActive = false

    // BẢN ĐỒ KÝ TỰ COMBAT MODE - BẢN CHỐT CUỐI
    //
    // Mô tả trong comment đã đối chiếu với UnicodeData.txt chính thức (2026-09-05).
    // Sửa 5 mô tả sai của bản cũ: 'c' không phải Georgian Ain mà là Cyrillic Es; 'd' là
    // Georgian Jil thường (không phải Mtavruli); 'f' là Ghe with stroke (không phải "Ghagha",
    // tên không tồn tại); 'h' là ligature En Ghe (không phải En with hook); 'o' là Round Omega.
    val combatMap = mapOf(
        // ==========================================
        // NHÓM SỐ (An toàn, không lệch layout LTR)
        // ==========================================
        '2' to "ᒿ",   // ᒿ (CANADIAN SYLLABICS SAYISI M)
        '3' to "ვ",   // ვ (GEORGIAN LETTER VIN)
        '4' to "Ꮞ",   // Ꮞ (CHEROKEE LETTER SE)

        // ==========================================
        // NHÓM NGUYÊN ÂM (Biến đổi khi không có dấu)
        // ==========================================
        'a' to "ɑ",   // ɑ (LATIN SMALL LETTER ALPHA)
        'e' to "ϵ",   // ϵ (GREEK LUNATE EPSILON SYMBOL)
        'i' to "ɩ",   // ɩ (LATIN SMALL LETTER IOTA)
        'o' to "σ",   // σ (GREEK SMALL LETTER SIGMA)
        'u' to "υ",   // υ (GREEK SMALL LETTER UPSILON)
        'y' to "γ",   // γ (GREEK SMALL LETTER GAMMA)

        // ==========================================
        // NHÓM PHỤ ÂM (Tàng hình 100%, Chống Tofu 100%)
        // ==========================================
        'b' to "ხ",   // ხ (GEORGIAN LETTER XAN)
        'c' to "с",   // с (CYRILLIC SMALL LETTER ES)
        'd' to "ᑯ",   // ᑯ (CANADIAN SYLLABICS KO)
        'đ' to "ᴆ",   // đ → ᴆ (LATIN LETTER SMALL CAPITAL ETH)
        'f' to "ғ",   // ғ (CYRILLIC SMALL LETTER GHE WITH STROKE)
        'g' to "ԍ",   // ԍ (CYRILLIC SMALL LETTER KOMI SJE)
        'h' to "ҥ",   // ҥ (CYRILLIC SMALL LIGATURE EN GHE)
        'j' to "ј",   // ј (CYRILLIC SMALL LETTER JE) - Siêu an toàn
        'k' to "κ",   // κ (GREEK SMALL LETTER KAPPA)
        'l' to "І",   // І (CYRILLIC CAPITAL LETTER BYELORUSSIAN-UKRAINIAN I)
        'm' to "ʍ",   // ʍ (LATIN SMALL LETTER TURNED W)
        'n' to "ⴖ",   // ⴖ (GEORGIAN SMALL LETTER GHAN)
        'p' to "ρ",   // ρ (GREEK SMALL LETTER RHO)
        'q' to "ԛ",   // ԛ (CYRILLIC SMALL LETTER QA)
        'r' to "ʀ",   // ʀ (LATIN LETTER SMALL CAPITAL R)
        's' to "ຣ",   // ຣ (LAO LETTER LO LING)
        't' to "τ",   // τ (GREEK SMALL LETTER TAU)
        'v' to "ѵ",   // ѵ (CYRILLIC SMALL LETTER IZHITSA)
        'w' to "ω",   // ω (GREEK SMALL LETTER OMEGA)
        'x' to "х",   // х (CYRILLIC SMALL LETTER HA)
        'z' to "ⴭ"    // ⴭ (GEORGIAN SMALL LETTER AEN)

        // NGUYEN AM CO DAU: giu nguyen dang tieng Viet (a a a a ...), khong anh xa Greek.
        // Truoc day co map sang Greek (a->a, o->o...) nhung nguyen am HOA co dau khong co
        // entry rieng nen muon luat chu thuong roi .uppercase() -> Greek capital + tonos,
        // render ra dau nhay o goc tren-trai ('O thay vi O). Bo han ngoai le nay.
    )

    // ==========================================
    // BẢN ĐỒ KÝ TỰ IN HOA (Shift + Letter)
    // Nguyên tắc: mỗi chữ hoa có ký tự thay thế riêng,
    // không dùng uppercase() của combatMap (lowercase).
    // Áp dụng "thả dấu giống in thường": cùng phím, khác ký tự.
    // ==========================================
    val uppercaseMap = mapOf(
        'A'      to "ᗅ",   // ᗅ (CANADIAN SYLLABICS CARRIER GHO)
        'B'      to "β",   // β (GREEK SMALL LETTER BETA)
        'C'      to "С",   // С (CYRILLIC CAPITAL LETTER ES)
        'D'      to "ᗪ",   // ᗪ (CANADIAN SYLLABICS CARRIER PE)
        'Đ'      to "Ð",   // Đ → Ð (LATIN CAPITAL LETTER ETH)
        'E'      to "Ԑ",   // Ԑ (CYRILLIC CAPITAL LETTER REVERSED ZE)
        'F'      to "Ғ",   // Ғ (CYRILLIC CAPITAL LETTER GHE WITH STROKE)
        'G'      to "Ԍ",   // Ԍ (CYRILLIC CAPITAL LETTER KOMI SJE)
        'H'      to "Ң",   // Ң (CYRILLIC CAPITAL LETTER EN WITH DESCENDER)
        'I'      to "l",   // l (LATIN SMALL LETTER L — intentional lookalike)
        'J'      to "Ꭻ",   // Ꭻ (CHEROKEE LETTER GU)
        'K'      to "₭",   // ₭ (KIP SIGN)
        'L'      to "Լ",   // Լ (ARMENIAN CAPITAL LETTER LIWN)
        'M'      to "Ϻ",   // Ϻ (GREEK CAPITAL LETTER SAN)
        'N'      to "Ν",   // Ν (GREEK CAPITAL LETTER NU)
        'O'      to "ϴ",   // ϴ (GREEK CAPITAL THETA SYMBOL)
        'P'      to "ᑭ",   // ᑭ (CANADIAN SYLLABICS KI)
        'Q'      to "Ԛ",   // Ԛ (CYRILLIC CAPITAL LETTER QA)
        'R'      to "Ʀ",   // Ʀ (LATIN LETTER YR)
        'S'      to "ჽ",   // ჽ (GEORGIAN LETTER AEN)
        'T'      to "Ͳ",   // Ͳ (GREEK CAPITAL LETTER ARCHAIC SAMPI)
        'U'      to "Ս",   // Ս (ARMENIAN CAPITAL LETTER SEH)
        'Ư'      to "Մ",   // Ư → Մ (ARMENIAN CAPITAL LETTER MEN)
        'V'      to "Ѵ",   // Ѵ (CYRILLIC CAPITAL LETTER IZHITSA)
        'W'      to "Ԝ",   // Ԝ (CYRILLIC CAPITAL LETTER WE)
        'X'      to "Х",   // Х (CYRILLIC CAPITAL LETTER HA)
        'Y'      to "ϒ",   // ϒ (GREEK UPSILON WITH HOOK SYMBOL)
        'Z'      to "Ζ"    // Ζ (GREEK CAPITAL LETTER ZETA) — BMP, không cần surrogate
    )

    val digitMap = mapOf(
        '0' to "θ", // θ  (GREEK SMALL LETTER THETA)
        // so 1 giu nguyen la so 1 - khong bien doi (theo yeu cau nguoi dung)
        '2' to "２", // ２ (FULLWIDTH DIGIT TWO)
        '3' to "ვ", // ვ  (GEORGIAN LETTER VIN)
        '4' to "Ꮞ", // Ꮞ  (CHEROKEE LETTER SE)
        '5' to "Ƽ", // Ƽ  (LATIN CAPITAL LETTER TONE FIVE)
        '6' to "б", // б  (CYRILLIC SMALL LETTER BE)
        '7' to "⁊", // ⁊  (TIRONIAN SIGN ET)
        '8' to "Ȣ", // Ȣ  (LATIN CAPITAL LETTER OU)
        '9' to "୨"  // ୨  (ORIYA DIGIT TWO)
    )

    /**
     * Ký tự người dùng tự chọn trong "Cá nhân hóa ký tự" (Premium).
     * Key là ký tự gõ vào (cả hoa và thường đều có entry riêng), value là biến thể thay thế.
     * Ghi đè [uppercaseMap] / [combatMap] khi có entry tương ứng.
     */
    private val customOverrides = java.util.concurrent.ConcurrentHashMap<Char, String>()

    @JvmStatic
    fun setCustomOverrides(overrides: Map<Char, String>) {
        customOverrides.clear()
        customOverrides.putAll(overrides)
    }

    @JvmStatic
    fun applyGhostFilter(input: String): String {
        val result = java.lang.StringBuilder()
        for (char in input) {
            val isUpper = char.isUpperCase()
            val lowerChar = char.lowercaseChar()

            // 0. Ký tự người dùng tự chọn có ưu tiên cao nhất.
            val custom = customOverrides[char]
            if (custom != null) {
                result.append(custom)
                continue
            }

            // 1. Tra uppercase map trước — chữ hoa có ký tự riêng hoàn toàn.
            //    Bao gồm cả Đ (U+0110) và Ư (U+01AF) là chữ hoa tiếng Việt đặc biệt.
            val upperReplacement = if (isUpper) uppercaseMap[char] else null
            if (upperReplacement != null) {
                result.append(upperReplacement)
                continue
            }

            // 2. Tra combatMap (chữ thường), hoặc digitMap nếu là chữ số
            val replacement = combatMap[lowerChar]
                ?: if (lowerChar.isDigit()) digitMap[lowerChar] else null
            if (replacement != null) {
                // Nếu chữ hoa không có uppercase map riêng → fallback uppercase() của replacement
                result.append(if (isUpper) replacement.uppercase() else replacement)
            } else {
                result.append(char)
            }
        }
        return result.toString()
    }
}
