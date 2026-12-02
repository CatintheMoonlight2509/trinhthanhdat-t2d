// FloatingTranslateForm.cs — WebView2 host for the CMkey "Dịch nhanh" window.
// The HTML owns the chrome; this form supplies window controls, remembers the
// last position, and bridges translation/clipboard/history to native code.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO;
using System.Runtime.InteropServices;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;
using System.Windows.Automation;
using System.Web.Script.Serialization;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

namespace CMkeyCombat
{
    sealed class FloatingTranslateForm : Form
    {
        const int WM_NCLBUTTONDOWN = 0x00A1;
        const int HTCAPTION = 0x0002;
        const int DWMWA_WINDOW_CORNER_PREFERENCE = 33;
        const int DWMWCP_ROUND = 2;
        const int CORNER_RADIUS = 12;
        const int WS_MINIMIZEBOX = 0x00020000;
        const int WS_MAXIMIZEBOX = 0x00010000;
        const int DEFAULT_WIDTH = 500;
        const int DEFAULT_HEIGHT = 440;
        const int MAXIMIZED_WIDTH = 860;
        const int MAXIMIZED_HEIGHT = 540;

        readonly string _uiFolderPath;
        readonly string _webViewUserDataPath;
        readonly JavaScriptSerializer _serializer = new JavaScriptSerializer();
        readonly TranslationService _translationService;
        readonly IntPtr _previousWindow;
        string _sourceLanguage;
        string _targetLanguage;
        readonly string _initialText;
        string _pendingSourceText;
        bool _pendingFocusSource;
        bool _sourceInputBypassFunny;
        string _translationTone = "formal";
        WebView2 _webView;
        CoreWebView2Environment _environment;
        System.Windows.Forms.Timer _revealTimer;
        bool _uiReady;
        bool _initializing;
        bool _closingForExit;
        bool _isMaximized;
        bool _usingFallbackRoundedRegion;
        bool _restoringPosition;
        int _requestSequence;
        CancellationTokenSource _translationCancellation;

        [DllImport("user32.dll")]
        static extern bool ReleaseCapture();
        [DllImport("user32.dll")]
        static extern bool SetForegroundWindow(IntPtr hWnd);
        [DllImport("user32.dll")]
        static extern IntPtr GetForegroundWindow();
        [DllImport("user32.dll")]
        static extern IntPtr SendMessage(IntPtr hWnd, int msg, IntPtr wParam, IntPtr lParam);
        [DllImport("dwmapi.dll")]
        static extern int DwmSetWindowAttribute(IntPtr hwnd, int attribute, ref int value, int valueSize);
        [DllImport("user32.dll", SetLastError = true)]
        static extern int SetWindowRgn(IntPtr hWnd, IntPtr hRgn, bool redraw);
        [DllImport("gdi32.dll")]
        static extern bool DeleteObject(IntPtr hObject);

        public FloatingTranslateForm(TranslationService service, IntPtr previousWindow,
            string sourceLanguage, string targetLanguage, string initialText, bool applyFunnyMode)
        {
            _translationService = service;
            _previousWindow = previousWindow;
            _sourceLanguage = String.IsNullOrEmpty(sourceLanguage) ? "auto" : sourceLanguage;
            _targetLanguage = String.IsNullOrEmpty(targetLanguage) ? "en" : targetLanguage;
            _initialText = initialText ?? String.Empty;
            _translationTone = Program.TranslationTone;
            _uiFolderPath = PortableRuntime.UiDirectory;
            _webViewUserDataPath = PortableRuntime.UserDataDirectory;

            Text = "CMkey — Dịch nhanh";
            var associatedIcon = Icon.ExtractAssociatedIcon(Application.ExecutablePath);
            if (associatedIcon != null)
            {
                Icon = (Icon)associatedIcon.Clone();
                associatedIcon.Dispose();
            }
            FormBorderStyle = FormBorderStyle.None;
            ShowInTaskbar = false;
            TopMost = true;
            StartPosition = FormStartPosition.Manual;
            AutoScaleMode = AutoScaleMode.Dpi;
            ClientSize = ScaleSize(new Size(DEFAULT_WIDTH, DEFAULT_HEIGHT));
            MinimumSize = Size.Empty;
            BackColor = Color.FromArgb(246, 247, 251);
            Opacity = 0;
            _revealTimer = new System.Windows.Forms.Timer { Interval = 4000 };
            _revealTimer.Tick += (s, e) => RevealUi();
            FormClosing += FloatingTranslateForm_FormClosing;
            Shown += FloatingTranslateForm_Shown;
            Load += (s, e) => RestoreSavedPosition();
            Deactivate += (s, e) => Program.SetTranslationInputBypassFunny(false);
        }

