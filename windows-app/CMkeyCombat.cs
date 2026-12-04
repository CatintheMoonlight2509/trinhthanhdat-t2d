// CMkeyCombat.cs — CMkey portable keyboard helper for Windows.
// Global keyboard hook with three explicit modes:
//   Tắt       — pass all input through unchanged.
//   Tiếng Anh — apply the current Android GhostEngine character map only.
//   Tiếng Việt — compose the existing Telex buffer, then apply GhostEngine.
//
// Biên dịch (từ thư mục này):
// csc /nologo /target:winexe /platform:x64 /codepage:65001 /optimize+ /out:CMkey.exe /win32icon:CMkey.ico /win32manifest:CMkeyCombat.manifest /resource:CMkey-logo.png,CMkey.Logo.png /resource:ui\cmkey.html,CMkey.Ui.Main.html /resource:ui\cmkey_translate_popup.html,CMkey.Ui.Translate.html /resource:ui\cmkey_logo.png,CMkey.Ui.Logo.png /resource:lib\Microsoft.Web.WebView2.Core.dll,CMkey.Runtime.Core.dll /resource:lib\Microsoft.Web.WebView2.WinForms.dll,CMkey.Runtime.WinForms.dll /resource:lib\WebView2Loader.dll,CMkey.Runtime.Loader.dll /reference:System.dll /reference:System.Core.dll /reference:System.Drawing.dll /reference:System.Windows.Forms.dll /reference:System.Xml.dll /reference:System.Web.Extensions.dll /reference:System.Net.Http.dll /reference:%WINDIR%\Microsoft.NET\Framework64\v4.0.30319\WPF\UIAutomationClient.dll /reference:%WINDIR%\Microsoft.NET\Framework64\v4.0.30319\WPF\UIAutomationTypes.dll /reference:%WINDIR%\Microsoft.NET\Framework64\v4.0.30319\WPF\WindowsBase.dll /reference:third-party\WebView2\Microsoft.Web.WebView2.Core.dll /reference:third-party\WebView2\Microsoft.Web.WebView2.WinForms.dll CMkeyCombat.cs PortableRuntime.cs TelexEngine.cs CharacterCatalog.cs CustomOverrides.cs CustomOverridesForm.cs AboutForm.cs MainForm.cs TranslationService.cs FloatingTranslateForm.cs HighlightTriggerForm.cs ClipboardMonitor.cs TranslationHistoryStore.cs QwenModelManager.cs NllbModelManager.cs ModelDownloader.cs QwenPromptBuilder.cs QwenLlmHost.cs FunnyModeTransform.cs
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.Drawing.Drawing2D;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Web.Script.Serialization;
using System.Windows.Forms;

namespace CMkeyCombat
{
    static class CombatMap
    {
        // Bảng homoglyph DUY NHẤT nằm ở FunnyModeTransform.cs (dùng escape \uXXXX).
        // Lớp này chỉ giữ override cá nhân hóa + preset "Mặc định 2" và chuyển
        // tiếp mọi tra cứu về bảng duy nhất đó.
        public static readonly Dictionary<char, string> BuiltInCustomOverrides = new Dictionary<char, string>();
        public static readonly Dictionary<char, string> CustomOverrides = new Dictionary<char, string>();

        // Default 2 keeps the built-in uppercase map and uses Latin small caps for lowercase ASCII.
        // U+1A3E TAI THAM LETTER MA is a temporary stand-in for a small-capital Q.
        public static Dictionary<char, string> CreateDefault2Overrides()
        {
            return new Dictionary<char, string>
            {
                {'a', "ᴀ"}, {'b', "ʙ"}, {'c', "ᴄ"}, {'d', "ᴅ"}, {'e', "ᴇ"},
                {'f', "ꜰ"}, {'g', "ɢ"}, {'h', "ʜ"}, {'i', "ɪ"}, {'j', "ᴊ"},
                {'k', "ᴋ"}, {'l', "ʟ"}, {'m', "ᴍ"}, {'n', "ɴ"}, {'o', "ᴏ"},
                {'p', "ᴘ"}, {'q', "ᨾ"}, {'r', "ʀ"}, {'s', "ꜱ"}, {'t', "ᴛ"},
                {'u', "ᴜ"}, {'v', "ᴠ"}, {'w', "ᴡ"}, {'x', "x"}, {'y', "ʏ"},
                {'z', "ᴢ"}
            };
        }

        public static void LoadCustomOverrides()
        {
            CustomOverrides.Clear();
            foreach (var entry in CustomOverridesStore.Load())
                CustomOverrides[entry.Key] = entry.Value;
        }

        public static void SaveCustomOverrides()
        {
            CustomOverridesStore.Save(CustomOverrides);
        }

        public static void ReplaceCustomOverrides(IDictionary<char, string> replacements)
        {
            CustomOverrides.Clear();
            foreach (var entry in replacements)
                CustomOverrides[entry.Key] = entry.Value;
        }

        public static void SetCustomOverride(char source, string replacement)
        {
            if (String.IsNullOrEmpty(replacement)) CustomOverrides.Remove(source);
            else CustomOverrides[source] = replacement;
        }

        public static string Transform(char ch)
        {
            string replacement;

            if (CustomOverrides.TryGetValue(ch, out replacement))
                return replacement;

            return TransformDefault(ch);
        }

        public static string TransformDefault(char ch)
        {
            // Một nguồn duy nhất: FunnyModeTransform.cs.
            return FunnyModeTransform.TransformChar(ch);
        }

        public static Dictionary<string, string> GetEffectiveMappings()
        {
            var result = new Dictionary<string, string>();
            foreach (var entry in FunnyModeTransform.GetDefaultMappings())
                result[entry.Key.ToString()] = entry.Value;
            foreach (var entry in CustomOverrides)
                result[entry.Key.ToString()] = entry.Value;
            return result;
        }

        public static string TransformText(string input, bool keepUrlMention)
        {
            return FunnyModeTransform.Transform(input, keepUrlMention, Transform);
        }

        public static string ApplyGhostFilter(string input)
        {
            if (String.IsNullOrEmpty(input)) return input ?? "";

            var result = new StringBuilder(input.Length);
            foreach (char ch in input)
            {
                string replacement = Transform(ch);
                result.Append(replacement ?? ch.ToString());
            }
            return result.ToString();
        }
    }

    static class Program
    {
        // ── Win32 hook ───────────────────────────────────────────────
        const int WH_KEYBOARD_LL = 13;
        const int WH_MOUSE_LL = 14;
        const int WM_KEYDOWN = 0x0100;
        const int WM_SYSKEYDOWN = 0x0104;
        const int WM_LBUTTONDOWN = 0x0201;
        const int WM_LBUTTONUP = 0x0202;
        const int WM_RBUTTONDOWN = 0x0204;
        const int WM_MBUTTONDOWN = 0x0207;
        const int WM_MOUSEWHEEL = 0x020A;

        const uint VK_BACK = 0x08;
        const uint VK_TAB = 0x09;
        const uint VK_RETURN = 0x0D;
        const uint VK_SHIFT = 0x10, VK_CONTROL = 0x11, VK_MENU = 0x12, VK_CAPITAL = 0x14;
        const uint VK_ESCAPE = 0x1B;
        const uint VK_SPACE = 0x20;
        const uint VK_PRIOR = 0x21, VK_NEXT = 0x22, VK_END = 0x23, VK_HOME = 0x24;
        const uint VK_LEFT = 0x25, VK_UP = 0x26, VK_RIGHT = 0x27, VK_DOWN = 0x28;
        const uint VK_INSERT = 0x2D, VK_DELETE = 0x2E;
        const uint VK_LSHIFT = 0xA0, VK_RSHIFT = 0xA1;
        const uint VK_LCONTROL = 0xA2, VK_RCONTROL = 0xA3;
        const uint VK_LMENU = 0xA4, VK_RMENU = 0xA5;
        const uint VK_LWIN = 0x5B, VK_RWIN = 0x5C;
        const uint VK_LETTER_C = 0x43;
        const uint VK_F1 = 0x70, VK_F24 = 0x87;

        [DllImport("user32.dll")]
        static extern short GetKeyState(int nVirtKey);

        [DllImport("user32.dll")]
        static extern short GetAsyncKeyState(int nVirtKey);

        [DllImport("user32.dll")]
        static extern IntPtr GetForegroundWindow();

        [DllImport("user32.dll")]
        static extern IntPtr GetAncestor(IntPtr hWnd, uint gaFlags);

        [DllImport("user32.dll")]
        static extern bool IsChild(IntPtr hWndParent, IntPtr hWnd);

        const uint GA_ROOT = 2;
        const uint GA_ROOTOWNER = 3;

        [DllImport("user32.dll")]
        static extern bool SetForegroundWindow(IntPtr hWnd);

        [DllImport("user32.dll")]
        static extern bool OpenClipboard(IntPtr hWndNewOwner);

        static bool CtrlAltWinDown()
        {
            return (GetKeyState((int)VK_CONTROL) & 0x8000) != 0
                || (GetKeyState((int)VK_MENU) & 0x8000) != 0
                || (GetKeyState((int)VK_LWIN) & 0x8000) != 0
                || (GetKeyState((int)VK_RWIN) & 0x8000) != 0;
        }

        static bool IsModifierVk(uint vk)
        {
            return vk == VK_SHIFT || vk == VK_LSHIFT || vk == VK_RSHIFT
                || vk == VK_CONTROL || vk == VK_LCONTROL || vk == VK_RCONTROL
                || vk == VK_MENU || vk == VK_LMENU || vk == VK_RMENU
                || vk == VK_CAPITAL || vk == VK_LWIN || vk == VK_RWIN;
        }

