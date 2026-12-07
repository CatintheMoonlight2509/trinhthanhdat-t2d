// TelexEngine.cs — Port 1:1 của engine viettelex stateful bên Android
// (app/.../latin/telexengine/TelexEngine.kt + Tables + SpellValidator + EnglishRestore).
// Engine theo dõi trạng thái parse qua từng keystroke (feed/backspace) và tự
// restore từ tiếng Anh ở word boundary (commitText(autoRestore:true)) qua bảng
// EnglishCollisions/EnglishContextWords. Flags được set giống VietTelexEngineCombiner:
//   englishWordRestore=true, collisionPrefersVietnamese=false, freeMarking=true,
//   modernTone=false (classic), liveSpellCheck=false, vniMode=false.
// Không phụ thuộc thư viện ngoài — build được bằng csc.exe.
using System;
using System.Collections.Generic;
using System.Text;

namespace CMkeyCombat
{
    /// <summary>Kết quả của feed/backspace/commitBoundary (Swift TelexAction).</summary>
    abstract class TelexAction
    {
        public sealed class Passthrough : TelexAction { }
        public sealed class None : TelexAction { }
        public sealed class Replace : TelexAction
        {
            public int Backspaces;
            public string Insert;
            public Replace(int bs, string ins) { Backspaces = bs; Insert = ins; }
        }
        public static readonly Passthrough Pass = new Passthrough();
        public static readonly None Noop = new None();
    }

    static class Mark
    {
        public const int NONE = 0, CIRCUMFLEX = 1, BREVE = 2, HORN = 3, BAR = 4;
    }

    static class T
    {
        public const int NONE = 0, ACUTE = 1, GRAVE = 2, HOOK = 3, TILDE = 4, DOT = 5;
    }

    static class Ascii
    {
        public static bool IsVowel(int c)
        {
            int i = (c - 'a') & 0xFF;
            return i < 26 && (((1 << 0) | (1 << 4) | (1 << 8) | (1 << 14) | (1 << 20) | (1 << 24)) >> i & 1) == 1;
        }
        public static bool IsLetter(int c) { return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'); }
        public static bool IsDigit(int c) { return c >= '0' && c <= '9'; }
        public static bool IsUpper(int c) { return c >= 'A' && c <= 'Z'; }
        public static int Lower(int c) { return IsUpper(c) ? c + 32 : c; }
        public static int ToneForKey(int c)
        {
            switch (c)
            {
                case 's': return T.ACUTE;
                case 'f': return T.GRAVE;
                case 'r': return T.HOOK;
                case 'x': return T.TILDE;
                case 'j': return T.DOT;
                default: return -1;
            }
        }
    }

    static class Tables
    {
        static readonly string[] tonedGroups = {
            "aáàảãạ", "ăắằẳẵặ", "âấầẩẫậ", "eéèẻẽẹ", "êếềểễệ", "iíìỉĩị",
            "oóòỏõọ", "ôốồổỗộ", "ơớờởỡợ", "uúùủũụ", "ưứừửữự", "yýỳỷỹỵ",
            "AÁÀẢÃẠ", "ĂẮẰẲẴẶ", "ÂẤẦẨẪẬ", "EÉÈẺẼẸ", "ÊẾỀỂỄỆ", "IÍÌỈĨỊ",
            "OÓÒỎÕỌ", "ÔỐỒỔỖỘ", "ƠỚỜỞỠỢ", "UÚÙỦŨỤ", "ƯỨỪỬỮỰ", "YÝỲỶỸỴ",
        };

        const int TONELESS_LIMIT = 0x200;
        const int DETONE_LIMIT = 0x2000;
        static readonly int[] tonedRow = new int[TONELESS_LIMIT];
        static readonly int[] tonedForms = new int[tonedGroups.Length * 6];
        static readonly int[] detone = new int[DETONE_LIMIT];

        static Tables()
        {
            for (int i = 0; i < TONELESS_LIMIT; i++) tonedRow[i] = -1;
            for (int i = 0; i < DETONE_LIMIT; i++) detone[i] = -1;
            for (int row = 0; row < tonedGroups.Length; row++)
            {
                string g = tonedGroups[row];
                int b = g[0];
                tonedRow[b] = row;
                for (int i = 0; i < 6; i++)
                {
                    int s = g[i];
                    tonedForms[row * 6 + i] = s;
                    detone[s] = (b << 3) | i;
                }
            }
        }

        public static int Detone(int scalar)
        {
            return scalar >= 0 && scalar < DETONE_LIMIT ? detone[scalar] : -1;
        }

        /// <summary>lowercase ascii base + mark -> toneless scalar.</summary>
        public static int MarkedScalar(int b, int mark, bool upper)
        {
            if (mark != Mark.NONE)
            {
                switch (b)
                {
                    case 'a':
                        if (mark == Mark.CIRCUMFLEX) return upper ? 'Â' : 'â';
                        if (mark == Mark.BREVE) return upper ? 'Ă' : 'ă';
                        break;
                    case 'e':
                        if (mark == Mark.CIRCUMFLEX) return upper ? 'Ê' : 'ê';
                        break;
                    case 'o':
                        if (mark == Mark.CIRCUMFLEX) return upper ? 'Ô' : 'ô';
                        if (mark == Mark.HORN) return upper ? 'Ơ' : 'ơ';
                        break;
                    case 'u':
                        if (mark == Mark.HORN) return upper ? 'Ư' : 'ư';
                        break;
                    case 'd':
                        if (mark == Mark.BAR) return upper ? 'Đ' : 'đ';
                        break;
                }
            }
            return upper ? (b - 32) & 0xFF : b;
        }

        public static int ApplyTone(int scalar, int tone)
        {
            if (tone == T.NONE) return scalar;
            if (scalar < 0 || scalar >= TONELESS_LIMIT) return scalar;
            int row = tonedRow[scalar];
            if (row < 0) return scalar;
            return tonedForms[row * 6 + tone];
        }

        public const int CLASS_COUNT = 33;

        /// <summary>0-25 = a-z; 26-32 = â ă ê ô ơ ư đ.</summary>
        public static int LetterClass(int b, int mark)
        {
            if (mark != Mark.NONE)
            {
                switch (b)
                {
                    case 'a':
                        if (mark == Mark.CIRCUMFLEX) return 26;
                        if (mark == Mark.BREVE) return 27;
                        break;
                    case 'e':
                        if (mark == Mark.CIRCUMFLEX) return 28;
                        break;
                    case 'o':
                        if (mark == Mark.CIRCUMFLEX) return 29;
                        if (mark == Mark.HORN) return 30;
                        break;
                    case 'u':
                        if (mark == Mark.HORN) return 31;
                        break;
                    case 'd':
                        if (mark == Mark.BAR) return 32;
                        break;
                }
            }
            return (b - 'a') & 0xFF;
        }

        public static int CharClass(char c)
        {
            if (c >= 'a' && c <= 'z') return c - 'a';
            switch (c)
            {
                case 'â': return 26;
                case 'ă': return 27;
                case 'ê': return 28;
                case 'ô': return 29;
                case 'ơ': return 30;
                case 'ư': return 31;
                case 'đ': return 32;
                default: return -1;
            }
        }

        static readonly long vowelClassMask = BuildVowelMask();
        static long BuildVowelMask()
        {
            long m = 0;
            foreach (char ch in "aeiouyâăêôơư") m |= 1L << CharClass(ch);
            return m;
        }
        public static bool IsVowelClass(int c)
        {
            return c >= 0 && c <= 63 && ((vowelClassMask >> c) & 1L) == 1L;
        }
    }

    /// <summary>Flat trie over the 33-letter class alphabet. -1 = absent; mask 0 = not a word.</summary>
    sealed class ClassTrie
    {
        readonly int[] next;
        readonly int[] masks;

        public ClassTrie(List<KeyValuePair<string, int>> words)
        {
            int stride = Tables.CLASS_COUNT;
            int[] nx = new int[stride * 64];
            for (int i = 0; i < nx.Length; i++) nx[i] = -1;
            int[] ms = new int[64];
            int nodes = 1;
            foreach (var kv in words)
            {
                string w = kv.Key;
                int accept = kv.Value;
                var path = new int[w.Length];
                bool ok = true;
                for (int i = 0; i < w.Length; i++)
                {
                    int c = Tables.CharClass(w[i]);
                    if (c < 0) { ok = false; break; }
                    path[i] = c;
                }
                if (!ok) continue;
                int node = 0;
                foreach (int c in path)
                {
                    int slot = node * stride + c;
                    if (nx[slot] < 0)
                    {
                        if (nodes == ms.Length)
                        {
                            Array.Resize(ref ms, ms.Length * 2);
                            var grown = new int[nx.Length * 2];
                            for (int i = 0; i < grown.Length; i++) grown[i] = -1;
                            Array.Copy(nx, grown, nx.Length);
                            nx = grown;
                        }
                        nx[slot] = nodes;
                        nodes++;
                    }
                    node = nx[slot];
                }
                ms[node] |= Math.Max(accept, 1);
            }
            next = new int[nodes * stride];
            Array.Copy(nx, next, next.Length);
            masks = new int[nodes];
            Array.Copy(ms, masks, nodes);
        }

        public int Step(int node, int cls)
        {
            if (cls < 0 || cls >= Tables.CLASS_COUNT) return -1;
            return next[node * Tables.CLASS_COUNT + cls];
        }
        public int Mask(int node) { return masks[node]; }
    }

    static class SyllableValidator
    {
        internal static readonly string[] onsets = {
            "", "b", "c", "ch", "d", "đ", "g", "gh", "gi", "h", "k", "kh", "l",
            "m", "n", "ng", "ngh", "nh", "p", "ph", "qu", "r", "s", "t", "th",
            "tr", "v", "x", "z", "dz", "kr",
        };

