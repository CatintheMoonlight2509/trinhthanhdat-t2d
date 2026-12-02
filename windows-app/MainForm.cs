// MainForm.cs — WebView2 host for the CMkey PC settings window.
// The HTML/CSS UI is local and owns the visible window chrome. The native form
// keeps the global keyboard hook/tray process alive and releases WebView2 when
// the window is sent to the tray.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.ComponentModel;
using System.IO;
using System.Runtime.InteropServices;
using System.Threading.Tasks;
using System.Windows.Forms;
using System.Web.Script.Serialization;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

namespace CMkeyCombat
{
    sealed class MainForm : Form
    {
        const int WM_NCLBUTTONDOWN = 0x00A1;
        const int WM_HOTKEY = 0x0312;
        const int HOTKEY_FUNNY = 0x434D;
        const int HOTKEY_TRANSLATE = 0x434E;
        const uint MOD_ALT = 0x0001;
        const uint MOD_SHIFT = 0x0004;
        const uint VK_C = 0x43;
        const uint VK_T = 0x54;
        const int HTCAPTION = 0x0002;
        const int DWMWA_WINDOW_CORNER_PREFERENCE = 33;
        const int DWMWCP_ROUND = 2;
        const int CORNER_RADIUS = 12;
        const int WM_MOUSEWHEEL = 0x020A;
        const uint SWP_NOZORDER = 0x0004;
        const uint SWP_NOACTIVATE = 0x0010;
        const int EXPANDED_WIDTH = 520;
        const int EXPANDED_HEIGHT = 518;
        const int COMPACT_WIDTH = 390;
        const int ANIMATION_DURATION_MS = 180;

        readonly string _uiFolderPath;
        readonly string _webViewUserDataPath;
        readonly JavaScriptSerializer _serializer = new JavaScriptSerializer();
        WebView2 _webView;
        CoreWebView2Environment _environment;
        Timer _revealTimer;
        bool _uiReady;
        bool _disposingForExit;
        bool _initializing;
        TranslationService _translationService;
        FloatingTranslateForm _translationPopup;
        HighlightTriggerForm _highlightTrigger;
        IntPtr _highlightWindow;
        Point _highlightPoint;
        string _highlightText;
        bool _isCompact;
        Timer _resizeTimer;
        Stopwatch _resizeWatch;
        Rectangle _resizeFrom;
        Rectangle _resizeTo;
        readonly ModelDownloader _qwenModel = new ModelDownloader(QwenModelManager.Spec);
        readonly ModelDownloader _nllbModel = new ModelDownloader(NllbModelManager.Spec);

        [DllImport("user32.dll")]
        static extern bool ReleaseCapture();

        [DllImport("user32.dll")]
        static extern bool SetForegroundWindow(IntPtr hWnd);

        [DllImport("user32.dll", SetLastError = true)]
        static extern bool RegisterHotKey(IntPtr hWnd, int id, uint fsModifiers, uint vk);

        [DllImport("user32.dll", SetLastError = true)]
        static extern bool UnregisterHotKey(IntPtr hWnd, int id);

        [DllImport("user32.dll")]
        static extern IntPtr GetForegroundWindow();

        [DllImport("user32.dll")]
        static extern IntPtr SendMessage(IntPtr hWnd, int msg, IntPtr wParam, IntPtr lParam);

        [DllImport("user32.dll", SetLastError = true)]
        static extern bool SetWindowPos(IntPtr hWnd, IntPtr hWndInsertAfter,
            int x, int y, int cx, int cy, uint flags);

        [DllImport("dwmapi.dll")]
        static extern int DwmSetWindowAttribute(IntPtr hwnd, int attribute, ref int value, int valueSize);

        [DllImport("user32.dll", SetLastError = true)]
        static extern int SetWindowRgn(IntPtr hWnd, IntPtr hRgn, bool redraw);

        [DllImport("gdi32.dll")]
        static extern bool DeleteObject(IntPtr hObject);