        static bool IsFunctionalOrNavigationVk(uint vk)
        {
            return vk == VK_TAB || vk == VK_RETURN || vk == VK_ESCAPE || vk == VK_SPACE
                || (vk >= VK_PRIOR && vk <= VK_DOWN)
                || vk == VK_INSERT || vk == VK_DELETE
                || (vk >= VK_F1 && vk <= VK_F24);
        }

        delegate IntPtr HookProc(int nCode, IntPtr wParam, IntPtr lParam);
        delegate IntPtr MouseHookProc(int nCode, IntPtr wParam, IntPtr lParam);

        [StructLayout(LayoutKind.Sequential)]
        struct POINT { public int x; public int y; }
        [StructLayout(LayoutKind.Sequential)]
        struct MSLLHOOKSTRUCT
        {
            public POINT pt;
            public uint mouseData;
            public uint flags;
            public uint time;
            public IntPtr dwExtraInfo;
        }

        [StructLayout(LayoutKind.Sequential)]
        struct KBDLLHOOKSTRUCT
        {
            public uint vkCode;
            public uint scanCode;
            public uint flags;
            public uint time;
            public IntPtr dwExtraInfo;
        }

        [DllImport("user32.dll", SetLastError = true)]
        static extern IntPtr SetWindowsHookEx(int idHook, HookProc lpfn, IntPtr hMod, uint dwThreadId);
        [DllImport("user32.dll", SetLastError = true)]
        static extern IntPtr SetWindowsHookEx(int idHook, MouseHookProc lpfn, IntPtr hMod, uint dwThreadId);
        [DllImport("user32.dll", SetLastError = true)]
        static extern bool UnhookWindowsHookEx(IntPtr hhk);
        [DllImport("user32.dll")]
        static extern IntPtr CallNextHookEx(IntPtr hhk, int nCode, IntPtr wParam, IntPtr lParam);
        [DllImport("kernel32.dll", SetLastError = true)]
        static extern IntPtr GetModuleHandle(string lpModuleName);

        [DllImport("user32.dll")]
        static extern int ToUnicodeEx(uint wVirtKey, uint wScanCode, byte[] lpKeyState,
            StringBuilder pwszBuff, int cchBuff, uint wFlags, IntPtr dwhkl);
        [DllImport("user32.dll")]
        static extern bool GetKeyboardState(byte[] lpKeyState);
        [DllImport("user32.dll")]
        static extern IntPtr GetKeyboardLayout(uint idThread);

        // ── SendInput để gõ ký tự Unicode ────────────────────────────
        const uint INPUT_KEYBOARD = 1;
        const uint KEYEVENTF_UNICODE = 0x0004;
        const uint KEYEVENTF_KEYUP = 0x0002;

        [StructLayout(LayoutKind.Sequential)]
        struct INPUT { public uint type; public KEYBDINPUT ki; }
        [StructLayout(LayoutKind.Sequential)]
        struct KEYBDINPUT
        {
            public ushort wVk; public ushort wScan; public uint dwFlags;
            public uint time; public IntPtr dwExtraInfo;
            public int pad1; public int pad2;
        }
        [DllImport("user32.dll", SetLastError = true)]
        static extern uint SendInput(uint nInputs, INPUT[] pInputs, int cbSize);

        // Events generated by this process are ignored by the low-level hook.
        static readonly IntPtr SELF_TAG = new IntPtr(0x434D4B59); // "CMKY"

        public enum Mode { Off, Vietnamese, VietnameseVni, English }

        static bool IsVietnameseMode(Mode mode)
        {
            return mode == Mode.Vietnamese || mode == Mode.VietnameseVni;
        }

        const string SINGLE_INSTANCE_NAME = "Global\\CMkey_SingleInstance_Mutex";
        const string SINGLE_INSTANCE_NAME_FALLBACK = "Local\\CMkey_SingleInstance_Mutex";
        const string ACTIVATE_EVENT_NAME = "Global\\CMkey_Activate_Event";
        const string ACTIVATE_EVENT_NAME_FALLBACK = "Local\\CMkey_Activate_Event";
        static string _instanceMutexName = SINGLE_INSTANCE_NAME;
        static string _activateEventName = ACTIVATE_EVENT_NAME;
        static EventWaitHandle _activateEvent;
        static Thread _activateListener;
        static Mutex _singleInstanceMutex;
        static bool _ownsSingleInstanceMutex;
        static bool _cleanedUp;

        static IntPtr _hook = IntPtr.Zero;
        static IntPtr _mouseHook;
        static HookProc _proc;
        static MouseHookProc _mouseProc;
        static TrayPopupForm _activeTrayPopup;
        static Mode _mode = Mode.Off;

        // ── AppState: nguồn trạng thái DUY NHẤT cho 3 thuộc tính đồng bộ 3 nơi
        // (keyboard hook, khay hệ thống, WebView2 + cửa sổ Dịch). Mọi đọc/ghi
        // IsVietnamese / InputMethod / IsFunnyMode đều đi qua đây.
        public static class AppState
        {
            public static volatile bool IsVietnamese = true;
            public static volatile bool IsFunnyMode;
            public static volatile bool IsExiting;
            // Cờ bypass FunnyMode khi đang focus ô "Văn bản gốc" của cửa sổ Dịch.
            public static volatile bool SourceInputBypassFunny;
            // Ô nhập của khung Kiểm thử biến đổi trực tiếp cũng chỉ xem preview:
            // không bao giờ để global hook chèn FunnyMode vào nội dung gốc.
            public static volatile bool FunnyTestInputBypass;
            // Ngôn ngữ đầu vào/đầu ra của RIÊNG cửa sổ Dịch nhanh — hoàn toàn
            // tách khỏi IsVietnamese (chế độ gõ toàn Windows).
            public static volatile string TranslateSourceLang = "auto";
            public static volatile string TranslateTargetLang = "en";
            public static volatile int InputMethodRaw = (int)Mode.Vietnamese;
            public static Mode InputMethod
            {
                get { return (Mode)InputMethodRaw; }
                set { InputMethodRaw = (int)value; }
            }
        }

        static bool _isVietnamese
        {
            get { return AppState.IsVietnamese; }
            set { AppState.IsVietnamese = value; }
        }
        static bool _isFunnyMode
        {
            get { return AppState.IsFunnyMode; }
            set { AppState.IsFunnyMode = value; }
        }
        static Mode _vietnameseMode
        {
            get { return AppState.InputMethod; }
            set { AppState.InputMethod = value; }
        }

        static bool _enabled;
        static bool _keepUrlMention = true;
        static bool _translationInputBypassFunny;
        static string _uiLang = "vi";
        static string _brandHex = "#7C3AED";
        static bool _isDark;
        static bool _startMinimized;
        static string _sourceLang
        {
            get { return AppState.TranslateSourceLang; }
            set { AppState.TranslateSourceLang = value; }
        }
        static string _targetLang
        {
            get { return AppState.TranslateTargetLang; }
            set { AppState.TranslateTargetLang = value; }
        }
        static string _translateEngine = "online";
        static string _translateTone = "formal";
        static string _translateUiMode = "popup";
        static int _translateWindowX = int.MinValue;
        static int _translateWindowY = int.MinValue;
        static bool _highlightTranslateEnabled = false;
        static string _highlightMode = "icon";
        static Point _selectionStart;
        static IntPtr _selectionWindow;
        static bool _selectionWithCtrl;
        static FloatingTranslateForm _translationPopupForm;
        static ClipboardMonitor _clipboardMonitor;
        static long _clipboardSuppressUntilTicks;
        // Mốc hiện nút nổi Dịch; trong 250ms đầu bỏ qua mọi tín hiệu tự ẩn để
        // chính cú WM_LBUTTONUP kết thúc bôi đen không giấu mất nút.
        static long _triggerShownTick;
        static Action _hideHighlightTrigger;
        static readonly JavaScriptSerializer _settingsSerializer = new JavaScriptSerializer();
        static Dictionary<string, object> _settings = new Dictionary<string, object>();
        static readonly StringBuilder _funnyTokenBuffer = new StringBuilder();
        static string _funnyTokenVisible = "";
        static bool _funnyTokenProtected;
        static NotifyIcon _tray;
        static Icon _trayIcon;
        static Icon _vietnameseTrayIcon;
        static Icon _funnyTrayIcon;
        static Icon _disabledTrayIcon;

        // The stateful viettelex engine owns the current word's keystrokes and
        // composition. lastEmitted is always the exact Ghost-filtered text
        // currently visible in the target application.
        static readonly TelexEngine _engine = new TelexEngine();
        static string _lastEmitted = "";

        static string SettingsPath
        {
            get
            {
                return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "CMkey", "settings.json");
            }
        }

        static bool ToBool(object value, bool fallback)
        {
            return value is bool ? (bool)value : fallback;
        }

        static string ToStringValue(object value, string fallback)
        {
            return value as string ?? fallback;
        }

        static bool TryGetValue(Dictionary<string, object> state, string key, out object value)
        {
            if (state != null && state.TryGetValue(key, out value)) return true;
            if (state != null)
            {
                foreach (var entry in state)
                {
                    if (String.Equals(entry.Key, key, StringComparison.OrdinalIgnoreCase))
                    {
                        value = entry.Value;
                        return true;
                    }
                }
            }
            value = null;
            return false;
        }

        static object GetValue(Dictionary<string, object> state, string key)
        {
            object value;
            return TryGetValue(state, key, out value) ? value : null;
        }

        static Dictionary<string, object> GetDictionary(Dictionary<string, object> state, string key)
        {
            return GetValue(state, key) as Dictionary<string, object>;
        }

        static string NormalizeInputMethod(object value)
        {
            return String.Equals(value as string, "VNI", StringComparison.OrdinalIgnoreCase) ? "VNI" : "Telex";
        }

