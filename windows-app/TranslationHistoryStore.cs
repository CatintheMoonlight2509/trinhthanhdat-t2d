// TranslationHistoryStore.cs — persistent source-text history and Windows
// clipboard history for the CMkey Dịch nhanh window.
//
// Files:
//   %APPDATA%\CMkey\translate_history.json   (source texts typed/translated)
//   %APPDATA%\CMkey\clipboard_history.json   (multi-entry clipboard list)
//
// Both are plain JSON arrays of { id, text, pinned, updatedAt }.
using System;
using System.Collections.Generic;
using System.IO;
using System.Text;
using System.Web.Script.Serialization;

namespace CMkeyCombat
{
    static class TranslationHistoryStore
    {
        const int MaxUnpinnedHistory = 50;
        const int MaxUnpinnedClipboard = 40;

        static readonly JavaScriptSerializer Serializer = new JavaScriptSerializer();
        static readonly object Sync = new object();
        static readonly List<Dictionary<string, object>> History = new List<Dictionary<string, object>>();
        static readonly List<Dictionary<string, object>> ClipboardItems = new List<Dictionary<string, object>>();
        static bool _loaded;

        static string AppDataDirectory
        {
            get
            {
                return Path.Combine(
                    Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "CMkey");
            }
        }

        static string HistoryPath { get { return Path.Combine(AppDataDirectory, "translate_history.json"); } }
        static string ClipboardPath { get { return Path.Combine(AppDataDirectory, "clipboard_history.json"); } }

        public static void Load()
        {
            lock (Sync)
            {
                if (_loaded) return;
                _loaded = true;
                LoadFile(HistoryPath, History);
                LoadFile(ClipboardPath, ClipboardItems);
            }
        }

        static void LoadFile(string path, List<Dictionary<string, object>> target)
        {
            target.Clear();
            try
            {
                if (!File.Exists(path)) return;
                var parsed = Serializer.DeserializeObject(File.ReadAllText(path, Encoding.UTF8)) as object[];
                if (parsed == null) return;
                foreach (object entry in parsed)
                {
                    var item = entry as Dictionary<string, object>;
                    if (item == null) continue;
                    string text = item.ContainsKey("text") ? item["text"] as string : null;
                    if (String.IsNullOrWhiteSpace(text)) continue;
                    target.Add(Normalize(item));
                }
            }
            catch { target.Clear(); }
        }

        static Dictionary<string, object> Normalize(Dictionary<string, object> item)
        {
            return new Dictionary<string, object>
            {
                { "id", item.ContainsKey("id") && item["id"] != null
                    ? Convert.ToString(item["id"], System.Globalization.CultureInfo.InvariantCulture)
                    : NewId() },
                { "text", (item["text"] as string ?? "").Trim() },
                { "pinned", item.ContainsKey("pinned") && item["pinned"] is bool && (bool)item["pinned"] },
                { "updatedAt", item.ContainsKey("updatedAt") ? ToLong(item["updatedAt"]) : NowMilliseconds() }
            };
        }

        static long ToLong(object value)
        {
            try { return Convert.ToInt64(value, System.Globalization.CultureInfo.InvariantCulture); }
            catch { return NowMilliseconds(); }
        }

        static long NowMilliseconds()
        {
            return (long)(DateTime.UtcNow - new DateTime(1970, 1, 1, 0, 0, 0, DateTimeKind.Utc)).TotalMilliseconds;
        }

        static string NewId()
        {
            return DateTime.UtcNow.Ticks.ToString(System.Globalization.CultureInfo.InvariantCulture);
        }

        static void SaveFile(string path, List<Dictionary<string, object>> items)
        {
            try
            {
                Directory.CreateDirectory(AppDataDirectory);
                string temp = path + ".tmp";
                File.WriteAllText(temp, Serializer.Serialize(items), Encoding.UTF8);
                if (File.Exists(path)) File.Replace(temp, path, null);
                else File.Move(temp, path);
            }
            catch { }
        }

        public static IList<Dictionary<string, object>> GetClipboard()
        {
            lock (Sync) { return CloneList(ClipboardItems); }
        }

        public static IList<Dictionary<string, object>> GetHistory()
        {
            lock (Sync) { return CloneList(History); }
        }

        static List<Dictionary<string, object>> CloneList(List<Dictionary<string, object>> source)
        {
            var copy = new List<Dictionary<string, object>>(source.Count);
            foreach (var item in source)
                copy.Add(new Dictionary<string, object>(item));
            return copy;
        }

        /// <summary>Pushes one clipboard capture and returns the updated list.</summary>
        public static IList<Dictionary<string, object>> PushClipboard(string text)
        {
            lock (Sync)
            {
                PushEntry(ClipboardItems, text, MaxUnpinnedClipboard);
                SaveFile(ClipboardPath, ClipboardItems);
                return CloneList(ClipboardItems);
            }
        }

        public static void ReplaceClipboard(IEnumerable<Dictionary<string, object>> items)
        {
            lock (Sync)
            {
                ClipboardItems.Clear();
                AddRange(ClipboardItems, items, MaxUnpinnedClipboard);
                SaveFile(ClipboardPath, ClipboardItems);
            }
        }

        public static IList<Dictionary<string, object>> PushHistory(string text)
        {
            lock (Sync)
            {
                PushEntry(History, text, MaxUnpinnedHistory);
                SaveFile(HistoryPath, History);
                return CloneList(History);
            }
        }

        public static void ReplaceHistory(IEnumerable<Dictionary<string, object>> items)
        {
            lock (Sync)
            {
                History.Clear();
                AddRange(History, items, MaxUnpinnedHistory);
                SaveFile(HistoryPath, History);
            }
        }

        static void AddRange(List<Dictionary<string, object>> target,
            IEnumerable<Dictionary<string, object>> items, int maxUnpinned)
        {
            if (items == null) return;
            foreach (var item in items)
            {
                if (item == null) continue;
                var normalized = Normalize(new Dictionary<string, object>(item));
                if (String.IsNullOrEmpty(normalized["text"] as string)) continue;
                target.Add(normalized);
            }
            Trim(target, maxUnpinned);
        }

        static void PushEntry(List<Dictionary<string, object>> target, string text, int maxUnpinned)
        {
            text = (text ?? "").Trim();
            if (text.Length == 0) return;

            string existingId = null;
            bool existingPinned = false;
            foreach (var item in target)
            {
                if (String.Equals(item["text"] as string, text, StringComparison.Ordinal))
                {
                    existingId = item["id"] as string;
                    existingPinned = item["pinned"] is bool && (bool)item["pinned"];
                    target.Remove(item);
                    break;
                }
            }

            target.Insert(0, new Dictionary<string, object>
            {
                { "id", existingId ?? NewId() },
                { "text", text },
                { "pinned", existingPinned },
                { "updatedAt", NowMilliseconds() }
            });
            Trim(target, maxUnpinned);
        }

        /// <summary>Keeps every pinned entry and the newest unpinned ones.</summary>
        static void Trim(List<Dictionary<string, object>> target, int maxUnpinned)
        {
            int unpinned = 0;
            for (int i = 0; i < target.Count; i++)
            {
                bool pinned = target[i]["pinned"] is bool && (bool)target[i]["pinned"];
                if (pinned) continue;
                unpinned++;
                if (unpinned <= maxUnpinned) continue;
                target.RemoveAt(i);
                i--;
            }
        }
    }
}