        public MainForm()
        {
            Text = "CMkey v2.9.45";
            var associatedIcon = System.Drawing.Icon.ExtractAssociatedIcon(Application.ExecutablePath);
            if (associatedIcon != null)
            {
                Icon = (System.Drawing.Icon)associatedIcon.Clone();
                associatedIcon.Dispose();
            }
            StartPosition = FormStartPosition.CenterScreen;
            FormBorderStyle = FormBorderStyle.None;
            ShowInTaskbar = true;
            AutoScaleMode = AutoScaleMode.Dpi;
            ClientSize = ScaleLogical(EXPANDED_WIDTH, EXPANDED_HEIGHT);
            MinimumSize = Size.Empty;
            BackColor = Color.FromArgb(238, 242, 249);
            Opacity = 0;
            _revealTimer = new Timer { Interval = 4000 };
            _revealTimer.Tick += (s, e) => RevealUi();

            _uiFolderPath = PortableRuntime.UiDirectory;
            _webViewUserDataPath = PortableRuntime.UserDataDirectory;

            FormClosing += MainForm_FormClosing;
            Shown += MainForm_Shown;
            Program.SetHighlightTriggerHider(() => { if (InvokeRequired) BeginInvoke((Action)HideHighlightTrigger); else HideHighlightTrigger(); });
            _qwenModel.ProgressChanged += OnQwenProgress;
            _qwenModel.Failed += (msg) => OnModelDownloadFailed("Qwen2.5-0.5B", msg);
            _nllbModel.ProgressChanged += OnOfflineProgress;
            _nllbModel.Failed += (msg) => OnModelDownloadFailed("NLLB-200", msg);
        }

        void OnQwenProgress(double percent, string status, string speedText)
        {
            if (IsDisposed) return;
            if (InvokeRequired)
            {
                try { BeginInvoke((Action)(() => OnQwenProgress(percent, status, speedText))); } catch { }
                return;
            }
            ExecuteQwenProgress(percent, status, speedText);
        }

        void OnOfflineProgress(double percent, string status, string speedText)
        {
            if (IsDisposed) return;
            if (InvokeRequired)
            {
                try { BeginInvoke((Action)(() => OnOfflineProgress(percent, status, speedText))); } catch { }
                return;
            }
            ExecuteOfflineProgress(percent, status, speedText);
        }

        void OnModelDownloadFailed(string label, string message)
        {
            if (IsDisposed) return;
            if (InvokeRequired)
            {
                try { BeginInvoke((Action)(() => OnModelDownloadFailed(label, message))); } catch { }
                return;
            }
            ShowToast(label + ": " + message);
        }

        void ShowToast(string message)
        {
            ExecuteScript("if (typeof showToast === 'function') showToast(" + JsonLiteral(message) + ");");
        }

        public void CancelDownloads()
        {
            try { _qwenModel.Cancel(); } catch { }
            try { _nllbModel.Cancel(); } catch { }
        }

        Size ScaleLogical(int width, int height)
        {
            int dpi = DeviceDpi > 0 ? DeviceDpi : 96;
            return new Size((int)Math.Round(width * dpi / 96.0), (int)Math.Round(height * dpi / 96.0));
        }

        protected override CreateParams CreateParams
        {
            get
            {
                CreateParams cp = base.CreateParams;
                cp.Style |= 0x20000; // WS_MINIMIZEBOX
                return cp;
            }
        }

        bool _usingFallbackRoundedRegion;

        protected override void OnHandleCreated(EventArgs e)
        {
            base.OnHandleCreated(e);
            ApplyWindowCorners();
            RegisterFixedHotKeys();
        }

        protected override void OnHandleDestroyed(EventArgs e)
        {
            UnregisterFixedHotKeys();
            base.OnHandleDestroyed(e);
        }

        void RegisterFixedHotKeys()
        {
            RegisterHotKey(Handle, HOTKEY_FUNNY, MOD_ALT | MOD_SHIFT, VK_C);
            RegisterHotKey(Handle, HOTKEY_TRANSLATE, MOD_ALT | MOD_SHIFT, VK_T);
        }

        void UnregisterFixedHotKeys()
        {
            if (IsHandleCreated)
            {
                UnregisterHotKey(Handle, HOTKEY_FUNNY);
                UnregisterHotKey(Handle, HOTKEY_TRANSLATE);
            }
        }

        protected override void WndProc(ref Message m)
        {
            if (m.Msg == WM_HOTKEY)
            {
                int id = m.WParam.ToInt32();
                if (id == HOTKEY_FUNNY)
                {
                    Program.ToggleFunnyModeFromHotkey();
                    RefreshMode();
                    return;
                }
                if (id == HOTKEY_TRANSLATE)
                {
                    Program.ToggleTranslationPopupFromHotkey();
                    return;
                }
            }
            base.WndProc(ref m);
        }

        protected override void OnResize(EventArgs e)
        {
            base.OnResize(e);
            if (_usingFallbackRoundedRegion) ApplyFallbackRoundedRegion();
        }

