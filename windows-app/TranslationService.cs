// TranslationService.cs — translation backends for the CMkey Dịch nhanh window.
//
// Order of attempts:
//   1. Local LLM (llama-server / LLamaSharp-compatible HTTP server) when one is
//      reachable — gives proper formal vs casual register and slang handling.
//   2. Online Google (gtx) endpoint.
//   3. MyMemory fallback.
//
// When only the online engines are available, a tone post-processor applies the
// requested register so Nghiêm túc / Đời thường still differ. IN HOA segments are
// preserved (URLs excluded) when preserveUppercase is requested.
using System;
using System.Collections.Generic;
using System.Net;
using System.Net.Http;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using System.Web.Script.Serialization;
using CMkey.Services;

namespace CMkeyCombat
{
    sealed class TranslationResult
    {
        public string Text;
        public string Label;

        public TranslationResult(string text, string label)
        {
            Text = text ?? String.Empty;
            Label = label ?? String.Empty;
        }
    }

    sealed class TranslationService : IDisposable
    {
        sealed class CacheEntry
        {
            public string Key;
            public string Value;
            public string Label;
        }

        const int MaxCacheEntries = 128;

        readonly HttpClient _client;
        readonly JavaScriptSerializer _serializer = new JavaScriptSerializer();
        readonly object _cacheLock = new object();
        readonly LinkedList<CacheEntry> _lru = new LinkedList<CacheEntry>();
        readonly Dictionary<string, LinkedListNode<CacheEntry>> _cache = new Dictionary<string, LinkedListNode<CacheEntry>>(StringComparer.Ordinal);
        QwenLlmHost _qwenHost;

        public TranslationService()
        {
            _client = new HttpClient { Timeout = TimeSpan.FromSeconds(8) };
            _client.DefaultRequestHeaders.UserAgent.ParseAdd("CMkey/2.9.45");
        }

        /// <summary>Shared lazy llama-server host for the offline_qwen engine.</summary>
        public QwenLlmHost QwenHost
        {
            get { return _qwenHost ?? (_qwenHost = new QwenLlmHost()); }
        }

        public async Task<TranslationResult> TranslateAsync(string text, string source, string target,
            string tone, bool preserveUppercase, string engine, CancellationToken cancellationToken)
        {
            if (String.IsNullOrWhiteSpace(text)) return new TranslationResult(String.Empty, "");

            source = NormalizeLanguage(source, "auto");
            target = NormalizeLanguage(target, "en");
            tone = NormalizeTone(tone);
            string engineKey = NormalizeEngine(engine);
            string key = engineKey + "\u001f" + source + "\u001f" + target + "\u001f" + tone + "\u001f"
                + (preserveUppercase ? "upper" : "normal") + "\u001f" + text;

            CacheEntry cached = GetCached(key);
            if (cached != null) return new TranslationResult(cached.Value, cached.Label);

            TranslationResult result = null;

            if (engineKey == "offline_qwen" && QwenHost.IsAvailable)
            {
                // Dựng nguyên chuỗi ChatML chuẩn (system + few-shot theo cặp ngôn ngữ
                // + user cuối) và dùng đúng tham số sampling từ QwenPromptBuilder.
                QwenPromptPayload prompt = QwenPromptBuilder.Build(text, source, target, tone, preserveUppercase);
                string rawText = await QwenHost.TranslateRawAsync(prompt, cancellationToken).ConfigureAwait(false);
                if (!String.IsNullOrWhiteSpace(rawText))
                {
                    string cleaned = QwenPromptBuilder.CleanModelOutput(rawText, preserveUppercase);
                    if (!String.IsNullOrWhiteSpace(cleaned))
                        result = new TranslationResult(cleaned, "Qwen Offline");
                }
            }

            // Offline 1 (NLLB) is not bundled; fall back to the online engines so
            // the window never dead-ends.
            if (result == null)
                result = await TryGoogleAsync(text, source, target, cancellationToken).ConfigureAwait(false);
            if (result == null)
                result = await TryMyMemoryAsync(text, source, target, cancellationToken).ConfigureAwait(false);

            if (result == null)
                return new TranslationResult(String.Empty, "");

            string output = result.Text;
            if (result.Label != "Qwen Offline")
                output = ApplyTonePostProcess(output, target, tone);
            if (preserveUppercase && result.Label != "Qwen Offline") output = PreserveUppercase(output);

            PutCached(key, output, result.Label);
            return new TranslationResult(output, result.Label);
        }

        static string NormalizeEngine(string engine)
        {
            if (String.Equals(engine, "offline_qwen", StringComparison.OrdinalIgnoreCase)) return "offline_qwen";
            if (String.Equals(engine, "offline", StringComparison.OrdinalIgnoreCase)) return "offline";
            return "online";
        }

        // ── Shared helpers ──────────────────────────────────────────────────
        static string NormalizeTone(string tone)
        {
            return String.Equals(tone, "casual", StringComparison.OrdinalIgnoreCase) ? "casual" : "formal";
        }