        internal static readonly HashSet<string> rimes = ParseWords(@"
        a ac ach ai am an ang anh ao ap at au ay ak
        ă ăc ăm ăn ăng ăp ăt ăk
        â âc âm ân âng âp ât âu ây
        e ec em en eng eo ep et
        ê êch êm ên êng ênh êp êt êu
        i ich im in inh ip it iu ia
        iă
        ik
        iê iêc iêm iên iêng iêp iêt iêu
        ie
        o oc oi om on ong op ot
        oa oac oach oai oam oan oang oanh oao oap oat oay
        oă oăc oăm oăn oăng oăt
        oe oem oen oeo oet
        oo oong ooc
        ô ôc ôi ôm ôn ông ôp ôt
        ơ ơi ơm ơn ơp ơt
        u uc ui um un ung up ut ua
        uâ uân uâng uât uây
        uê uêch uên uênh
        uô uôc uôi uôm uôn uông uôt uơ
        uy uya uych uyn uynh uyt uyu uyên uyêt
        ư ưa ưc ưi ưm ưn ưng ưt ưu
        ưk
        ươ ươi ươm ươn ương ươp ươt ươu ươc
        y yê yêm yên yêng yêt yêu
        ");

        internal static HashSet<string> ParseWords(string list)
        {
            var set = new HashSet<string>();
            int i = 0, n = list.Length;
            while (i < n)
            {
                while (i < n && (list[i] == ' ' || list[i] == '\n' || list[i] == '\r' || list[i] == '\t')) i++;
                int s = i;
                while (i < n && list[i] != ' ' && list[i] != '\n' && list[i] != '\r' && list[i] != '\t') i++;
                if (i > s) set.Add(list.Substring(s, i - s));
            }
            return set;
        }

        static int ToneMask(string r)
        {
            if (r == "ưk") return (1 << T.GRAVE) | (1 << T.ACUTE) | (1 << T.DOT);
            bool stop = r.EndsWith("p") || r.EndsWith("t") || r.EndsWith("c") || r.EndsWith("ch") || r.EndsWith("k");
            return stop ? (1 << T.ACUTE) | (1 << T.DOT) : 0x3F;
        }

        internal static readonly HashSet<string> teencodeOnsets = new HashSet<string> { "z", "dz" };
        internal static readonly HashSet<string> teencodeRimes = new HashSet<string> { "ie", "ik", "ưk" };

        static char FoldBase(char c)
        {
            switch (c)
            {
                case 'ă':
                case 'â': return 'a';
                case 'ê': return 'e';
                case 'ô':
                case 'ơ': return 'o';
                case 'ư': return 'u';
                case 'đ': return 'd';
                default: return c;
            }
        }
        static string Fold(string s)
        {
            var sb = new StringBuilder(s.Length);
            foreach (char c in s) sb.Append(FoldBase(c));
            return sb.ToString();
        }

        static List<KeyValuePair<string, int>> Pairs(IEnumerable<string> ws, Func<string, int> mask)
        {
            var l = new List<KeyValuePair<string, int>>();
            foreach (var w in ws) l.Add(new KeyValuePair<string, int>(w, mask(w)));
            return l;
        }

        internal static readonly ClassTrie onsetExact = new ClassTrie(Pairs(onsets, _ => 1));
        internal static readonly ClassTrie rimeExact = new ClassTrie(Pairs(rimes, ToneMask));
        internal static readonly ClassTrie onsetExactStd = new ClassTrie(Pairs(Except(onsets, teencodeOnsets), _ => 1));
        internal static readonly ClassTrie rimeExactStd = new ClassTrie(Pairs(Except(rimes, teencodeRimes), ToneMask));
        internal static readonly ClassTrie onsetFolded = new ClassTrie(Pairs(Map(onsets, Fold), _ => 1));
        internal static readonly ClassTrie rimeFolded = new ClassTrie(Pairs(Map(rimes, Fold), _ => 1));
        internal static readonly ClassTrie onsetFoldedStd = new ClassTrie(Pairs(Map(Except(onsets, teencodeOnsets), Fold), _ => 1));
        internal static readonly ClassTrie rimeFoldedStd = new ClassTrie(Pairs(Map(Except(rimes, teencodeRimes), Fold), _ => 1));

        static IEnumerable<string> Except(IEnumerable<string> src, HashSet<string> ex)
        {
            foreach (var s in src) if (!ex.Contains(s)) yield return s;
        }
        static IEnumerable<string> Map(IEnumerable<string> src, Func<string, string> f)
        {
            foreach (var s in src) yield return f(s);
        }

        static bool KOnsetAllows(int c)
        {
            return c == 'i' - 'a' || c == 'e' - 'a' || c == 28 || c == 'y' - 'a';
        }

        const int C_O = 'o' - 'a';
        const int C_Y = 'y' - 'a';
        const int C_G = 'g' - 'a';
        const int C_R = 'r' - 'a';
        const int C_Z = 'z' - 'a';
        const int C_H = 'h' - 'a';
        const int C_D = 'd' - 'a';
        const int C_C = 'c' - 'a';
        const int C_K = 'k' - 'a';
        const int C_Q = 'q' - 'a';
        const int C_U = 'u' - 'a';
        const int C_I = 'i' - 'a';

        public static bool IsValidSyllable(int[] classes, int n, int tone, bool teencode)
        {
            if (n == 0) return false;
            if (teencode && n == 2 && classes[0] == C_O && classes[1] == C_Y) return true;
            if (teencode && n >= 3 && tone == T.GRAVE && classes[n - 2] == C_O && classes[n - 1] == C_Y)
            {
                int c0 = classes[0];
                if (n == 3 && (c0 == C_G || c0 == C_R || c0 == C_Z || c0 == C_H)) return true;
                if (n == 4 && ((c0 == C_D && classes[1] == C_Z) || (c0 == C_C && classes[1] == C_H))) return true;
            }
            if (teencode && n == 3 && tone == T.NONE && classes[0] == 32 && classes[1] == C_O && classes[2] == C_U) return true;
            var onsetT = teencode ? onsetExact : onsetExactStd;
            var rimeT = teencode ? rimeExact : rimeExactStd;

            int pos = 0;
            while (pos < n && !Tables.IsVowelClass(classes[pos])) pos++;
            int onsetEnd = pos;
            bool quGlide = false;
            bool iGlide = false;
            if (pos >= 1 && classes[0] == C_Q && pos < n && classes[pos] == C_U &&
                pos + 1 < n && Tables.IsVowelClass(classes[pos + 1]))
            {
                onsetEnd = pos + 1;
                quGlide = true;
            }
            else if (n >= 3 && classes[0] == C_G && classes[1] == C_I && Tables.IsVowelClass(classes[2]))
            {
                onsetEnd = 2;
            }
            else if (pos + 1 < n && classes[pos] == C_I && Tables.IsVowelClass(classes[pos + 1]))
            {
                iGlide = true;
            }
            if (Accepts(classes, n, tone, teencode, onsetT, rimeT, onsetEnd, onsetEnd)) return true;
            if (quGlide && Accepts(classes, n, tone, teencode, onsetT, rimeT, onsetEnd, pos)) return true;
            if (iGlide && Accepts(classes, n, tone, teencode, onsetT, rimeT, pos, pos + 1)) return true;
            return onsetEnd != pos && Accepts(classes, n, tone, teencode, onsetT, rimeT, pos, pos);
        }

        static bool Accepts(int[] classes, int n, int tone, bool teencode,
            ClassTrie onsetT, ClassTrie rimeT, int onsetEnd, int rimeStart)
        {
            int node = 0;
            for (int k = 0; k < onsetEnd; k++)
            {
                node = onsetT.Step(node, classes[k]);
                if (node < 0) return false;
            }
            if (onsetT.Mask(node) == 0) return false;
            if (!teencode && onsetEnd == 1 && classes[0] == C_K && rimeStart < n && !KOnsetAllows(classes[rimeStart])) return false;
            int rnode = 0;
            for (int k = rimeStart; k < n; k++)
            {
                rnode = rimeT.Step(rnode, classes[k]);
                if (rnode < 0) return false;
            }
            return ((rimeT.Mask(rnode) >> tone) & 1) == 1;
        }

        public static bool IsValidSyllable(string word, bool teencode)
        {
            if (word.Length == 0) return false;
            string lower = word.ToLowerInvariant();
            var classes = new int[lower.Length];
            int tone = T.NONE, n = 0;
            foreach (char ch in lower)
            {
                char toneless = ch;
                int d = Tables.Detone(ch);
                if (d >= 0)
                {
                    toneless = (char)(d >> 3);
                    int t = d & 7;
                    if (t != T.NONE)
                    {
                        if (tone != T.NONE) return false;
                        tone = t;
                    }
                }
                int cls = Tables.CharClass(toneless);
                if (cls < 0) return false;
                classes[n++] = cls;
            }
            return IsValidSyllable(classes, n, tone, teencode);
        }

        internal static bool IsValidSyllableScalars(int[] scalars, int n, bool teencode, int[] buf)
        {
            if (n == 0) return false;
            int tone = T.NONE;
            for (int i = 0; i < n; i++)
            {
                int cp = scalars[i];
                if (cp > 0xFFFF) return false;
                int toneless = char.ToLowerInvariant((char)cp);
                int d = Tables.Detone(toneless);
                if (d >= 0)
                {
                    toneless = d >> 3;
                    int t = d & 7;
                    if (t != T.NONE)
                    {
                        if (tone != T.NONE) return false;
                        tone = t;
                    }
                }
                int cls = Tables.CharClass((char)toneless);
                if (cls < 0) return false;
                buf[i] = cls;
            }
            return IsValidSyllable(buf, n, tone, teencode);
        }

        static int Cls(int[] bases, int i) { return ((bases[i] & 0x7F) - 'a') & 0xFF; }

        /// <summary>Prefix plausibility over folded bases (bit 7 = carries a mark). Permissive.</summary>
        public static bool IsValidPrefix(int[] bases, int n, bool teencode)
        {
            if (n == 0) return true;
            var onsetF = teencode ? onsetFolded : onsetFoldedStd;
            var rimeF = teencode ? rimeFolded : rimeFoldedStd;
            for (int i = 0; i < n; i++) if (!Ascii.IsLetter(bases[i] & 0x7F)) return false;

            int pos = 0;
            while (pos < n && !Ascii.IsVowel(bases[pos] & 0x7F)) pos++;
            if (pos == n)
            {
                int node = 0;
                for (int i = 0; i < n; i++)
                {
                    node = onsetF.Step(node, Cls(bases, i));
                    if (node < 0) return false;
                }
                return true;
            }
            if (teencode && n == 2 && bases[0] == 'o' && bases[1] == 'y') return true;
            if (teencode && n >= 3 && (bases[n - 2] & 0x7F) == 'o' && (bases[n - 1] & 0x7F) == 'y')
            {
                int b0 = bases[0] & 0x7F, b1 = bases[1] & 0x7F;
                if (n == 3 && (b0 == 'g' || b0 == 'r' || b0 == 'z' || b0 == 'd' || b0 == 'h')) return true;
                if (n == 4 && ((b0 == 'd' && b1 == 'z') || (b0 == 'c' && b1 == 'h'))) return true;
            }
            if (teencode && n == 3 && (bases[0] & 0x7F) == 'd' && (bases[1] & 0x7F) == 'o' && (bases[2] & 0x7F) == 'u') return true;
            if (teencode && n == 2 && (bases[0] & 0x7F) == 'o' && (bases[1] & 0x7F) == 'u') return true;
            if (teencode && n == 2 && (bases[0] & 0x7F) == 'u' && (bases[1] & 0x7F) == 'o') return true;
            if (teencode && n == 3 && (bases[0] & 0x7F) == 'i' && (bases[1] & 0x7F) == 'u' && (bases[2] & 0x7F) == 'o') return true;
            if (teencode && n == 2 && (bases[0] & 0x7F) == 'i' && (bases[1] & 0x7F) == 'u') return true;
            if (teencode && n >= 3)
            {
                if ((bases[n - 2] & 0x7F) == 'o' && (bases[n - 1] & 0x7F) == 'u') return true;
                if (n >= 3 && (bases[n - 3] & 0x7F) == 'i' && (bases[n - 2] & 0x7F) == 'u' && (bases[n - 1] & 0x7F) == 'o') return true;
            }

            int quAlt = (bases[0] & 0x7F) == 'q' && (bases[pos] & 0x7F) == 'u' ? pos + 1 : -1;
            int giAlt = (bases[0] & 0x7F) == 'g' && n >= 2 && (bases[1] & 0x7F) == 'i' ? 2 : -1;
            return PrefixReading(bases, n, onsetF, rimeF, pos, pos)
                || PrefixReading(bases, n, onsetF, rimeF, quAlt, quAlt)
                || PrefixReading(bases, n, onsetF, rimeF, giAlt, giAlt)
                || PrefixReading(bases, n, onsetF, rimeF, quAlt, pos);
        }

        static bool PrefixReading(int[] bases, int n, ClassTrie onsetF, ClassTrie rimeF, int onsetEnd, int rimeStart)
        {
            if (onsetEnd < 0 || onsetEnd > n) return false;
            int node = 0;
            for (int i = 0; i < onsetEnd; i++)
            {
                node = onsetF.Step(node, Cls(bases, i));
                if (node < 0) return false;
            }
            if (onsetF.Mask(node) == 0) return false;
            int rnode = 0;
            for (int i = rimeStart; i < n; i++)
            {
                rnode = rimeF.Step(rnode, Cls(bases, i));
                if (rnode < 0) return false;
            }
            return true;
        }

        public static bool IsValidPrefix(string word, bool teencode)
        {
            if (word.Length == 0) return true;
            string lower = word.ToLowerInvariant();
            var bases = new int[lower.Length];
            int n = 0;
            foreach (char ch in lower)
            {
                char toneless = ch;
                int d = Tables.Detone(ch);
                if (d >= 0) toneless = (char)(d >> 3);
                if (Tables.CharClass(toneless) < 0) return false;
                char folded = FoldBase(toneless);
                if (folded >= 128) return false;
                bases[n++] = folded | (folded == toneless ? 0 : 0x80);
            }
            return IsValidPrefix(bases, n, teencode);
        }
    }