        Size ScaleSize(Size size)
        {
            int dpi = DeviceDpi > 0 ? DeviceDpi : 96;
            return new Size((int)Math.Round(size.Width * dpi / 96.0),
                (int)Math.Round(size.Height * dpi / 96.0));
        }

        protected override CreateParams CreateParams
        {
            get
            {
                CreateParams cp = base.CreateParams;
                cp.Style |= WS_MINIMIZEBOX | WS_MAXIMIZEBOX;
                return cp;
            }
        }

        protected override void OnHandleCreated(EventArgs e)
        {
            base.OnHandleCreated(e);
            ApplyWindowCorners();
        }

        protected override void OnResize(EventArgs e)
        {
            base.OnResize(e);
            if (_usingFallbackRoundedRegion) ApplyFallbackRoundedRegion();
        }

        // KHÔNG lưu settings.json mỗi lần Move (gây giật + I/O liên tục).
        // Vị trí chỉ lưu 1 lần khi kết thúc kéo/resize.
        protected override void OnResizeEnd(EventArgs e)
        {
            base.OnResizeEnd(e);
            PersistPosition();
        }

        // KHÔNG override WndProc để bắt WM_NCLBUTTONDOWN/HTCAPTION: BeginWindowMove
        // gửi chính message đó, nên bắt lại sẽ đệ quy vô hạn → crash (stack overflow).

        async void FloatingTranslateForm_Shown(object sender, EventArgs e)
        {
            Shown -= FloatingTranslateForm_Shown;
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
            if (_webView != null || _initializing || _closingForExit) return;
            _initializing = true;
            try
            {
                Directory.CreateDirectory(_webViewUserDataPath);
                _environment = await CoreWebView2Environment.CreateAsync(null, _webViewUserDataPath);
                var view = new WebView2 { Dock = DockStyle.Fill, CreationProperties = null, TabStop = false };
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
                view.CoreWebView2.Navigate("https://" + PortableRuntime.HOST_NAME
                    + "/cmkey_translate_popup.html");
            }
            catch (Exception ex)
            {
                RevealUi();
                PortableRuntime.LogStartupError("FloatingTranslateForm.EnsureWebViewAsync", ex);
                DisposeWebView();
                MessageBox.Show(this,
                    "CMkey không thể khởi tạo WebView2 hoặc nạp giao diện Dịch thuật.\r\n\r\n"
                    + ex.ToString(),
                    "CMkey", MessageBoxButtons.OK, MessageBoxIcon.Warning);
            }
            finally { _initializing = false; }
        }

        void WebView_NavigationCompleted(object sender, CoreWebView2NavigationCompletedEventArgs e)
        {
            if (!e.IsSuccess || _webView == null || _webView.CoreWebView2 == null) return;
            RevealUi();
            ApplyConfigToWebView();
        }

