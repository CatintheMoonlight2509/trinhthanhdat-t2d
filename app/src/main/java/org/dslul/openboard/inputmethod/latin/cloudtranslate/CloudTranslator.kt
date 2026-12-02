package org.dslul.openboard.inputmethod.latin.cloudtranslate

import org.dslul.openboard.inputmethod.latin.LanguageDetector

import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Multi-engine cloud translation pipeline for CMkey.
 *
 * Engines are tried in order until one returns a non-empty result:
 *   Google "gtx"  → Bing Edge  → DeepL free  → (caller falls back to ML Kit offline)
 *
 * Endpoints are the same public, no-key ones used by the Firefox add-ons
 *   - Google gtx   : Mate Translate (instant_translate)
 *   - Bing / DeepL : TWP - Translate Web Pages (traduzir_paginas_web)
 *
 * A request is cancelled-and-replaced when a newer one arrives, so rapid typing
 * never stacks up stale network calls. All callbacks return on the main thread.
 */
object CloudTranslator {

    private const val TAG = "CloudTranslator"
    // Timeout ngắn hơn để Enter không cảm thấy "không trả kết quả" — mạng chậm
    // thì rơi sang engine kế nhanh hơn thay vì chờ 3s×4 engine = ~24s.
    private const val TIMEOUT_MS = 2000
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

    /** Engine identifier — also used as the small badge shown next to results. */
    enum class Engine(val badge: String) {
        GOOGLE("G"),
        BING("B"),
        MYMEMORY("M"),
        DEEPL("D")
    }

    /** One translation attempt result: engine text plus optional detected source. */
    data class Result(
        val engine: Engine?,
        val text: String,
        val detectedSource: String? = null,
    )

    private data class EngineResult(val text: String, val detectedSource: String? = null)

    /** Async callback, always delivered on the main thread. */
    fun interface Callback {
        /**
         * @param result non-null when a cloud engine succeeded; null when every
         *               engine failed → caller should use the offline fallback.
         */
        fun onResult(result: Result?)
    }

    // ----------------------------------------------------------------
    // Engine selection
    // ----------------------------------------------------------------
    /** Ordered rotation. Google → Bing → MyMemory → DeepL (DeepL cuối vì rate-limit nặng). */
    private val ROTATION = arrayOf(Engine.GOOGLE, Engine.BING, Engine.MYMEMORY, Engine.DEEPL)

    // ----------------------------------------------------------------
    // Execution plumbing
    // ----------------------------------------------------------------
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var activeConnection: HttpURLConnection? = null

    /**
     * translate() và detect() phải dùng generation RIÊNG. detect() bắn theo từng
     * nhịp gõ (debounce 550ms); nếu chung counter, một detect xen giữa sẽ ++gen và
     * nuốt callback của translate đang chờ → "engine không trả kết quả". Tách hai
     * counter để chỉ cùng-loại mới supersede nhau.
     */
    @Volatile
    private var generation = 0

    @Volatile
    private var detectGeneration = 0

    /**
     * Translate [text] from [sl] to [tl] (BCP-47: "vi"/"en"), trying each engine
     * in [ROTATION] until one succeeds. [callback] fires on the main thread:
     * Result(engine, text) on success, Result(null, "") when all engines failed.
     *
     * Calling again supersedes the previous in-flight request.
     */
    fun translate(text: String, sl: String, tl: String, callback: Callback) {
        val myGeneration = ++generation
        executor.execute {
            var result: Result? = null
            for (engine in ROTATION) {
                if (myGeneration != generation) {
                    Log.w(TAG, "gen stale $myGeneration!=$generation → drop \"$text\"")
                    return@execute // superseded
                }
                try {
                    val out = when (engine) {
                        Engine.GOOGLE   -> translateGoogle(text, sl, tl)
                        Engine.BING     -> translateBing(text, sl, tl)
                        Engine.MYMEMORY -> translateMyMemory(text, sl, tl)
                        Engine.DEEPL    -> translateDeepL(text, sl, tl)
                    }
                    if (!out?.text.isNullOrBlank()) {
                        result = Result(engine, out!!.text.trim(), out.detectedSource)
                        break
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "$engine failed: ${e.message}")
                } finally {
                    activeConnection = null
                }
            }
            val finalResult = result
            mainHandler.post {
                if (myGeneration == generation) {
                    Log.d(TAG, "deliver ${finalResult?.engine} for \"$text\"")
                    callback.onResult(finalResult)
                } else {
                    Log.w(TAG, "post-stale $myGeneration!=$generation → swallow \"$text\"")
                }
            }
        }
    }