    /// <summary>Word set probed by IntArray+len without building a String on the hot path.</summary>
    sealed class WordSet
    {
        readonly HashSet<string> set;
        public WordSet(IEnumerable<string> words) { set = new HashSet<string>(words); }
        public bool Contains(int[] buf, int len)
        {
            var sb = new StringBuilder(len);
            for (int i = 0; i < len; i++) sb.Append((char)buf[i]);
            return set.Contains(sb.ToString());
        }
        public bool Contains(string s) { return set.Contains(s); }
    }

    static class EnglishCollisions
    {
        public static readonly WordSet words = new WordSet(SyllableValidator.ParseWords(LIST));
        const string LIST = @"
access accessed accessible accessing accessories accessory achievements across actress
address addresses admission admissions advantage advantages affair affairs affect affected
affecting affects affiliate affiliated affiliates affiliation afford affordable aggressive
agricultural agriculture aircraft airport alabama analysis andorra appropriate
architecture arizona arkansas arm arms arrange arranged arrangement arrangements array
arrest arrested arrival arrivals arrive arrived arrives arrow artists arts ask aspects ass
assault assembled assembly assert asserts assess assessed assessing assessment assessments
asset assets assign assigned assignment assignments assist assistance assistant assisted
assists associate associated associates association associations assume assumed assumes
assuming assumption assumptions assurance assure assured atlanta authorized avatar
awareness bahamas barbara barrel barrier barriers barry bars basis bass berry best between
bias bits bizarre blackberry bless blessed boats border born boss boxes brass breasts
brussels buffalo buffer business businesses busy buys canada canberra cardiff career
careers carried carrier carriers carries carroll carry carrying cars cases cassette cast
causes cemetery census character characters charms charter charts chassis cherry
cherrypick chess chief chosen christmas class classes classic classical classics
classified classifieds classroom cliff coast coffee commission commissioner commissions
compressed compression congress consistent constitutes consultants contemporary contractor
contractors controller converter cookbook cordless core corner corporate corporation
correct corrected correction corrections correctly correlation corruption cost costs
courses crisis cross crossing crossword cruises currencies currency current currently
curriculum daddy darkness database databases december decided decisions dedicated deemed
deeper defend delete dense designs dies diff differ difference differences different
differential differently difficult difficulties difficulty diffs dimensions director
directories directors directory discounts discuss discussed discussion discussions disease
diseases disorders displays does donor donors doom door doors dose down dress dressed
dresses dressing dvd dvds earlier earrings effect effective effectively effects efficiency
efficient efficiently effort efforts element elementary elements embassy emission
emissions enterprise enterprises ericsson err error errors essay essays essence essential
essentially essentials essex establish established estimates exists expenses explorer
express expressed expression february ferrari ferry fitness fleece former forward fossil
freeze furniture further fuss gary gene genes genre genres gets ghost gifts glass glasses
glossary goes gore gossip governor grass greece greene griffin gross guess guests guns
guys happiness hardcore hardcover hardware harris harrison harry her here hire hiss honor
honors horrible horror horse hose hospitals host houses hurricane illness implemented
impossible impressed impression impressive incorrect increases incurred independent
institutions interests interior interracial investments irrigation islands issue issued
issues jeff jefferson jeffrey jerry jesse jessica jesus jewellery kansas karma kerry kiss
kissing kits laboratory larger larry last law laws lesbians less lesser lesson lessons
libraries library lies life list listings lists literature loans lose loss losses
madagascar madness major manufacturer maps marks marriage married marriott mary mask mass
massage massive mattress meets melissa mens merry mess message messages messaging
messenger meters metres mirror mirrors miss missed missile missing mission missions
mississippi missouri mistress mixer moderator more morris morrison moss most motors murray
must narrative narrow nasa necessary needed needle nginx nissan northern nose occurred
occurrence occurring off offense offensive offer offered offering offerings offers office
officer officers offices official officially officials offline offset offsetof offshore
omissions operator operators or order ordered ordering orders organization organized
outdoor outdoors outlook pair pairs para paragraph parameter parameters paris parks
particular particularly partner partners partnership parts pass passage passed passenger
passengers passes passing passion passive passport passwd password passwords past pasta
pays peer peers pens per permission permissions perry personals persons pets photos
physics pieces pierre pins piss pissing plaintiff poems poor porn porno ports pose
positions possess possession possibility possible possibly post posts preferences
preferred presents press pressed pressing pressure princess process processed processes
processing processor processors profession professional professor progress progressive
proposals protocol protocols provisions purposes pussy puts quarter questions raw reasons
redeem refer reference references referred refuse regardless releases remember remembered
renaissance represents requests researchers residents resistance response responses
responsible rest results rise risk risks rooms rose russell russia russian sass disk lisk
pisk saw says secretary see seeker seekers seem seemed seems sees selected sense sentences
september server servers session sessions settlement sexo sheffield sheriff sierra sleeve
soon sorry speeches staff staffing stainless starring statistics stderr stress stuff
stuffed submission submissions success successful successfully suffer suffered suffering
sufficient sufficiently suggestions sunglasses superior surgery surrey surround surrounded
surrounding sussex swiss systems tariff task tasks teens temperature temporary tennessee
term terms terrace terraform terrain terrible territories territory terror terrorism
terrorist terrorists terry test tests themes themselves there these thickness thongs those
thousands tier ties tiffany tire tires tissue tomorrow tons toolbox topless town traffic
transactions transferred transmission transsexual trees tries trips troops trust turn
turns universities unless unsubscribe usa uses vary versions verzeichnis vessel vessels
virus visa visits war warranty wars wax websites wireless wisconsin workers writer writers
wrong xanax zero zoom
";
    }

    static class EnglishContextWords
    {
        public static readonly WordSet words = new WordSet(SyllableValidator.ParseWords(WORDS));
        public static readonly WordSet restoreOnly = new WordSet(SyllableValidator.ParseWords(RESTORE_ONLY));
        public static readonly WordSet neutralLoanwords = new WordSet(SyllableValidator.ParseWords(NEUTRAL));
        public static readonly WordSet functionWords = new WordSet(SyllableValidator.ParseWords(FUNCTION));
        public static readonly WordSet contractionTails = new WordSet(SyllableValidator.ParseWords(CONTRACTION_TAILS));
        public static readonly string[] gateWords = { "been" };
        public static readonly WordSet[] gatePredecessors = {
            new WordSet(SyllableValidator.ParseWords("have has had having ve")),
        };
        public const int maxLength = 12;

        const string WORDS = @"
i you he she it we they me him her us them my your his its our their mine yours hers ours
theirs this that these those who whom whose which what myself yourself himself herself
itself ourselves themselves is am are was were be been being do does did done doing have
has had having will would shall should can could may might must get gets got go goes going
make makes made take takes took see saw seen know knew want wants need needs like likes
use uses used say says said come comes came think thinks look looks find found give gives
tell work works call calls an the some any every each all both half few many much more
most several enough such other another same of to in on at by for with from into onto up
out off over under about after before between through during without within along across
behind beyond upon and or but nor so yet if then than because while when where why how
though although unless until whether since as not here there now just only also too very
default back down new old good great big small little long high low right left next last
first one two three again always never often still even much day time way man men people
thing things runs loans songs sons moms cams lens rays vans bans tins tans dams hams thus
air ais ams ans arm asn asp bangs barn beer beest bens best bins bits bons boost boots
born burn cans caps cast cats chair chans chaos charm chens chest chips choes choir chose
cons corn cost cums cups cuts dans days deer deest dims dist docs doms dons dust ems ens
eos est gaps gary gays hair hangs hans harm hats hays heer heest here hero hist hits hoest
hongs horn host hungs inf ins ira ist its keeps kens kits langs lans laos last lats lays
leer leest leos lets lips lisa list loes loest longs loops lose lost lots luis mais mans
mary mats mays meest meets mens mere mias most must nams neer neest neos nest nons norm
nuts oer oes oops owns past pest pets pics queens queest quest taxi teest term test thais
thats theer theest there these tims tips tits toer toes toest toms tops towns turn ums ups
uri urw usa usc vary vast vees veest vias visa vons was
";
        const string RESTORE_ONLY = @"
a wow ok okay oh ah aha hey hi hello yay yeah yep nope oops ouch hmm huh haha hehe lol omg
wtf bye sorry thanks thank please welcome congrats cool wonderful awesome amazing
";
        const string FUNCTION = @"
i you he she it we they me him her us them my your his its our their mine yours hers ours
theirs this that these those who whom whose which what myself yourself himself herself
itself ourselves themselves is am are was were be been being do does did have has had
having will would shall should can could may might must an the some any every each all
both few many much several such other another of to in on at by for with from into onto
over under about after before between through during without within along across behind
beyond upon and or but nor so yet if then than because while when where why how though
although unless until whether since as not there
";
        const string CONTRACTION_TAILS = @"
ve re ll
";
        const string NEUTRAL = @"
app apps email mail wifi web blog file files link links game games chat team teams fan
fans form font menu tab tabs click share live stream video videos photo photos camera
laptop phone sim online offline admin mod spam virus download upload update comment
comments post posts story feed group groups page pages shop sale size order ship voucher
deal combo view views like likes sub vlog idol hot top vip pro logo banner code demo test
server client account profile password login logout macos ios windows android linux mac
macbook imac iphone ipad ipod airpods apple gmail youtube facebook messenger instagram
tiktok telegram whatsapp viber zalo discord slack zoom chrome safari firefox edge excel
powerpoint outlook onedrive dropbox notion figma canva netflix spotify shopee lazada tiki
grab momo vnpay viettel vinaphone mobifone samsung xiaomi oppo huawei
";
    }

    /// <summary>Engine Telex/VNI stateful — port 1:1 của TelexEngine.kt (viettelex).</summary>
    sealed class TelexEngine
    {
        const int CAPACITY = 32;

        const int CTX_ENGLISH = 0, CTX_VIETNAMESE = 1, CTX_NEUTRAL = 2, CTX_ENGLISH_FUNCTION = 3;