        static void LoadSettings()
        {
            _settings = new Dictionary<string, object>();
            try
            {
                if (File.Exists(SettingsPath))
                {
                    var parsed = _settingsSerializer.DeserializeObject(File.ReadAllText(SettingsPath)) as Dictionary<string, object>;
                    if (parsed != null) _settings = parsed;
                }
            }
            catch { }
            ApplySettingsState(_settings, false);
            // FunnyMode khôi phục từ đĩa (settings.json là chủ), không từ WebView2.
            object funny;
            if (TryGetValue(_settings, "isFunnyMode", out funny))
                AppState.IsFunnyMode = ToBool(funny, false);
        }

        static void SaveSettings()
        {
            try
            {
                Directory.CreateDirectory(Path.GetDirectoryName(SettingsPath));
                var state = GetNativeState();
                state["isEnabled"] = _enabled;
                _settings = state;
                string temp = SettingsPath + ".tmp";
                File.WriteAllText(temp, _settingsSerializer.Serialize(state), Encoding.UTF8);
                if (File.Exists(SettingsPath)) File.Replace(temp, SettingsPath, null);
                else File.Move(temp, SettingsPath);
            }
            catch { }
        }

        static void ApplySettingsState(Dictionary<string, object> state, bool enableOnUpdate)
        {
            if (state == null) return;
            object value;
            if (TryGetValue(state, "isVietnamese", out value)) _isVietnamese = ToBool(value, _isVietnamese);
            // KHÔNG đọc isFunnyMode từ payload WebView2 ở đây. FunnyMode chỉ đổi
            // qua SetFunnyMode (message funnyModeChanged / phím tắt / khay), tránh
            // việc UI/localStorage cũ bật ngược lại true khi mở cửa sổ.
            if (TryGetValue(state, "keepUrlMention", out value)) _keepUrlMention = ToBool(value, _keepUrlMention);
            if (TryGetValue(state, "uiLang", out value)) _uiLang = ToStringValue(value, _uiLang);
            if (TryGetValue(state, "brandHex", out value)) _brandHex = ToStringValue(value, _brandHex);
            if (TryGetValue(state, "isDark", out value)) _isDark = ToBool(value, _isDark);
            if (TryGetValue(state, "sourceLang", out value)) _sourceLang = ToStringValue(value, _sourceLang);
            if (TryGetValue(state, "targetLang", out value)) _targetLang = ToStringValue(value, _targetLang);
            if (TryGetValue(state, "translateEngine", out value)) _translateEngine = NormalizeEngine(value);
            if (TryGetValue(state, "translateTone", out value))
                _translateTone = String.Equals(value as string, "casual", StringComparison.OrdinalIgnoreCase) ? "casual" : "formal";
            if (TryGetValue(state, "translateUiMode", out value))
                _translateUiMode = String.Equals(value as string, "attach", StringComparison.OrdinalIgnoreCase) ? "attach" : "popup";
            if (TryGetValue(state, "translateWindowX", out value)) _translateWindowX = ToInt(value, _translateWindowX);
            if (TryGetValue(state, "translateWindowY", out value)) _translateWindowY = ToInt(value, _translateWindowY);
            if (TryGetValue(state, "highlightTranslateEnabled", out value)) _highlightTranslateEnabled = ToBool(value, _highlightTranslateEnabled);
            if (TryGetValue(state, "highlightMode", out value)) _highlightMode = ToStringValue(value, _highlightMode);
            if (TryGetValue(state, "isEnabled", out value)) _enabled = ToBool(value, _enabled);
            else if (enableOnUpdate) _enabled = true;
            // Nhận cả "inputMethod" và alias "method", không phân biệt hoa thường.
            if (TryGetValue(state, "inputMethod", out value) || TryGetValue(state, "method", out value))
            {
                AppState.InputMethod = String.Equals(value as string, "VNI", StringComparison.OrdinalIgnoreCase)
                    ? Mode.VietnameseVni : Mode.Vietnamese;
                _engine.vniMode = AppState.InputMethod == Mode.VietnameseVni;
                _engine.Reset();
                ResetTelexBuffer();
            }
            SyncAllVisualStates();
        }

        static int ToInt(object value, int fallback)
        {
            if (!(value is int) && !(value is long) && !(value is double)) return fallback;
            try { return Convert.ToInt32(value); } catch { return fallback; }
        }

        static string NormalizeEngine(object value)
        {
            string engine = value as string;
            if (String.Equals(engine, "offline", StringComparison.OrdinalIgnoreCase)) return "offline";
            if (String.Equals(engine, "offline_qwen", StringComparison.OrdinalIgnoreCase)) return "offline_qwen";
            return "online";
        }

        public static void ApplyUiSettings(Dictionary<string, object> state, string changeType)
        {
            ApplySettingsState(state, true);
            SaveSettings();
        }

        public static Dictionary<string, object> GetNativeState()
        {
            return new Dictionary<string, object>
            {
                { "isVietnamese", _isVietnamese },
                { "inputMethod", _vietnameseMode == Mode.VietnameseVni ? "VNI" : "Telex" },
                { "isFunnyMode", _isFunnyMode },
                { "keepUrlMention", _keepUrlMention },
                { "uiLang", _uiLang },
                { "brandHex", _brandHex },
                { "isDark", _isDark },
                { "sourceLang", _sourceLang },
                { "targetLang", _targetLang },
                { "translateEngine", _translateEngine },
                { "translateTone", _translateTone },
                { "translateUiMode", _translateUiMode },
                { "translateWindowX", _translateWindowX },
                { "translateWindowY", _translateWindowY },
                { "highlightTranslateEnabled", _highlightTranslateEnabled },
                { "highlightMode", _highlightMode }
            };
        }

        public static bool IsVietnamese { get { return _isVietnamese; } }
        public static bool IsFunnyMode { get { return _isFunnyMode; } }
        public static bool IsExiting { get { return AppState.IsExiting; } }
        public static string InputMethod { get { return AppState.InputMethod == Mode.VietnameseVni ? "VNI" : "Telex"; } }
        public static Dictionary<string, string> FunnyTransformMap { get { return CombatMap.GetEffectiveMappings(); } }
        public static bool KeepUrlMention { get { return _keepUrlMention; } }
        public static bool HighlightTranslateEnabled { get { return _highlightTranslateEnabled; } }
        public static string HighlightMode { get { return _highlightMode; } }
        public static string TranslationSourceLanguage { get { return _sourceLang; } }
        public static string TranslationTargetLanguage { get { return _targetLang; } }
        public static bool ApplyFunnyModeToTranslation { get { return _isFunnyMode; } }
        public static string BrandHex { get { return _brandHex; } }
        public static bool IsDark { get { return _isDark; } }
        public static string TranslationEngine { get { return _translateEngine; } }
        public static string TranslationTone { get { return _translateTone; } }
        public static string TranslationUiMode { get { return _translateUiMode; } }
        public static bool HasTranslationWindowPosition { get { return _translateWindowX != int.MinValue && _translateWindowY != int.MinValue; } }
        public static int TranslationWindowX { get { return _translateWindowX; } }
        public static int TranslationWindowY { get { return _translateWindowY; } }
        public static void SaveTranslationWindowPosition(int x, int y)
        {
            if (_translateWindowX == x && _translateWindowY == y) return;
            _translateWindowX = x;
            _translateWindowY = y;
            SaveSettings();
        }
        public static void SetTranslationTone(string tone)
        {
            string normalized = String.Equals(tone, "casual", StringComparison.OrdinalIgnoreCase) ? "casual" : "formal";
            if (normalized == _translateTone) return;
            _translateTone = normalized;
            SaveSettings();
        }
        public static string UiLanguage { get { return _uiLang; } }

        // Single source of truth: mọi thay đổi IsVietnamese / InputMethod /
        // IsFunnyMode đều kết thúc ở đây. Cập nhật (a) biến cho keyboard hook,
        // (b) icon/màu NotifyIcon, (c) đẩy trạng thái xuống WebView2 và cửa sổ Dịch.
        static void SyncAllVisualStates()
        {
            _mode = !_enabled ? Mode.Off
                : AppState.IsFunnyMode ? Mode.English
                : AppState.IsVietnamese ? AppState.InputMethod : Mode.Off;
            _engine.vniMode = AppState.InputMethod == Mode.VietnameseVni;
            ResetTelexBuffer();
            UpdateTrayAndUi();
        }

        static void UpdateTrayAndUi()
        {
            if (_tray != null)
            {
                Icon icon;
                string text;
                if (!_enabled)
                {
                    icon = _disabledTrayIcon;
                    text = "CMkey — Tạm dừng";
                }
                else if (AppState.IsFunnyMode)
                {
                    icon = _funnyTrayIcon;
                    text = "CMkey — FunnyMode: Bật";
                }
                else
                {
                    // Icon thường (KHÁC icon FunnyMode) để nhìn là biết đang Tắt.
                    icon = _vietnameseTrayIcon;
                    string typing = !AppState.IsVietnamese ? "Tiếng Anh"
                        : AppState.InputMethod == Mode.VietnameseVni ? "Tiếng Việt (VNI)" : "Tiếng Việt (Telex)";
                    text = "CMkey — FunnyMode: Tắt • " + typing;
                }
                _tray.Icon = icon;
                _tray.Text = text;
                _tray.Visible = true;
            }
            if (_mainForm != null && !_mainForm.IsDisposed)
            {
                if (_mainForm.InvokeRequired) _mainForm.BeginInvoke((Action)(() => _mainForm.RefreshMode()));
                else _mainForm.RefreshMode();
            }
            // Cửa sổ Dịch nhanh đang mở cũng nhận cùng trạng thái.
            FloatingTranslateForm popup = _translationPopupForm;
            if (popup != null && !popup.IsDisposed)
                popup.RefreshFromProgram();
        }

