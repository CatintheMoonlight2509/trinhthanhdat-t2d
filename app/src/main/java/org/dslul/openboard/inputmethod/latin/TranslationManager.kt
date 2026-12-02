package org.dslul.openboard.inputmethod.latin

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.TextView
import org.dslul.openboard.inputmethod.latin.cloudtranslate.CloudTranslator
import org.dslul.openboard.inputmethod.latin.cloudtranslate.TranslateLanguages
import org.dslul.openboard.inputmethod.latin.cloudtranslate.TranslateStyles
import org.dslul.openboard.inputmethod.latin.telexengine.TelexRender
import org.dslul.openboard.inputmethod.latin.utils.DeviceProtectedUtils

/**
 * Manages the real-time translation pipeline for CMKey Translate Mode.
 *
 * Flow: keypress → [translationBuffer] → debounce 250ms → translateText()
 *       → onTranslationResult() → setComposingText() (live preview)
 *       Space/Enter → commitText() (finalize)
 */
object TranslationManager {

    private const val TAG = "CMkeyTranslation"

    // ----------------------------------------------------------------
    // Supported target languages (VI → X)
    // ----------------------------------------------------------------
    data class TargetLanguage(
        val code: String,        // BCP-47 sent to the engines ("en", "zh-CN", "ja", ...)
        val displayName: String, // international name shown in the picker / hint
        val shortTag: String,    // shown in toolbar "VI ➔ EN"
        val flag: String         // flag emoji at the start of the picker row
    )

    /** Backed by [TranslateLanguages.TARGETS]; kept as TargetLanguage for the Java call sites. */
    @JvmStatic
    val supportedLanguages: List<TargetLanguage> =
        TranslateLanguages.TARGETS.map {
            TargetLanguage(it.code, it.name, it.tag, it.flag)
        }

    /**
     * Currently selected output language. Mutable + persisted so the long-press
     * target picker survives across sessions. Default stays English.
     */
    @JvmStatic
    var currentTargetLanguage: TargetLanguage =
        supportedLanguages.first { it.code == "en" } // English default, VI sits at picker-top only
        private set

    private const val PREF_TARGET_LANG = "pref_translate_target_lang"

    // ----------------------------------------------------------------
    // State
    // ----------------------------------------------------------------
    @JvmStatic
    var isTranslateModeActive = false
        set(value) {
            field = value
            if (!value) CloudTranslator.cancel() // drop any in-flight cloud request on close
        }

    /**
     * NGUỒN DỊCH — lấy trực tiếp từ [TranslateSourceState] (⚙/Space-long-press
     * source picker hoặc tap-đảo-chiều đều ghi vào cùng state này). Không còn
     * cờ "forward" riêng: nguồn hiển thị ở picker == nguồn engine == layout.
     */
    @JvmStatic
    fun sourceLangCode(): String = TranslateSourceState.sourceLangCode()

    /** "vi" nếu nguồn hiện tại là tiếng Việt (Telex/VNI). */
    @JvmStatic
    fun isSourceVietnamese(): Boolean = sourceLangCode() == "vi"

    /** Tag ngắn của nguồn-thật ("VI"/"EN"/…) để label "VI ➔ XX" hiện đúng. */
    @JvmStatic
    fun sourceTag(): String = TranslateSourceState.sourceTag()

    /** Display name của nguồn-thật ("Telex (VI)"/"English"/…) — nhãn toolbar Source. */
    @JvmStatic
    fun sourceDisplayName(): String =
        if (TranslateSourceState.currentSourceId == TranslateSourceState.LANG_AUTO)
            appContext?.getString(R.string.translate_source_auto) ?: "Auto-detect"
        else TranslateSourceState.current().label

    /**
     * Raw text đang có trong ô nhập dịch (engine buffer) — dùng cho nút
     * "Phát hiện ngôn ngữ" để detect thủ-công + auto-apply.
     */
    @JvmStatic
    fun engineRawText(): String = engineBuffer.rawText

    /**
     * Text thực đang hiển thị trong ô phụ — dùng cho Enter-translate. VI →
     * `engineBuffer.processedText` (Telex-composed); non-VI/plain → `rawText`.
     * Đây là nguồn sự thật của UI, khớp hơn `translationBuffer` mirror khi caret
     * đã sửa giữa câu.
     */
    @JvmStatic
    fun getEngineProcessed(): String {
        return if (isSourceVietnamese() && !isPlainBuffer)
            engineBuffer.processedText.trim()
        else
            engineBuffer.rawText.trim()
    }

    // ----------------------------------------------------------------
    // Style (output register)
    // ----------------------------------------------------------------

    @JvmStatic
    var currentStyle: TranslateStyles.Style = TranslateStyles.Style.NATURAL
        private set

    /** Badge of the engine that produced the last translation ("G"/"B"/"D"/""). */
    @JvmStatic
    var lastEngineBadge: String = ""
        private set

    // ----------------------------------------------------------------
    // Auto-detect source language (heuristic + cloud)
    // ----------------------------------------------------------------

    /** Currently suggested source id (from LanguageDetector) — shown in the UI
     *  so the user can accept with one tap instead of hunting the language list. */
    @JvmStatic
    var detectedSourceId: String? = null
        private set

