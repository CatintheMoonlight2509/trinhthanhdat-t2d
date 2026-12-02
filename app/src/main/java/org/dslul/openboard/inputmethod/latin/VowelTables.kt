package org.dslul.openboard.inputmethod.latin

/**
 * Vietnamese vowel diacritic tables — extracted from the legacy TelexEngine so the
 * index mapper and other callers don't depend on the reparse engine. Maps each
 * base vowel (a/ă/â/e/ê/i/o/ô/ơ/u/ư/y, upper+lower) to its 6 tone forms, and the
 * inverse: accented char → (base vowel, tone index 0..5).
 */
object VowelTables {

    val vowelMap = mapOf(
        'a' to charArrayOf('a', 'á', 'à', 'ả', 'ã', 'ạ'),
        'ă' to charArrayOf('ă', 'ắ', 'ằ', 'ẳ', 'ẵ', 'ặ'),
        'â' to charArrayOf('â', 'ấ', 'ầ', 'ẩ', 'ẫ', 'ậ'),
        'e' to charArrayOf('e', 'é', 'è', 'ẻ', 'ẽ', 'ẹ'),
        'ê' to charArrayOf('ê', 'ế', 'ề', 'ể', 'ễ', 'ệ'),
        'i' to charArrayOf('i', 'í', 'ì', 'ỉ', 'ĩ', 'ị'),
        'o' to charArrayOf('o', 'ó', 'ò', 'ỏ', 'õ', 'ọ'),
        'ô' to charArrayOf('ô', 'ố', 'ồ', 'ổ', 'ỗ', 'ộ'),
        'ơ' to charArrayOf('ơ', 'ớ', 'ờ', 'ở', 'ỡ', 'ợ'),
        'u' to charArrayOf('u', 'ú', 'ù', 'ủ', 'ũ', 'ụ'),
        'ư' to charArrayOf('ư', 'ứ', 'ừ', 'ử', 'ữ', 'ự'),
        'y' to charArrayOf('y', 'ý', 'ỳ', 'ỷ', 'ỹ', 'ỵ'),

        'A' to charArrayOf('A', 'Á', 'À', 'Ả', 'Ã', 'Ạ'),
        'Ă' to charArrayOf('Ă', 'Ắ', 'Ằ', 'Ẳ', 'Ẵ', 'Ặ'),
        'Â' to charArrayOf('Â', 'Ấ', 'Ầ', 'Ẩ', 'Ẫ', 'Ậ'),
        'E' to charArrayOf('E', 'É', 'È', 'Ẻ', 'Ẽ', 'Ẹ'),
        'Ê' to charArrayOf('Ê', 'Ế', 'Ề', 'Ể', 'Ễ', 'Ệ'),
        'I' to charArrayOf('I', 'Í', 'Ì', 'Ỉ', 'Ĩ', 'Ị'),
        'O' to charArrayOf('O', 'Ó', 'Ò', 'Ỏ', 'Õ', 'Ọ'),
        'Ô' to charArrayOf('Ô', 'Ố', 'Ồ', 'Ổ', 'Ỗ', 'Ộ'),
        'Ơ' to charArrayOf('Ơ', 'Ớ', 'Ờ', 'Ở', 'Ỡ', 'Ợ'),
        'U' to charArrayOf('U', 'Ú', 'Ù', 'Ủ', 'Ũ', 'Ụ'),
        'Ư' to charArrayOf('Ư', 'Ứ', 'Ừ', 'Ử', 'Ữ', 'Ự'),
        'Y' to charArrayOf('Y', 'Ý', 'Ỳ', 'Ỷ', 'Ỹ', 'Ỵ')
    )

    val inverseVowelMap: Map<Char, Pair<Char, Int>> by lazy {
        val map = mutableMapOf<Char, Pair<Char, Int>>()
        for ((base, accentedArray) in vowelMap) {
            for (toneIdx in accentedArray.indices) {
                map[accentedArray[toneIdx]] = Pair(base, toneIdx)
            }
        }
        map
    }
}