        void ApplyWindowCorners()
        {
            if (!IsHandleCreated) return;

            int preference = DWMWCP_ROUND;
            int result;
            try
            {
                result = DwmSetWindowAttribute(Handle,
                    DWMWA_WINDOW_CORNER_PREFERENCE, ref preference, sizeof(int));
            }
            catch (DllNotFoundException) { result = -1; }
            catch (EntryPointNotFoundException) { result = -1; }

            _usingFallbackRoundedRegion = result != 0;
            if (_usingFallbackRoundedRegion) ApplyFallbackRoundedRegion();
        }

        void ApplyFallbackRoundedRegion()
        {
            if (!IsHandleCreated || Width <= 0 || Height <= 0) return;

            using (var path = new GraphicsPath())
            {
                int diameter = CORNER_RADIUS * 2;
                Rectangle bounds = new Rectangle(0, 0, Width, Height);
                path.AddArc(bounds.Left, bounds.Top, diameter, diameter, 180, 90);
                path.AddArc(bounds.Right - diameter, bounds.Top, diameter, diameter, 270, 90);
                path.AddArc(bounds.Right - diameter, bounds.Bottom - diameter,
                    diameter, diameter, 0, 90);
                path.AddArc(bounds.Left, bounds.Bottom - diameter, diameter, diameter, 90, 90);
                path.CloseFigure();

                using (var region = new Region(path))
                using (Graphics graphics = CreateGraphics())
                {
                    IntPtr hrgn = region.GetHrgn(graphics);
                    if (SetWindowRgn(Handle, hrgn, true) == 0)
                        DeleteObject(hrgn);
                }
            }
        }

        async void MainForm_Shown(object sender, EventArgs e)
        {
            Shown -= MainForm_Shown;
            _revealTimer.Start();
            await EnsureWebViewAsync();
        }

        void RevealUi()
        {
            if (_uiReady) return;
            _uiReady = true;
            _revealTimer.Stop();
            Opacity = 1;
        }

        async Task EnsureWebViewAsync()
        {
            if (_webView != null || _initializing || _disposingForExit) return;
            _initializing = true;

            try
            {
                Directory.CreateDirectory(_webViewUserDataPath);
                _environment = await CoreWebView2Environment.CreateAsync(null, _webViewUserDataPath);

                var view = new WebView2
                {
                    Dock = DockStyle.Fill,
                    CreationProperties = null,
                    TabStop = false
                };
                _webView = view;
                Controls.Add(view);
                view.BringToFront();

                await view.EnsureCoreWebView2Async(_environment);
                view.CoreWebView2.Settings.AreDefaultContextMenusEnabled = false;
                view.CoreWebView2.Settings.AreDevToolsEnabled = false;
                view.BackColor = Color.FromArgb(246, 247, 251);
                view.CoreWebView2.SetVirtualHostNameToFolderMapping(
                    PortableRuntime.HOST_NAME, _uiFolderPath,
                    CoreWebView2HostResourceAccessKind.Allow);
                view.CoreWebView2.WebMessageReceived += WebView_WebMessageReceived;
                view.CoreWebView2.NavigationCompleted += WebView_NavigationCompleted;
                view.CoreWebView2.Navigate("https://" + PortableRuntime.HOST_NAME + "/cmkey.html");
            }
            catch (Exception ex)
            {
                RevealUi();
                PortableRuntime.LogStartupError("MainForm.EnsureWebViewAsync", ex);
                DisposeWebView();
                MessageBox.Show(this,
                    "CMkey không thể khởi tạo WebView2 hoặc nạp giao diện.\r\n\r\n"
                    + ex.ToString(),
                    "CMkey", MessageBoxButtons.OK, MessageBoxIcon.Warning);
            }
            finally
            {
                _initializing = false;
            }
        }

        void WebView_NavigationCompleted(object sender, CoreWebView2NavigationCompletedEventArgs e)
        {
            if (!e.IsSuccess || _webView == null || _webView.CoreWebView2 == null) return;
            RevealUi();
            RefreshMode();
        }