    /** Listener so the toolbar can refresh when the detected source changes. */
    @JvmStatic
    var detectedSourceListener: (() -> Unit)? = null

    /** BCP-47 code detected most recently while the selected source is auto. */
    @JvmStatic
    var lastDetectedSourceLang: String? = null
        private set

    /** Main-thread handler driving the cloud-detect debounce. */
    private val detectHandler = Handler(Looper.getMainLooper())

    /** Pending cloud-detect runnable — cancelled & re-armed on each keystroke. */
    private var pendingDetect: Runnable? = null

    /** Debounce window for the *cloud* call while the user is still typing. */
    private const val DETECT_DEBOUNCE_MS = 550L

    /**
     * Re-evaluate the source guess for [text]. Script-heavy text resolves
     * synchronously (LanguageDetector.detectByScript); Latin-script text arms a
     * debounced cloud detect (Bing auto-detect) so rapid typing doesn't fire one
     * request per key. On a confident result we set [detectedSourceId] and
     * notify — auto-apply only when the caller asks.
     */
    @JvmStatic
    fun detectSourceFor(text: String, autoApply: Boolean = false) {
        if (text.isBlank()) {
            pendingDetect?.let { detectHandler.removeCallbacks(it) }
            pendingDetect = null
            detectedSourceId = null
            return
        }
        // Fast path: non-Latin scripts are unambiguous by shape alone — resolve
        // right away, no debounce (the lookup is a cheap Unicode-block count).
        val scriptGuess = LanguageDetector.detectByScript(text)
        if (scriptGuess != null) {
            applyDetected(LanguageDetector.codeToSourceId(scriptGuess), autoApply)
            return
        }
        // Latin script → debounced cloud detect (async). Re-arm on each call so
        // only a pause in typing actually spends a network request.
        pendingDetect?.let { detectHandler.removeCallbacks(it) }
        val snapshot = text
        val r = Runnable {
            pendingDetect = null
            CloudTranslator.detect(snapshot) { code ->
                if (code != null) {
                    applyDetected(LanguageDetector.codeToSourceId(code), autoApply)
                }
            }
        }
        pendingDetect = r
        detectHandler.postDelayed(r, DETECT_DEBOUNCE_MS)
    }

    private fun applyDetected(sourceId: String, autoApply: Boolean) {
        val changed = sourceId != detectedSourceId
        detectedSourceId = sourceId
        if (autoApply && sourceId != TranslateSourceState.currentSourceId) {
            TranslateSourceState.setSource(sourceId)
            onSourceChanged()
            notifyAutoDetected(sourceId)
        }
        if (changed) detectedSourceListener?.invoke()
    }

    /**
     * Tell the user the source was just auto-picked — otherwise a silent swap
     * looks like the keyboard ignored their language choice.
     */
    private fun notifyAutoDetected(sourceId: String) {
        val ctx = appContext ?: return
        val label = TranslateSourceState.SOURCES
            .firstOrNull { it.id == sourceId }?.label ?: sourceId
        android.widget.Toast.makeText(
            ctx, ctx.getString(R.string.detected_source_toast, label),
            android.widget.Toast.LENGTH_SHORT).show()
    }

    /** Raw text the user is typing (pre-translation). */
    @JvmStatic
    val translationBuffer = StringBuilder()

    /**
     * Stateful Vietnamese composition buffer for the secondary input field —
     * per-word [TranslationEngineBuffer] (committed prefix + in-progress Telex
     * word). `translationBuffer` stays the raw keystroke mirror for the handful
     * of legacy callers that read it directly; [engineBuffer] is the source of
     * truth for rendering + caret.
     */
    @JvmStatic
    val engineBuffer = TranslationEngineBuffer()

    /**
     * Clear EVERY trace of the secondary-field input — raw mirror, engine
     * buffer, composing preview, and any pending cloud/detect call. Called when
     * the translate panel is closed so a re-open starts blank instead of
     * resurrecting the last session's text.
     */
    @JvmStatic
    @JvmOverloads
    fun clearInput(cancelInFlight: Boolean = true) {
        translationBuffer.setLength(0)
        engineBuffer.reset()
        isPlainBuffer = false
        currentComposingTranslation = ""
        pendingDetect?.let { detectHandler.removeCallbacks(it) }
        pendingDetect = null
        detectedSourceId = null
        // Enter bắn translate() ASYNC rồi mới clearInput() — nếu hủy request ở đây,
        // generation++ làm callback bị nuốt và disconnect() giết HTTP đang chờ →
        // "engine không trả kết quả". Chỉ hủy khi caller thực sự muốn (đóng panel/X);
        // Enter truyền cancelInFlight=false để bản dịch kịp về.
        if (cancelInFlight) CloudTranslator.cancel()
    }

    /**
     * When true, [translationBuffer] holds already-formed text dropped in by a
     * paste or a voice result — NOT Telex keystrokes. [updateInputViewText] then
     * renders the buffer verbatim instead of running it through [TelexEngine]
     * (which would garble pasted English/Latin text like "make" → "maké").
     * Set by [insertTextAtCursor]; cleared as soon as the user types a real key
     * so manual input goes back to Telex composition.
     */
    @JvmStatic
    var isPlainBuffer = false
        private set

