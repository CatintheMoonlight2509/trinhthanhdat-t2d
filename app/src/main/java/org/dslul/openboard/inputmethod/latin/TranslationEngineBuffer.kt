package org.dslul.openboard.inputmethod.latin

import org.dslul.openboard.inputmethod.latin.telexengine.TelexEngine

/**
 * Buffer-driven Vietnamese composition for the secondary translation input field.
 *
 * Owns a stateful [TelexEngine] for the CURRENT word plus a committed prefix of
 * finished words/punctuation — the same model the main keyboard combiner uses.
 * The processed text shown in the EditText is `committedPrefix + engine.composed`,
 * so the caret can sit anywhere inside the current word or the finished text and
 * edits land in the right raw slot — no fuzzy processed↔raw index guessing.
 *
 * Only ASCII letters/digits go through the engine; every other code point
 * (whitespace, punctuation, sentence marks, emoji…) closes the word with
 * `commitBoundary` and is appended literally to the committed prefix.
 */
class TranslationEngineBuffer {

    private val engine = TelexEngine().apply {
        englishWordRestore = true
        liveSpellCheck = false
    }

    /** Committed (already-final) text before the in-progress word. */
    private val committed = StringBuilder()

    /** Processed text currently on screen = committed + composed. */
    val processedText: String
        get() = committed.toString() + engine.composed

    /** Raw keystrokes the engine has for the current word ("" when none). */
    val currentRaw: String get() = engine.rawKeystrokes

    /** Total buffer = committed + current raw keystrokes. */
    val rawText: String get() = committed.toString() + engine.rawKeystrokes

    /** Length (chars) of the committed prefix — caret positions ≥ this are in-engine. */
    val committedLen: Int get() = committed.length

    fun isEmpty(): Boolean = committed.isEmpty() && engine.isEmpty

    fun isVni(): Boolean = engine.vniMode
    fun setVni(v: Boolean) { engine.vniMode = v }

    fun reset() {
        committed.setLength(0)
        engine.reset()
    }

    /**
     * Feed one typed char. Letters/digits compose in the engine; everything else
     * is a word boundary — the engine commits (auto-restore) then the char is
     * appended literally.
     */
    fun onChar(c: Char) {
        val cp = c.code
        if (isEngineChar(cp)) {
            engine.feed(c)
        } else {
            // word boundary — commit the in-progress word's FINAL text (auto-
            // restore applied), then append the boundary char literally.
            // commitBoundary() returns a Replace action AND resets the word, so
            // reading engine.composed here would give "" — must use commitText.
            committed.append(engine.commitText(true))
            committed.append(c)
        }
    }

    /** Backspace one char. If the engine has letters, drop one; else drop last
     *  committed char. Returns false when the whole buffer was already empty. */
    fun backspace(): Boolean {
        if (!engine.isEmpty) {
            engine.backspace()
            return true
        }
        if (committed.isNotEmpty()) {
            committed.deleteCharAt(committed.length - 1)
            return true
        }
        return false
    }

    /** Commit the in-progress word to the prefix (auto-restore English). */
    fun commitWord() {
        committed.append(engine.commitText(true))
    }

    /** Seed the buffer with already-formed text (paste / voice) — all literal. */
    fun setLiteral(text: String) {
        committed.setLength(0)
        committed.append(text)
        engine.reset()
    }

    /**
     * Insert already-formed text at the caret. [caretProc] is the processed index.
     * Caret inside committed → plain string insert; caret inside the in-progress
     * word → commit that word to literal first, THEN insert at the same index
     * (committed now equals the old processed text, so the caret stays valid).
     */
    fun insertLiteral(text: String, caretProc: Int) {
        if (caretProc < committed.length) {
            committed.insert(caretProc, text)
            return
        }
        // caret inside (or right after) the in-progress word — commit the word's
        // final text (commitText returns it; commitBoundary would return an
        // Action and reset), then insert at the caret — NOT append at the end.
        commitWord()
        if (caretProc <= committed.length) {
            committed.insert(caretProc, text)
        } else {
            committed.append(text)
        }
    }

    /**
     * Backspace semantics at an arbitrary caret: delete the char BEFORE
     * [caretProc] in processed-text space. When the caret is at the very end we
     * keep the engine-aware [backspace] (Telex uncompose). Mid-text deletes
     * reseed the whole buffer as literal — losing Telex state on the in-progress
     * word is acceptable (same trade-off the selection-delete path already made).
     * Returns false when there is nothing to delete.
     */
    fun deleteCharAtProcessed(caretProc: Int): Boolean {
        val all = processedText
        if (all.isEmpty()) return false
        if (caretProc <= 0) return false                    // nothing before caret
        if (caretProc >= all.length) return backspace()     // end → engine path
        setLiteral(all.removeRange(caretProc - 1, caretProc))
        return true
    }

    /**
     * Mid-word Telex editing: lấy chuỗi chữ-cái Latin liền trước [caretProc],
     * seed vào engine, feed [c], rồi THU HOẠCH composed chèn lại đúng chỗ —
     * KHÔNG để word nằm trong engine (engine render ở cuối → char sửa bay về
     * cuối đoạn, caret vẫn ở chỗ cũ — bug "sửa giữa nhưng chữ rơi xuống cuối").
     *
     * Ví dụ committed="xin cha|o": word trước caret="cha" → seed("cha")+feed('o')
     * → "chào" chèn lại → "xin chào|".
     *
     * Trả về vị trí caret mới (sau ký tự vừa sửa), hoặc -1 khi không seed được
     * (caret sau space/dấu, hoặc word không phải Telex) → caller chèn literal.
     */
    fun feedAtCaret(c: Char, caretProc: Int): Int {
        if (caretProc <= 0 || caretProc > committed.length) return -1
        // Đậu in-progress word vào committed trước (engine sắp reset bởi seed()).
        // Thường không có in-progress khi caret ở committed, nhưng an toàn.
        if (!engine.isEmpty) commitWord()
        var start = caretProc
        while (start > 0 && isLatinLetter(committed[start - 1].code)) start--
        if (start == caretProc) return -1           // caret đứng sau non-letter
        val word = committed.substring(start, caretProc)
        if (!engine.seed(word)) {                    // seed fail → engine đã reset, không đụng buffer
            return -1
        }
        committed.delete(start, caretProc)          // nhấc word ra (committed = prefix+suffix)
        engine.feed(c)                               // keystroke mới compose tiếp
        val harvested = engine.commitText(true)      // text cuối + auto-restore; engine reset
        committed.insert(start, harvested)           // chèn lại đúng chỗ cũ
        return start + harvested.length
    }

    private fun isLatinLetter(cp: Int): Boolean {
        // A-Z / a-z + ký tự Latin mở rộng (đã compose: ă â ê ô ơ ư đ + dấu).
        return (cp in 'a'.code..'z'.code) || (cp in 'A'.code..'Z'.code) ||
                (cp in 0x00C0..0x024F) || (cp == 0x0110) || (cp == 0x0111) ||
                (cp in 0x1EA0..0x1EF9)
    }

    private fun isEngineChar(cp: Int): Boolean {
        // Telex/VNI only consume ASCII letters (VNI also digits).
        val isLetter = (cp in 'a'.code..'z'.code) || (cp in 'A'.code..'Z'.code)
        val isDigit = cp in '0'.code..'9'.code
        return isLetter || (engine.vniMode && isDigit)
    }
}