        void WebView_WebMessageReceived(object sender, CoreWebView2WebMessageReceivedEventArgs e)
        {
            try
            {
                var message = _serializer.DeserializeObject(e.WebMessageAsJson) as Dictionary<string, object>;
                if (message == null || !message.ContainsKey("type")) return;

                string type = message["type"] as string;
                var payload = message.ContainsKey("payload")
                    ? message["payload"] as Dictionary<string, object>
                    : null;
                var state = GetState(payload);

                switch (type)
                {
                    case "settingsUpdated":
                    case "keepUrlChanged":
                    case "typingLanguageChanged":
                    case "translateLanguageChanged":
                    case "translateUiModeChanged":
                    case "translateEngineChanged":
                    case "highlightTranslateChanged":
                    case "highlightModeChanged":
                        Program.ApplyUiSettings(state, type);
                        break;
                    // Kiểu gõ Telex/VNI: gán thẳng engine + xoá buffer + lưu ngay.
                    case "inputMethodChanged":
                        string method = GetString(state, "inputMethod");
                        if (String.IsNullOrEmpty(method)) method = GetString(state, "method");
                        Program.SetInputMethod(method);
                        break;
                    // Công tắc FunnyMode trong cửa sổ đi đúng 1 đường SetFunnyMode.
                    case "funnyModeChanged":
                        Program.SetFunnyMode(GetBool(state, "isFunnyMode"));
                        break;
                    case "funnyTestInputFocusChanged":
                        Program.SetFunnyTestInputBypass(GetBool(payload, "focused"));
                        break;
                    case "windowMinimizeToTaskbar": MinimizeToTaskbar(); break;
                    // Không gọi Close()/Application.Exit() ngay trong COM callback.
                    case "windowCloseApp":
                        BeginInvoke(new Action(Program.ExitApplicationCleanly));
                        break;
                    // Nút chân "Thu xuống khay hệ thống": CHỈ ẩn cửa sổ. Tuyệt đối
                    // không đụng tới FunnyMode / trạng thái gõ / settings.json.
                    case "hideToSystemTray":
                        HideToTray();
                        break;
                    case "windowResizeRequest": ApplyRequestedDpiSize(payload); break;
                    // Trì hoãn ra khỏi COM callback của WebView2 rồi mới kéo cửa sổ.
                    case "windowDrag":
                        BeginInvoke(new Action(BeginWindowMove));
                        break;
                    case "windowResize": ApplyRequestedSize(payload); break;
                    case "toggleTranslatePopup": ShowTranslationPopup(payload); break;
                    case "openExternalLink": OpenExternalLink(GetString(payload, "key")); break;
                    // Qwen offline (Offline 2)
                    case "qwenModelDownloadStart": _qwenModel.StartDownload(); break;
                    case "qwenModelDownloadCancel": _qwenModel.Cancel(); break;
                    case "qwenModelDelete": _qwenModel.Delete(); break;
                    // NLLB offline (Offline 1): cùng bộ tải chuẩn.
                    case "offlineModelDownloadStart": _nllbModel.StartDownload(); break;
                    case "offlineModelDownloadCancel": _nllbModel.Cancel(); break;
                    case "offlineModelDelete": _nllbModel.Delete(); break;
                    case "uiReady": RevealUi(); RefreshMode(); PushModelStates(); break;
                }
            }
            catch { }
        }

        static Dictionary<string, object> GetState(Dictionary<string, object> payload)
        {
            if (payload == null) return null;
            foreach (var entry in payload)
            {
                if (String.Equals(entry.Key, "state", StringComparison.OrdinalIgnoreCase))
                    return entry.Value as Dictionary<string, object> ?? payload;
            }
            return payload;
        }

        static string GetString(Dictionary<string, object> payload, string key)
        {
            if (payload == null) return "";
            object value;
            if (payload.TryGetValue(key, out value)) return value as string ?? "";
            foreach (var entry in payload)
                if (String.Equals(entry.Key, key, StringComparison.OrdinalIgnoreCase)) return entry.Value as string ?? "";
            return "";
        }

        static bool GetBool(Dictionary<string, object> payload, string key)
        {
            if (payload == null) return false;
            object value;
            if (payload.TryGetValue(key, out value)) return value is bool && (bool)value;
            foreach (var entry in payload)
                if (String.Equals(entry.Key, key, StringComparison.OrdinalIgnoreCase)) return entry.Value is bool && (bool)entry.Value;
            return false;
        }

        void BeginWindowMove()
        {
            if (InvokeRequired)
            {
                BeginInvoke((Action)BeginWindowMove);
                return;
            }
            ReleaseCapture();
            SendMessage(Handle, WM_NCLBUTTONDOWN, (IntPtr)HTCAPTION, IntPtr.Zero);
        }

        void MinimizeToTaskbar()
        {
            if (InvokeRequired)
            {
                BeginInvoke((Action)MinimizeToTaskbar);
                return;
            }
            ShowInTaskbar = true;
            WindowState = FormWindowState.Minimized;
        }

        void CloseAppNormally()
        {
            if (InvokeRequired)
            {
                BeginInvoke((Action)CloseAppNormally);
                return;
            }
            Program.RequestExit();
        }