    /**
     * Holds the LAST translated preview so we can use setComposingText()
     * continuously without committing until space/enter.
     */
    @JvmStatic
    var currentComposingTranslation: String = ""

    // ----------------------------------------------------------------
    // Listeners / callbacks
    // ----------------------------------------------------------------
    interface TranslationResultListener {
        /** Called with the translated text.  commitText vs setComposingText is
         *  decided in LatinIME.onTranslationResult(). */
        fun onTranslationResult(translatedText: String, shouldCommit: Boolean)
    }

    @JvmStatic
    var resultListener: TranslationResultListener? = null

    // The raw-input display TextView inside the toolbar
    private var translationInputTextView: TextView? = null

    // ----------------------------------------------------------------
    // Debounce (250 ms)
    // ----------------------------------------------------------------
    private val handler = Handler(Looper.getMainLooper())
    private const val DEBOUNCE_MS = 250L

    /** Runnable that fires after the debounce window — does a PREVIEW translation. */
    private val debounceRunnable = Runnable {
        performTranslation(false) // commit=false → preview only
    }

    // ----------------------------------------------------------------
    // App context + offline fallback dictionary (no ML Kit)
    // ----------------------------------------------------------------
    private var appContext: Context? = null

    /** Mock dictionary — VI→EN fallback when model not ready. */
    private val mockDictViEn = mapOf(
        "xin chao" to "hello",       "xin chào" to "hello",
        "ban phim" to "keyboard",     "bàn phím" to "keyboard",
        "chien dau" to "combat",      "chiến đấu" to "combat",
        "yeu" to "love",              "yêu" to "love",
        "dung" to "stop",             "dừng" to "stop",
        "choi" to "play",             "chơi" to "play",
        "game" to "game",
        "ban" to "friend",            "bạn" to "friend",
        "cam on" to "thank you",      "cảm ơn" to "thank you",
        "xin loi" to "sorry",         "xin lỗi" to "sorry",
        "toi yeu ban" to "i love you", "tôi yêu bạn" to "i love you"
    )

    /** Mock dictionary — EN→VI fallback when model not ready. */
    private val mockDictEnVi = mapOf(
        "hello" to "xin chào",
        "keyboard" to "bàn phím",
        "combat" to "chiến đấu",
        "love" to "yêu",
        "stop" to "dừng",
        "play" to "chơi",
        "game" to "trò chơi",
        "friend" to "bạn",
        "thank you" to "cảm ơn",
        "sorry" to "xin lỗi",
        "i love you" to "tôi yêu bạn",
        "good morning" to "chào buổi sáng",
        "good night" to "chúc ngủ ngon"
    )

    // ----------------------------------------------------------------
    // Init
    // ----------------------------------------------------------------
    @JvmStatic
    fun init(context: Context) {
        val appCtx = context.applicationContext
        this.appContext = appCtx
        TranslateSourceState.init(appCtx)
        val prefs = DeviceProtectedUtils.getSharedPreferences(appCtx)
        currentStyle = TranslateStyles.Style.fromPref(prefs.getString("pref_translate_style", "natural"))
        // Đích mặc định theo nguồn: VI→EN, còn lại→VI (tránh EN→EN vô nghĩa).
        val savedTarget = prefs.getString(PREF_TARGET_LANG, null)
        currentTargetLanguage = if (savedTarget != null) {
            targetByCode(savedTarget)
        } else {
            val default = if (sourceLangCode() == "en") "vi" else "en"
            supportedLanguages.first { it.code == default }
        }
        android.util.Log.d(TAG, "init: style=$currentStyle source=${sourceLangCode()} target=${currentTargetLanguage.code}")
    }

    /** Look up a supported target by BCP-47 code, falling back to English. */
    private fun targetByCode(code: String?): TargetLanguage =
        supportedLanguages.firstOrNull { it.code == code }
            ?: supportedLanguages.first { it.code == "en" }

    /**
     * Select a new output language (from the long-press target picker). Persists
     * the choice and re-translates the in-progress buffer so the new target is
     * visible without typing more; no-op when the buffer is empty.
     */
    @JvmStatic
    fun setTargetLanguage(code: String) {
        val target = targetByCode(code)
        if (target.code == currentTargetLanguage.code) return
        currentTargetLanguage = target
        appContext?.let {
            DeviceProtectedUtils.getSharedPreferences(it).edit()
                .putString(PREF_TARGET_LANG, target.code).apply()
        }
        updateInputViewText() // refresh hint "Gõ để dịch sang <name>..."
    }