        /// <summary>Điểm vào DUY NHẤT để đổi FunnyMode (UI, phím tắt, khay).</summary>
        public static void SetFunnyMode(bool enabled)
        {
            AppState.IsFunnyMode = enabled;
            // Bật FunnyMode thì chắc chắn phải bật bộ gõ; tắt thì giữ nguyên
            // trạng thái Tạm dừng/đang chạy như người dùng đang để.
            if (enabled) _enabled = true;
            // Xoá buffer + ký tự FunnyMode dở dang để không sót ký tự cũ.
            ResetTelexBuffer();
            _engine.Reset();
            ResetFunnyToken();
            Debug.WriteLine("[Funny] SetFunnyMode(" + enabled + ") -> AppState.IsFunnyMode=" + AppState.IsFunnyMode);
            SyncAllVisualStates();
            SaveSettings();
        }

        static void LogCrash(string source, Exception ex)
        {
            try
            {
                string dir = Path.Combine(
                    Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "CMkey");
                Directory.CreateDirectory(dir);
                string line = "==== " + DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss", System.Globalization.CultureInfo.InvariantCulture)
                    + " [" + source + "] ====" + Environment.NewLine
                    + (ex != null ? ex.ToString() : "(no exception object)") + Environment.NewLine + Environment.NewLine;
                File.AppendAllText(Path.Combine(dir, "crash.log"), line, Encoding.UTF8);
            }
            catch { }
        }

        [STAThread]
        static void Main(string[] args)
        {
            AppDomain.CurrentDomain.AssemblyResolve += ResolveManagedAssembly;
            try
            {
                PortableRuntime.Prepare();
            }
            catch (Exception ex)
            {
                PortableRuntime.LogStartupError("PortableRuntime.Prepare", ex);
                MessageBox.Show("CMkey không thể chuẩn bị runtime portable.\r\n\r\n"
                    + ex.ToString(), "CMkey", MessageBoxButtons.OK, MessageBoxIcon.Error);
                return;
            }
            Mode startupMode = ParseStartupMode(args);
            _startMinimized = HasArgument(args, "--minimized");

            if (!AcquireSingleInstance()) return;

            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            // Ghi mọi exception ngoài ý muốn ra %APPDATA%\CMkey\crash.log.
            Application.SetUnhandledExceptionMode(UnhandledExceptionMode.CatchException);
            Application.ThreadException += (s, e) => LogCrash("ThreadException", e.Exception);
            AppDomain.CurrentDomain.UnhandledException +=
                (s, e) => LogCrash("UnhandledException", e.ExceptionObject as Exception);
            LoadSettings();
            SaveSettings();

            _trayIcon = LoadTrayIcon();
            _funnyTrayIcon = CreateCheckedTrayIcon(_trayIcon);
            _vietnameseTrayIcon = (Icon)_trayIcon.Clone();
            _disabledTrayIcon = CreateDisabledTrayIcon(_trayIcon);
            _tray = new NotifyIcon
            {
                Icon = _disabledTrayIcon,
                Text = "CMkey — Tạm dừng",
                Visible = true
            };

            // CHỈ MỘT handler duy nhất cho icon khay. Đăng ký thêm Click/
            // MouseClick/MouseDown song song sẽ đảo trạng thái 2 lần mỗi click.
            // Chuột trái: bật/tắt FunnyMode. Chuột phải: menu 2 mục.
            _tray.MouseUp += (s, e) =>
            {
                if (e.Button == MouseButtons.Left)
                {
                    ToggleFunnyMode();
                    Debug.WriteLine("[Tray] LeftClick -> FunnyMode = " + AppState.IsFunnyMode);
                }
                else if (e.Button == MouseButtons.Right)
                {
                    TrayPopupForm.ShowAtCursor(OpenMainFormFromTray, RequestExit);
                }
            };
            SyncAllVisualStates();
            CombatMap.LoadCustomOverrides();

            _clipboardMonitor = new ClipboardMonitor();
            _clipboardMonitor.ClipboardChanged += OnClipboardChanged;
            _clipboardMonitor.Start();
            TranslationHistoryStore.Load();

            _proc = HookCallback;
            _hook = SetWindowsHookEx(WH_KEYBOARD_LL, _proc, GetModuleHandle(null), 0);
            _mouseProc = MouseHookCallback;
            _mouseHook = SetWindowsHookEx(WH_MOUSE_LL, _mouseProc, GetModuleHandle(null), 0);
            if (_hook == IntPtr.Zero)
            {
                MessageBox.Show("CMkey không cài được global keyboard hook. Bàn phím sẽ không bị thay đổi.",
                    "CMkey", MessageBoxButtons.OK, MessageBoxIcon.Warning);
            }

            Application.ApplicationExit += (s, e) => Cleanup();

            if (startupMode != Mode.Off)
                SetMode(startupMode);

            // Cửa sổ thiết lập chính (kiểu Unikey): hiện khi CMkey khởi động.
            // Tray icon + chuột phải vẫn hoạt động song song.
            _mainForm = new MainForm();
            if (!_startMinimized) _mainForm.Show();

            Application.Run();
        }

        static void ShowCustomization()
        {
            // The global hook must not rewrite text typed into this configuration form.
            // Restore the selected mode after the form closes; saving the form only
            // changes the mapping, not the user's current mode.
            Mode previousMode = _mode;
            SetMode(Mode.Off);
            try
            {
                using (var form = new CustomOverridesForm())
                    form.ShowDialog();
            }
            finally
            {
                SetMode(previousMode);
            }
        }

        static void SelectMode(Mode requested)
        {
            if (requested == _mode) return;
            SetMode(requested);
        }

        // Bật/tắt funnymode: mọi nguồn (UI, Alt+Shift+C, click khay) đều đi qua
        // SetFunnyMode để 3 nơi luôn khớp 100 %.
        static void ToggleFunnyMode()
        {
            SetFunnyMode(!_isFunnyMode);
        }

        static MainForm _mainForm;

        static void SetMode(Mode mode)
        {
            if (mode == Mode.Off) _enabled = false;
            else
            {
                _enabled = true;
                if (mode == Mode.English) _isFunnyMode = true;
                else { _isVietnamese = true; _vietnameseMode = mode; }
            }
            SyncAllVisualStates();
            SaveSettings();
        }

        static void ToggleActiveFromTray()
        {
            _enabled = !_enabled;
            SyncAllVisualStates();
            SaveSettings();
        }

        // ── API cho MainForm ──────────────────────────────────────
        public static Mode CurrentMode { get { return _mode; } }
        public static string ModeDescription
        {
            get
            {
                return _mode == Mode.Vietnamese ? "Tiếng Việt (Telex)"
                    : _mode == Mode.VietnameseVni ? "Tiếng Việt (VNI)"
                    : _mode == Mode.English ? "English" : "Bình thường";
            }
        }
        public static void SelectModeFromUi(Mode mode) { SelectMode(mode); }
        public static void SetLanguageFromUi(bool isVietnamese, string inputMethod)
        {
            _isVietnamese = isVietnamese;
            if (String.Equals(inputMethod, "VNI", StringComparison.OrdinalIgnoreCase)) _vietnameseMode = Mode.VietnameseVni;
            else _vietnameseMode = Mode.Vietnamese;
            _engine.vniMode = _vietnameseMode == Mode.VietnameseVni;
            _engine.Reset();
            SyncAllVisualStates();
            SaveSettings();
        }
        public static void SetInputMethodFromUi(string inputMethod)
        {
            SetInputMethod(inputMethod);
        }

        /// <summary>Đổi Telex/VNI: gán thẳng engine đang chạy, xoá buffer, lưu ngay.</summary>
        public static void SetInputMethod(string inputMethod)
        {
            AppState.InputMethod = String.Equals(inputMethod, "VNI", StringComparison.OrdinalIgnoreCase)
                ? Mode.VietnameseVni : Mode.Vietnamese;
            _engine.vniMode = AppState.InputMethod == Mode.VietnameseVni;
            _engine.Reset();
            ResetTelexBuffer();
            if (_isVietnamese) _enabled = true;
            SyncAllVisualStates();
            SaveSettings();
        }
        public static void SetFunnyFromUi(bool enabled)
        {
            SetFunnyMode(enabled);
        }
        public static void SetKeepUrlFromUi(bool enabled)
        {
            _keepUrlMention = enabled;
            SaveSettings();
        }

        public static void SetFunnyTestInputBypass(bool bypass)
        {
            if (AppState.FunnyTestInputBypass == bypass) return;
            AppState.FunnyTestInputBypass = bypass;
            ResetTelexBuffer();
        }

        public static void SetTranslationInputBypassFunny(bool bypass)
        {
            _translationInputBypassFunny = bypass;
            AppState.SourceInputBypassFunny = bypass;
            if (bypass) ResetFunnyToken();
        }

        public static void ToggleFunnyModeFromHotkey()
        {
            ToggleFunnyMode();
        }

        public static string ApplyFunnyModeText(string text)
        {
            return _isFunnyMode ? CombatMap.TransformText(text ?? String.Empty, _keepUrlMention) : text;
        }

        public static void InsertUnicodeText(string text)
        {
            SendUnicode(text ?? "");
        }

        public static Dictionary<string, object> GetTranslationSettings()
        {
            return new Dictionary<string, object>
            {
                { "sourceLang", _sourceLang },
                { "targetLang", _targetLang },
                { "translateEngine", _translateEngine },
                { "highlightTranslateEnabled", _highlightTranslateEnabled },
                { "highlightMode", _highlightMode }
            };
        }