        // windowResizeRequest { width, height, isCompact } — animate 180ms around
        // the current window centre so Thu gọn ↔ Mở rộng does not jump.
        void ApplyRequestedDpiSize(Dictionary<string, object> payload)
        {
            if (payload == null) return;
            int width = GetInt(payload, "width", EXPANDED_WIDTH);
            int height = GetInt(payload, "height", EXPANDED_HEIGHT);
            bool isCompact = GetBool(payload, "isCompact");
            if (InvokeRequired)
            {
                BeginInvoke((Action)(() => ApplyRequestedDpiSize(payload)));
                return;
            }

            int dpi = DeviceDpi > 0 ? DeviceDpi : 96;
            int targetWidth = (int)Math.Round(width * dpi / 96.0);
            int targetHeight = (int)Math.Round(height * dpi / 96.0);
            _isCompact = isCompact;
            MinimumSize = Size.Empty;
            AnimateToSize(targetWidth, targetHeight, isCompact);
        }

        void AnimateToSize(int targetWidth, int targetHeight, bool isCompact)
        {
            if (!IsHandleCreated) return;

            targetWidth = Math.Max(1, targetWidth);
            targetHeight = Math.Max(1, targetHeight);

            // Work in outer-window coordinates so the frame lands exactly where
            // SetWindowPos puts it; ClientSize differences are irrelevant here.
            Rectangle current = new Rectangle(Left, Top, Width, Height);
            Size outerTarget = new Size(
                targetWidth + (Width - ClientSize.Width),
                targetHeight + (Height - ClientSize.Height));

            double centerX = current.Left + current.Width / 2.0;
            double centerY = current.Top + current.Height / 2.0;
            Rectangle area = Screen.FromControl(this).WorkingArea;
            int x = (int)Math.Round(centerX - outerTarget.Width / 2.0);
            int y = (int)Math.Round(centerY - outerTarget.Height / 2.0);
            x = Math.Max(area.Left, Math.Min(x, area.Right - outerTarget.Width));
            y = Math.Max(area.Top, Math.Min(y, area.Bottom - outerTarget.Height));

            Rectangle target = new Rectangle(x, y, outerTarget.Width, outerTarget.Height);
            if (current == target)
            {
                ApplySizeImmediately(target);
                return;
            }

            StopResizeAnimation();
            _resizeFrom = current;
            _resizeTo = target;
            _resizeWatch = Stopwatch.StartNew();
            _resizeTimer = new Timer { Interval = 15 };
            _resizeTimer.Tick += (s, e) => StepResizeAnimation();
            _resizeTimer.Start();
            StepResizeAnimation();
        }

        static double EaseOutCubic(double t)
        {
            double inv = 1.0 - t;
            return 1.0 - inv * inv * inv;
        }

        void StepResizeAnimation()
        {
            if (_resizeTimer == null || _resizeWatch == null || _resizeWatch.IsRunning == false)
            {
                StopResizeAnimation();
                return;
            }
            double progress = _resizeWatch.ElapsedMilliseconds / (double)ANIMATION_DURATION_MS;
            if (progress >= 1.0) progress = 1.0;
            double eased = EaseOutCubic(progress);

            Rectangle from = _resizeFrom;
            Rectangle to = _resizeTo;
            int x = (int)Math.Round(from.X + (to.X - from.X) * eased);
            int y = (int)Math.Round(from.Y + (to.Y - from.Y) * eased);
            int w = (int)Math.Round(from.Width + (to.Width - from.Width) * eased);
            int h = (int)Math.Round(from.Height + (to.Height - from.Height) * eased);

            SetWindowPos(Handle, IntPtr.Zero, x, y, Math.Max(1, w), Math.Max(1, h),
                SWP_NOZORDER | SWP_NOACTIVATE);

            if (progress >= 1.0)
            {
                ApplySizeImmediately(to);
                StopResizeAnimation();
            }
        }

        void ApplySizeImmediately(Rectangle target)
        {
            SetWindowPos(Handle, IntPtr.Zero, target.X, target.Y, target.Width, target.Height,
                SWP_NOZORDER | SWP_NOACTIVATE);
        }

        void StopResizeAnimation()
        {
            if (_resizeTimer != null)
            {
                _resizeTimer.Stop();
                _resizeTimer.Dispose();
                _resizeTimer = null;
            }
            if (_resizeWatch != null)
            {
                _resizeWatch.Stop();
                _resizeWatch = null;
            }
        }

        static double GetDouble(Dictionary<string, object> payload, string key, double fallback)
        {
            if (payload == null || !payload.ContainsKey(key)) return fallback;
            try { return Convert.ToDouble(payload[key], System.Globalization.CultureInfo.InvariantCulture); }
            catch { return fallback; }
        }