    /**
     * Gọi khi user chọn SOURCE mới trong ⚙ picker. Cập nhật nguồn, và khi
     * sourceId ∈ {telex,vni,en} thì caller (LatinIME) đã đổi typing-mode rồi —
     * hàm này chỉ phải re-translate buffer + refresh hint + auto-swap đích
     * nếu đích trùng nguồn mới.
     *
     * Buffer PHẢI được xóa trước — nếu giữ nguyên, ô phụ vẫn hiển thị text
     * kiểu cũ (Telex/EN) cho đến khi user gõ thêm, tạo cảm giác "chưa đổi".
     */
    @JvmStatic
    fun onSourceChanged() {
        translationBuffer.setLength(0)
        isPlainBuffer = false
        // Nếu đích trùng nguồn mới (vd source=en → target=vi), auto-flip.
        val newSrc = sourceLangCode()
        if (currentTargetLanguage.code == newSrc) {
            val fallback = if (newSrc == "en") "vi" else "en"
            currentTargetLanguage = supportedLanguages.first { it.code == fallback }
            appContext?.let {
                DeviceProtectedUtils.getSharedPreferences(it).edit()
                    .putString(PREF_TARGET_LANG, currentTargetLanguage.code).apply()
            }
        }
        updateInputViewText()
        updateInputViewHint()
    }

    /** Toggle between the two styles (NATURAL ↔ FORMAL). */
    @JvmStatic
    fun cycleStyle() {
        val next = TranslateStyles.Style.values()[(currentStyle.ordinal + 1) % TranslateStyles.Style.values().size]
        setStyle(next)
    }

    @JvmStatic
    fun setStyle(style: TranslateStyles.Style) {
        currentStyle = style
        appContext?.let {
            DeviceProtectedUtils.getSharedPreferences(it).edit()
                .putString("pref_translate_style", style.prefValue).apply()
        }
        // KHÔNG tự re-translate khi đổi style — Enter mới được dịch + hiện kết quả.
    }

    /** Reload style + target + source from prefs (called when the panel opens, after Settings edits). */
    @JvmStatic
    fun reloadTranslationPrefs() {
        appContext?.let {
            val prefs = DeviceProtectedUtils.getSharedPreferences(it)
            currentStyle = TranslateStyles.Style.fromPref(prefs.getString("pref_translate_style", "natural"))
            currentTargetLanguage = targetByCode(prefs.getString(PREF_TARGET_LANG, currentTargetLanguage.code))
            TranslateSourceState.init(it) // re-read sourceId in case user changed it elsewhere
        }
    }

    // ----------------------------------------------------------------
    // Input view / raw text display
    // ----------------------------------------------------------------
    @JvmStatic
    fun setTranslationInputTextView(textView: TextView?) {
        this.translationInputTextView = textView
        updateInputViewText()
    }

    /**
     * Space-swipe trong Translate Mode: di chuyển CARET của ô phụ [steps] ký tự
     * (âm = trái, dương = phải), clamp trong [0, length]. Chỉ đụng EditText —
     * handleTextInput/handleBackspace đọc selection trực tiếp từ EditText nên
     * buffer/Engine tự khớp lần gõ tiếp theo. Không đụng InputConnection ô chính.
     */
    @JvmStatic
    fun moveCaretInInput(steps: Int) {
        val et = translationInputTextView as? android.widget.EditText ?: return
        val cur = et.selectionEnd.coerceIn(0, et.text.length)
        val next = (cur + steps).coerceIn(0, et.text.length)
        et.setSelection(next)
    }

    /** Updates the raw-text display AND the hint in the toolbar input field. */
    @JvmStatic
    fun updateInputViewText() {
        val tv = translationInputTextView ?: return
        tv.post {
            // Render verbatim khi buffer là plain (paste/voice) HOẶC khi nguồn
            // không phải tiếng Việt (EN/DE/… gõ Latin trần, không Telex).
            val viSource = isSourceVietnamese()
            val newText = if (isPlainBuffer || !viSource) translationBuffer.toString()
                else engineBuffer.processedText
            // Gõ/sửa luôn thay đổi nội dung → text khác đi → caret về CUỐI để
            // phím tiếp theo gõ tiếp đúng chỗ (lỗi "con trỏ nhảy đầu câu" cũ).
            // Nhưng nếu chỉ RE-RENDER cùng nội dung (đổi ngôn ngữ/style, mở
            // panel) thì KHÔNG giật caret — giữ selectionEnd cũ khi còn hợp lệ,
            // tránh hủy vị trí con trỏ giữa câu vô cớ.
            val isUnchanged = tv.text.toString() == newText
            val oldSel = if (tv is android.widget.EditText) tv.selectionEnd else -1
            tv.text = newText
            if (tv is android.widget.EditText) {
                if (isUnchanged && oldSel in 0..newText.length) {
                    tv.setSelection(oldSel)
                } else {
                    tv.setSelection(newText.length)
                }
            }
            updateInputViewHint()
        }
    }