        public static void OpenMainFormFromTray()
        {
            if (_mainForm == null || _mainForm.IsDisposed) return;
            if (_mainForm.InvokeRequired)
                _mainForm.BeginInvoke((Action)(() => _mainForm.ShowFromTray()));
            else _mainForm.ShowFromTray();
        }
        public static void HideMainFormToTray()
        {
            if (_mainForm == null || _mainForm.IsDisposed) return;
            if (_mainForm.InvokeRequired)
                _mainForm.BeginInvoke((Action)(() => _mainForm.HideToTray()));
            else _mainForm.HideToTray();
        }

        public static void EnsureTrayVisible()
        {
            if (_tray != null) _tray.Visible = true;
        }

        // Toggle 2 chiều theo trạng thái thực tế: đang hiện & không thu nhỏ → ẩn;
        // đang ẩn / thu nhỏ → hiện lên.
        public static void ToggleWindow(Form form)
        {
            if (form == null || form.IsDisposed) return;
            if (form.InvokeRequired) { form.BeginInvoke((Action)(() => ToggleWindow(form))); return; }
            bool visible = form.Visible && form.WindowState != FormWindowState.Minimized;
            if (visible)
            {
                if (form is FloatingTranslateForm) ((FloatingTranslateForm)form).HidePopup();
                else if (form is MainForm) ((MainForm)form).HideToTray();
                else form.Hide();
                return;
            }
            if (form is FloatingTranslateForm) ((FloatingTranslateForm)form).ShowPopup(null, true);
            else if (form is MainForm) ((MainForm)form).ShowFromTray();
            else { form.Show(); form.WindowState = FormWindowState.Normal; form.Activate(); }
        }

        public static void ToggleMainFormFromHotkey()
        {
            if (_mainForm == null || _mainForm.IsDisposed) return;
            ToggleWindow(_mainForm);
        }

        public static void ToggleTranslationPopupFromHotkey()
        {
            if (_translationPopupForm == null || _translationPopupForm.IsDisposed)
            {
                if (_mainForm == null || _mainForm.IsDisposed) return;
                _mainForm.ShowTranslationPopupFromHotkey();
                return;
            }
            ToggleWindow(_translationPopupForm);
        }

        public static void RegisterTranslationPopup(FloatingTranslateForm form)
        {
            _translationPopupForm = form;
            if (_translationPopupForm != null)
                _translationPopupForm.FormClosed += (s, e) => _translationPopupForm = null;
        }

        public static FloatingTranslateForm TranslationPopupForm { get { return _translationPopupForm; } }

        static void OnClipboardChanged()
        {
            long suppressed = Interlocked.Read(ref _clipboardSuppressUntilTicks);
            if (suppressed != 0 && DateTime.UtcNow.Ticks < suppressed) return;
            string text = "";
            try { if (Clipboard.ContainsText()) text = Clipboard.GetText(); } catch { return; }
            if (String.IsNullOrWhiteSpace(text)) return;
            IList<Dictionary<string, object>> items = TranslationHistoryStore.PushClipboard(text);
            FloatingTranslateForm popup = _translationPopupForm;
            if (popup == null || popup.IsDisposed) return;
            popup.NotifyClipboardItems(items);
        }

        /// <summary>Skips clipboard captures for a short window (own copy actions).</summary>
        public static void SuppressClipboardCapture(int milliseconds)
        {
            long until = DateTime.UtcNow.AddMilliseconds(Math.Max(0, milliseconds)).Ticks;
            Interlocked.Exchange(ref _clipboardSuppressUntilTicks, until);
        }

        public static void SetTranslationLanguages(string source, string target)
        {
            // CHỈ đổi ngôn ngữ của cửa sổ Dịch nhanh. Không bao giờ chạm vào
            // AppState.IsVietnamese (chế độ gõ toàn Windows).
            bool changed = false;
            if (!String.IsNullOrEmpty(source) && source != AppState.TranslateSourceLang)
            {
                AppState.TranslateSourceLang = source;
                changed = true;
            }
            if (!String.IsNullOrEmpty(target) && target != AppState.TranslateTargetLang)
            {
                AppState.TranslateTargetLang = target;
                changed = true;
            }
            _engine.Reset();
            ResetTelexBuffer();
            if (changed) SaveSettings();
        }
        public static void OpenCustomization(IWin32Window owner)
        {
            Mode previousMode = _mode;
            SetMode(Mode.Off);
            try
            {
                using (var form = new CustomOverridesForm())
                    form.ShowDialog(owner);
            }
            finally
            {
                SetMode(previousMode);
            }
        }
        public static void OpenAbout(IWin32Window owner)
        {
            using (var form = new AboutForm())
                form.ShowDialog(owner);
        }
        public static void RequestExit()
        {
            ExitApplicationCleanly();
        }

        /// <summary>
        /// Thoát tập trung: ẩn toàn bộ UI ngay, gỡ hook/clipboard/tải, đóng cửa sổ
        /// con + WebView2 TRƯỚC khi kết thúc tiến trình (chống treo màn hình xám).
        /// Luôn gọi qua BeginInvoke khi xuất phát từ WebView2 COM callback.
        /// </summary>
        public static void ExitApplicationCleanly()
        {
            if (AppState.IsExiting) return;
            AppState.IsExiting = true;
            try
            {
                // 1. Ẩn ngay mọi UI.
                if (_tray != null) { try { _tray.Visible = false; } catch { } }
                Action hideTrigger = _hideHighlightTrigger;
                if (hideTrigger != null) { try { hideTrigger(); } catch { } }
                FloatingTranslateForm popup = _translationPopupForm;
                if (popup != null && !popup.IsDisposed) { try { popup.Hide(); } catch { } }
                MainForm main = _mainForm;
                if (main != null && !main.IsDisposed) { try { main.Hide(); } catch { } }

                // 2. Hủy tác vụ ngầm + gỡ hook toàn cục.
                if (main != null && !main.IsDisposed) { try { main.CancelDownloads(); } catch { } }
                if (_clipboardMonitor != null) { try { _clipboardMonitor.Dispose(); } catch { } _clipboardMonitor = null; }
                if (_hook != IntPtr.Zero) { try { UnhookWindowsHookEx(_hook); } catch { } _hook = IntPtr.Zero; }
                if (_mouseHook != IntPtr.Zero) { try { UnhookWindowsHookEx(_mouseHook); } catch { } _mouseHook = IntPtr.Zero; }

                // 3. Đóng cửa sổ con (và WebView2 bên trong) trước khi thoát.
                if (popup != null && !popup.IsDisposed)
                {
                    try { popup.DisposeForExit(); } catch { }
                    _translationPopupForm = null;
                }
                if (main != null && !main.IsDisposed)
                {
                    try { main.DisposeForExit(); } catch { }
                    _mainForm = null;
                }
                if (_tray != null) { try { _tray.Dispose(); } catch { } _tray = null; }
            }
            catch (Exception ex) { Debug.WriteLine(ex); }
            finally
            {
                // 4. Kết thúc vòng lặp WinForms + tiến trình (không để zombie).
                try { Application.Exit(); } catch { }
                Environment.Exit(0);
            }
        }

        static void ResetTelexBuffer()
        {
            _engine.Reset();
            _lastEmitted = "";
            ResetFunnyToken();
        }

        static void Cleanup()
        {
            if (_cleanedUp) return;
            _cleanedUp = true;

            if (_hook != IntPtr.Zero)
            {
                UnhookWindowsHookEx(_hook);
                _hook = IntPtr.Zero;
            }
            if (_clipboardMonitor != null)
            {
                try { _clipboardMonitor.Dispose(); } catch { }
                _clipboardMonitor = null;
            }
            if (_mouseHook != IntPtr.Zero)
            {
                UnhookWindowsHookEx(_mouseHook);
                _mouseHook = IntPtr.Zero;
            }
            _activeTrayPopup = null;
            if (_tray != null)
            {
                _tray.Visible = false;
                _tray.Dispose();
                _tray = null;
            }
            if (_vietnameseTrayIcon != null)
            {
                _vietnameseTrayIcon.Dispose();
                _vietnameseTrayIcon = null;
            }
            if (_funnyTrayIcon != null)
            {
                _funnyTrayIcon.Dispose();
                _funnyTrayIcon = null;
            }
            if (_disabledTrayIcon != null)
            {
                _disabledTrayIcon.Dispose();
                _disabledTrayIcon = null;
            }
            if (_trayIcon != null)
            {
                _trayIcon.Dispose();
                _trayIcon = null;
            }
            if (_ownsSingleInstanceMutex && _singleInstanceMutex != null)
            {
                try { _singleInstanceMutex.ReleaseMutex(); } catch (ApplicationException) { }
                _singleInstanceMutex.Dispose();
                _singleInstanceMutex = null;
                _ownsSingleInstanceMutex = false;
            }
            if (_activateEvent != null)
            {
                try { _activateEvent.Set(); } catch { }
                try { _activateEvent.Dispose(); } catch { }
                _activateEvent = null;
            }
        }

        public static void SetHighlightTriggerHider(Action hide)
        {
            _hideHighlightTrigger = hide;
        }

        public static void MarkHighlightTriggerShown()
        {
            Interlocked.Exchange(ref _triggerShownTick, CurrentTickMs());
        }

        static long CurrentTickMs()
        {
            return DateTime.UtcNow.Ticks / TimeSpan.TicksPerMillisecond;
        }

        static bool HighlightTriggerInProtectionWindow()
        {
            long shown = Interlocked.Read(ref _triggerShownTick);
            return shown != 0 && CurrentTickMs() - shown < 250;
        }

        static void TryHideHighlightTrigger()
        {
            if (HighlightTriggerInProtectionWindow()) return;
            Action hide = _hideHighlightTrigger;
            if (hide != null) { try { hide(); } catch { } }
        }

