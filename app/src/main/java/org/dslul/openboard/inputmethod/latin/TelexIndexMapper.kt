package org.dslul.openboard.inputmethod.latin

/**
 * Maps caret positions between the RAW buffer (what the user typed — Telex
 * sequences like "thuowng") and the PROCESSED text shown in the secondary
 * input field (what [TelexEngine.process] renders — "thương").
 *
 * These are heuristic base-character matchers: they pair raw and processed
 * chars by their diacritic-free base ("ươ"→"uo", "đ"→"d"), so Telex
 * multi-char sequences collapse onto their resulting accented chars.  ASCII
 * input maps 1:1.
 *
 * Extracted from [TranslationManager] into an android-free object so plain JVM
 * unit tests can load it (TranslationManager carries a Handler field).
 */
object TelexIndexMapper {

    /** processed index → raw index. */
    @JvmStatic
    fun getRawIndex(raw: String, processed: String, processedIdx: Int): Int {
        if (processedIdx <= 0) return 0
        if (processedIdx >= processed.length) return raw.length

        var r = 0
        var p = 0
        val map = IntArray(processed.length + 1)

        while (p < processed.length && r < raw.length) {
            map[p] = r
            val rawChar = raw[r].lowercaseChar()
            val procChar = processed[p].lowercaseChar()

            val baseRaw = baseChar(rawChar)
            val baseProc = baseChar(procChar)

            if (baseRaw == baseProc) {
                r++
                p++
            } else {
                r++
            }
        }
        while (p <= processed.length) {
            map[p] = r
            p++
        }
        map[processed.length] = raw.length

        return map[processedIdx]
    }

    /** raw index → processed index. */
    @JvmStatic
    fun getProcessedIndex(raw: String, processed: String, rawIdx: Int): Int {
        if (rawIdx <= 0) return 0
        if (rawIdx >= raw.length) return processed.length

        var r = 0
        var p = 0
        val mapRawToProc = IntArray(raw.length + 1)

        while (p < processed.length && r < raw.length) {
            mapRawToProc[r] = p
            val rawChar = raw[r].lowercaseChar()
            val procChar = processed[p].lowercaseChar()
            val baseRaw = baseChar(rawChar)
            val baseProc = baseChar(procChar)

            if (baseRaw == baseProc) {
                r++
                p++
            } else {
                r++
            }
        }
        while (r <= raw.length) {
            mapRawToProc[r] = p
            r++
        }

        return mapRawToProc[rawIdx]
    }

    /** Reduce a char to its diacritic-free base for matching. */
    private fun baseChar(c: Char): Char =
        if (c == 'đ') 'd' else (VowelTables.inverseVowelMap[c]?.first ?: c)
}