    private fun updateInputViewHint() {
        val tv = translationInputTextView ?: return
        tv.post {
            // Hint đi bằng ngôn ngữ ĐANG GÕ (source), đích lấy tên quốc tế:
            //   VI→JA: "Dịch sang Japanese..."   EN→VI: "Translate to Vietnamese..."
            //   JA→VI: "Type romaji / paste text..." (voice/paste-only flag)
            val src = sourceLangCode()
            val targetName = currentTargetLanguage.displayName
            val isVoicePasteOnly = TranslateSourceState.current().voicePasteOnly
            tv.hint = when {
                src == TranslateSourceState.LANG_AUTO ->
                    tv.context.getString(R.string.translate_source_auto_hint, targetName)
                // Voice/paste-only: hint nói rõ có thể gõ Latin (romaji/pinyin/romaja)
                // HOẶC dùng voice/paste — không bắt buộc chỉ voice/paste như trước.
                isVoicePasteOnly && src == "ja" -> "Romaji hoặc voice/paste → $targetName..."
                isVoicePasteOnly && src == "ko" -> "Romaja hoặc voice/paste → $targetName..."
                isVoicePasteOnly && (src == "zh-CN" || src == "zh-TW") ->
                    "Pinyin hoặc voice/paste → $targetName..."
                isVoicePasteOnly -> "Voice/paste hoặc gõ Latin → $targetName..."
                src == "vi" -> "Dịch sang $targetName..."
                else -> "Translate to $targetName..."
            }
        }
    }

    // ----------------------------------------------------------------
    // Text-changed → Debounce
    // ----------------------------------------------------------------
    /**
     * Called on every keypress that mutates [translationBuffer].
     * Cancels any pending debounce and restarts the 250ms window.
     * The PREVIEW translation will fire at the end of the window.
     */
    @JvmStatic
    fun onTextChanged() {
        // NOTE: Debounce real-time translation is intentionally disabled here.
        // Enabling it caused duplicate text bugs when setComposingText() was called
        // simultaneously with the translation result callback.
        // Translation is triggered explicitly via forceTranslate() on space/enter,
        // and via handleVoiceInput() for voice input.
        // Do NOT re-enable the debounce runnable here without careful testing.
    }

    // ----------------------------------------------------------------
    // Translation core
    // ----------------------------------------------------------------

    @JvmStatic
    @JvmOverloads
    fun performTranslation(commit: Boolean, appendPunctuation: String = "") {
        handler.removeCallbacks(debounceRunnable) // Stop any pending preview

        val rawText = translationBuffer.toString().trim()
        // Verbatim khi plain buffer hoặc nguồn không-VI; engine-buffer (Telex
        // per-word) cho nguồn VI — không còn re-parse toàn buffer nữa.
        val textToTranslate = if (isPlainBuffer || !isSourceVietnamese()) rawText
            else engineBuffer.processedText.trim()

        if (textToTranslate.isEmpty()) {
            if (commit && appendPunctuation.isNotEmpty()) {
                resultListener?.onTranslationResult(appendPunctuation, shouldCommit = true)
            } else if (commit) {
                resultListener?.onTranslationResult("", shouldCommit = true)
            }
            return
        }

        if (commit) {
            translationBuffer.setLength(0)
            engineBuffer.reset()          // clear engine-side buffer too — EditText empties
            isPlainBuffer = false // buffer consumed — next typed char composes Telex again
            updateInputViewText()
        }

        android.util.Log.d(TAG, "performTranslation commit=$commit " +
                "raw=\"${translationBuffer}\" engineRaw=\"${engineBuffer.rawText}\" " +
                "processed=\"${engineBuffer.processedText}\" plain=$isPlainBuffer " +
                "src=${sourceLangCode()} tgt=${currentTargetLanguage.code} " +
                "→ translate=\"$textToTranslate\"")

        translateText(textToTranslate) { translatedText ->
            android.util.Log.d(TAG, "result=\"$translatedText\" engine=$lastEngineBadge")
            val cased = applySourceCasing(textToTranslate, translatedText)
            // Engine hay tự thêm dấu kết câu ("What?") — nối qua joiner để
            // không bao giờ ra "??".
            val result = PunctuationJoiner.append(cased, appendPunctuation)
            currentComposingTranslation = result
            resultListener?.onTranslationResult(result, shouldCommit = commit)
        }
    }

    /**
     * Mirrors the capitalization of [source] onto [translated].
     * Engines often return lowercase, so we re-apply the user's intended casing:
     *   - source ALL CAPS      → translated ALL CAPS
     *   - source Title-case    → translated first letter capitalized
     *   - otherwise            → translated unchanged (lowercase)
     * Punctuation appended after translation is ignored when detecting casing.
     */
    @JvmStatic
    fun applySourceCasing(source: String, translated: String): String {
        if (translated.isEmpty()) return translated
        val letters = source.filter { it.isLetter() }
        if (letters.isEmpty()) return translated

        val isAllUpper = letters.length > 1 && letters.all { it.isUpperCase() }
        val isFirstUpper = letters[0].isUpperCase()

        return when {
            isAllUpper  -> translated.uppercase()
            isFirstUpper -> translated.replaceFirstChar { it.uppercase() }
            else -> translated
        }
    }