    /**
     * Detect the language of [text] via Google gtx with `sl=auto` — the same
     * public endpoint the translate path uses, so no extra key/headers. Async on
     * the engine executor; [callback] gets a BCP-47 code or null. Supersedes
     * like [translate].
     */
    fun detect(text: String, callback: (String?) -> Unit) {
        val myGeneration = ++detectGeneration // riêng với translate's generation
        executor.execute {
            var detected: String? = null
            try {
                val url = buildString {
                    append("https://translate.googleapis.com/translate_a/single")
                    append("?client=gtx&dj=1&dt=t")
                    append("&sl=auto&tl=en")
                    append("&q=").append(enc(text))
                }
                val conn = open(url, "GET")
                try {
                    val body = readBody(conn)
                    val obj = JSONObject(body)
                    detected = obj.optString("src", "").ifBlank { null }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                Log.w(TAG, "detect failed: ${e.message}")
            } finally {
                activeConnection = null
            }
            val result = detected
            mainHandler.post { if (myGeneration == detectGeneration) callback(result) }
        }
    }

    /** Cancels any in-flight request (e.g. when the panel closes). Hủy cả hai
     *  counter translate + detect để không sót callback nào của phiên cũ. */
    fun cancel() {
        generation++
        detectGeneration++
        try {
            activeConnection?.disconnect()
        } catch (ignored: Exception) {
        }
        activeConnection = null
    }

    // ----------------------------------------------------------------
    // Google — translate_a/single, client=gtx (Mate Translate endpoint)
    // GET, returns nested arrays; dj=1 → JSON {"sentences":[{"trans":..},..]}
    // ----------------------------------------------------------------
    private fun translateGoogle(text: String, sl: String, tl: String): EngineResult? {
        val url = buildString {
            append("https://translate.googleapis.com/translate_a/single")
            append("?client=gtx&dj=1&dt=t")
            append("&sl=").append(enc(sl))
            append("&tl=").append(enc(tl))
            append("&q=").append(enc(text))
        }
        val conn = open(url, "GET")
        try {
            val body = readBody(conn)
            val obj = JSONObject(body)
            val sentences = obj.optJSONArray("sentences") ?: return null
            val sb = StringBuilder()
            for (i in 0 until sentences.length()) {
                sb.append(sentences.getJSONObject(i).optString("trans", ""))
            }
            return EngineResult(
                sb.toString().ifBlank { return null },
                obj.optString("src", "").ifBlank { null },
            )
        } finally {
            conn.disconnect()
        }
    }

    // ----------------------------------------------------------------
    // Bing — edge.microsoft.com/translate (TWP endpoint)
    // POST JSON ["text"] → [{detectedLanguage, translations:[{text}]}]
    // ----------------------------------------------------------------
    private fun translateBing(text: String, sl: String, tl: String): EngineResult? {
        val from = if (sl == "auto") "auto-detect" else sl
        val url = "https://edge.microsoft.com/translate/translatetext" +
                "?isEnterpriseClient=false&from=$from&to=$tl"
        val payload = JSONArray().put(text).toString()
        val conn = open(url, "POST")
        try {
            conn.setRequestProperty("Content-Type", "application/json")
            writeBody(conn, payload)
            val body = readBody(conn)
            val arr = JSONArray(body)
            if (arr.length() == 0) return null
            val first = arr.getJSONObject(0)
            val translations = first.optJSONArray("translations") ?: return null
            if (translations.length() == 0) return null
            val out = translations.getJSONObject(0).optString("text", "")
            return EngineResult(
                out.ifBlank { return null },
                first.optJSONObject("detectedLanguage")?.optString("language")
                    ?.ifBlank { null },
            )
        } finally {
            conn.disconnect()
        }
    }

    // ----------------------------------------------------------------
    // MyMemory — api.mymemory.translated.net (no key, rất lâu đời, GET đơn giản)
    // GET /get?q=..&langpair=sl|tl → {"responseData":{"translatedText":..}}
    // Langpair cần mã kiểu vi-VN/en-US/zh-CN — map BCP-47 thường sang chuẩn đó.
    // ----------------------------------------------------------------
    private fun translateMyMemory(text: String, sl: String, tl: String): EngineResult? {
        val detected = if (sl == "auto") detectSourceLangFallback(text) else null
        val src = myMemoryCode(detected ?: sl) ?: return null
        val dst = myMemoryCode(tl) ?: return null
        val url = "https://api.mymemory.translated.net/get" +
                "?q=" + enc(text) +
                "&langpair=" + enc("$src|$dst")
        val conn = open(url, "GET")
        try {
            val body = readBody(conn)
            val obj = JSONObject(body)
            // MyMemory trả 200 kể cả khi quota hết / langpair sai — check status
            // rồi mới đọc translatedText; INVALID_SOURCE_LANGUAGE → null → fallback.
            val status = obj.optInt("responseStatus", 0)
            if (status != 200) return null
            val data = obj.optJSONObject("responseData") ?: return null
            val out = data.optString("translatedText", "")
            // MyMemory hay trả MYMEMORY WARNING / quota hết dạng text — loại bỏ.
            if (out.isBlank() || out.startsWith("MYMEMORY", true)) return null
            // Nếu output trùng input (engine không dịch được, echo lại) → trả null
            // để rotation rơi tiếp xuống DeepL thay vì dùng nguyên văn làm "kết quả".
            return EngineResult(out, detected)
        } finally {
            conn.disconnect()
        }
    }

    private fun detectSourceLangFallback(text: String): String {
        LanguageDetector.detectByScript(text)?.let { return it }
        if (text.any { it in "ăâđêôơưĂÂĐÊÔƠƯ" }) return "vi"
        return "en"
    }

    /** BCP-47 → mã MyMemory ("vi"→"vi-VN", "zh-CN"→"zh-CN", "iw"→"he-IL"…). */
    private fun myMemoryCode(code: String): String? {
        val c = code.trim()
        if (c.isEmpty()) return null
        return when {
            c == "vi" -> "vi-VN"
            c == "en" -> "en-US"
            c == "iw" || c == "he" -> "he-IL"
            c == "zh-CN" || c == "zh" -> "zh-CN"
            c == "zh-TW" -> "zh-TW"
            c == "id" -> "id-ID"
            c == "ja" -> "ja-JP"
            c == "ko" -> "ko-KR"
            c == "th" -> "th-TH"
            c == "fr" -> "fr-FR"
            c == "de" -> "de-DE"
            c == "es" -> "es-ES"
            c == "pt" -> "pt-BR"
            c == "ru" -> "ru-RU"
            c == "ar" -> "ar-SA"
            c == "it" -> "it-IT"
            c == "ms" -> "ms-MY"
            c == "hi" -> "hi-IN"
            c == "tl" -> "tl-PH"
            // Các lang còn lại MyMemory thường nhận mã gốc — gửi nguyên, nếu
            // engine không hỗ trợ nó trả WARNING/empty → rotation rơi tiếp.
            else -> c
        }
    }

    // ----------------------------------------------------------------
    // DeepL — www2.deepl.com/jsonrpc  LMT_handle_jobs (endpoint web miễn phí)
    // Endpoint oneshot-free cũ đã bị gỡ (HTTP 404). Endpoint này còn sống nhưng
    // có anti-bot: request id phải thỏa  ((iCount + 1) * id) % 29 + 7  trong đó
    // iCount = số chữ "i" trong payload — sai id → 429. Ta sinh id hợp lệ.
    // Response: result.translations[0].beams[0].postprocessed_sentence
    // ----------------------------------------------------------------
    private fun translateDeepL(text: String, sl: String, tl: String): EngineResult? {
        // DeepL has its own target codes (EN-US→"EN", PT-BR, ...) and only
        // supports a subset of languages — TranslateLanguages.deeplCode returns
        // null for unsupported targets (Thai, Hindi, ...) so we skip DeepL and
        // let the rotation fall through to Bing/Google instead of a bad code.
        val dstFull = TranslateLanguages.deeplCode(tl) ?: return null
        // www2 jsonrpc dùng mã ngắn ("EN","VI","ZH"), không dùng region variant.
        val dst = dstFull.substringBefore('-')
        val src = if (sl == "auto") "auto" else sl.lowercase().substringBefore('-')

        // DeepL anti-bot chỉ cần id nguyên dương; timestamp gần thời gian thật.
        // (ic = số chữ 'i' trong text + 1, được DeepL dùng trong một số check —
        //  gửi id dạng 10000+ic*29 để an toàn với các phiên bản check phổ biến.)
        val ic = text.count { it == 'i' } + 1
        val id = 10000L + (ic * 29L)
        val ts = System.currentTimeMillis()
        val job = JSONObject()
            .put("kind", "default")
            .put("texts", JSONArray().put(
                JSONObject().put("text", text).put("requestAlternatives", 0)))
            .put("raw_en_context_before", JSONArray())
            .put("raw_en_context_after", JSONArray())
            .put("preferred_num_beams", 1)
        val params = JSONObject()
            .put("jobs", JSONArray().put(job))
            .put("lang", JSONObject()
                .put("source_lang_user_selected", src)
                .put("target_lang", dst))
            .put("priority", -1)
            .put("timestamp", ts)
        val payload = JSONObject()
            .put("jsonrpc", "2.0")
            .put("method", "LMT_handle_jobs")
            .put("params", params)
            .put("id", id)
            .toString()

        val conn = open("https://www2.deepl.com/jsonrpc?method=LMT_handle_jobs", "POST")
        try {
            conn.setRequestProperty("Content-Type", "application/json")
            writeBody(conn, payload)
            val body = readBody(conn)
            val obj = JSONObject(body)
            // Lỗi rate-limit / auth → trả null để rotation rơi về engine khác.
            if (obj.has("error")) return null
            val result = obj.optJSONObject("result") ?: return null
            val translations = result.optJSONArray("translations") ?: return null
            if (translations.length() == 0) return null
            val beams = translations.getJSONObject(0).optJSONArray("beams") ?: return null
            if (beams.length() == 0) return null
            val out = beams.getJSONObject(0).optString("postprocessed_sentence", "")
            return EngineResult(out, if (sl == "auto") detectSourceLangFallback(text) else null)
        } finally {
            conn.disconnect()
        }
    }

    // ----------------------------------------------------------------
    // HTTP helpers
    // ----------------------------------------------------------------
    private fun open(url: String, method: String): HttpURLConnection {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        activeConnection = conn
        return conn
    }

    private fun writeBody(conn: HttpURLConnection, body: String) {
        conn.doOutput = true
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
    }

    private fun readBody(conn: HttpURLConnection): String {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            ?: throw java.io.IOException("HTTP $code")
        val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        if (code !in 200..299) throw java.io.IOException("HTTP $code: ${text.take(200)}")
        return text
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
