// QwenPromptBuilder.cs — prompt chuẩn cho Qwen2.5-1.5B-Instruct (CMkey PC).
//
// Nội dung System Prompt, các cặp Few-Shot theo cặp ngôn ngữ, tham số
// Temperature / TopP / RepeatPenalty / MaxTokens / StopSequences và logic
// CleanModelOutput được giữ nguyên 100% theo đặc tả
// "cmkey_cau_lenh_prompt_chuan_cho_qwen2_5_1_5b.md".
//
// Ghi chú: project build bằng csc C# 5 (.NET Framework) nên các cấu trúc
// init-accessor / range-index / string interpolation / Math.Clamp của bản đặc tả
// được viết lại bằng cú pháp tương đương, không thay đổi ngữ nghĩa hay nội dung.
using System;
using System.Collections.Generic;
using System.Text;
using System.Text.RegularExpressions;

namespace CMkey.Services
{
    public sealed class QwenPromptPayload
    {
        public string Prompt { get; set; }
        public float Temperature { get; set; }
        public float TopP { get; set; }
        public float RepeatPenalty { get; set; }
        public int MaxTokens { get; set; }
        public string[] StopSequences { get; set; }

        public QwenPromptPayload()
        {
            Prompt = string.Empty;
            Temperature = 0.2f;
            TopP = 0.9f;
            RepeatPenalty = 1.1f;
            MaxTokens = 512;
            StopSequences = new string[] { "<|im_end|>", "<|endoftext|>", "<|im_start|>" };
        }
    }

    public static class QwenPromptBuilder
    {
        private static readonly Dictionary<string, string> LangNames =
            new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase)
        {
            { "vi", "Vietnamese" },
            { "en", "English" },
            { "ja", "Japanese" },
            { "ko", "Korean" },
            { "zh", "Simplified Chinese" },
            { "zh-CN", "Simplified Chinese" },
            { "zh-TW", "Traditional Chinese" },
            { "fr", "French" },
            { "de", "German" },
            { "es", "Spanish" },
            { "ru", "Russian" },
            { "th", "Thai" },
            { "id", "Indonesian" },
            { "pt", "Portuguese" },
            { "it", "Italian" },
            { "nl", "Dutch" },
            { "pl", "Polish" },
            { "tr", "Turkish" },
            { "uk", "Ukrainian" },
            { "ar", "Arabic" },
            { "hi", "Hindi" }
        };

        private static readonly Regex PrefixLeakRegex = new Regex(
            @"^(?:translation|translated text|output|result|bản dịch|dịch)\s*[:\-]\s*",
            RegexOptions.IgnoreCase | RegexOptions.Compiled);

        private static readonly Regex UrlTokenRegex = new Regex(
            @"(https?://\S+|www\.\S+)",
            RegexOptions.IgnoreCase | RegexOptions.Compiled);