    @JvmStatic
    fun translateText(text: String, onResult: (String) -> Unit) {
        // Cloud rotation: Google → Bing → DeepL → offline mock fallback.
        // Nguồn thật lấy từ TranslateSourceState, đích = currentTargetLanguage.
        val sl = sourceLangCode()
        val tl = currentTargetLanguage.code
        val styled = TranslateStyles.preProcess(text, sl == "vi")
        CloudTranslator.translate(styled, sl, tl) { res ->
            if (res == null) {
                // All cloud engines failed → offline mock dict keeps the feature alive.
                android.util.Log.d(TAG, "Cloud engines failed → mock fallback for \"$text\"")
                if (sl == TranslateSourceState.LANG_AUTO) {
                    lastDetectedSourceLang = detectSourceLangFallback(text)
                    if (lastDetectedSourceLang == tl) {
                        onResult(text)
                        return@translate
                    }
                }
                translateFallback(text, onResult)
            } else {
                lastEngineBadge = res.engine?.badge ?: ""
                if (sl == TranslateSourceState.LANG_AUTO) {
                    lastDetectedSourceLang = res.detectedSource
                        ?: detectSourceLangFallback(text)
                    if (lastDetectedSourceLang == tl) {
                        onResult(text)
                        return@translate
                    }
                }
                android.util.Log.d(TAG, "cloud ok engine=${res.engine} \"$text\" → \"${res.text}\"")
                onResult(applyStyleTo(res.text, tl))
            }
        }
    }

    /** Fast fallback for engines that cannot accept sl=auto. */
    @JvmStatic
    fun detectSourceLangFallback(text: String): String {
        LanguageDetector.detectByScript(text)?.let { return it }
        if (text.any { it in "ăâđêôơưĂÂĐÊÔƠƯ" }) return "vi"
        return "en"
    }

    /** Offline fallback: direction-aware mock dict (no ML Kit). */
    private fun translateFallback(text: String, onResult: (String) -> Unit) {
        val lowerText = text.lowercase().trim()
        val sl = sourceLangCode()
        val tl = currentTargetLanguage.code
        // Mock dicts only cover VI↔EN; for any other pair just echo the source
        // (still better than an empty result) so the feature degrades, not dies.
        val mockDict = if (sl == "vi" && tl == "en") mockDictViEn
            else if (sl == "en" && tl == "vi") mockDictEnVi
            else emptyMap()
        val mockTranslation = mockDict[lowerText] ?: (text + "~")
        android.util.Log.d(TAG, "Fallback $sl→$tl: $text → $mockTranslation")
        lastEngineBadge = ""
        onResult(applyStyleTo(mockTranslation, tl))
    }

    /**
     * Apply the output register. [TranslateStyles] only has VI/EN phrase tables,
     * so its naturalise/formalise passes only run when the TARGET is vi or en —
     * for any other target language we keep the engine text and just fix casing.
     */
    private fun applyStyleTo(translated: String, targetCode: String): String =
        if (targetCode == "vi" || targetCode == "en") {
            TranslateStyles.postProcess(currentStyle, translated, targetCode == "vi")
        } else {
            translated.replaceFirstChar { if (it.isLowerCase()) it.uppercase() else it.toString() }
        }

    // ----------------------------------------------------------------
    // Convenience helpers called from LatinIME
    // ----------------------------------------------------------------

    /** Space or sentence-ending punctuation pressed: commit current buffer. */
    @JvmStatic
    fun forceTranslate(appendPunctuation: String) {
        handler.removeCallbacks(debounceRunnable)
        performTranslation(commit = true, appendPunctuation = appendPunctuation)
    }

    /**
     * Hoán đổi THẬT source ↔ target khi user tap vào nhãn "VI ➔ XX".
     *
     * Caller (LatinIME) chụp cặp cũ → resolve → truyền vào đây; hàm này ghi cả
     * hai phía qua cùng đường setSource/setTargetLanguage (picker, Space, tap
     * đều chung một nguồn sự thật → mọi thứ tự đồng bộ).
     *
     * Buffer được GIỮ và dịch lại (không clear) — user vẫn tiếp tục câu đang gõ.
     */
    @JvmStatic
    fun applySourceTargetPair(newSourceId: String, newTargetCode: String) {
        TranslateSourceState.setSource(newSourceId)
        // Target: dùng hàm public để persist + auto-flip khi trùng source mới.
        setTargetLanguage(newTargetCode)
        // Guard cặp-đồng-nhất sau fold: nếu target rơi trùng source thì đảo về
        // fallback hợp lệ (en↔vi), tránh "EN ➔ EN" vô nghĩa.
        if (sourceLangCode() == currentTargetLanguage.code) {
            val fallback = if (sourceLangCode() == "en") "vi" else "en"
            currentTargetLanguage = supportedLanguages.first { it.code == fallback }
            appContext?.let {
                DeviceProtectedUtils.getSharedPreferences(it).edit()
                    .putString(PREF_TARGET_LANG, currentTargetLanguage.code).apply()
            }
        }
        updateInputViewText()
        updateInputViewHint()
        // Giữ buffer (không clear); KHÔNG dịch lại preview — Enter mới hiện kết quả.
    }

    @JvmStatic
    fun getTranslationInputEditText(): android.widget.EditText? {
        return translationInputTextView as? android.widget.EditText
    }

    /** processed index → raw index (delegated to [TelexIndexMapper]). */
    @JvmStatic
    fun getRawIndex(raw: String, processed: String, processedIdx: Int): Int =
        TelexIndexMapper.getRawIndex(raw, processed, processedIdx)