        void WebView_WebMessageReceived(object sender, CoreWebView2WebMessageReceivedEventArgs e)
        {
            try
            {
                var message = _serializer.DeserializeObject(e.WebMessageAsJson) as Dictionary<string, object>;
                if (message == null) return;
                string type = GetString(message, "type");
                var payload = GetDictionary(message, "payload");
                switch (type)
                {
                    case "translateUiReady":
                        RevealUi();
                        ApplyConfigToWebView();
                        PushStoredLists();
                        if (!String.IsNullOrEmpty(_pendingSourceText))
                        {
                            SetSourceText(_pendingSourceText, _pendingFocusSource);
                            _pendingSourceText = null;
                        }
                        else if (!String.IsNullOrEmpty(_initialText)) SetSourceText(_initialText, false);
                        break;
                    // Trì hoãn ra khỏi COM callback của WebView2 rồi mới kéo cửa sổ.
                    case "translateWindowDrag":
                        BeginInvoke(new Action(() =>
                        {
                            if (IsDisposed || !IsHandleCreated) return;
                            BeginWindowMove();
                        }));
                        break;
                    case "translateWindowMinimize": MinimizePopup(); break;
                    case "translateWindowMaximize": ToggleMaximize(GetBool(payload, "isMaximized")); break;
                    case "translateWindowClose": HidePopup(); break;
                    case "requestClipboardPaste": SendClipboardToWebView(); break;
                    case "copyTranslatedText": CopyText(GetString(payload, "text")); break;
                    case "translateToneChanged":
                        _translationTone = NormalizeTone(GetString(payload, "tone"));
                        Program.SetTranslationTone(_translationTone);
                        break;
                    case "translateLanguageChanged":
                        string source = GetString(payload, "sourceLang");
                        string target = GetString(payload, "targetLang");
                        if (!String.IsNullOrEmpty(source)) _sourceLanguage = source;
                        if (!String.IsNullOrEmpty(target)) _targetLanguage = target;
                        Program.SetTranslationLanguages(_sourceLanguage, _targetLanguage);
                        break;
                    case "translateHistoryUpdated":
                        TranslationHistoryStore.ReplaceHistory(ReadItems(payload, "history"));
                        break;
                    case "clipboardHistoryUpdated":
                        TranslationHistoryStore.ReplaceClipboard(ReadItems(payload, "items"));
                        break;
                    case "sourceInputBypassFunny":
                        _sourceInputBypassFunny = GetBool(payload, "bypass");
                        Program.SetTranslationInputBypassFunny(_sourceInputBypassFunny);
                        break;
                    case "requestTranslate": RequestTranslation(payload); break;
                    case "funnyModeChanged":
                        Program.SetFunnyFromUi(GetBool(payload, "isFunnyMode"));
                        break;
                }
            }
            catch { }
        }

        static string NormalizeTone(string tone)
        {
            return String.Equals(tone, "casual", StringComparison.OrdinalIgnoreCase) ? "casual" : "formal";
        }

        static IEnumerable<Dictionary<string, object>> ReadItems(Dictionary<string, object> payload, string key)
        {
            var result = new List<Dictionary<string, object>>();
            if (payload == null) return result;
            object value;
            if (!TryGetValue(payload, key, out value)) return result;
            var array = value as object[];
            if (array == null) return result;
            foreach (object entry in array)
            {
                var item = entry as Dictionary<string, object>;
                if (item != null) result.Add(item);
            }
            return result;
        }

        static string GetString(Dictionary<string, object> data, string key)
        {
            if (data == null) return String.Empty;
            object value;
            if (!TryGetValue(data, key, out value)) return String.Empty;
            return value as string ?? String.Empty;
        }

        static bool GetBool(Dictionary<string, object> data, string key)
        {
            if (data == null) return false;
            object value;
            if (!TryGetValue(data, key, out value)) return false;
            return value is bool && (bool)value;
        }

        static int GetInt(Dictionary<string, object> data, string key, int fallback)
        {
            if (data == null) return fallback;
            object value;
            if (!TryGetValue(data, key, out value)) return fallback;
            try { return Convert.ToInt32(value); } catch { return fallback; }
        }

        static Dictionary<string, object> GetDictionary(Dictionary<string, object> data, string key)
        {
            object value;
            return data != null && TryGetValue(data, key, out value)
                ? value as Dictionary<string, object> : null;
        }

        static bool TryGetValue(Dictionary<string, object> data, string key, out object value)
        {
            if (data.TryGetValue(key, out value)) return true;
            foreach (var entry in data)
            {
                if (String.Equals(entry.Key, key, StringComparison.OrdinalIgnoreCase))
                {
                    value = entry.Value;
                    return true;
                }
            }
            value = null;
            return false;
        }