        void ApplyRequestedSize(Dictionary<string, object> payload)
        {
            if (payload == null) return;
            int width = GetInt(payload, "width", ClientSize.Width);
            int height = GetInt(payload, "height", ClientSize.Height);
            if (InvokeRequired)
            {
                BeginInvoke((Action)(() => ApplyRequestedSize(payload)));
                return;
            }
            width = Math.Max(1, Math.Min(1200, width));
            height = Math.Max(1, Math.Min(1200, height));
            MinimumSize = Size.Empty;
            AnimateToSize(width, height, _isCompact);
        }

        static int GetInt(Dictionary<string, object> payload, string key, int fallback)
        {
            if (payload == null || !payload.ContainsKey(key)) return fallback;
            try { return Convert.ToInt32(payload[key]); } catch { return fallback; }
        }

        public void ShowTranslationPopupFromHotkey()
        {
            if (InvokeRequired)
            {
                BeginInvoke((Action)ShowTranslationPopupFromHotkey);
                return;
            }
            ShowTranslationPopup(null);
        }

        public void ShowHighlightTranslationPopup(IntPtr selectedWindow, Point releasePoint)
        {
            if (InvokeRequired)
            {
                BeginInvoke((Action)(() => ShowHighlightTranslationPopup(selectedWindow, releasePoint)));
                return;
            }
            string selectedText = TryReadSelectedText(selectedWindow);
            if (String.IsNullOrWhiteSpace(selectedText) || selectedText.Trim().Length < 2) return;
            _highlightWindow = selectedWindow;
            _highlightPoint = releasePoint;
            _highlightText = selectedText;
            if (String.Equals(Program.HighlightMode, "instant", StringComparison.OrdinalIgnoreCase))
            {
                ShowTranslationPopup(new Dictionary<string, object>
                {
                    { "sourceLang", Program.TranslationSourceLanguage },
                    { "targetLang", Program.TranslationTargetLanguage },
                    { "initialText", selectedText }
                });
                return;
            }
            HideHighlightTrigger();
            string label = HighlightLabel(Program.UiLanguage);
            string logo = Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "ui", "cmkey_logo.png");
            _highlightTrigger = new HighlightTriggerForm(label, Program.BrandHex, Program.IsDark, logo);
            _highlightTrigger.TriggerClicked += (s, e) =>
            {
                string text = _highlightText;
                HideHighlightTrigger();
                ShowTranslationPopup(new Dictionary<string, object>
                {
                    { "sourceLang", Program.TranslationSourceLanguage },
                    { "targetLang", Program.TranslationTargetLanguage },
                    { "initialText", text },
                    { "focusSource", false }
                });
            };
            Screen screen = Screen.FromPoint(releasePoint);
            Rectangle area = screen.WorkingArea;
            _highlightTrigger.Location = new Point(
                Math.Max(area.Left, Math.Min(releasePoint.X - _highlightTrigger.Width / 2, area.Right - _highlightTrigger.Width)),
                Math.Max(area.Top, Math.Min(releasePoint.Y - _highlightTrigger.Height - 8, area.Bottom - _highlightTrigger.Height)));
            Program.MarkHighlightTriggerShown();
            ShowTriggerNoActivate(_highlightTrigger);
        }

        const int SW_SHOWNOACTIVATE = 4;
        const uint TRIGGER_SWP_NOACTIVATE = 0x0010;
        const uint TRIGGER_SWP_SHOWWINDOW = 0x0040;
        static readonly IntPtr HWND_TOPMOST = new IntPtr(-1);

        [DllImport("user32.dll")]
        static extern bool ShowWindow(IntPtr hWnd, int nCmdShow);

        void ShowTriggerNoActivate(HighlightTriggerForm trigger)
        {
            try
            {
                if (trigger == null || trigger.IsDisposed) return;
                // Show() tạo handle (ShowWithoutActivation => không cướp focus),
                // sau đó ép hiển thị topmost không kích hoạt để chắc chắn nổi lên.
                trigger.Show();
                ShowWindow(trigger.Handle, SW_SHOWNOACTIVATE);
                SetWindowPos(trigger.Handle, HWND_TOPMOST,
                    trigger.Left, trigger.Top, trigger.Width, trigger.Height,
                    TRIGGER_SWP_NOACTIVATE | TRIGGER_SWP_SHOWWINDOW);
                trigger.Invalidate();
                trigger.Update();
            }
            catch (Exception ex) { Debug.WriteLine("[Trigger] ShowTriggerNoActivate: " + ex); }
        }

        static string HighlightLabel(string uiLang)
        {
            switch (uiLang)
            {
                case "en": return "Translate";
                case "fr": return "Traduire";
                case "de": return "Übersetzen";
                case "es": return "Traducir";
                case "ja": return "翻訳";
                case "ko": return "번역";
                case "zh": return "翻译";
                case "ru": return "Перевести";
                default: return "Dịch";
            }
        }