    /** raw index → processed index (delegated to [TelexIndexMapper]). */
    @JvmStatic
    fun getProcessedIndex(raw: String, processed: String, rawIdx: Int): Int =
        TelexIndexMapper.getProcessedIndex(raw, processed, rawIdx)

    @JvmStatic
    fun handleTextInput(c: Char) {
        val tv = getTranslationInputEditText() ?: return
        // Real keypress → leave plain-render mode; Telex resumes on the buffer.
        isPlainBuffer = false

        val caretBefore = if (tv is android.widget.EditText)
            tv.selectionEnd.coerceIn(0, tv.text.length) else -1
        val committedBefore = engineBuffer.committedLen
        // Processed length BEFORE this char — cần để biết caret có nằm giữa
        // in-progress word (sửa giữa từ) hay đang ở cuối (gõ tiếp bình thường).
        val processedLenBefore = engineBuffer.processedText.length

        // Caret sits inside the already-committed text (before the in-progress
        // word) → the char must land THERE, not append to the buffer end. Commit
        // the in-progress word into the prefix, splice the char in at the caret,
        // and keep the caret right after it — this is the "edit mid-sentence" path.
        val caretInCommitted = caretBefore in 0 until committedBefore
        // Caret nằm GIỮA in-progress word (sửa giữa từ đang gõ): engine
        // append-only nên phải commit từ đó ra literal trước, rồi chèn tại
        // caret — nếu feed() sẽ nhét ký tự vào CUỐI từ, sai chỗ.
        val caretInProgress = !caretInCommitted && caretBefore >= committedBefore &&
                caretBefore < processedLenBefore
        // Vị trí caret sau thao tác — feedAtCaret trả về điểm chèn thật (khác
        // caretBefore+1 khi Telex compose thêm/bớt dấu), mọi nhánh khác = caret+1.
        var newCaretPos = caretBefore + 1
        if (caretInCommitted) {
            // Sửa giữa câu nhưng VẪN gõ được dấu: feedAtCaret seed word trước
            // caret → feed → thu hoạch composed CHÈN LẠI ĐÚNG CHỖ (không để
            // engine render ở cuối → tránh "sửa giữa nhưng chữ rơi xuống cuối").
            engineBuffer.setVni(TypingModeResolver.effectiveMode(appContext) == TypingModeResolver.VNI)
            val isEngineKey = c.isLetter() || (engineBuffer.isVni() && c.isDigit())
            if (isEngineKey) {
                val pos = engineBuffer.feedAtCaret(c, caretBefore)
                if (pos >= 0) newCaretPos = pos
                else engineBuffer.insertLiteral(c.toString(), caretBefore) // seed fail → literal
            } else {
                engineBuffer.insertLiteral(c.toString(), caretBefore)
            }
        } else if (!isSourceVietnamese()) {
            // Nguồn KHÔNG phải VI (en/fr/ja/romaji/…): KHÔNG cho qua TelexEngine —
            // engine sẽ nhai ký tự Latin thành dấu/bật-tắt thanh, làm processedText
            // méo (vd romaji "wa"→"ưa", "kon'nichiwa" gãy). Chèn literal tại caret;
            // rawText == processedText nên buffer mirror + caret đúng.
            engineBuffer.insertLiteral(c.toString(), caretBefore)
        } else if (caretInProgress) {
            // Sửa giữa in-progress word: feedAtCaret commit word ra trước rồi
            // seed từ committed → chữ sửa nằm đúng chỗ, không rơi xuống cuối.
            engineBuffer.setVni(TypingModeResolver.effectiveMode(appContext) == TypingModeResolver.VNI)
            val isEngineKey = c.isLetter() || (engineBuffer.isVni() && c.isDigit())
            if (isEngineKey) {
                val pos = engineBuffer.feedAtCaret(c, caretBefore)
                if (pos >= 0) newCaretPos = pos
                else engineBuffer.insertLiteral(c.toString(), caretBefore)
            } else {
                engineBuffer.insertLiteral(c.toString(), caretBefore)
            }
        } else {
            // Engine-buffer path: feed letters/digits into the per-word Telex
            // engine; everything else (space, punctuation, sentence marks, emoji,
            // symbols) closes the word with auto-restore and lands literally —
            // so dấu ngắt câu/kết câu/đặc biệt all pass through untouched.
            engineBuffer.setVni(TypingModeResolver.effectiveMode(appContext) == TypingModeResolver.VNI)
            engineBuffer.onChar(c)
        }
        // Mirror into the legacy raw buffer for callers that still read it.
        translationBuffer.setLength(0)
        translationBuffer.append(engineBuffer.rawText)

        val newProcessed = engineBuffer.processedText
        tv.setText(newProcessed)
        if (tv is android.widget.EditText) {
            // Giữ caret ngay sau ký tự vừa gõ khi user đang SỬA GIỮA CÂU
            // (caretBefore < chiều dài text trước). feedAtCaret đã trả điểm chèn
            // thật (Telex compose có thể đổi dài) — dùng newCaretPos; gõ cuối → cuối.
            val editingMidText = caretBefore in 0 until processedLenBefore
            val newSel = if (editingMidText) {
                Math.min(newProcessed.length, newCaretPos)
            } else {
                newProcessed.length
            }
            tv.setSelection(newSel.coerceIn(0, newProcessed.length))
        }

        // Auto-detect source as the user types.
        detectSourceFor(engineBuffer.rawText)
        onTextChanged()
    }