        /// <summary>
        /// Kéo cửa sổ. Luôn chạy trên UI thread và KHÔNG bao giờ gọi trực tiếp
        /// trong callback COM của WebView2 (xem translateWindowDrag).
        /// </summary>
        void BeginWindowMove()
        {
            if (IsDisposed || Disposing) return;
            if (!IsHandleCreated) return;
            if (InvokeRequired) { BeginInvoke((Action)BeginWindowMove); return; }
            if (WindowState == FormWindowState.Maximized) return;
            try
            {
                Activate();
                ReleaseCapture();
                SendMessage(Handle, WM_NCLBUTTONDOWN, (IntPtr)HTCAPTION, IntPtr.Zero);
            }
            catch (Exception ex) { Debug.WriteLine("[Translate] BeginWindowMove: " + ex); }
        }

        void MinimizePopup()
        {
            if (InvokeRequired) { BeginInvoke((Action)MinimizePopup); return; }
            ShowInTaskbar = true;
            WindowState = FormWindowState.Minimized;
        }

        void ToggleMaximize(bool maximize)
        {
            if (InvokeRequired) { BeginInvoke((Action)(() => ToggleMaximize(maximize))); return; }
            if (maximize)
            {
                WindowState = FormWindowState.Normal;
                ClientSize = ScaleSize(new Size(MAXIMIZED_WIDTH, MAXIMIZED_HEIGHT));
                CenterToScreen();
                _isMaximized = true;
            }
            else
            {
                WindowState = FormWindowState.Normal;
                ClientSize = ScaleSize(new Size(DEFAULT_WIDTH, DEFAULT_HEIGHT));
                _isMaximized = false;
                RestoreSavedPosition();
            }
            ExecuteScript("window.CMkeyTranslateBridge && window.CMkeyTranslateBridge.setMaximizedState(" + (_isMaximized ? "true" : "false") + ");");
        }

        public void HidePopup()
        {
            if (InvokeRequired) { BeginInvoke((Action)HidePopup); return; }
            // Ẩn cửa sổ phải xoá cờ bypass FunnyMode để không "dính" ra ngoài.
            Program.SetTranslationInputBypassFunny(false);
            Hide();
        }

        public void ShowPopup(string sourceText, bool focusSource)
        {
            if (IsDisposed) return;
            if (InvokeRequired) { BeginInvoke((Action)(() => ShowPopup(sourceText, focusSource))); return; }
            _closingForExit = false;
            if (!String.IsNullOrEmpty(sourceText))
            {
                _pendingSourceText = sourceText;
                _pendingFocusSource = focusSource;
            }
            ShowInTaskbar = false;
            if (WindowState == FormWindowState.Minimized) WindowState = FormWindowState.Normal;
            if (!_isMaximized) RestoreSavedPosition();
            Show();
            Activate();
            if (_webView == null) EnsureWebViewAsync();
            else
            {
                ApplyConfigToWebView();
                PushStoredLists();
                if (!String.IsNullOrEmpty(_pendingSourceText))
                {
                    SetSourceText(_pendingSourceText, _pendingFocusSource);
                    _pendingSourceText = null;
                }
            }
        }

        /// <summary>Refreshes the popup's clipboard list after a global clipboard change.</summary>
        public void NotifyClipboardItems(IList<Dictionary<string, object>> items)
        {
            if (IsDisposed) return;
            if (InvokeRequired) { BeginInvoke((Action)(() => NotifyClipboardItems(items))); return; }
            if (items == null) return;
            var array = new object[items.Count];
            for (int i = 0; i < items.Count; i++) array[i] = items[i];
            ExecuteBridge("setClipboardHistory", new object[] { array });
        }

        void PushStoredLists()
        {
            ExecuteBridge("setClipboardHistory", new object[] { ToArray(TranslationHistoryStore.GetClipboard()) });
            ExecuteBridge("setHistory", new object[] { ToArray(TranslationHistoryStore.GetHistory()) });
        }

        static object[] ToArray(IList<Dictionary<string, object>> items)
        {
            var array = new object[items.Count];
            for (int i = 0; i < items.Count; i++) array[i] = items[i];
            return array;
        }

        void SendClipboardToWebView()
        {
            string text = String.Empty;
            try { if (Clipboard.ContainsText()) text = Clipboard.GetText(); } catch { }
            ExecuteBridge("receiveClipboardPaste", new object[] { text });
        }