        // ── Online engines ──────────────────────────────────────────────────
        async Task<TranslationResult> TryGoogleAsync(string text, string source, string target,
            CancellationToken cancellationToken)
        {
            try
            {
                string url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl="
                    + Uri.EscapeDataString(source) + "&tl=" + Uri.EscapeDataString(target)
                    + "&dt=t&q=" + Uri.EscapeDataString(text);
                using (HttpResponseMessage response = await _client.GetAsync(url, cancellationToken).ConfigureAwait(false))
                {
                    if ((int)response.StatusCode == 429 || !response.IsSuccessStatusCode) return null;
                    string json = await response.Content.ReadAsStringAsync().ConfigureAwait(false);
                    object parsed = _serializer.DeserializeObject(json);
                    var outer = parsed as object[];
                    if (outer == null || outer.Length == 0) return null;
                    var segments = outer[0] as object[];
                    if (segments == null) return null;
                    var result = new StringBuilder();
                    foreach (object segmentObject in segments)
                    {
                        var segment = segmentObject as object[];
                        if (segment != null && segment.Length > 0 && segment[0] != null)
                            result.Append(Convert.ToString(segment[0], System.Globalization.CultureInfo.InvariantCulture));
                    }
                    string translated = result.ToString();
                    return String.IsNullOrWhiteSpace(translated) ? null : new TranslationResult(translated, "GTX");
                }
            }
            catch (OperationCanceledException) { return null; }
            catch (HttpRequestException) { return null; }
            catch (Exception) { return null; }
        }

        async Task<TranslationResult> TryMyMemoryAsync(string text, string source, string target,
            CancellationToken cancellationToken)
        {
            try
            {
                string langPair = (source == "auto" ? "en" : source) + "|" + target;
                string url = "https://api.mymemory.translated.net/get?q=" + Uri.EscapeDataString(text)
                    + "&langpair=" + Uri.EscapeDataString(langPair);
                using (HttpResponseMessage response = await _client.GetAsync(url, cancellationToken).ConfigureAwait(false))
                {
                    if ((int)response.StatusCode == 429 || !response.IsSuccessStatusCode) return null;
                    string json = await response.Content.ReadAsStringAsync().ConfigureAwait(false);
                    var parsed = _serializer.DeserializeObject(json) as Dictionary<string, object>;
                    if (parsed == null || !parsed.ContainsKey("responseData")) return null;
                    var data = parsed["responseData"] as Dictionary<string, object>;
                    if (data == null || !data.ContainsKey("translatedText")) return null;
                    string translated = data["translatedText"] as string;
                    return String.IsNullOrWhiteSpace(translated) ? null : new TranslationResult(translated, "MyMemory");
                }
            }
            catch (OperationCanceledException) { return null; }
            catch (HttpRequestException) { return null; }
            catch (Exception) { return null; }
        }

        // ── Style post-processing for online engines ────────────────────────
        static string ApplyTonePostProcess(string text, string target, string tone)
        {
            if (String.IsNullOrEmpty(text)) return text;
            // Only English has a reliable contraction table here; other targets
            // keep the engine output so we never corrupt them.
            if (!String.Equals(target, "en", StringComparison.OrdinalIgnoreCase)) return text;

            if (tone == "casual")
            {
                string casual = text;
                casual = ReplaceWord(casual, "do not", "don't");
                casual = ReplaceWord(casual, "does not", "doesn't");
                casual = ReplaceWord(casual, "did not", "didn't");
                casual = ReplaceWord(casual, "cannot", "can't");
                casual = ReplaceWord(casual, "can not", "can't");
                casual = ReplaceWord(casual, "will not", "won't");
                casual = ReplaceWord(casual, "would not", "wouldn't");
                casual = ReplaceWord(casual, "should not", "shouldn't");
                casual = ReplaceWord(casual, "is not", "isn't");
                casual = ReplaceWord(casual, "are not", "aren't");
                casual = ReplaceWord(casual, "was not", "wasn't");
                casual = ReplaceWord(casual, "were not", "weren't");
                casual = ReplaceWord(casual, "have not", "haven't");
                casual = ReplaceWord(casual, "has not", "hasn't");
                casual = ReplaceWord(casual, "I am", "I'm");
                casual = ReplaceWord(casual, "you are", "you're");
                casual = ReplaceWord(casual, "it is", "it's");
                casual = ReplaceWord(casual, "that is", "that's");
                casual = ReplaceWord(casual, "I will", "I'll");
                casual = ReplaceWord(casual, "we will", "we'll");
                casual = ReplaceWord(casual, "they are", "they're");
                return casual;
            }

            string formal = text;
            formal = ReplaceWord(formal, "don't", "do not");
            formal = ReplaceWord(formal, "doesn't", "does not");
            formal = ReplaceWord(formal, "didn't", "did not");
            formal = ReplaceWord(formal, "can't", "cannot");
            formal = ReplaceWord(formal, "won't", "will not");
            formal = ReplaceWord(formal, "wouldn't", "would not");
            formal = ReplaceWord(formal, "shouldn't", "should not");
            formal = ReplaceWord(formal, "isn't", "is not");
            formal = ReplaceWord(formal, "aren't", "are not");
            formal = ReplaceWord(formal, "wasn't", "was not");
            formal = ReplaceWord(formal, "weren't", "were not");
            formal = ReplaceWord(formal, "haven't", "have not");
            formal = ReplaceWord(formal, "hasn't", "has not");
            formal = ReplaceWord(formal, "I'm", "I am");
            formal = ReplaceWord(formal, "you're", "you are");
            formal = ReplaceWord(formal, "it's", "it is");
            formal = ReplaceWord(formal, "that's", "that is");
            formal = ReplaceWord(formal, "I'll", "I will");
            formal = ReplaceWord(formal, "we'll", "we will");
            formal = ReplaceWord(formal, "they're", "they are");
            formal = ReplaceWord(formal, "gonna", "going to");
            formal = ReplaceWord(formal, "wanna", "want to");
            formal = ReplaceWord(formal, "gotta", "have to");
            return formal;
        }

