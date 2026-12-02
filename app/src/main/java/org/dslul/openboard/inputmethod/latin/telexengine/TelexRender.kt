package org.dslul.openboard.inputmethod.latin.telexengine

/**
 * Stateless convenience wrapper over the stateful [TelexEngine]: feed a raw
 * keystroke buffer and read the composed text, then reset. Replaces the old
 * `latin/TelexEngine.translate/process` batch API that TranslationManager and
 * other non-combiner callers used — same Telex rules, one shared engine.
 *
 * The engine keeps per-word context (English run, gate words) across calls, so
 * a fresh instance is used per call unless you deliberately hold one.
 */
object TelexRender {

    /** Render a single raw token (no spaces) to its Telex/VNI output. */
    @JvmStatic
    fun translate(raw: String, vni: Boolean = false): String {
        if (raw.isEmpty()) return raw
        val e = TelexEngine()
        e.vniMode = vni
        for (c in raw) e.feed(c)
        return e.composed
    }

    /** Render a whitespace-separated buffer word-by-word (old `process`). */
    @JvmStatic
    fun process(rawInput: String, vni: Boolean = false): String {
        return rawInput.split(" ").joinToString(" ") { translate(it, vni) }
    }
}