        void CopyText(string text)
        {
            if (String.IsNullOrEmpty(text)) return;
            try
            {
                Program.SuppressClipboardCapture(600);
                Clipboard.SetText(text);
            }
            catch { }
        }

        async void RequestTranslation(Dictionary<string, object> payload)
        {
            if (_translationService == null) return;
            int requestId = GetInt(payload, "requestId", 0);
            string text = GetString(payload, "text");
            string source = GetString(payload, "sourceLang");
            string target = GetString(payload, "targetLang");
            string engine = GetString(payload, "engine");
            string tone = NormalizeTone(GetString(payload, "tone"));
            bool preserveUppercase = GetBool(payload, "preserveUppercase");
            if (String.IsNullOrEmpty(source)) source = _sourceLanguage;
            if (String.IsNullOrEmpty(target)) target = _targetLanguage;
            _translationTone = tone;
            int sequence = ++_requestSequence;
            if (_translationCancellation != null)
            {
                try { _translationCancellation.Cancel(); _translationCancellation.Dispose(); } catch { }
            }
            _translationCancellation = new CancellationTokenSource(TimeSpan.FromSeconds(8));
            try
            {
                TranslationResult result = await _translationService.TranslateAsync(text, source, target,
                    tone, preserveUppercase, engine, _translationCancellation.Token).ConfigureAwait(true);
                if (sequence != _requestSequence || IsDisposed) return;
                ExecuteBridge("receiveTranslationResult", new object[] { new Dictionary<string, object>
                {
                    { "requestId", requestId },
                    { "translatedText", result.Text },
                    { "sourceLabel", result.Label }
                } });
            }
            catch (OperationCanceledException) { }
            catch { }
        }

        /// <summary>Pushes the current native state (funny, engine, tone, languages).</summary>
        public void RefreshFromProgram()
        {
            if (IsDisposed) return;
            if (InvokeRequired) { BeginInvoke((Action)RefreshFromProgram); return; }
            _sourceLanguage = Program.TranslationSourceLanguage;
            _targetLanguage = Program.TranslationTargetLanguage;
            _translationTone = Program.TranslationTone;
            ApplyConfigToWebView();
        }

        void ApplyConfigToWebView()
        {
            if (_webView == null || _webView.CoreWebView2 == null) return;
            var config = new Dictionary<string, object>
            {
                { "brandHex", Program.BrandHex },
                { "isDark", Program.IsDark },
                { "isFunnyMode", Program.IsFunnyMode },
                { "keepUrlMention", Program.KeepUrlMention },
                { "engine", Program.TranslationEngine },
                { "tone", _translationTone },
                { "sourceLang", _sourceLanguage },
                { "targetLang", _targetLanguage }
            };
            ExecuteBridge("applyConfig", new object[] { config });
            try
            {
                string logo = "https://" + PortableRuntime.HOST_NAME + "/cmkey_logo.png";
                ExecuteBridge("setLogoUrl", new object[] { logo });
            }
            catch { }
            ExecuteBridge("setMaximizedState", new object[] { _isMaximized });
        }

        void SetSourceText(string text, bool focus)
        {
            ExecuteBridge("setSourceText", new object[] { text ?? String.Empty, focus });
        }

        void ExecuteBridge(string method, object[] args)
        {
            string json = _serializer.Serialize(args ?? new object[0]);
            ExecuteScript("window.CMkeyTranslateBridge && window.CMkeyTranslateBridge." + method + ".apply(null," + json + ");");
        }

        void ExecuteScript(string script)
        {
            if (_webView == null || _webView.CoreWebView2 == null) return;
            try { _webView.CoreWebView2.ExecuteScriptAsync(script); } catch { }
        }

        void RestoreSavedPosition()
        {
            if (_restoringPosition) return;
            if (!Program.HasTranslationWindowPosition)
            {
                PositionPopupNearCursor();
                return;
            }
            _restoringPosition = true;
            try
            {
                Rectangle area = Screen.FromPoint(new Point(Program.TranslationWindowX, Program.TranslationWindowY)).WorkingArea;
                int x = Math.Max(area.Left, Math.Min(Program.TranslationWindowX, area.Right - Width));
                int y = Math.Max(area.Top, Math.Min(Program.TranslationWindowY, area.Bottom - Height));
                Location = new Point(x, y);
            }
            finally { _restoringPosition = false; }
        }