        static bool IsModifierKey(uint vk)
        {
            return vk == VK_CONTROL || vk == VK_LCONTROL || vk == VK_RCONTROL
                || vk == VK_SHIFT || vk == VK_LSHIFT || vk == VK_RSHIFT
                || vk == VK_MENU || vk == VK_LMENU || vk == VK_RMENU
                || vk == VK_LWIN || vk == VK_RWIN;
        }

        static bool CtrlDown()
        {
            return (GetAsyncKeyState((int)VK_CONTROL) & 0x8000) != 0;
        }

        /// <summary>
        /// Có đang gõ trong cửa sổ Dịch nhanh không. WebView2 thường trả về cửa
        /// sổ con (Chrome_WidgetWin_*/Intermediate D3D Window) nên phải so cả
        /// foreground, root, root-owner và quan hệ cha–con.
        /// </summary>
        static bool IsTranslationSourceWindowForeground()
        {
            FloatingTranslateForm popup = _translationPopupForm;
            if (popup == null || popup.IsDisposed || !popup.Visible) return false;
            IntPtr target = popup.Handle;
            if (target == IntPtr.Zero) return false;

            IntPtr fg = GetForegroundWindow();
            if (fg == IntPtr.Zero) return false;
            if (fg == target) return true;
            if (GetAncestor(fg, GA_ROOT) == target) return true;
            if (GetAncestor(fg, GA_ROOTOWNER) == target) return true;
            return IsChild(target, fg);
        }

        /// <summary>
        /// Khi đang gõ trong cửa sổ Dịch nhanh và ngôn ngữ nguồn KHÔNG phải
        /// tiếng Việt, tạm bỏ bộ gõ tiếng Việt để nhập văn bản thô (Anh/Nhật…).
        /// Kiểm tra động theo cửa sổ focus từng phím — click ra ngoài là hết.
        /// </summary>
        static bool ShouldBypassVietnameseForPopup()
        {
            if (!IsTranslationSourceWindowForeground()) return false;
            string source = AppState.TranslateSourceLang;
            if (String.IsNullOrEmpty(source)) return false;
            if (String.Equals(source, "vi", StringComparison.OrdinalIgnoreCase)) return false;
            if (String.Equals(source, "auto", StringComparison.OrdinalIgnoreCase)) return false;
            return true;
        }

        static IntPtr MouseHookCallback(int nCode, IntPtr wParam, IntPtr lParam)
        {
            if (nCode >= 0)
            {
                var data = (MSLLHOOKSTRUCT)Marshal.PtrToStructure(lParam, typeof(MSLLHOOKSTRUCT));
                Point point = new Point(data.pt.x, data.pt.y);
                // Chỉ ẩn nút nổi khi NHẤN chuột xuống ngoài vùng nút. Không ẩn ở
                // WM_LBUTTONUP — đó chính là cú thả chuột kết thúc bôi đen, lúc
                // nút vừa hiện. Bánh xe/chuột giữa không ẩn nút.
                HighlightTriggerForm trigger = _mainForm != null && !_mainForm.IsDisposed
                    ? _mainForm.ActiveHighlightTrigger : null;
                if (trigger != null
                        && (wParam == (IntPtr)WM_LBUTTONDOWN || wParam == (IntPtr)WM_RBUTTONDOWN)
                        && !trigger.Bounds.Contains(point))
                {
                    TryHideHighlightTrigger();
                }

                if (wParam == (IntPtr)WM_LBUTTONDOWN)
                {
                    _selectionStart = point;
                    _selectionWindow = GetForegroundWindow();
                    _selectionWithCtrl = CtrlDown();
                }
                else if (wParam == (IntPtr)WM_LBUTTONUP && _highlightTranslateEnabled
                        && _selectionWithCtrl && CtrlDown() && _selectionWindow != IntPtr.Zero)
                {
                    int dx = point.X - _selectionStart.X;
                    int dy = point.Y - _selectionStart.Y;
                    IntPtr selectedWindow = _selectionWindow;
                    if (dx * dx + dy * dy >= 36 && !IsTranslationSourceWindowForeground())
                    {
                        if (_mainForm != null && !_mainForm.IsDisposed)
                            _mainForm.BeginInvoke((Action)(() => _mainForm.ShowHighlightTranslationPopup(selectedWindow, point)));
                    }
                    _selectionWindow = IntPtr.Zero;
                    _selectionWithCtrl = false;
                }
                if (_activeTrayPopup != null
                        && (wParam == (IntPtr)WM_LBUTTONDOWN || wParam == (IntPtr)WM_RBUTTONDOWN || wParam == (IntPtr)WM_MBUTTONDOWN)
                        && !_activeTrayPopup.Bounds.Contains(point))
                {
                    try { _activeTrayPopup.BeginInvoke((Action)(() => _activeTrayPopup.Close())); } catch { }
                }
            }
            return CallNextHookEx(_mouseHook, nCode, wParam, lParam);
        }

        static IntPtr HookCallback(int nCode, IntPtr wParam, IntPtr lParam)
        {
            if (nCode >= 0 && (wParam == (IntPtr)WM_KEYDOWN || wParam == (IntPtr)WM_SYSKEYDOWN))
            {
                KBDLLHOOKSTRUCT data;
                try { data = (KBDLLHOOKSTRUCT)Marshal.PtrToStructure(lParam, typeof(KBDLLHOOKSTRUCT)); }
                catch { return CallNextHookEx(_hook, nCode, wParam, lParam); }

                // Tự ẩn nút nổi [Logo] Dịch. TUYỆT ĐỐI bỏ qua phím bổ trợ: người
                // dùng đang giữ/thả Ctrl trong lúc bôi đen sinh key-repeat liên tục.
                if (!IsModifierKey(data.vkCode)
                        && _mainForm != null && !_mainForm.IsDisposed
                        && _mainForm.ActiveHighlightTrigger != null)
                {
                    TryHideHighlightTrigger();
                }

                if (_enabled && data.dwExtraInfo != SELF_TAG)
                {
                    try
                    {
                        // Tính động theo cửa sổ đang THỰC SỰ focus — không lưu cờ tĩnh.
                        bool inTranslatePopup = IsTranslationSourceWindowForeground();
                        bool bypassFunny = inTranslatePopup || AppState.SourceInputBypassFunny
                            || AppState.FunnyTestInputBypass;
                        bool funnyOn = AppState.IsFunnyMode;
                        Debug.WriteLine("[Hook] vk=" + data.vkCode + " funny=" + funnyOn
                            + " vi=" + AppState.IsVietnamese + " popup=" + inTranslatePopup
                            + " bypass=" + bypassFunny);

                        // TẦNG 1: bộ gõ tiếng Việt LUÔN chạy trên buffer sạch.
                        if (AppState.IsVietnamese && !IsTranslationTypingBypassed())
                        {
                            if (HandleVietnameseKey(data.vkCode, data.scanCode))
                                return (IntPtr)1;
                        }
                        // Chỉ khi KHÔNG bật tiếng Việt mới dùng nhánh FunnyMode thuần.
                        // (FunnyMode không bao giờ thay thế bước bỏ dấu Telex/VNI.)
                        else if (funnyOn && !bypassFunny)
                        {
                            if (HandleFunnyKey(data.vkCode, data.scanCode)) return (IntPtr)1;
                        }
                    }
                    catch
                    {
                        // A hook callback must never break the target application's
                        // input chain. Drop only our composition state on an error.
                        ResetTelexBuffer();
                    }
                }
            }

            return CallNextHookEx(_hook, nCode, wParam, lParam);
        }

        static bool HandleFunnyKey(uint vk, uint scan)
        {
            if (IsModifierVk(vk) || CtrlAltWinDown()) return false;
            char typed = KeyToChar(vk, scan);
            if (typed == '\0') return false;
            if (typed == ' ' || typed == '\r' || typed == '\n' || typed == '\t')
            {
                ResetFunnyToken();
                return false;
            }
            if (typed == 0x08)
            {
                ResetFunnyToken();
                return false;
            }
            _funnyTokenBuffer.Append(typed);
            string raw = _funnyTokenBuffer.ToString();
            bool protectedToken = _keepUrlMention && IsProtectedFunnyToken(raw);
            if (protectedToken && !_funnyTokenProtected)
            {
                _funnyTokenProtected = true;
                if (_funnyTokenVisible.Length > 0) SendBackspaces(_funnyTokenVisible.Length);
                _funnyTokenVisible = "";
            }
            if (_funnyTokenProtected || protectedToken)
            {
                string replacement = raw.Substring(_funnyTokenVisible.Length);
                if (replacement.Length > 0 && !SendUnicode(replacement)) return false;
                _funnyTokenVisible = raw;
                return true;
            }
            string transformed = CombatMap.Transform(typed);
            string output = transformed == null ? typed.ToString() : transformed;
            _funnyTokenVisible += output;
            if (output == typed.ToString()) return false;
            return SendUnicode(output);
        }

        static bool IsProtectedFunnyToken(string token)
        {
            if (token.StartsWith("@") || token.StartsWith("#")) return true;
            string lower = token.ToLowerInvariant();
            if (lower.StartsWith("http://") || lower.StartsWith("https://") || lower.StartsWith("http:") || lower.StartsWith("https:") || lower.StartsWith("www.")) return true;
            int dot = token.IndexOf('.');
            return dot > 0 && dot < token.Length - 1 && token.IndexOfAny(new[] { ' ', '\t', '\r', '\n' }) < 0;
        }

        static void ResetFunnyToken()
        {
            _funnyTokenBuffer.Length = 0;
            _funnyTokenVisible = "";
            _funnyTokenProtected = false;
        }