        /// <summary>"Bỏ dấu tự do" (free mark placement).</summary>
        public bool freeMarking = true;
        /// <summary>Modern tone placement for open oa/oe/uy (hoà, khoẻ, thuý).</summary>
        public bool modernTone = false;
        public bool liveSpellCheck = false;
        public bool simpleTelex = false;
        public bool teencode = true;
        public bool quickTelex = false;
        public bool bracketVowels = false;
        public bool vniMode = false;
        public bool contextualEnglish = false;
        public bool previousWordEnglish;
        bool englishCandidate;
        int previousGateBits;
        /// <summary>Force-restore English words that collide with valid syllables.</summary>
        public bool englishWordRestore = true;
        public bool collisionPrefersVietnamese = false;

        readonly int[] raw = new int[CAPACITY];
        int rawCount;
        bool overflowed;

        readonly int[] outBuf = new int[CAPACITY];
        int outCount;

        readonly int[] scratch = new int[CAPACITY];
        readonly int[] rBase = new int[CAPACITY];
        readonly int[] rMark = new int[CAPACITY];
        readonly bool[] rUpper = new bool[CAPACITY];
        readonly int[] basesScratch = new int[CAPACITY];
        readonly int[] rawLetter = new int[CAPACITY];
        readonly int[] toneKeys = new int[CAPACITY];
        readonly int[] vowelIdx = new int[CAPACITY];
        readonly int[] valBuf = new int[CAPACITY + 1];
        readonly int[] headBuf = new int[CAPACITY + 1];
        readonly int[] wordBuf = new int[CAPACITY];

        readonly int[] lBase = new int[CAPACITY];
        readonly int[] lMark = new int[CAPACITY];
        readonly bool[] lUpper = new bool[CAPACITY];
        int pCount;
        int pTone = T.NONE;
        int pToneKeyCount;
        bool pCancelled;
        int pToneCancelSpan;
        int pToneCancelAt = -1;
        int pProcessed;
        bool pFreeMarking;
        bool pSimpleTelex;
        bool pQuickTelex;
        bool pVniMode;
        bool pBracketVowels;
        bool pLiveSpellCheck;

        int disabledAtCount = int.MaxValue;
        bool markCancelled;
        int toneCancelAt = -1;
        int toneCancelSpan;
        bool pFoldTones;
        bool tonesFolded;
        int lastEffTone = T.NONE;
        bool upperToneKey;

        readonly int[] reopenRaw = new int[CAPACITY];
        readonly int[] reopenOut = new int[CAPACITY];
        int reopenRawCount;
        int reopenOutCount;
        bool reopenPrevEnglish;
        bool reopenCandidate;
        int reopenGateBits;

        public bool IsEmpty { get { return rawCount == 0; } }

        static readonly int[][] ENGLISH_EXCEPTIONS = {
            new int[]{'w','a','s'}, new int[]{'w','o','w'}, new int[]{'y','e','s'},
        };

        static readonly ClassTrie ONSETS_ALLOWING_STANDALONE_U = new ClassTrie(
            Pairs(new[]{"","b","c","ch","d","g","h","kh","l","m","n","ng","nh","ph","r","s","t","th","tr","v","x","gi"}));

        static List<KeyValuePair<string, int>> Pairs(IEnumerable<string> ws)
        {
            var l = new List<KeyValuePair<string, int>>();
            foreach (var w in ws) l.Add(new KeyValuePair<string, int>(w, 1));
            return l;
        }

        // MARK: - Public entry points

        /// <summary>RE-EDIT an already committed word; true only when the word round-trips exactly.</summary>
        public bool Seed(string word)
        {
            Reset();
            if (word.Length == 0 || word.Length > CAPACITY / 2) return false;
            string keys = SeedKeystrokes(word, vniMode);
            if (keys == null) return false;
            if (keys.Length > CAPACITY) { Reset(); return false; }
            foreach (char ch in keys) Feed(ch);
            if (Composed != word) { Reset(); return false; }
            return true;
        }

        /// <summary>Feed one typed character. Only ascii letters compose.</summary>
        public TelexAction Feed(char ch)
        {
            int ascii = ch;
            if (ascii >= 128 ||
                !(Ascii.IsLetter(ascii) || (vniMode && Ascii.IsDigit(ascii)) || (bracketVowels && BracketBase(ascii) >= 0)))
                return TelexAction.Pass;
            if (rawCount >= CAPACITY) { overflowed = true; return TelexAction.Pass; }

            if (rawCount == 0) { reopenRawCount = 0; reopenOutCount = 0; }

            raw[rawCount] = ascii;
            rawCount++;

            if (pLiveSpellCheck != liveSpellCheck)
            {
                RecomputeFreeze();
                RebuildFrozenAware();
            }
            else if (pProcessed != rawCount - 1 ||
                pFreeMarking != freeMarking || pSimpleTelex != simpleTelex ||
                pQuickTelex != quickTelex || pVniMode != vniMode ||
                pBracketVowels != bracketVowels)
            {
                RebuildFrozenAware();
            }
            else
            {
                ParseStep(rawCount - 1);
                pProcessed = rawCount;
            }

            int newCount = Render();
            SnapshotCancel();

            if (disabledAtCount == int.MaxValue && upperToneKey)
            {
                disabledAtCount = 0;
                RebuildParseState();
                tonesFolded = false;
                newCount = Render();
                SnapshotCancel();
            }

            if (liveSpellCheck && disabledAtCount == int.MaxValue && !PrefixIsValid(newCount) &&
                ElongationHeadCount(newCount, pTone) <= 0)
            {
                disabledAtCount = rawCount;
                if (pTone != T.NONE)
                {
                    pFoldTones = true;
                    RebuildParseState();
                    pFoldTones = false;
                    tonesFolded = true;
                    newCount = Render();
                    SnapshotCancel();
                }
            }

            if (liveSpellCheck && disabledAtCount != int.MaxValue && !upperToneKey &&
                rawCount >= 2 && raw[rawCount - 1] == raw[rawCount - 2])
            {
                RecomputeFreeze();
                RebuildFrozenAware();
                newCount = Render();
                SnapshotCancel();
            }

            if (newCount == outCount + 1 && scratch[newCount - 1] == ascii &&
                CommonPrefixLength(outCount) == outCount)
            {
                CopyOut(newCount);
                return TelexAction.Pass;
            }

            var action = Diff(newCount);
            CopyOut(newCount);
            return action;
        }

        void SnapshotCancel()
        {
            markCancelled = pCancelled;
            toneCancelAt = pToneCancelAt;
            toneCancelSpan = pToneCancelSpan;
        }

        /// <summary>Backspace: delete the whole last DISPLAYED character, then reconcile.</summary>
        public TelexAction Backspace()
        {
            if (rawCount <= 0) return TelexAction.Pass;
            if (overflowed) return TelexAction.Pass;

            RebuildFrozenAware();
            Render();

            if (pCount == 0)
            {
                rawCount -= 1;
            }
            else
            {
                int last = pCount - 1;
                int w = 0;
                for (int r = 0; r < rawCount; r++)
                {
                    if (rawLetter[r] != last) { raw[w] = raw[r]; w++; }
                }
                rawCount = w;
            }

            RecomputeFreeze();
            RebuildFrozenAware();
            int newCount = Render();
            SnapshotCancel();
            var action = Diff(newCount);
            CopyOut(newCount);
            return action;
        }

        /// <summary>Word boundary reached. Optionally auto-restore raw keystrokes. Resets the word.</summary>
        public TelexAction CommitBoundary(bool autoRestore)
        {
            try
            {
                if (rawCount <= 0) { reopenRawCount = 0; reopenOutCount = 0; return TelexAction.Noop; }
                if (overflowed)
                {
                    if (contextualEnglish) ClearEnglishContext();
                    reopenRawCount = 0; reopenOutCount = 0;
                    return TelexAction.Noop;
                }
                bool wantsRestore = outCount > 0 &&
                    (NeedsStandaloneWRunRestore() || (autoRestore && ShouldRestoreRaw()));
                TelexAction action = TelexAction.Noop;
                if (wantsRestore && CompositionDiffersFromRaw())
                {
                    int limit = Math.Min(rawCount, outCount);
                    int lcp = 0;
                    while (lcp < limit && raw[lcp] == outBuf[lcp]) lcp++;
                    int backspaces = outCount - lcp;
                    var sb = new StringBuilder(rawCount - lcp);
                    for (int i = lcp; i < rawCount; i++) sb.Append((char)raw[i]);
                    action = new TelexAction.Replace(backspaces, sb.ToString());
                }
                CaptureReopen(wantsRestore);
                UpdateContext(wantsRestore);
                return action;
            }
            finally
            {
                ResetWord();
            }
        }

        void CaptureReopen(bool restored)
        {
            if (restored || rawCount <= 0) { reopenRawCount = 0; reopenOutCount = 0; return; }
            for (int i = 0; i < rawCount; i++) reopenRaw[i] = raw[i];
            for (int i = 0; i < outCount; i++) reopenOut[i] = outBuf[i];
            reopenRawCount = rawCount;
            reopenOutCount = outCount;
            reopenPrevEnglish = previousWordEnglish;
            reopenCandidate = englishCandidate;
            reopenGateBits = previousGateBits;
        }

        /// <summary>Discard the re-open snapshot.</summary>
        public void ForgetLastCommit()
        {
            reopenRawCount = 0;
            reopenOutCount = 0;
        }

        public bool CanReopenLastCommit { get { return rawCount == 0 && reopenRawCount > 0; } }

        /// <summary>RE-OPEN the word the last boundary committed (⌫ on the boundary char).</summary>
        public string ReopenLastCommit()
        {
            if (!CanReopenLastCommit) return null;
            int n = reopenRawCount;
            int expected = reopenOutCount;
            bool prevEnglish = reopenPrevEnglish;
            bool prevCandidate = reopenCandidate;
            int prevGateBits = reopenGateBits;
            Reset();
            previousWordEnglish = prevEnglish;
            englishCandidate = prevCandidate;
            previousGateBits = prevGateBits;
            for (int i = 0; i < n; i++) Feed((char)reopenRaw[i]);
            if (rawCount != n || outCount != expected) { Reset(); return null; }
            for (int i = 0; i < outCount; i++) if (outBuf[i] != reopenOut[i]) { Reset(); return null; }
            return Composed;
        }

        // MARK: - Boundary restore decision

        bool NeedsStandaloneWRunRestore()
        {
            if (rawCount < 3 || !CompositionDiffersFromRaw()) return false;
            for (int i = 0; i < rawCount; i++) if ((raw[i] | 0x20) != 'w') return false;
            return true;
        }

        bool ShouldRestoreRaw()
        {
            if (markCancelled)
            {
                if (ComposedIsValidSyllable()) return false;
                if (toneCancelSpan > 1)
                {
                    return !ComposedIsRecognizedEnglish() || RawIsEnglishContextWord(false);
                }
                if (toneCancelAt >= 0 && toneCancelAt < rawCount - 1 && RawIsEnglishCollision()) return true;
                if (IsTeencodeKeep()) return false;
                if (toneCancelAt < 0 && tonesFolded) return true;
                return ComposedHasDiacritic();
            }
            if (RawIsEnglishCollision() && !(collisionPrefersVietnamese && ComposedIsValidSyllable())) return true;
            if (upperToneKey || RawIsEnglishException() ||
                (!ComposedIsValidSyllable() && !IsTeencodeKeep()))
                return true;
            if (contextualEnglish && previousWordEnglish &&
                (RawIsEnglishContextWord(true) || (collisionPrefersVietnamese && RawIsEnglishCollision())) &&
                PredecessorGateAllows())
                return true;
            return false;
        }