        void PersistPosition()
        {
            if (_restoringPosition || IsDisposed) return;
            if (!IsHandleCreated) return;
            if (WindowState != FormWindowState.Normal) return;
            if (_isMaximized) return;
            try { Program.SaveTranslationWindowPosition(Left, Top); }
            catch (Exception ex) { Debug.WriteLine("[Translate] PersistPosition: " + ex); }
        }

        void PositionPopupNearCursor()
        {
            if (WindowState != FormWindowState.Normal) return;
            Rectangle area = Screen.FromPoint(Cursor.Position).WorkingArea;
            System.Windows.Rect bounds = System.Windows.Rect.Empty;
            try { bounds = AutomationElement.FocusedElement.Current.BoundingRectangle; } catch { }
            int x;
            int y;
            if (!bounds.IsEmpty && bounds.Width > 0 && bounds.Height > 0)
            {
                x = (int)(bounds.Left + (bounds.Width - Width) / 2);
                y = (int)bounds.Top - Height - 8;
                if (y < area.Top) y = (int)bounds.Bottom + 8;
            }
            else
            {
                Point cursor = Cursor.Position;
                x = cursor.X - Width / 2;
                y = area.Bottom - Height - 24;
            }
            x = Math.Max(area.Left, Math.Min(x, area.Right - Width));
            y = Math.Max(area.Top, Math.Min(y, area.Bottom - Height));
            Location = new Point(x, y);
        }

        void ApplyWindowCorners()
        {
            if (!IsHandleCreated) return;
            int preference = DWMWCP_ROUND;
            int result;
            try { result = DwmSetWindowAttribute(Handle, DWMWA_WINDOW_CORNER_PREFERENCE, ref preference, sizeof(int)); }
            catch { result = -1; }
            _usingFallbackRoundedRegion = result != 0;
            if (_usingFallbackRoundedRegion) ApplyFallbackRoundedRegion();
        }

        void ApplyFallbackRoundedRegion()
        {
            if (!IsHandleCreated || Width <= 0 || Height <= 0) return;
            using (var path = new GraphicsPath())
            using (Graphics graphics = CreateGraphics())
            {
                int diameter = CORNER_RADIUS * 2;
                Rectangle bounds = new Rectangle(0, 0, Width, Height);
                path.AddArc(bounds.Left, bounds.Top, diameter, diameter, 180, 90);
                path.AddArc(bounds.Right - diameter, bounds.Top, diameter, diameter, 270, 90);
                path.AddArc(bounds.Right - diameter, bounds.Bottom - diameter, diameter, diameter, 0, 90);
                path.AddArc(bounds.Left, bounds.Bottom - diameter, diameter, diameter, 90, 90);
                path.CloseFigure();
                using (var region = new Region(path))
                {
                    IntPtr handle = region.GetHrgn(graphics);
                    if (SetWindowRgn(Handle, handle, true) == 0) DeleteObject(handle);
                }
            }
        }

        void FloatingTranslateForm_FormClosing(object sender, FormClosingEventArgs e)
        {
            Program.SetTranslationInputBypassFunny(false);
            // Đang thoát tập trung → KHÔNG hủy đóng. Chỉ ẩn khi người dùng đóng.
            if (!Program.AppState.IsExiting && e.CloseReason == CloseReason.UserClosing)
            {
                e.Cancel = true;
                HidePopup();
                return;
            }
            DisposeWebView();
        }

        public void DisposeWebView()
        {
            if (_translationCancellation != null)
            {
                try { _translationCancellation.Cancel(); _translationCancellation.Dispose(); } catch { }
                _translationCancellation = null;
            }
            if (_webView == null) return;
            try
            {
                if (_webView.CoreWebView2 != null)
                    _webView.CoreWebView2.WebMessageReceived -= WebView_WebMessageReceived;
                _webView.Dispose();
            }
            catch { }
            finally { _webView = null; }
        }

        public void DisposeForExit()
        {
            _closingForExit = true;
            DisposeWebView();
            Close();
        }
    }
}