    // NOTE: 'z' undo is handled natively by the engine buffer now — feeding 'z'
    // cancels the pending tone in the in-progress word, same as the main keyboard
    // combiner. The old manual buffer-strip is gone.

    @JvmStatic
    fun handleVoiceInput(text: String) {
        insertTextAtCursor(text, isPlain = true)
    }

    /**
     * Handles text pasted directly into the toolbar EditText (via the OS paste menu).
     * The paste bypasses the keyboard, so [translationBuffer] would otherwise stay empty
     * and nothing would be translated. This syncs the pasted text into the buffer so the
     * whole passage becomes the translation source, then triggers a preview translation.
     *
     * Pasted text is treated as literal (already-formed) text, so it is inserted as-is
     * rather than being run through the Telex composer.
     */
    @JvmStatic
    fun handlePastedText(text: String) {
        insertTextAtCursor(text, isPlain = true)
        // Detect is ambient (autoApply=false) — nguồn đoán được chỉ là gợi ý,
        // không tự đổi nguồn-thật của user.
        if (text.length >= 4) detectSourceFor(text, autoApply = false)
    }

    /**
     * Shared insert-at-cursor logic for voice + paste: replaces the current selection
     * (mapped from processed indices back to raw buffer indices) with [text], re-renders
     * the EditText from the buffer, restores the caret, then fires a preview translation.
     *
     * [isPlain] marks the inserted text as already-formed (paste / voice result), so the
     * buffer renders verbatim — Telex must not chew on it ("make" → "maké"). Once the
     * user types a real key, [isPlainBuffer] clears and Telex resumes on the whole buffer.
     */
    private fun insertTextAtCursor(text: String, isPlain: Boolean) {
        val tv = getTranslationInputEditText() ?: return
        val processed = tv.text.toString()
        val caret = if (tv is android.widget.EditText)
            Math.min(tv.selectionStart.coerceAtLeast(0), processed.length) else processed.length

        // Engine-buffer: caret inside the committed prefix → literal insert there;
        // caret inside the in-progress word → commit the word first, then append
        // the pasted/voice text literally (it is already formed, not keystrokes).
        engineBuffer.insertLiteral(text, caret)
        isPlainBuffer = isPlain

        translationBuffer.setLength(0)
        translationBuffer.append(engineBuffer.rawText)
        val newProcessed = engineBuffer.processedText
        tv.setText(newProcessed)
        if (tv is android.widget.EditText) {
            val newSel = Math.min(caret + text.length, newProcessed.length)
            tv.setSelection(newSel)
        }

        onTextChanged()
        // KHÔNG dịch sớm khi paste/voice — Enter mới commit + hiện kết quả.
    }


    @JvmStatic
    fun handleBackspace() {
        val tv = getTranslationInputEditText() ?: return
        // Deleting is a keyboard interaction → leave plain-render mode, back to Telex.
        isPlainBuffer = false

        val start = if (tv is android.widget.EditText) tv.selectionStart else -1
        val end = if (tv is android.widget.EditText) tv.selectionEnd else -1

        if (start > 0 && start != end && tv is android.widget.EditText) {
            // selection delete — only meaningful for committed/plain text (the
            // in-progress engine word can't be partially selected by key). Drop
            // the span on the processed text, then re-sync buffers.
            val processed = tv.text.toString()
            val newProcessed = processed.removeRange(start, end)
            tv.setText(newProcessed)
            tv.setSelection(start)
            // Reseed buffer from the new processed text (selection deletes are
            // rare; treat the result as literal to keep buffers consistent).
            isPlainBuffer = true
            translationBuffer.setLength(0)
            translationBuffer.append(newProcessed)
            engineBuffer.setLiteral(newProcessed)
        } else {
            // Xóa ĐÚNG tại caret, không phải luôn ở cuối buffer:
            //  - caret cuối → engineBuffer.backspace() (Telex uncompose như cũ)
            //  - caret giữa → xóa char trước caret trong processed-space
            //    (deleteCharAtProcessed; mid-delete reseed literal — chấp nhận mất
            //     Telex state của từ đang gõ, giống nhánh selection-delete).
            val caret = if (tv is android.widget.EditText)
                tv.selectionEnd.coerceIn(0, tv.text.length) else -1
            val deleted = if (caret >= 0)
                engineBuffer.deleteCharAtProcessed(caret)
            else
                engineBuffer.backspace()
            if (!deleted) {
                resultListener?.onTranslationResult("", shouldCommit = false)
                onTextChanged()
                return
            }
            translationBuffer.setLength(0)
            translationBuffer.append(engineBuffer.rawText)
            val newProcessed = engineBuffer.processedText
            tv.setText(newProcessed)
            if (tv is android.widget.EditText) {
                tv.setSelection(Math.min(caret - 1, newProcessed.length).coerceAtLeast(0))
            }
        }

        detectSourceFor(engineBuffer.rawText)
        onTextChanged()
    }
}