        bool PredecessorGateAllows()
        {
            int n = LowerAsciiInto(raw, rawCount, EnglishContextWords.maxLength);
            if (n <= 0) return true;
            int i = GateIndex(n);
            return i < 0 || (previousGateBits & (1 << i)) != 0;
        }

        int GateIndex(int n)
        {
            var gw = EnglishContextWords.gateWords;
            for (int i = 0; i < gw.Length; i++)
            {
                string w = gw[i];
                if (w.Length != n) continue;
                bool eq = true;
                for (int k = 0; k < n; k++) if (w[k] != wordBuf[k]) { eq = false; break; }
                if (eq) return i;
            }
            return -1;
        }

        int RawPredecessorBits()
        {
            int n = LowerAsciiInto(raw, rawCount, EnglishContextWords.maxLength);
            if (n <= 0) return 0;
            int bits = 0;
            var gp = EnglishContextWords.gatePredecessors;
            for (int i = 0; i < gp.Length; i++) if (gp[i].Contains(wordBuf, n)) bits |= 1 << i;
            return bits;
        }

        bool RawIsFunctionWord()
        {
            int n = LowerAsciiInto(raw, rawCount, EnglishContextWords.maxLength);
            return n > 0 && EnglishContextWords.functionWords.Contains(wordBuf, n);
        }

        bool RawIsContractionTail()
        {
            if (rawCount > 2) return false;
            int n = LowerAsciiInto(raw, rawCount, EnglishContextWords.maxLength);
            return n > 0 && EnglishContextWords.contractionTails.Contains(wordBuf, n);
        }

        bool ComposedHasDiacritic()
        {
            if (pTone != T.NONE) return true;
            for (int k = 0; k < pCount; k++) if (lMark[k] != Mark.NONE) return true;
            return false;
        }

        bool ComposedIsRecognizedEnglish()
        {
            if (outCount < 2 || outCount > 12) return false;
            int n = LowerAsciiInto(outBuf, outCount, 12);
            if (n < 0) return false;
            return EnglishCollisions.words.Contains(wordBuf, n) || EnglishContextWords.words.Contains(wordBuf, n);
        }

        /// <summary>Lowercase ascii-letter copy of src[0..count) into wordBuf; -1 on failure.</summary>
        int LowerAsciiInto(int[] src, int count, int maxLen)
        {
            if (count <= 0 || count > maxLen) return -1;
            for (int i = 0; i < count; i++)
            {
                int b = src[i];
                if (b >= 'A' && b <= 'Z') b |= 0x20;
                if (b < 'a' || b > 'z') return -1;
                wordBuf[i] = b;
            }
            return count;
        }

        bool IsRecognizedEnglish()
        {
            return RawIsEnglishContextWord(false) || RawIsEnglishCollision() || RawIsEnglishException();
        }

        int ClassifyWordContext(bool restored)
        {
            if (!restored && CompositionHasDiacritic()) return CTX_VIETNAMESE;
            if (IsRecognizedEnglish()) return RawIsFunctionWord() ? CTX_ENGLISH_FUNCTION : CTX_ENGLISH;
            int wn = LowerAsciiInto(outBuf, outCount, EnglishContextWords.maxLength);
            if (wn > 0)
            {
                bool neutral = EnglishContextWords.neutralLoanwords.Contains(wordBuf, wn);
                if (EnglishContextWords.words.Contains(wordBuf, wn) || EnglishCollisions.words.Contains(wordBuf, wn) || neutral)
                {
                    if (neutral) return CTX_NEUTRAL;
                    return EnglishContextWords.functionWords.Contains(wordBuf, wn) ? CTX_ENGLISH_FUNCTION : CTX_ENGLISH;
                }
            }
            if (RawIsNeutralLoanword() || RawIsEnglishContextWord(true) || RawIsContractionTail()) return CTX_NEUTRAL;
            if (!restored && SyllableValidator.IsValidSyllableScalars(outBuf, outCount, teencode, valBuf)) return CTX_VIETNAMESE;
            if (rawCount <= 2) return CTX_NEUTRAL;
            return CTX_ENGLISH;
        }

        bool RawIsNeutralLoanword()
        {
            int n = LowerAsciiInto(raw, rawCount, EnglishContextWords.maxLength);
            return n > 0 && EnglishContextWords.neutralLoanwords.Contains(wordBuf, n);
        }

        void UpdateContext(bool restored)
        {
            if (!contextualEnglish || rawCount <= 0) return;
            switch (ClassifyWordContext(restored))
            {
                case CTX_ENGLISH_FUNCTION: previousWordEnglish = true; englishCandidate = false; break;
                case CTX_ENGLISH: FoldEnglishContentWord(); break;
                case CTX_VIETNAMESE: ClearEnglishContext(); return;
            }
            previousGateBits = RawPredecessorBits();
        }

        void FoldEnglishContentWord()
        {
            if (previousWordEnglish) return;
            if (englishCandidate) { previousWordEnglish = true; englishCandidate = false; }
            else englishCandidate = true;
        }

        void ClearEnglishContext()
        {
            previousWordEnglish = false;
            englishCandidate = false;
            previousGateBits = 0;
        }

        bool RawIsEnglishContextWord(bool includingRestoreOnly)
        {
            int n = LowerAsciiInto(raw, rawCount, EnglishContextWords.maxLength);
            if (n <= 0) return false;
            if (EnglishContextWords.words.Contains(wordBuf, n)) return true;
            return includingRestoreOnly && EnglishContextWords.restoreOnly.Contains(wordBuf, n);
        }

        /// <summary>Clear the cross-word English context (focus / app switch).</summary>
        public void ResetContext() { ClearEnglishContext(); }

        /// <summary>Cập nhật ngữ cảnh chéo từ khi caller chèn nguyên văn một từ ngoài engine.</summary>
        public void NoteExternalWord(string word, bool english)
        {
            if (!contextualEnglish) return;
            if (!english) { ClearEnglishContext(); return; }
            string w = word != null ? word.ToLowerInvariant() : null;
            if (w != null && EnglishContextWords.functionWords.Contains(w))
            {
                previousWordEnglish = true; englishCandidate = false;
            }
            else
            {
                FoldEnglishContentWord();
            }
            int bits = 0;
            if (w != null)
            {
                var gp = EnglishContextWords.gatePredecessors;
                for (int i = 0; i < gp.Length; i++) if (gp[i].Contains(w)) bits |= 1 << i;
            }
            previousGateBits = bits;
        }

        /// <summary>Final text to commit at a word boundary, with auto-restore applied. Resets the word.</summary>
        public string CommitText(bool autoRestore)
        {
            try
            {
                if (overflowed)
                {
                    if (contextualEnglish) ClearEnglishContext();
                    reopenRawCount = 0; reopenOutCount = 0;
                    return Composed;
                }
                bool wantsRestore = outCount > 0 &&
                    (NeedsStandaloneWRunRestore() || (autoRestore && ShouldRestoreRaw()));
                CaptureReopen(wantsRestore);
                UpdateContext(wantsRestore);
                return wantsRestore ? RawKeystrokes : Composed;
            }
            finally
            {
                ResetWord();
            }
        }

        /// <summary>Non-mutating twin of CommitText: what the boundary WILL commit.</summary>
        public string PeekCommitText(bool autoRestore)
        {
            if (overflowed) return Composed;
            if (outCount > 0 && NeedsStandaloneWRunRestore()) return RawKeystrokes;
            if (autoRestore && outCount > 0 && ShouldRestoreRaw()) return RawKeystrokes;
            return Composed;
        }

        bool RawIsEnglishCollision()
        {
            if (!englishWordRestore) return false;
            if (rawCount < 2 || rawCount > 12) return false;
            if (!CompositionDiffersFromRaw()) return false;
            if ((raw[0] | 0x20) == 'w')
            {
                bool wTransformed = pCount > 0 && rBase[0] == 'u' && rMark[0] == Mark.HORN;
                if (!wTransformed) return false;
            }
            int n = LowerAsciiInto(raw, rawCount, 12);
            return n > 0 && EnglishCollisions.words.Contains(wordBuf, n);
        }

        bool RawIsEnglishException()
        {
            if (pCount <= 0) return false;
            bool wTransformed = rBase[0] == 'u' && rMark[0] == Mark.HORN;
            foreach (var word in ENGLISH_EXCEPTIONS)
            {
                if (word.Length != rawCount) continue;
                if (word[0] == 'w' && !wTransformed) continue;
                bool eq = true;
                for (int i = 0; i < rawCount; i++) if (Ascii.Lower(raw[i]) != word[i]) { eq = false; break; }
                if (eq) return true;
            }
            return false;
        }

        /// <summary>Teencode onset code: 0 none, 1 w→qu (skip 1), 2 z→d (skip 1), 3 dz→d (skip 2).</summary>
        int TeencodeOnset()
        {
            if (!teencode || pCount < 2 || rMark[0] != Mark.NONE) return 0;
            if (rBase[0] == 'w') return 1;
            if (rBase[0] == 'z') return 2;
            if (rBase[0] == 'd' && pCount >= 3 && rBase[1] == 'z' && rMark[1] == Mark.NONE) return 3;
            return 0;
        }

        static int OnsetSkip(int code) { return code == 3 ? 2 : 1; }

        int WriteCanon(int code, int[] buf)
        {
            if (code == 1) { buf[0] = 'q' - 'a'; buf[1] = 'u' - 'a'; return 2; }
            buf[0] = 'd' - 'a'; return 1;
        }

        bool IsAbbreviationPrefix(bool upper)
        {
            if (pCount <= 0) return false;
            for (int k = 0; k < pCount; k++)
            {
                if (Ascii.IsVowel(lBase[k]) || lUpper[k] != upper) return false;
            }
            return true;
        }

        bool AbbreviationDoublerException(int lower, bool upper)
        {
            return !pVniMode && lower == 'd' && IsAbbreviationPrefix(upper);
        }