        // TẦNG 2: Homoglyph chỉ áp ở bước xuất. Buffer Telex/VNI (_engine) luôn
        // giữ chuỗi tiếng Việt sạch; chuỗi đã gửi ra màn hình theo dõi riêng ở
        // _lastEmitted, nên bỏ dấu Telex/VNI không bao giờ bị FunnyMode phá.
        // Bật FunnyMode → biến đổi; đang ở cửa sổ Dịch (ô Văn bản gốc) → giữ sạch.
        static string MaybeGhost(string text)
        {
            if (!AppState.IsFunnyMode) return text;
            if (IsTranslationSourceWindowForeground()) return text;
            if (AppState.SourceInputBypassFunny) return text;
            if (AppState.FunnyTestInputBypass) return text;
            return CombatMap.TransformText(text, _keepUrlMention);
        }

        /// <summary>
        /// Ô "Văn bản gốc" của Dịch nhanh phải nhập thô; nhưng chỉ bỏ bộ gõ tiếng
        /// Việt khi ngôn ngữ nguồn KHÔNG phải vi/auto.
        /// </summary>
        static bool IsTranslationTypingBypassed()
        {
            if (!IsTranslationSourceWindowForeground()) return false;
            string source = AppState.TranslateSourceLang;
            if (String.IsNullOrEmpty(source)) return false;
            if (String.Equals(source, "vi", StringComparison.OrdinalIgnoreCase)) return false;
            if (String.Equals(source, "auto", StringComparison.OrdinalIgnoreCase)) return false;
            return true;
        }

        // Returns true only when CMkey successfully replaced the original key.
        static bool HandleVietnameseKey(uint vk, uint scan)
        {
            if (CtrlAltWinDown())
            {
                ResetTelexBuffer();
                return false;
            }

            // Shift/CapsLock are allowed to affect the next KeyToChar result.
            if (IsModifierVk(vk)) return false;

            if (vk == VK_BACK)
            {
                if (_engine.IsEmpty)
                {
                    ResetTelexBuffer();
                    return false;
                }

                _engine.Backspace();
                return Reconcile(MaybeGhost(_engine.Composed));
            }

            // Navigation, function keys, whitespace and punctuation commit what is
            // already visible and must not leave a stale raw composition behind.
            if (IsFunctionalOrNavigationVk(vk))
            {
                CommitVietnameseWord();
                return false;
            }

            char typed = KeyToChar(vk, scan);
            if (typed == '\0')
            {
                ResetTelexBuffer();
                return false;
            }

            if (char.IsLetter(typed) || (_engine.vniMode && char.IsDigit(typed)))
            {
                if (_engine.vniMode && char.IsDigit(typed)
                        && (((GetKeyState((int)VK_SHIFT) & 0x8000) != 0)
                            || (vk >= 0x60 && vk <= 0x69)))
                {
                    CommitVietnameseWord();
                    return false;
                }
                _engine.Feed(typed);
                return Reconcile(MaybeGhost(_engine.Composed));
            }

            // Ký tự đơn (dấu câu, số…) cũng chỉ đổi khi FunnyMode đang Bật.
            string customReplacement = AppState.IsFunnyMode && !IsTranslationTypingBypassed()
                    && !AppState.FunnyTestInputBypass
                ? CombatMap.Transform(typed) : null;
            if (!String.IsNullOrEmpty(customReplacement) && customReplacement != typed.ToString())
            {
                ResetTelexBuffer();
                return SendUnicode(customReplacement);
            }

            // Digits and punctuation are boundaries. Commit with auto-restore first.
            CommitVietnameseWord();
            return false;
        }

        static void CommitVietnameseWord()
        {
            if (_engine.IsEmpty) { ResetTelexBuffer(); return; }
            string committed = _engine.CommitText(true);
            Reconcile(MaybeGhost(committed));
            _lastEmitted = "";
        }

        // Reconcile the exact transformed string visible in the target app.
        static bool Reconcile(string newEmitted)
        {
            int common = 0;
            int max = Math.Min(_lastEmitted.Length, newEmitted.Length);
            while (common < max && _lastEmitted[common] == newEmitted[common]) common++;

            int backspaces = _lastEmitted.Length - common;
            if (backspaces > 0 && !SendBackspaces(backspaces))
            {
                ResetTelexBuffer();
                return false;
            }

            if (newEmitted.Length > common
                    && !SendUnicode(newEmitted.Substring(common)))
            {
                ResetTelexBuffer();
                return false;
            }

            _lastEmitted = newEmitted;
            return true;
        }

        static bool SendBackspaces(int count)
        {
            if (count <= 0) return true;

            var inputs = new INPUT[count * 2];
            int j = 0;
            for (int i = 0; i < count; i++)
            {
                inputs[j++] = new INPUT
                {
                    type = INPUT_KEYBOARD,
                    ki = new KEYBDINPUT { wVk = (ushort)VK_BACK, dwFlags = 0, dwExtraInfo = SELF_TAG }
                };
                inputs[j++] = new INPUT
                {
                    type = INPUT_KEYBOARD,
                    ki = new KEYBDINPUT { wVk = (ushort)VK_BACK, dwFlags = KEYEVENTF_KEYUP, dwExtraInfo = SELF_TAG }
                };
            }
            return SendInput((uint)inputs.Length, inputs, Marshal.SizeOf(typeof(INPUT))) == inputs.Length;
        }

        // Dịch vkCode + trạng thái Shift/CapsLock/layout hiện tại → ký tự thật.
        static char KeyToChar(uint vk, uint scan)
        {
            byte[] keyboardState = new byte[256];
            if (!GetKeyboardState(keyboardState)) return '\0';

            IntPtr hkl = GetKeyboardLayout(0);
            var sb = new StringBuilder(8);
            int rc = ToUnicodeEx(vk, scan, keyboardState, sb, sb.Capacity, 0, hkl);
            // rc < 0 is a dead key; rc > 1 can contain more than one UTF-16 unit.
            if (rc == 1 && sb.Length > 0) return sb[0];
            return '\0';
        }

        static bool SendUnicode(string text)
        {
            if (String.IsNullOrEmpty(text)) return true;

            var inputs = new List<INPUT>();
            foreach (char c in text)
            {
                inputs.Add(new INPUT
                {
                    type = INPUT_KEYBOARD,
                    ki = new KEYBDINPUT { wScan = c, dwFlags = KEYEVENTF_UNICODE, dwExtraInfo = SELF_TAG }
                });
                inputs.Add(new INPUT
                {
                    type = INPUT_KEYBOARD,
                    ki = new KEYBDINPUT { wScan = c, dwFlags = KEYEVENTF_UNICODE | KEYEVENTF_KEYUP, dwExtraInfo = SELF_TAG }
                });
            }
            INPUT[] inputArray = inputs.ToArray();
            return SendInput((uint)inputArray.Length, inputArray,
                Marshal.SizeOf(typeof(INPUT))) == inputArray.Length;
        }

        [DllImport("user32.dll")]
        static extern bool DestroyIcon(IntPtr icon);

        static Icon CreateCheckedTrayIcon(Icon original)
        {
            using (var bitmap = new Bitmap(32, 32))
            {
                using (Graphics graphics = Graphics.FromImage(bitmap))
                {
                    graphics.Clear(Color.Transparent);
                    graphics.SmoothingMode = System.Drawing.Drawing2D.SmoothingMode.AntiAlias;
                    graphics.DrawIcon(original, new Rectangle(0, 0, 28, 28));
                    // Leave the lower-right corner for the badge, away from the main artwork.
                    using (var background = new SolidBrush(Color.FromArgb(112, 82, 190)))
                        graphics.FillEllipse(background, 18, 18, 13, 13);
                    using (var border = new Pen(Color.White, 1.5F))
                        graphics.DrawEllipse(border, 18, 18, 13, 13);
                    using (var check = new Pen(Color.White, 2.5F))
                    {
                        check.StartCap = check.EndCap = System.Drawing.Drawing2D.LineCap.Round;
                        check.LineJoin = System.Drawing.Drawing2D.LineJoin.Round;
                        graphics.DrawLines(check, new[] {
                            new PointF(21, 25), new PointF(24, 28), new PointF(28.5F, 22)
                        });
                    }
                }
                IntPtr handle = bitmap.GetHicon();
                try
                {
                    using (Icon borrowed = Icon.FromHandle(handle))
                        return (Icon)borrowed.Clone();
                }
                finally { DestroyIcon(handle); }
            }
        }

        static Icon CreateDisabledTrayIcon(Icon original)
        {
            using (var source = original.ToBitmap())
            using (var bitmap = new Bitmap(source.Width, source.Height))
            using (var graphics = Graphics.FromImage(bitmap))
            using (var attributes = new ImageAttributes())
            {
                var matrix = new ColorMatrix(new[]
                {
                    new[] { 0.30f, 0.30f, 0.30f, 0f, 0f },
                    new[] { 0.59f, 0.59f, 0.59f, 0f, 0f },
                    new[] { 0.11f, 0.11f, 0.11f, 0f, 0f },
                    new[] { 0f, 0f, 0f, 1f, 0f },
                    new[] { 0f, 0f, 0f, 0f, 1f }
                });
                attributes.SetColorMatrix(matrix);
                graphics.DrawImage(source,
                    new Rectangle(0, 0, bitmap.Width, bitmap.Height),
                    0, 0, source.Width, source.Height,
                    GraphicsUnit.Pixel, attributes);
                IntPtr handle = bitmap.GetHicon();
                try
                {
                    using (Icon borrowed = Icon.FromHandle(handle))
                        return (Icon)borrowed.Clone();
                }
                finally { DestroyIcon(handle); }
            }
        }

        sealed class TrayPopupForm : Form
        {
            const int DWMWA_WINDOW_CORNER_PREFERENCE = 33;
            const int DWMWCP_ROUND = 2;
            const int CORNER_RADIUS = 10;
            readonly Action _openAction;
            readonly Action _closeAction;

