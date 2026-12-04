// FunnyModeTransform.cs - bang anh xa mac dinh CMkey/GhostEngine.
// Dung escape backslash-u-XXXX de csc C# 5 khong bi vo font.
using System;
using System.Collections.Generic;
using System.Text;

namespace CMkeyCombat
{
    static class FunnyModeTransform
    {
        static readonly Dictionary<char, char> HomoglyphMap = new Dictionary<char, char>
        {
            // Chữ thường — bản đồ mặc định CMkey/GhostEngine.
            { 'a', 'ɑ' }, { 'e', 'ε' }, { 'i', 'ɩ' },
            { 'o', 'σ' }, { 'u', 'υ' }, { 'y', 'γ' },
            { 'b', 'ხ' }, { 'c', 'с' }, { 'd', 'ᑯ' },
            { 'đ', 'ᴆ' }, { 'f', 'ғ' }, { 'g', 'ԍ' },
            { 'h', 'ҥ' }, { 'j', 'ј' }, { 'k', 'κ' },
            { 'l', 'ⅼ' }, { 'm', 'ʍ' }, { 'n', 'ͷ' },
            { 'p', 'ρ' }, { 'q', 'ԛ' }, { 'r', 'ʀ' },
            { 's', 'ຣ' }, { 't', 'τ' }, { 'v', 'ѵ' },
            { 'w', 'ω' }, { 'x', 'х' }, { 'z', 'ⴭ' },
            // Chữ hoa — entry riêng theo bản đồ mặc định.
            { 'A', 'ᗅ' }, { 'B', 'β' }, { 'C', 'С' },
            { 'Đ', 'Ð' }, { 'E', 'Ԑ' },
            { 'F', 'Ғ' }, { 'G', 'Ԍ' }, { 'H', 'Ң' },
            { 'I', 'l' }, { 'J', 'Ꭻ' }, { 'K', '₭' },
            { 'L', 'Լ' }, { 'M', 'Ϻ' }, { 'N', 'Ν' },
            { 'O', 'Ο' }, { 'P', 'ᑭ' }, { 'Q', 'Ԛ' },
            { 'R', 'Ʀ' }, { 'S', 'ჽ' }, { 'T', 'Ͳ' },
            { 'U', 'Ս' }, { 'Ư', 'Մ' }, { 'V', 'Ѵ' },
            { 'W', 'Ԝ' }, { 'X', 'Х' }, { 'Y', 'ϒ' },
            { 'Z', 'Ζ' },
            // Chữ số — số 1 được giữ nguyên.
            { '0', 'θ' }, { '2', '２' }, { '3', 'ვ' },
            { '4', 'Ꮞ' }, { '5', 'Ƽ' }, { '6', 'б' },
            { '7', '⁊' }, { '8', 'Ȣ' }, { '9', '୨' },
        };

        public static string TransformChar(char ch)
        {
            char replacement;
            if (!HomoglyphMap.TryGetValue(ch, out replacement)) return null;
            return replacement.ToString();
        }

        public static Dictionary<char, string> GetDefaultMappings()
        {
            var result = new Dictionary<char, string>();
            foreach (var entry in HomoglyphMap)
                result[entry.Key] = entry.Value.ToString();
            return result;
        }

        public static string Transform(string input, bool keepUrlMention)
        {
            return Transform(input, keepUrlMention, TransformChar);
        }

        public static string Transform(string input, bool keepUrlMention, Func<char, string> resolver)
        {
            if (String.IsNullOrEmpty(input)) return input ?? String.Empty;
            if (resolver == null) resolver = TransformChar;
            var result = new StringBuilder(input.Length);
            int i = 0;
            while (i < input.Length)
            {
                int end = i;
                while (end < input.Length && !Char.IsWhiteSpace(input[end])) end++;
                string token = input.Substring(i, end - i);
                if (keepUrlMention && IsProtectedToken(token))
                {
                    result.Append(token);
                }
                else
                {
                    foreach (char ch in token)
                    {
                        string replacement = resolver(ch);
                        if (replacement != null)
                        {
                            result.Append(replacement);
                            continue;
                        }
                        result.Append(ch);
                    }
                }
                if (end < input.Length) { result.Append(input[end]); end++; }
                i = end;
            }
            return result.ToString();
        }

        static bool IsProtectedToken(string token)
        {
            if (String.IsNullOrEmpty(token)) return false;
            if (token[0] == '@' || token[0] == '#') return true;
            string lowerToken = token.ToLowerInvariant();
            if (lowerToken.StartsWith("http://") || lowerToken.StartsWith("https://")
                || lowerToken.StartsWith("http:") || lowerToken.StartsWith("https:")
                || lowerToken.StartsWith("www.")) return true;
            int dot = token.IndexOf('.');
            return dot > 0 && dot < token.Length - 1;
        }

        public static bool HasMapping(char ch)
        {
            return HomoglyphMap.ContainsKey(ch);
        }
    }
}