        bool ComposedIsValidSyllable()
        {
            if (pCount >= 1 && lastEffTone == T.NONE && rBase[0] == 'd' && rMark[0] == Mark.BAR)
            {
                bool bareConsonantsOnly = true;
                for (int k = 1; k < pCount; k++)
                {
                    if (rMark[k] != Mark.NONE || Ascii.IsVowel(rBase[k])) { bareConsonantsOnly = false; break; }
                }
                if (bareConsonantsOnly) return true;
            }
            if (lastEffTone == T.NONE && rawCount >= 2)
            {
                bool sameCase = true;
                bool firstIsUpper = Ascii.IsUpper(raw[0]);
                for (int i = 0; i < rawCount; i++) if (Ascii.IsUpper(raw[i]) != firstIsUpper) { sameCase = false; break; }
                if (sameCase)
                {
                    bool hasBar = false;
                    bool onlyBar = true;
                    for (int k = 0; k < pCount; k++)
                    {
                        if (Ascii.IsVowel(rBase[k])) { onlyBar = false; break; }
                        if (rBase[k] == 'd' && rMark[k] == Mark.BAR) hasBar = true;
                        else if (rMark[k] != Mark.NONE) { onlyBar = false; break; }
                    }
                    if (hasBar && onlyBar) return true;
                }
            }
            var buf = valBuf;
            int onset = TeencodeOnset();
            bool stacksTeencodeRime = pCount >= 3 &&
                rBase[pCount - 2] == 'i' && rMark[pCount - 2] == Mark.NONE &&
                rBase[pCount - 1] == 'e' && rMark[pCount - 1] == Mark.NONE &&
                onset != 0 && OnsetSkip(onset) == pCount - 2;
            if (!stacksTeencodeRime && pCount < CAPACITY - 1 && onset != 0)
            {
                int n = WriteCanon(onset, buf);
                for (int k = OnsetSkip(onset); k < pCount; k++)
                {
                    buf[n] = Tables.LetterClass(rBase[k], rMark[k]); n++;
                }
                if (SyllableValidator.IsValidSyllable(buf, n, lastEffTone, teencode)) return true;
            }
            for (int k = 0; k < pCount; k++) buf[k] = Tables.LetterClass(rBase[k], rMark[k]);
            return SyllableValidator.IsValidSyllable(buf, pCount, lastEffTone, teencode);
        }

        // MARK: - Teencode elongation

        int ElongationHeadCount(int count, int tone)
        {
            const int minRun = 3;
            if (count < minRun + 1) return -1;
            int lastB = rBase[count - 1];
            int lastM = rMark[count - 1];
            for (int j = count - minRun; j < count - 1; j++)
            {
                if (rBase[j] != lastB || rMark[j] != lastM) return -1;
            }
            int runStart = count - minRun;
            while (runStart > 0 && rBase[runStart - 1] == lastB && rMark[runStart - 1] == lastM) runStart--;
            if (runStart < 1) runStart = 1;
            int k = runStart;
            while (k <= count - minRun)
            {
                if (IsValidHead(k, tone)) return k;
                k++;
            }
            return -1;
        }

        bool IsValidHead(int k, int tone)
        {
            if (k < 1 || k > CAPACITY) return false;
            int t = tone;
            if ((t == T.GRAVE || t == T.HOOK || t == T.TILDE) && HasStopCoda(k) &&
                !(t == T.GRAVE && IsUkRime(k)))
                t = T.NONE;
            var buf = headBuf;
            int onset = TeencodeOnset();
            if (onset != 0 && OnsetSkip(onset) < k)
            {
                int n = WriteCanon(onset, buf);
                for (int j = OnsetSkip(onset); j < k; j++)
                {
                    buf[n] = Tables.LetterClass(rBase[j], rMark[j]); n++;
                }
                if (SyllableValidator.IsValidSyllable(buf, n, t, teencode)) return true;
            }
            for (int j = 0; j < k; j++) buf[j] = Tables.LetterClass(rBase[j], rMark[j]);
            return SyllableValidator.IsValidSyllable(buf, k, t, teencode);
        }

        bool IsTeencodeKeep() { return ElongationHeadCount(pCount, lastEffTone) > 0; }

        bool CompositionDiffersFromRaw()
        {
            if (outCount != rawCount) return true;
            for (int i = 0; i < outCount; i++) if (outBuf[i] != raw[i]) return true;
            return false;
        }

        bool CompositionHasDiacritic()
        {
            for (int i = 0; i < outCount; i++) if (outBuf[i] > 127) return true;
            return false;
        }

        bool LetterCreatedByW(int idx)
        {
            for (int i = 0; i < rawCount; i++)
            {
                if (rawLetter[i] == idx) return raw[i] == 'w' || raw[i] == 'W';
            }
            return false;
        }

        bool HasLowercaseBefore(int at)
        {
            for (int i = 0; i < at; i++) if (raw[i] >= 'a' && raw[i] <= 'z') return true;
            return false;
        }

        /// <summary>Drop the current word AND the re-open snapshot.</summary>
        public void Reset()
        {
            if (rawCount > 0) ClearEnglishContext();
            ResetWord();
            reopenRawCount = 0;
            reopenOutCount = 0;
        }

        void ResetWord()
        {
            rawCount = 0;
            outCount = 0;
            markCancelled = false;
            toneCancelAt = -1;
            toneCancelSpan = 0;
            upperToneKey = false;
            overflowed = false;
            disabledAtCount = int.MaxValue;
            tonesFolded = false;
            pCount = 0;
            pTone = T.NONE;
            pToneKeyCount = 0;
            pCancelled = false;
            pToneCancelAt = -1;
            pToneCancelSpan = 0;
            pProcessed = 0;
        }

        bool PrefixIsValid(int n)
        {
            int o = 0, start = 0;
            if (teencode && n >= 1 && lMark[0] == Mark.NONE && n < CAPACITY - 1)
            {
                if (lBase[0] == 'w') { basesScratch[0] = 'q'; basesScratch[1] = 'u'; o = 2; start = 1; }
                else if (lBase[0] == 'z') { basesScratch[0] = 'd'; o = 1; start = 1; }
                else if (lBase[0] == 'd' && n >= 2 && lBase[1] == 'z' && lMark[1] == Mark.NONE)
                {
                    basesScratch[0] = 'd'; o = 1; start = 2;
                }
            }
            for (int k = start; k < n; k++)
            {
                basesScratch[o] = lBase[k] | (lMark[k] != Mark.NONE ? 0x80 : 0);
                o++;
            }
            return SyllableValidator.IsValidPrefix(basesScratch, o, teencode);
        }

        // MARK: - Caller helpers

        public bool IsOverflowed { get { return overflowed; } }

        /// <summary>Current composed word.</summary>
        public string Composed
        {
            get
            {
                var sb = new StringBuilder(outCount);
                for (int i = 0; i < outCount; i++) sb.Append((char)outBuf[i]);
                return sb.ToString();
            }
        }

        /// <summary>The raw keystrokes typed for the current word.</summary>
        public string RawKeystrokes
        {
            get
            {
                var sb = new StringBuilder(rawCount);
                for (int i = 0; i < rawCount; i++) sb.Append((char)raw[i]);
                return sb.ToString();
            }
        }

        // MARK: - Rendering

        void CopyOut(int n)
        {
            Array.Copy(scratch, outBuf, n);
            outCount = n;
        }

        int Render()
        {
            int count = pCount;
            Array.Copy(lBase, rBase, count);
            Array.Copy(lMark, rMark, count);
            Array.Copy(lUpper, rUpper, count);

            for (int k = 1; k < Math.Max(1, count); k++)
            {
                if (rBase[k - 1] != 'u' || rBase[k] != 'o') continue;
                bool prevHorn = rMark[k - 1] == Mark.HORN;
                bool curHorn = rMark[k] == Mark.HORN;
                if (prevHorn == curHorn) continue;
                bool oIsLast = k == count - 1;
                bool isQuGlide = k >= 2 && rBase[k - 2] == 'q';
                if (!oIsLast && !isQuGlide)
                {
                    rMark[k - 1] = Mark.HORN;
                    rMark[k] = Mark.HORN;
                }
            }

            int effTone = pTone;
            int toneScope = count;
            if (pTone != T.NONE)
            {
                int head = ElongationHeadCount(count, pTone);
                if (head > 0) toneScope = head;
            }
            int toneIdx = pTone == T.NONE ? -1 : ToneVowelIndex(toneScope);
            if (toneIdx >= 0 && (effTone == T.GRAVE || effTone == T.HOOK || effTone == T.TILDE) &&
                HasStopCoda(toneScope) && !(effTone == T.GRAVE && IsUkRime(toneScope)))
            {
                effTone = T.NONE;
                toneIdx = -1;
            }
            int target = toneIdx >= 0 ? toneIdx : Math.Max(0, count - 1);
            for (int j = 0; j < pToneKeyCount; j++) rawLetter[toneKeys[j]] = target;
            lastEffTone = effTone;

            for (int k = 0; k < count; k++)
            {
                int scalar = Tables.MarkedScalar(rBase[k], rMark[k], rUpper[k]);
                if (k == toneIdx) scalar = Tables.ApplyTone(scalar, effTone);
                scratch[k] = scalar;
            }
            return count;
        }

        // MARK: - Incremental parse

        /// <summary>Circumflex the doubler target; an o inside ươ also un-horns the u (ươ → uô).</summary>
        void SetCircumflex(int k)
        {
            lMark[k] = Mark.CIRCUMFLEX;
            if (lBase[k] == 'o' && k >= 1 && lBase[k - 1] == 'u' && lMark[k - 1] == Mark.HORN)
            {
                lMark[k - 1] = Mark.NONE;
            }
        }

        void RebuildFrozenAware()
        {
            RebuildParseState();
            tonesFolded = false;
            if (disabledAtCount != int.MaxValue && pTone != T.NONE)
            {
                pFoldTones = true;
                RebuildParseState();
                pFoldTones = false;
                tonesFolded = true;
            }
        }

        void RecomputeFreeze()
        {
            if (disabledAtCount == 0 && upperToneKey && !liveSpellCheck) return;
            int full = rawCount;
            disabledAtCount = int.MaxValue;
            if (!liveSpellCheck) return;
            int r = 1;
            while (r <= full)
            {
                rawCount = r;
                RebuildParseState();
                if (disabledAtCount == int.MaxValue && pCount > 0 && !PrefixIsValid(pCount))
                {
                    Render();
                    if (ElongationHeadCount(pCount, pTone) <= 0) disabledAtCount = r;
                }
                r++;
            }
            rawCount = full;
            if (disabledAtCount != int.MaxValue)
            {
                int frozenAt = disabledAtCount;
                disabledAtCount = int.MaxValue;
                RebuildParseState();
                Render();
                if (ElongationHeadCount(pCount, pTone) <= 0) disabledAtCount = frozenAt;
            }
        }

        void RebuildParseState()
        {
            pCount = 0;
            pTone = T.NONE;
            pToneKeyCount = 0;
            pCancelled = false;
            pToneCancelAt = -1;
            pToneCancelSpan = 0;
            upperToneKey = false;
            pFreeMarking = freeMarking;
            pSimpleTelex = simpleTelex;
            pQuickTelex = quickTelex;
            pVniMode = vniMode;
            pBracketVowels = bracketVowels;
            pLiveSpellCheck = liveSpellCheck;
            for (int i = 0; i < rawCount; i++) rawLetter[i] = -1;
            for (int i = 0; i < rawCount; i++) ParseStep(i);
            pProcessed = rawCount;
        }

        void Literal(int at, int b, bool upper)
        {
            AppendLetter(b, Mark.NONE, upper);
            rawLetter[at] = pCount - 1;
        }