        static string ReplaceWord(string text, string from, string to)
        {
            if (String.IsNullOrEmpty(text)) return text;
            var result = new StringBuilder(text.Length);
            int index = 0;
            while (index < text.Length)
            {
                int found = text.IndexOf(from, index, StringComparison.OrdinalIgnoreCase);
                if (found < 0)
                {
                    result.Append(text, index, text.Length - index);
                    break;
                }
                // Match whole words only so "cannot"→"can't" never rewrites "cannon".
                bool leftBoundary = found == 0 || !Char.IsLetterOrDigit(text[found - 1]);
                int after = found + from.Length;
                bool rightBoundary = after >= text.Length || !Char.IsLetterOrDigit(text[after]);
                result.Append(text, index, found - index);
                result.Append(leftBoundary && rightBoundary ? to : text.Substring(found, from.Length));
                index = after;
            }
            return result.ToString();
        }

        // Keeps the whole output upper-case when the source was fully upper-case,
        // but never upper-cases URLs.
        static string PreserveUppercase(string text)
        {
            if (String.IsNullOrEmpty(text)) return text;
            var urls = new List<string>();
            var stripped = ExtractUrls(text, urls);
            bool hasCased = false;
            foreach (char ch in stripped)
            {
                if (!Char.IsLetter(ch)) continue;
                hasCased = true;
                if (Char.IsLower(ch)) return text;
            }
            if (!hasCased) return text;
            string upper = stripped.ToUpperInvariant();
            var result = new StringBuilder(upper);
            for (int i = 0; i < urls.Count; i++)
            {
                string token = "{{URL" + i + "}}";
                int pos = result.ToString().IndexOf(token, StringComparison.Ordinal);
                if (pos < 0) continue;
                result.Remove(pos, token.Length);
                result.Insert(pos, urls[i]);
            }
            return result.ToString();
        }

        static string ExtractUrls(string text, List<string> urls)
        {
            var result = new StringBuilder(text.Length);
            int index = 0;
            while (index < text.Length)
            {
                int found = IndexOfUrl(text, index);
                if (found < 0)
                {
                    result.Append(text, index, text.Length - index);
                    break;
                }
                result.Append(text, index, found - index);
                int end = found;
                while (end < text.Length && !Char.IsWhiteSpace(text[end])) end++;
                urls.Add(text.Substring(found, end - found));
                result.Append("{{URL").Append(urls.Count - 1).Append("}}");
                index = end;
            }
            return result.ToString();
        }

        static int IndexOfUrl(string text, int start)
        {
            int best = -1;
            foreach (string marker in new[] { "http://", "https://", "www." })
            {
                int found = text.IndexOf(marker, start, StringComparison.OrdinalIgnoreCase);
                if (found >= 0 && (best < 0 || found < best)) best = found;
            }
            return best;
        }

        static string NormalizeLanguage(string code, string fallback)
        {
            if (String.IsNullOrWhiteSpace(code)) return fallback;
            if (String.Equals(code, "zh-TW", StringComparison.OrdinalIgnoreCase)) return "zh-TW";
            return code.Trim().ToLowerInvariant();
        }

        CacheEntry GetCached(string key)
        {
            lock (_cacheLock)
            {
                LinkedListNode<CacheEntry> node;
                if (!_cache.TryGetValue(key, out node)) return null;
                _lru.Remove(node);
                _lru.AddFirst(node);
                return node.Value;
            }
        }

        void PutCached(string key, string value, string label)
        {
            lock (_cacheLock)
            {
                LinkedListNode<CacheEntry> old;
                if (_cache.TryGetValue(key, out old))
                {
                    old.Value.Value = value;
                    old.Value.Label = label;
                    _lru.Remove(old);
                    _lru.AddFirst(old);
                    return;
                }
                var node = _lru.AddFirst(new CacheEntry { Key = key, Value = value, Label = label });
                _cache[key] = node;
                if (_cache.Count <= MaxCacheEntries) return;
                LinkedListNode<CacheEntry> last = _lru.Last;
                _lru.RemoveLast();
                _cache.Remove(last.Value.Key);
            }
        }

        public void Dispose()
        {
            _client.Dispose();
            if (_qwenHost != null) { _qwenHost.Dispose(); _qwenHost = null; }
        }
    }
}