            [DllImport("dwmapi.dll")]
            static extern int DwmSetWindowAttribute(IntPtr hwnd, int attribute, ref int value, int valueSize);
            [DllImport("user32.dll", SetLastError = true)]
            static extern int SetWindowRgn(IntPtr hWnd, IntPtr hRgn, bool redraw);
            [DllImport("gdi32.dll")]
            static extern bool DeleteObject(IntPtr hObject);

            public TrayPopupForm(Action openAction, Action closeAction)
            {
                _openAction = openAction;
                _closeAction = closeAction;
                FormBorderStyle = FormBorderStyle.None;
                ShowInTaskbar = false;
                TopMost = true;
                StartPosition = FormStartPosition.Manual;
                BackColor = Color.White;
                Padding = new Padding(6);
                AutoScaleMode = AutoScaleMode.Dpi;
                ClientSize = new Size(178, 90);
                Deactivate += (s, e) => Close();
                Shown += (s, e) =>
                {
                    ApplyCorners();
                    // Force the popup to the foreground so the next click anywhere
                    // (including another app's tray icon) deactivates and hides it.
                    SetForegroundWindow(Handle);
                };

                var layout = new TableLayoutPanel
                {
                    Dock = DockStyle.Fill, ColumnCount = 1, RowCount = 2,
                    BackColor = Color.White, Padding = new Padding(0)
                };
                layout.RowStyles.Add(new RowStyle(SizeType.Percent, 50));
                layout.RowStyles.Add(new RowStyle(SizeType.Percent, 50));
                Controls.Add(layout);
                layout.Controls.Add(CreateButton("Mở cửa sổ", _openAction), 0, 0);
                layout.Controls.Add(CreateButton("Đóng", _closeAction), 0, 1);
            }

            Button CreateButton(string text, Action action)
            {
                var button = new Button
                {
                    Text = text, Dock = DockStyle.Fill, FlatStyle = FlatStyle.Flat,
                    BackColor = Color.White, ForeColor = Color.Black,
                    Font = new Font("Segoe UI", 10F), TextAlign = ContentAlignment.MiddleLeft,
                    Padding = new Padding(10, 0, 6, 0), Cursor = Cursors.Hand,
                    UseVisualStyleBackColor = false
                };
                button.FlatAppearance.BorderSize = 0;
                button.FlatAppearance.MouseOverBackColor = Color.FromArgb(243, 244, 246);
                button.FlatAppearance.MouseDownBackColor = Color.FromArgb(229, 231, 235);
                button.Click += (s, e) => action();
                return button;
            }

            protected override void OnHandleCreated(EventArgs e)
            {
                base.OnHandleCreated(e);
                ApplyCorners();
            }

            void ApplyCorners()
            {
                if (!IsHandleCreated) return;
                int preference = DWMWCP_ROUND;
                int result;
                try { result = DwmSetWindowAttribute(Handle, DWMWA_WINDOW_CORNER_PREFERENCE, ref preference, sizeof(int)); }
                catch (DllNotFoundException) { result = -1; }
                catch (EntryPointNotFoundException) { result = -1; }
                if (result != 0) ApplyFallbackRegion();
            }

            void ApplyFallbackRegion()
            {
                if (!IsHandleCreated || Width <= 0 || Height <= 0) return;
                using (var path = new GraphicsPath())
                using (var graphics = CreateGraphics())
                {
                    int diameter = CORNER_RADIUS * 2;
                    var bounds = new Rectangle(0, 0, Width, Height);
                    path.AddArc(bounds.Left, bounds.Top, diameter, diameter, 180, 90);
                    path.AddArc(bounds.Right - diameter, bounds.Top, diameter, diameter, 270, 90);
                    path.AddArc(bounds.Right - diameter, bounds.Bottom - diameter, diameter, diameter, 0, 90);
                    path.AddArc(bounds.Left, bounds.Bottom - diameter, diameter, diameter, 90, 90);
                    path.CloseFigure();
                    using (var region = new Region(path))
                    {
                        IntPtr hrgn = region.GetHrgn(graphics);
                        if (SetWindowRgn(Handle, hrgn, true) == 0) DeleteObject(hrgn);
                    }
                }
            }

            public static void ShowAtCursor(Action openAction, Action closeAction)
            {
                var popup = new TrayPopupForm(openAction, closeAction);
                _activeTrayPopup = popup;
                Point cursor = Cursor.Position;
                Screen screen = Screen.FromPoint(cursor);
                Rectangle area = screen.WorkingArea;
                int x = cursor.X - popup.Width + 8;
                int y = cursor.Y - popup.Height - 8;
                x = Math.Max(area.Left, Math.Min(x, area.Right - popup.Width));
                y = Math.Max(area.Top, Math.Min(y, area.Bottom - popup.Height));
                popup.Location = new Point(x, y);
                popup.FormClosed += (s, e) =>
                {
                    if (ReferenceEquals(_activeTrayPopup, popup)) _activeTrayPopup = null;
                };
                popup.Show();
            }
        }

        static Icon LoadTrayIcon()
        {
            try
            {
                Icon associated = Icon.ExtractAssociatedIcon(Application.ExecutablePath);
                if (associated != null) return associated;
            }
            catch { }

            // This is only a defensive fallback for an unbuilt/debug binary. The
            // release build embeds CMkey.ico from the Android launcher artwork.
            return (Icon)SystemIcons.Application.Clone();
        }

        static Assembly ResolveManagedAssembly(object sender, ResolveEventArgs args)
        {
            string fileName;
            try { fileName = new AssemblyName(args.Name).Name + ".dll"; }
            catch { return null; }

            string baseDir = AppDomain.CurrentDomain.BaseDirectory;
            string[] searchDirectories =
            {
                PortableRuntime.RuntimeDirectory,
                baseDir,
                Path.Combine(baseDir, "lib"),
                Path.Combine(baseDir, "third-party", "WebView2")
            };
            foreach (string directory in searchDirectories)
            {
                string path = Path.Combine(directory, fileName);
                if (File.Exists(path))
                {
                    try { return Assembly.LoadFrom(path); } catch { }
                }
            }
            return null;
        }

        static bool AcquireSingleInstance()
        {
            // Global\ là khoá chính. Nếu nó ĐÃ CÓ CHỦ thì chắc chắn đã có CMkey
            // đang chạy → đánh thức nó rồi thoát, TUYỆT ĐỐI không thử Local\
            // (trước đây fallback Local làm instance thứ 2 lọt qua).
            bool taken;
            if (TryCreateInstance(SINGLE_INSTANCE_NAME, ACTIVATE_EVENT_NAME, out taken)) return true;
            if (taken)
            {
                SignalExistingInstance();
                return false;
            }

            // Chỉ khi KHÔNG tạo được Global (thiếu quyền tạo object toàn cục)
            // mới lùi về Local\ cho phiên đăng nhập hiện tại.
            if (TryCreateInstance(SINGLE_INSTANCE_NAME_FALLBACK, ACTIVATE_EVENT_NAME_FALLBACK, out taken)) return true;

            SignalExistingInstance();
            return false;
        }

        static bool TryCreateInstance(string mutexName, string eventName, out bool alreadyExists)
        {
            alreadyExists = false;
            Mutex candidate = null;
            try
            {
                bool createdNew;
                candidate = new Mutex(true, mutexName, out createdNew);
                if (!createdNew)
                {
                    // Mutex đã tồn tại → có instance khác đang giữ.
                    candidate.Dispose();
                    alreadyExists = true;
                    return false;
                }
                _singleInstanceMutex = candidate;
                _ownsSingleInstanceMutex = true;
                _instanceMutexName = mutexName;
                _activateEventName = eventName;
                StartActivationListener(eventName);
                return true;
            }
            catch (Exception)
            {
                if (candidate != null) candidate.Dispose();
                // Không tạo được (thường do thiếu quyền với Global\) → cho phép fallback.
                alreadyExists = false;
                return false;
            }
        }

        static void SignalExistingInstance()
        {
            foreach (string eventName in new[] { ACTIVATE_EVENT_NAME, ACTIVATE_EVENT_NAME_FALLBACK })
            {
                try
                {
                    EventWaitHandle existing;
                    if (!EventWaitHandle.TryOpenExisting(eventName, out existing)) continue;
                    using (existing) existing.Set();
                    return;
                }
                catch { }
            }
        }

        static void StartActivationListener(string eventName)
        {
            try
            {
                _activateEvent = new EventWaitHandle(false, EventResetMode.AutoReset, eventName);
            }
            catch { return; }
            _activateListener = new Thread(() =>
            {
                while (true)
                {
                    try
                    {
                        if (!_activateEvent.WaitOne()) return;
                    }
                    catch { return; }
                    if (_cleanedUp) return;
                    try { OpenMainFormFromTray(); } catch { }
                }
            });
            _activateListener.IsBackground = true;
            _activateListener.Start();
        }

        static bool HasArgument(string[] args, string expected)
        {
            if (args == null) return false;
            foreach (string arg in args)
                if (String.Equals(arg, expected, StringComparison.OrdinalIgnoreCase)) return true;
            return false;
        }

        static Mode ParseStartupMode(string[] args)
        {
            if (args == null) return Mode.Off;
            foreach (string arg in args)
            {
                if (String.Equals(arg, "--mode=vietnamese", StringComparison.OrdinalIgnoreCase))
                    return Mode.Vietnamese;
                if (String.Equals(arg, "--mode=vni", StringComparison.OrdinalIgnoreCase))
                    return Mode.VietnameseVni;
                if (String.Equals(arg, "--mode=english", StringComparison.OrdinalIgnoreCase))
                    return Mode.English;
            }
            return Mode.Off;
        }
    }
}
