package org.dslul.openboard.inputmethod.event

import org.dslul.openboard.inputmethod.latin.TypingModeResolver
import org.dslul.openboard.inputmethod.latin.common.Constants
import org.dslul.openboard.inputmethod.latin.telexengine.TelexEngine as NewTelexEngine
import org.dslul.openboard.inputmethod.latin.utils.DeviceProtectedUtils
import java.util.ArrayList

/**
 * Vietnamese Telex/VNI combiner backed by the stateful viettelex-derived
 * [NewTelexEngine] (com.customkey.vietime engine, ported 1:1 from the Swift
 * TelexCore). Unlike the old reparse-the-whole-buffer approach, this engine tracks
 * incremental parse state per keystroke and — critically — knows how to
 * auto-restore English words at a word boundary ("soon", "meet", "own", "been"
 * after "has"...) via its built-in EnglishCollisions/context tables.
 *
 * Per keystroke we just feed the char into the engine and read `composed` for the
 * underlined composing text. On a word boundary we ask the engine for the final
 * commit text (`commitText(autoRestore=true)`), which already resolves the
 * English-vs-Vietnamese collision. A `TelexAction.Replace` is *not* replayed
 * keystroke-by-keystroke — the composing field shows `composed`, so the engine's
 * internal replace only matters at commit, where `commitText` returns the right
 * final string.
 */
class VietTelexEngineCombiner : Combiner {

    private val engine = NewTelexEngine()

    init {
        // Engine defaults: real-word English collision restore ON, modern tone from
        // the existing CMkey pref, VNI mode from the typing-mode pref.
        engine.englishWordRestore = true
        engine.collisionPrefersVietnamese = false
        applyModeAndPrefs()
    }

    private fun applyModeAndPrefs() {
        val ctx = TypingModeResolver.appContext
        val mode = TypingModeResolver.effectiveMode(ctx)
        engine.vniMode = (mode == TypingModeResolver.VNI)
        // "Bỏ dấu tự do" — modifier key may reach back over a trailing coda to mark
        // the nucleus/onset, Unikey-style: duong+d→đuong, đô+d→đôi, hô+w→hôi (ơ),
        // me+e→mê. Engine already implements the logic; this just enables it.
        engine.freeMarking = true
        // Tone position pref: "modern" → modern tone placement (hóa), else classic.
        engine.modernTone = run {
            val prefs = ctx?.let { DeviceProtectedUtils.getSharedPreferences(it) }
            prefs?.getString("pref_telex_tone_position", "classic") == "modern"
        }
        // liveSpellCheck stays OFF — it freezes the engine the moment the buffer
        // stops looking like a Vietnamese syllable, which would leave every later
        // word literal after a single non-VI token ("soon" freezing the session).
        engine.liveSpellCheck = false
    }

    override fun processEvent(previousEvents: ArrayList<Event>?, event: Event?): Event? {
        if (event == null) return null

        // English mode: do not intercept anything.
        if (TypingModeResolver.isEnglishMode()) {
            if (!engine.isEmpty) return commitAndReset(event)
            return event
        }

        if (event.mKeyCode == Constants.CODE_SHIFT) return event

        // Keep engine mode/flags in sync (VNI vs Telex, tone position) cheaply.
        applyModeAndPrefs()

        val codePoint = event.mCodePoint
        val isValidCodePoint = codePoint != Event.NOT_A_CODE_POINT && Character.isValidCodePoint(codePoint)

        // Backspace: let the engine reconcile one displayed char.
        if (event.mKeyCode == Constants.CODE_DELETE) {
            if (engine.isEmpty) return event
            engine.backspace()
            return Event.createConsumedEvent(event)
        }

        // Whitespace / functional key / any non-letter non-digit -> word boundary.
        if (isValidCodePoint && Character.isWhitespace(codePoint)) {
            return commitAndReset(event)
        }
        if (event.isFunctionalKeyEvent) {
            return commitAndReset(event)
        }
        if (!isValidCodePoint) {
            return Event.createConsumedEvent(event)
        }

        val ch = codePoint.toChar()
        // Letters and digits extend the syllable; anything else is a boundary.
        if (!Character.isLetterOrDigit(codePoint)) {
            return commitAndReset(event)
        }

        // Feed the keystroke into the engine. The returned TelexAction describes an
        // on-screen replace; we don't replay it char-by-char — `composed` already
        // reflects the new state and the commit path reads the right final text.
        engine.feed(ch)
        return Event.createConsumedEvent(event)
    }

    override val combiningStateFeedback: CharSequence
        get() = engine.composed

    override fun reset() {
        engine.reset()
    }

    private fun commitAndReset(event: Event): Event {
        val text = engine.commitText(autoRestore = true)
        engine.reset()
        return createEventChainFromSequence(text, event)
    }

    /**
     * Build a chain of keypress events (one per code point of [text]) terminated by the
     * [originalEvent] (the word-separator such as space / punctuation), exactly like
     * the old combiner did. Each event carries a real code point so InputLogic commits
     * it through the normal non-functional path, and the trailing originalEvent is
     * still processed afterwards (so the space is not lost).
     */
    private fun createEventChainFromSequence(text: CharSequence, originalEvent: Event): Event {
        var index = text.length
        if (index <= 0) return originalEvent
        var lastEvent: Event? = originalEvent
        do {
            val codePoint = Character.codePointBefore(text, index)
            lastEvent = Event.createHardwareKeypressEvent(codePoint, originalEvent.mKeyCode, lastEvent, false)
            index -= Character.charCount(codePoint)
        } while (index > 0)
        return lastEvent!!
    }
}