        void ParseStep(int at)
        {
            int key = raw[at];
            int lower = Ascii.Lower(key);
            bool upper = Ascii.IsUpper(key);

            if (pCancelled || (at >= disabledAtCount && !AbbreviationDoublerException(lower, upper)))
            {
                Literal(at, lower, upper); return;
            }

            if (pBracketVowels)
            {
                int bb = BracketBase(key);
                if (bb >= 0)
                {
                    AppendLetter(bb, Mark.HORN, key == '{' || key == '}');
                    rawLetter[at] = pCount - 1;
                    return;
                }
            }

            if (pVniMode)
            {
                ParseStepVNI(at, key, lower, upper);
                return;
            }

            int t = Ascii.ToneForKey(lower);
            if (t >= 0)
            {
                if (pFoldTones) { Literal(at, lower, upper); return; }
                if (HasVowel(pCount))
                {
                    if (pTone == t)
                    {
                        pTone = T.NONE;
                        pCancelled = true; pToneCancelAt = at;
                        pToneCancelSpan = pToneKeyCount > 0 ? at - toneKeys[pToneKeyCount - 1] : 1;
                        Literal(at, lower, upper);
                        for (int j = 0; j < pToneKeyCount; j++)
                        {
                            if (rawLetter[toneKeys[j]] == -1) rawLetter[toneKeys[j]] = pCount - 1;
                        }
                        pToneKeyCount = 0;
                    }
                    else if (StopCodaRejectsTone(t))
                    {
                        Literal(at, lower, upper);
                    }
                    else
                    {
                        pTone = t;
                        if (upper && HasLowercaseBefore(at)) upperToneKey = true;
                        rawLetter[at] = -1;
                        toneKeys[pToneKeyCount] = at; pToneKeyCount++;
                    }
                }
                else
                {
                    Literal(at, lower, upper);
                }
                return;
            }

            if (lower == 'z')
            {
                if (pTone != T.NONE)
                {
                    pToneCancelAt = at;
                    pToneCancelSpan = pToneKeyCount > 0 ? at - toneKeys[pToneKeyCount - 1] : 1;
                    pTone = T.NONE;
                    if (upper && HasLowercaseBefore(at)) upperToneKey = true;
                    rawLetter[at] = -1;
                    toneKeys[pToneKeyCount] = at; pToneKeyCount++;
                }
                else
                {
                    Literal(at, lower, upper);
                }
                return;
            }

            if (lower == 'w')
            {
                // UniKey/OpenKey insertW: the horn lands on the pair at the START of
                // the vowel run — VSI/VSI+1 — not the two vowels nearest the key.
                int vei = pCount - 1;
                while (vei >= 0 && !Ascii.IsVowel(lBase[vei])) vei--;
                int vsi = vei;
                while (vsi >= 1 && Ascii.IsVowel(lBase[vsi - 1])) vsi--;
                int pairIdx = vsi >= 0 && vsi + 1 < pCount && Ascii.IsVowel(lBase[vsi + 1]) ? vsi : -1;
                if (pairIdx >= 0)
                {
                    int p0 = pairIdx, p1 = pairIdx + 1;
                    int b0 = lBase[p0], b1 = lBase[p1];
                    // OpenKey restore: pair already carries a w-horn → re-striking w
                    // strips the w-marks and the key stays a literal `w` (ươ+w → uow).
                    bool p0Horn = lMark[p0] == Mark.HORN;
                    bool p1Horn = lMark[p1] == Mark.HORN;
                    if (p0Horn && p1Horn)
                    {
                        for (int k = vsi; k <= vei; k++)
                        {
                            if (lMark[k] == Mark.HORN) lMark[k] = Mark.NONE;
                        }
                        pCancelled = true;
                        Literal(at, 'w', upper);
                        return;
                    }
                    // Nửa-móc: `w` trước đã móc `u` (ư), giờ `o` tới và `w` này móc nốt `o`.
                    if (p0Horn && !p1Horn && b0 == 'u' && b1 == 'o')
                    {
                        lMark[p1] = Mark.HORN;
                        rawLetter[at] = p1;
                        return;
                    }
                    // Bare `ưa` entered as `uwaw`: second w consumed by the ư+a pair,
                    // limited to a vowel run at the start of the word.
                    if (p0Horn && !p1Horn && p0 == 0 && b0 == 'u' && b1 == 'a')
                    {
                        rawLetter[at] = p1;
                        return;
                    }
                    if (lMark[p0] == Mark.NONE && lMark[p1] == Mark.NONE)
                    {
                        // ---- u+o → ươ (both horned); after th/qu keep horn on o only ----
                        if (b0 == 'u' && b1 == 'o')
                        {
                            bool thOrQu =
                                (p0 >= 2 && lBase[p0 - 1] == 't' && lBase[p0 - 2] == 'h') ||
                                (p0 >= 1 && lBase[p0 - 1] == 'q');
                            if (thOrQu)
                            {
                                lMark[p1] = Mark.HORN; rawLetter[at] = p1; return;
                            }
                            lMark[p0] = Mark.HORN; lMark[p1] = Mark.HORN;
                            rawLetter[at] = p0; return;
                        }
                        // ---- o+u → ươ ----
                        if (b0 == 'o' && b1 == 'u')
                        {
                            lBase[p0] = 'u'; lMark[p0] = Mark.HORN;
                            lBase[p1] = 'o'; lMark[p1] = Mark.HORN;
                            rawLetter[at] = p0; return;
                        }
                        // u+a / u+i / u+u / o+i: horn lands on the first vowel (ưa, ưi, ưu, ơi).
                        bool firstHorn =
                            (b0 == 'u' && (b1 == 'a' || b1 == 'i' || b1 == 'u')) ||
                            (b0 == 'o' && b1 == 'i');
                        // i+o / i+u → iơ / iư; i+a → iă, o+a → oă: mark lands on the second vowel.
                        bool secondHorn = b0 == 'i' && (b1 == 'o' || b1 == 'u');
                        bool secondBreve = (b0 == 'i' || b0 == 'o') && b1 == 'a';
                        if (firstHorn) { lMark[p0] = Mark.HORN; rawLetter[at] = p0; return; }
                        if (secondHorn) { lMark[p1] = Mark.HORN; rawLetter[at] = p1; return; }
                        if (secondBreve) { lMark[p1] = Mark.BREVE; rawLetter[at] = p1; return; }
                    }
                }
                else if (vsi >= 0)
                {
                    // ---- single vowel: a→ă, o→ơ, u→ư ----
                    int tIdx = vsi;
                    int pb = lBase[tIdx];
                    if (pb == 'a' || pb == 'o' || pb == 'u')
                    {
                        int pm = lMark[tIdx];
                        if (pm == Mark.NONE && pb == 'a')
                        {
                            lMark[tIdx] = Mark.BREVE; rawLetter[at] = tIdx; return;
                        }
                        if (pm == Mark.NONE && (pb == 'o' || pb == 'u'))
                        {
                            lMark[tIdx] = Mark.HORN; rawLetter[at] = tIdx; return;
                        }
                        if (pm == Mark.BREVE && pb == 'a')
                        {
                            lMark[tIdx] = Mark.NONE;
                            pCancelled = true;
                            Literal(at, 'w', upper); return;
                        }
                        if (pm == Mark.HORN && (pb == 'o' || pb == 'u'))
                        {
                            lMark[tIdx] = Mark.NONE;
                            pCancelled = true;
                            if (pb == 'u' && LetterCreatedByW(tIdx))
                            {
                                lBase[tIdx] = 'w';
                                rawLetter[at] = tIdx;
                                return;
                            }
                            Literal(at, 'w', upper); return;
                        }
                    }
                }
                if (!simpleTelex && StandaloneHornUAllowed(pCount))
                {
                    AppendLetter('u', Mark.HORN, upper);
                }
                else
                {
                    AppendLetter('w', Mark.NONE, upper);
                }
                rawLetter[at] = pCount - 1;
                return;
            }

            if (lower == 'a' || lower == 'e' || lower == 'o')
            {
                if (pCount > 0)
                {
                    int pIdx = pCount - 1;
                    if (lBase[pIdx] == lower && lMark[pIdx] == Mark.NONE)
                    {
                        SetCircumflex(pIdx); rawLetter[at] = pIdx; return;
                    }
                    // `o` on ơ (ươ cluster): hook → hat ("mơ"+o → mô).
                    if (lower == 'o' && lBase[pIdx] == lower && lMark[pIdx] == Mark.HORN)
                    {
                        SetCircumflex(pIdx); rawLetter[at] = pIdx; return;
                    }
                    if (lBase[pIdx] == lower && lMark[pIdx] == Mark.CIRCUMFLEX)
                    {
                        lMark[pIdx] = Mark.NONE;
                        pCancelled = true;
                        Literal(at, lower, upper); return;
                    }
                }
                if (freeMarking)
                {
                    int k = pCount - 1;
                    while (k >= 0 && !Ascii.IsVowel(lBase[k])) k--;
                    int nucleusEnd = k;
                    while (k >= 0 && Ascii.IsVowel(lBase[k]))
                    {
                        // "lươn" + o → "luôn": reach-back also retargets a horned o.
                        if (lBase[k] == lower &&
                            (lMark[k] == Mark.NONE || (lower == 'o' && lMark[k] == Mark.HORN)))
                        {
                            if (lower == 'o' && nucleusEnd == pCount - 1 && k == pCount - 2 &&
                                lMark[k + 1] == Mark.NONE &&
                                (lBase[k + 1] == 'e' || lBase[k + 1] == 'a'))
                                break;
                            SetCircumflex(k); rawLetter[at] = k; return;
                        }
                        if (lBase[k] == lower && lMark[k] == Mark.CIRCUMFLEX)
                        {
                            lMark[k] = Mark.NONE;
                            pCancelled = true;
                            Literal(at, lower, upper); return;
                        }
                        // iuo + o → iuô: the 'i' must not block — circumflex the `o`.
                        if (lower == 'o' && lBase[k] == 'i' && k >= 2 &&
                            lBase[k - 1] == 'u' && lBase[k - 2] == 'o')
                        {
                            SetCircumflex(k - 1); rawLetter[at] = k - 1; return;
                        }
                        k--;
                    }
                }
                Literal(at, lower, upper);
                return;
            }

            if (lower == 'd')
            {
                if (pCount > 0)
                {
                    int pIdx = pCount - 1;
                    if (lBase[pIdx] == 'd' && lMark[pIdx] == Mark.NONE)
                    {
                        lMark[pIdx] = Mark.BAR; rawLetter[at] = pIdx; return;
                    }
                    if (lBase[pIdx] == 'd' && lMark[pIdx] == Mark.BAR)
                    {
                        lMark[pIdx] = Mark.NONE;
                        pCancelled = true;
                        Literal(at, 'd', upper); return;
                    }
                }
                if (freeMarking && pCount > 1 && lBase[0] == 'd' && lMark[0] == Mark.NONE)
                {
                    lMark[0] = Mark.BAR; rawLetter[at] = 0; return;
                }
                if (freeMarking && pCount > 1 && lBase[0] == 'd' && lMark[0] == Mark.BAR &&
                    lBase[pCount - 1] != 'd')
                {
                    lMark[0] = Mark.NONE;
                    pCancelled = true;
                    Literal(at, 'd', upper); return;
                }
                Literal(at, 'd', upper);
                return;
            }

            if (quickTelex && pCount == 1 && lBase[0] == lower && lMark[0] == Mark.NONE)
            {
                int second = QuickTelexSecond(lower);
                if (second >= 0)
                {
                    Literal(at, second, upper);
                    return;
                }
            }

            Literal(at, lower, upper);
        }