        public static QwenPromptPayload Build(
            string sourceText,
            string sourceLangCode,
            string targetLangCode,
            string tone,
            bool preserveUppercase)
        {
            bool isCasual = string.Equals(tone, "casual", StringComparison.OrdinalIgnoreCase);
            string srcName = ResolveLangName(sourceLangCode, "the source language");
            string tgtName = ResolveLangName(targetLangCode, targetLangCode);

            string uppercaseRule = preserveUppercase
                ? "The source text is written in ALL CAPS; output the entire translation in ALL CAPS (except URLs)."
                : "Use natural standard capitalization.";

            string systemPrompt = isCasual
                ? "You are a sharp, native bilingual translator. Translate the user's text from " + srcName + " into natural, idiomatic " + tgtName + " as real native speakers talk in daily life.\n" +
                  "Core rules:\n" +
                  "1. Typo & shorthand recovery: Silently infer the intended meaning if the input has typos, missing accents/diacritics, omitted words, or chat slang/abbreviations. Never point out or repeat typos.\n" +
                  "2. Context, metaphors & wordplay: Translate by real meaning, subtext, and vibe—NEVER word-for-word. Adapt idioms, poetic metaphors, sarcasm, and puns into the closest natural equivalent in " + tgtName + ".\n" +
                  "3. Natural tone: Use natural contractions, colloquial phrasing, and authentic everyday slang when fitting. Preserve the raw emotion, humor, or bluntness without censoring or softening.\n" +
                  "4. Preserve tokens: Keep URLs, @mentions, #hashtags, and proper names intact.\n" +
                  "5. Casing: " + uppercaseRule + "\n" +
                  "6. Strict output: Output ONLY the final " + tgtName + " translation. No explanations, no notes in parentheses, no quotation marks, no prefixes."
                : "You are a professional bilingual translator. Translate the user's text from " + srcName + " into clear, polite, and grammatically complete " + tgtName + ".\n" +
                  "Core rules:\n" +
                  "1. Typo & shorthand recovery: Silently infer the intended meaning if the input has typos, missing accents, or shorthand, and render it cleanly in formal " + tgtName + ".\n" +
                  "2. Context & idioms: Convey the true meaning and nuance naturally; adapt metaphors and idioms into polished, professional phrasing instead of literal word-for-word translation.\n" +
                  "3. Style: Avoid slang and casual contractions; maintain a respectful, articulate tone.\n" +
                  "4. Preserve tokens: Keep URLs, @mentions, #hashtags, and proper names intact.\n" +
                  "5. Casing: " + uppercaseRule + "\n" +
                  "6. Strict output: Output ONLY the final " + tgtName + " translation. No explanations, no notes, no quotation marks, no prefixes.";

            var sb = new StringBuilder(1024);
            sb.Append("<|im_start|>system\n").Append(systemPrompt).Append("<|im_end|>\n");

            // Chỉ bơm Few-Shot đúng cặp ngôn ngữ để tránh rò rỉ ngôn ngữ trên model 1.5B
            if (isCasual && !preserveUppercase)
            {
                if (IsLang(sourceLangCode, "vi") && IsLang(targetLangCode, "en"))
                {
                    AppendTurn(sb,
                        "ngay hom ay em di trong mua nhung lai quen tim ko khoa cua",
                        "Walked through the rain that day, leaving my heart unlocked.");
                    AppendTurn(sb,
                        "trận này đánh đỉnh vãi, làm ván nưa ko bro",
                        "That match was insane, wanna run another one, bro?");
                    AppendTurn(sb,
                        "nói ít thôi, lỡ đưa mồm đi chơi xa lại bị khóa mõm giờ",
                        "Keep it down, run your mouth too far and you'll get muted.");
                }
                else if (IsLang(sourceLangCode, "en") && IsLang(targetLangCode, "vi"))
                {
                    AppendTurn(sb,
                        "ngl that clutch was pure cinema, u guys down for 1 more?",
                        "Nói thật pha xử lý đó đỉnh như phim luôn, mấy ông làm thêm ván nữa không?");
                    AppendTurn(sb,
                        "im literally dead rn lmao he walked right into it",
                        "Cười xỉu mất thôi, ông kia tự chui đầu vào rọ luôn.");
                }
            }

            sb.Append("<|im_start|>user\n").Append(sourceText.Trim()).Append("<|im_end|>\n");
            sb.Append("<|im_start|>assistant\n");

            int estimatedTokens = Clamp((sourceText.Length * 2) + 96, 128, 768);

            var payload = new QwenPromptPayload();
            payload.Prompt = sb.ToString();
            payload.Temperature = isCasual ? 0.50f : 0.20f;
            payload.TopP = 0.90f;
            payload.RepeatPenalty = 1.10f;
            payload.MaxTokens = estimatedTokens;
            return payload;
        }

        /// <summary>
        /// Dọn sạch rác sinh thừa của model 1.5B (ngoặc kép bọc ngoài, nhãn "Translation:", token kết thúc)
        /// và ép giữ IN HOA nếu cờ preserveUppercase = true.
        /// </summary>
        public static string CleanModelOutput(string rawOutput, bool preserveUppercase)
        {
            if (string.IsNullOrWhiteSpace(rawOutput)) return string.Empty;

            string text = rawOutput
                .Replace("<|im_end|>", string.Empty)
                .Replace("<|endoftext|>", string.Empty)
                .Replace("<|im_start|>", string.Empty)
                .Trim();

            text = PrefixLeakRegex.Replace(text, string.Empty).Trim();

            // Gỡ dấu ngoặc kép bao ngoài nếu model tự ý bọc toàn bộ câu
            if (text.Length >= 2 &&
                ((text[0] == '"' && text[text.Length - 1] == '"') ||
                 (text[0] == '“' && text[text.Length - 1] == '”') ||
                 (text[0] == '\'' && text[text.Length - 1] == '\'')))
            {
                text = text.Substring(1, text.Length - 2).Trim();
            }

            if (preserveUppercase)
            {
                text = ToUpperPreservingUrls(text);
            }

            return text;
        }

        private static void AppendTurn(StringBuilder sb, string user, string assistant)
        {
            sb.Append("<|im_start|>user\n").Append(user).Append("<|im_end|>\n");
            sb.Append("<|im_start|>assistant\n").Append(assistant).Append("<|im_end|>\n");
        }

        private static bool IsLang(string code, string target)
        {
            string trimmed = code == null ? null : code.Trim();
            return string.Equals(trimmed, target, StringComparison.OrdinalIgnoreCase);
        }

        private static string ResolveLangName(string code, string fallback)
        {
            if (string.IsNullOrWhiteSpace(code) || string.Equals(code, "auto", StringComparison.OrdinalIgnoreCase))
                return fallback;
            string name;
            return LangNames.TryGetValue(code.Trim(), out name) ? name : code.Trim();
        }

        private static string ToUpperPreservingUrls(string input)
        {
            string[] parts = UrlTokenRegex.Split(input);
            var sb = new StringBuilder(input.Length);
            foreach (string part in parts)
            {
                if (string.IsNullOrEmpty(part)) continue;
                sb.Append(UrlTokenRegex.IsMatch(part) ? part : part.ToUpperInvariant());
            }
            return sb.ToString();
        }

        private static int Clamp(int value, int min, int max)
        {
            if (value < min) return min;
            if (value > max) return max;
            return value;
        }
    }
}