        public void ShowHighlightTranslationPopup(IntPtr selectedWindow)
        {
            ShowHighlightTranslationPopup(selectedWindow, Cursor.Position);
        }

        public HighlightTriggerForm ActiveHighlightTrigger { get { return _highlightTrigger; } }

        void HideHighlightTrigger()
        {
            if (_highlightTrigger == null) return;
            try { _highlightTrigger.Close(); } catch { }
            _highlightTrigger = null;
        }

        static string TryReadSelectedText(IntPtr targetWindow)
        {
            string oldClipboard = null;
            try
            {
                if (!Clipboard.ContainsText()) oldClipboard = null;
                else oldClipboard = Clipboard.GetText();
            }
            catch { }
            try
            {
                if (targetWindow != IntPtr.Zero) SetForegroundWindow(targetWindow);
                SendKeys.SendWait("^c");
                string selected = Clipboard.ContainsText() ? Clipboard.GetText() : "";
                if (oldClipboard != null) Clipboard.SetText(oldClipboard);
                return selected;
            }
            catch { return ""; }
        }

        void ShowTranslationPopup(Dictionary<string, object> payload)
        {
            if (InvokeRequired)
            {
                BeginInvoke((Action)(() => ShowTranslationPopup(payload)));
                return;
            }

            string initialText = GetString(payload, "initialText");
            bool hasInitialText = !String.IsNullOrEmpty(initialText);
            bool focusSource = hasInitialText;
            if (payload != null && (payload.ContainsKey("focusSource") || HasKeyIgnoreCase(payload, "focusSource")))
                focusSource = GetBool(payload, "focusSource");

            // Toggle 2 chiều: phím tắt/mở từ nơi khác khi cửa sổ đang hiện thì ẩn.
            if (_translationPopup != null && !_translationPopup.IsDisposed)
            {
                if (!hasInitialText && _translationPopup.Visible
                        && _translationPopup.WindowState != FormWindowState.Minimized)
                {
                    _translationPopup.HidePopup();
                    return;
                }
                _translationPopup.ShowPopup(initialText, focusSource);
                return;
            }

            if (_translationService == null) _translationService = new TranslationService();
            IntPtr previousWindow = GetForegroundWindow();
            string source = GetString(payload, "sourceLang");
            string target = GetString(payload, "targetLang");
            if (String.IsNullOrEmpty(source)) source = Program.TranslationSourceLanguage;
            if (String.IsNullOrEmpty(target)) target = Program.TranslationTargetLanguage;
            _translationPopup = new FloatingTranslateForm(_translationService, previousWindow, source, target,
                initialText, Program.ApplyFunnyModeToTranslation);
            _translationPopup.FormClosed += (s, e) =>
            {
                if (ReferenceEquals(_translationPopup, s)) _translationPopup = null;
            };
            Program.RegisterTranslationPopup(_translationPopup);
            _translationPopup.ShowPopup(initialText, focusSource);
        }

        static bool HasKeyIgnoreCase(Dictionary<string, object> payload, string key)
        {
            foreach (var entry in payload)
                if (String.Equals(entry.Key, key, StringComparison.OrdinalIgnoreCase)) return true;
            return false;
        }

        static void OpenExternalLink(string target)
        {
            string url;
            switch (target)
            {
                case "terms": url = "https://catinthemoonlight2509.github.io/cmkey-policy/terms.html"; break;
                case "privacy": url = "https://catinthemoonlight2509.github.io/cmkey-policy/privacy.html"; break;
                case "android": url = "https://github.com/openboard-team/openboard/releases"; break;
                default: return;
            }
            try { Process.Start(new ProcessStartInfo(url) { UseShellExecute = true }); } catch { }
        }

        void ExecuteOfflineProgress(double percent, string status, string speedText)
        {
            string script = "window.CMkeyBridge && window.CMkeyBridge.setOfflineDownloadProgress("
                + percent.ToString("0.0", System.Globalization.CultureInfo.InvariantCulture)
                + "," + JsonLiteral(status) + "," + JsonLiteral(speedText ?? "") + ");";
            ExecuteScript(script);
        }

        void ExecuteQwenProgress(double percent, string status, string speedText)
        {
            string script = "window.CMkeyBridge && window.CMkeyBridge.setQwenDownloadProgress("
                + percent.ToString("0.0", System.Globalization.CultureInfo.InvariantCulture)
                + "," + JsonLiteral(status) + "," + JsonLiteral(speedText ?? "") + ");";
            ExecuteScript(script);
        }