        void ParseStepVNI(int at, int key, int lower, bool upper)
        {
            if (!Ascii.IsDigit(key)) { Literal(at, lower, upper); return; }

            int t = VniTone(key);
            if (pFoldTones && t >= 0) { Literal(at, key, false); return; }

            if (t >= 0)
            {
                if (HasVowel(pCount))
                {
                    if (pTone == t)
                    {
                        pTone = T.NONE;
                        pCancelled = true; pToneCancelAt = at;
                        pToneCancelSpan = pToneKeyCount > 0 ? at - toneKeys[pToneKeyCount - 1] : 1;
                        Literal(at, key, false);
                        for (int j = 0; j < pToneKeyCount; j++)
                        {
                            if (rawLetter[toneKeys[j]] == -1) rawLetter[toneKeys[j]] = pCount - 1;
                        }
                        pToneKeyCount = 0;
                    }
                    else if (StopCodaRejectsTone(t))
                    {
                        Literal(at, key, false);
                    }
                    else
                    {
                        pTone = t;
                        rawLetter[at] = -1;
                        toneKeys[pToneKeyCount] = at; pToneKeyCount++;
                    }
                }
                else
                {
                    Literal(at, key, false);
                }
                return;
            }

            if (key == '0')
            {
                if (pTone != T.NONE)
                {
                    pToneCancelAt = at;
                    pToneCancelSpan = pToneKeyCount > 0 ? at - toneKeys[pToneKeyCount - 1] : 1;
                    pTone = T.NONE;
                    rawLetter[at] = -1;
                    toneKeys[pToneKeyCount] = at; pToneKeyCount++;
                }
                else
                {
                    Literal(at, key, false);
                }
                return;
            }

            int mark = VniMark(key);
            if (mark >= 0)
            {
                int k = pCount - 1;
                while (k >= 0)
                {
                    if (VniMarkAccepts(lBase[k], mark))
                    {
                        int tgt = k;
                        if (mark == Mark.HORN && tgt >= 1 &&
                            lBase[tgt] == 'u' && lMark[tgt] == Mark.NONE &&
                            lBase[tgt - 1] == 'u' &&
                            !(tgt >= 2 && lBase[tgt - 2] == 'q'))
                            tgt--;
                        if (lMark[tgt] == Mark.NONE)
                        {
                            lMark[tgt] = mark;
                            rawLetter[at] = tgt;
                            return;
                        }
                        if (lMark[tgt] == mark)
                        {
                            lMark[tgt] = Mark.NONE;
                            pCancelled = true;
                            Literal(at, key, false);
                            return;
                        }
                        break;
                    }
                    k--;
                }
                Literal(at, key, false);
                return;
            }

            Literal(at, key, false);
        }

        // MARK: - Tone placement

        int ToneVowelIndex(int count)
        {
            int vcount = 0;
            int start = 0;
            if (count >= 2 && rBase[0] == 'q' && rBase[1] == 'u' && rMark[1] == Mark.NONE)
            {
                start = 2;
            }
            else if (count >= 3 && rBase[0] == 'g' && rBase[1] == 'i' && rMark[1] == Mark.NONE &&
                Ascii.IsVowel(rBase[2]))
            {
                start = 2;
            }
            for (int k = start; k < count; k++) if (Ascii.IsVowel(rBase[k])) { vowelIdx[vcount] = k; vcount++; }
            if (vcount == 0)
            {
                for (int k = 0; k < count; k++) if (Ascii.IsVowel(rBase[k])) return k;
                return count - 1;
            }
            int lastMarked = -1;
            for (int j = 0; j < vcount; j++) if (rMark[vowelIdx[j]] != Mark.NONE) lastMarked = vowelIdx[j];
            if (lastMarked >= 0) return lastMarked;
            if (vcount == 1) return vowelIdx[0];
            bool hasCoda = vowelIdx[vcount - 1] < count - 1;
            if (vcount == 2)
            {
                if (hasCoda) return vowelIdx[1];
                if (modernTone)
                {
                    int a = rBase[vowelIdx[0]];
                    int b = rBase[vowelIdx[1]];
                    bool glideInitial = (a == 'o' && (b == 'a' || b == 'e')) ||
                        (a == 'u' && b == 'y');
                    if (glideInitial) return vowelIdx[1];
                }
                return vowelIdx[0];
            }
            return vowelIdx[1];
        }

        // MARK: - Diffing

        int CommonPrefixLength(int limit)
        {
            int i = 0;
            while (i < limit && scratch[i] == outBuf[i]) i++;
            return i;
        }

        static readonly TelexAction.Replace EMPTY_REPLACE = new TelexAction.Replace(0, "");

        TelexAction Diff(int newCount)
        {
            int lcp = CommonPrefixLength(Math.Min(newCount, outCount));
            int backspaces = outCount - lcp;
            if (backspaces == 0 && lcp == newCount) return EMPTY_REPLACE;
            var sb = new StringBuilder(newCount - lcp);
            for (int i = lcp; i < newCount; i++) sb.Append((char)scratch[i]);
            return new TelexAction.Replace(backspaces, sb.ToString());
        }

        // MARK: - Small helpers

        bool StandaloneHornUAllowed(int count)
        {
            int node = 0;
            for (int k = 0; k < count; k++)
            {
                node = ONSETS_ALLOWING_STANDALONE_U.Step(node, (lBase[k] - 'a') & 0xFF);
                if (node < 0) return false;
            }
            return ONSETS_ALLOWING_STANDALONE_U.Mask(node) != 0;
        }

        bool HasVowel(int count)
        {
            for (int k = 0; k < count; k++) if (Ascii.IsVowel(lBase[k])) return true;
            return false;
        }

        bool IsUkRime(int count)
        {
            return count >= 2 && rBase[count - 1] == 'k' && rBase[count - 2] == 'u' && rMark[count - 2] == Mark.HORN;
        }

        bool HasStopCoda(int count)
        {
            if (count <= 0) return false;
            int last = rBase[count - 1];
            if (last == 'p' || last == 't' || last == 'c' || last == 'k') return true;
            return last == 'h' && count >= 2 && rBase[count - 2] == 'c';
        }

        bool LettersHaveStopCoda(int count)
        {
            if (count <= 0) return false;
            int last = lBase[count - 1];
            if (last == 'p' || last == 't' || last == 'c' || last == 'k') return true;
            return last == 'h' && count >= 2 && lBase[count - 2] == 'c';
        }

        bool LettersAreUkRime(int count)
        {
            return count >= 2 && lBase[count - 1] == 'k' && lBase[count - 2] == 'u' && lMark[count - 2] == Mark.HORN;
        }

        bool StopCodaRejectsTone(int tone)
        {
            if (tone != T.GRAVE && tone != T.HOOK && tone != T.TILDE) return false;
            if (!LettersHaveStopCoda(pCount)) return false;
            if (tone == T.GRAVE && LettersAreUkRime(pCount)) return false;
            return true;
        }

        void AppendLetter(int b, int mark, bool upper)
        {
            if (pCount >= CAPACITY) return;
            lBase[pCount] = b;
            lMark[pCount] = mark;
            lUpper[pCount] = upper;
            pCount++;
        }

        static int BracketBase(int key)
        {
            if (key == '[' || key == '{') return 'o';
            if (key == ']' || key == '}') return 'u';
            return -1;
        }

        static int VniTone(int d)
        {
            switch (d)
            {
                case '1': return T.ACUTE;
                case '2': return T.GRAVE;
                case '3': return T.HOOK;
                case '4': return T.TILDE;
                case '5': return T.DOT;
                default: return -1;
            }
        }

        static int VniMark(int d)
        {
            switch (d)
            {
                case '6': return Mark.CIRCUMFLEX;
                case '7': return Mark.HORN;
                case '8': return Mark.BREVE;
                case '9': return Mark.BAR;
                default: return -1;
            }
        }

        static bool VniMarkAccepts(int b, int mark)
        {
            switch (mark)
            {
                case Mark.CIRCUMFLEX: return b == 'a' || b == 'e' || b == 'o';
                case Mark.HORN: return b == 'o' || b == 'u';
                case Mark.BREVE: return b == 'a';
                case Mark.BAR: return b == 'd';
                default: return false;
            }
        }

        static int QuickTelexSecond(int c)
        {
            switch (c)
            {
                case 'c':
                case 'k':
                case 'p':
                case 't': return 'h';
                case 'g': return 'i';
                case 'n': return 'g';
                case 'q': return 'u';
                default: return -1;
            }
        }

        static char TelexToneKey(int t)
        {
            switch (t)
            {
                case T.ACUTE: return 's';
                case T.GRAVE: return 'f';
                case T.HOOK: return 'r';
                case T.TILDE: return 'x';
                case T.DOT: return 'j';
                default: return '\0';
            }
        }

        static char VniToneKey(int t)
        {
            switch (t)
            {
                case T.ACUTE: return '1';
                case T.GRAVE: return '2';
                case T.HOOK: return '3';
                case T.TILDE: return '4';
                case T.DOT: return '5';
                default: return '\0';
            }
        }

        static string TelexMarkExpansion(int c)
        {
            switch (c)
            {
                case 'â': return "aa";
                case 'ă': return "aw";
                case 'ê': return "ee";
                case 'ô': return "oo";
                case 'ơ': return "ow";
                case 'ư': return "uw";
                case 'đ': return "dd";
                default: return null;
            }
        }

        static string VniMarkExpansion(int c)
        {
            switch (c)
            {
                case 'â': return "a6";
                case 'ê': return "e6";
                case 'ô': return "o6";
                case 'ơ': return "o7";
                case 'ư': return "u7";
                case 'ă': return "a8";
                case 'đ': return "d9";
                default: return null;
            }
        }

        /// <summary>Keystrokes that would compose `word`, or null if some character can't be typed.</summary>
        static string SeedKeystrokes(string word, bool vni)
        {
            var sb = new StringBuilder();
            char toneKey = '\0';
            for (int i = 0; i < word.Length; i++)
            {
                char cp = word[i];
                bool isUpper = char.IsUpper(cp);
                char lower = char.ToLowerInvariant(cp);
                char toneless = lower;
                int d = Tables.Detone(lower);
                if (d >= 0)
                {
                    int t = d & 7;
                    if (t != T.NONE)
                    {
                        if (toneKey != '\0') return null;
                        toneKey = vni ? VniToneKey(t) : TelexToneKey(t);
                    }
                    toneless = (char)(d >> 3);
                }
                string expanded = vni ? VniMarkExpansion(toneless) : TelexMarkExpansion(toneless);
                if (expanded == null)
                {
                    if (toneless < 'a' || toneless > 'z') return null;
                    expanded = toneless.ToString();
                }
                if (isUpper)
                {
                    if (vni)
                    {
                        sb.Append(char.ToUpperInvariant(expanded[0]));
                        sb.Append(expanded.Substring(1));
                    }
                    else sb.Append(expanded.ToUpperInvariant());
                }
                else sb.Append(expanded);
            }
            if (toneKey != '\0') sb.Append(toneKey);
            return sb.ToString();
        }

        // ── Batch façade (TelexRender twin): render a raw token / buffer stateless. ──
        public static string Translate(string rawToken)
        {
            return Translate(rawToken, false);
        }

        public static string Translate(string rawToken, bool vni)
        {
            if (rawToken.Length == 0) return rawToken;
            var e = new TelexEngine { vniMode = vni };
            foreach (char c in rawToken) e.Feed(c);
            return e.Composed;
        }

        public static string Process(string rawInput)
        {
            return Process(rawInput, false);
        }

        public static string Process(string rawInput, bool vni)
        {
            var parts = rawInput.Split(' ');
            for (int i = 0; i < parts.Length; i++) parts[i] = Translate(parts[i], vni);
            return string.Join(" ", parts);
        }
    }
}