        static string JsonLiteral(string value)
        {
            return "\"" + (value ?? "").Replace("\\", "\\\\").Replace("\"", "\\\"").Replace("\n", " ").Replace("\r", "") + "\"";
        }

        void PushModelStates()
        {
            _qwenModel.ReportCurrentState();
            _nllbModel.ReportCurrentState();
        }

        void ExecuteScript(string script)
        {
            if (_webView == null || _webView.CoreWebView2 == null) return;
            try { _webView.CoreWebView2.ExecuteScriptAsync(script); } catch (InvalidOperationException) { }
        }

        public void RefreshMode()
        {
            if (_webView == null || _webView.CoreWebView2 == null) return;
            string mode = Program.CurrentMode == Program.Mode.English ? "English"
                : Program.CurrentMode == Program.Mode.VietnameseVni ? "VietnameseVni"
                : Program.CurrentMode == Program.Mode.Vietnamese ? "Vietnamese" : "Off";
            var state = new Dictionary<string, object>
            {
                { "isVietnamese", Program.IsVietnamese },
                // Luôn gửi đúng kiểu gõ đã lưu (Telex/VNI) — KHÔNG suy ra từ mode
                // hiện tại, vì mode có thể là Off/English và sẽ ghi đè VNI thành Telex.
                { "inputMethod", Program.InputMethod },
                { "isFunnyMode", Program.IsFunnyMode },
                { "keepUrlMention", Program.KeepUrlMention },
                { "uiLang", Program.UiLanguage },
                { "brandHex", Program.BrandHex },
                { "isDark", Program.IsDark },
                { "sourceLang", Program.TranslationSourceLanguage },
                { "targetLang", Program.TranslationTargetLanguage },
                { "translateEngine", Program.TranslationEngine },
                { "translateTone", Program.TranslationTone },
                { "translateUiMode", Program.TranslationUiMode },
                { "highlightTranslateEnabled", Program.HighlightTranslateEnabled },
                { "highlightMode", Program.HighlightMode },
                { "funnyTransformMap", Program.FunnyTransformMap }
            };
            string json = _serializer.Serialize(state);
            string script = "window.CMkeyBridge && window.CMkeyBridge.applyNativeState(" + json + ");";
            ExecuteScript(script);
        }

        public async void ShowFromTray()
        {
            if (_disposingForExit) return;
            if (IsDisposed) return;
            ShowInTaskbar = true;
            Show();
            WindowState = FormWindowState.Normal;
            Activate();
            await EnsureWebViewAsync();
            // Cửa sổ có thể đã ẩn trong lúc FunnyMode bị đổi từ khay: đẩy lại
            // trạng thái chuẩn (C# là nguồn chân lý) để UI không hiển thị sai.
            RefreshMode();
        }

        public void HideToTray()
        {
            if (IsDisposed) return;
            // CHỈ ẩn cửa sổ xuống khay — không đổi FunnyMode, không đổi trạng thái
            // gõ, không ghi settings.json, không dispose WebView.
            Hide();
            ShowInTaskbar = false;
            Program.EnsureTrayVisible();
        }

        void MainForm_FormClosing(object sender, FormClosingEventArgs e)
        {
            // Đang thoát tập trung hoặc Windows gọi Application.Exit: KHÔNG hủy đóng.
            if (Program.AppState.IsExiting || e.CloseReason == CloseReason.ApplicationExitCall)
            {
                DisposeWebView();
                return;
            }
            if (e.CloseReason == CloseReason.UserClosing)
            {
                // Alt+F4 / nút đóng hệ thống: ẩn xuống khay, không thoát.
                e.Cancel = true;
                HideToTray();
                return;
            }
            DisposeWebView();
        }

        public void DisposeWebView()
        {
            HideHighlightTrigger();
            if (_translationPopup != null && !_translationPopup.IsDisposed) _translationPopup.DisposeForExit();
            if (_translationService != null) { _translationService.Dispose(); _translationService = null; }
            if (_webView == null) return;
            try
            {
                if (_webView.CoreWebView2 != null)
                    _webView.CoreWebView2.WebMessageReceived -= WebView_WebMessageReceived;
                _webView.Dispose();
            }
            catch { }
            finally
            {
                _webView = null;
            }
        }

        public void DisposeForExit()
        {
            _disposingForExit = true;
            try { CancelDownloads(); } catch { }
            DisposeWebView();
            try { _qwenModel.Dispose(); } catch { }
            try { _nllbModel.Dispose(); } catch { }
            Close();
        }
    }
}
