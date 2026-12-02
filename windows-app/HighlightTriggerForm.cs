// HighlightTriggerForm.cs — nút "Dịch" nổi, vẽ bằng Per-Pixel Alpha Layered Window.
//
// Không dùng Form.Region / TransparencyKey (gây răng cưa). Toàn bộ nút được vẽ
// vào Bitmap 32bppPArgb rồi đẩy ra màn hình bằng UpdateLayeredWindow(ULW_ALPHA),
// có bóng đổ mềm, gradient theo BrandHex, 3 trạng thái và fade-in 110 ms.
using System;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.Drawing.Text;
using System.IO;
using System.Runtime.InteropServices;
using System.Windows.Forms;

namespace CMkeyCombat
{
    sealed class HighlightTriggerForm : Form
    {
        // ── Win32 layered window ────────────────────────────────
        const int WS_EX_LAYERED = 0x00080000;
        const int WS_EX_NOACTIVATE = 0x08000000;
        const int WS_EX_TOOLWINDOW = 0x00000080;
        const int WS_EX_TOPMOST = 0x00000008;

        const int AC_SRC_ALPHA = 1;
        const int ULW_ALPHA = 2;

        const float BODY_HEIGHT = 32f;
        const float SHADOW_PAD = 10f;
        const float FADE_MS = 110f;

        [StructLayout(LayoutKind.Sequential)]
        struct POINT { public int X; public int Y; }
        [StructLayout(LayoutKind.Sequential)]
        struct SIZE { public int CX; public int CY; }
        [StructLayout(LayoutKind.Sequential, Pack = 1)]
        struct BLENDFUNCTION
        {
            public byte BlendOp;
            public byte BlendFlags;
            public byte SourceConstantAlpha;
            public byte AlphaFormat;
        }

        [DllImport("user32.dll", SetLastError = true)]
        static extern bool UpdateLayeredWindow(IntPtr hwnd, IntPtr hdcDst, ref POINT pptDst,
            ref SIZE psize, IntPtr hdcSrc, ref POINT pptSrc, int crKey,
            ref BLENDFUNCTION pblend, int dwFlags);
        [DllImport("user32.dll")]
        static extern IntPtr GetDC(IntPtr hWnd);
        [DllImport("user32.dll")]
        static extern int ReleaseDC(IntPtr hWnd, IntPtr hDC);
        [DllImport("gdi32.dll")]
        static extern IntPtr CreateCompatibleDC(IntPtr hDC);
        [DllImport("gdi32.dll")]
        static extern bool DeleteDC(IntPtr hdc);
        [DllImport("gdi32.dll")]
        static extern IntPtr SelectObject(IntPtr hdc, IntPtr hgdiobj);
        [DllImport("gdi32.dll")]
        static extern bool DeleteObject(IntPtr hObject);

        readonly string _label;
        readonly string _logoPath;
        readonly Color _accent;
        readonly bool _dark;
        readonly Timer _hideTimer;
        readonly Timer _fadeTimer;
        readonly Stopwatch _fadeWatch = new Stopwatch();

        Bitmap _surface;
        Image _logo;
        Font _font;
        RectangleF _bodyRect;
        float _scale = 1f;
        int _alpha;
        bool _hovered;
        bool _pressed;
        bool _fadeRunning;

        public event EventHandler TriggerClicked;

        public HighlightTriggerForm(string label, string accent, bool dark, string logoPath)
        {
            _label = String.IsNullOrEmpty(label) ? "Dịch" : label;
            _logoPath = logoPath;
            _dark = dark;
            _accent = ParseColor(accent, Color.FromArgb(124, 58, 237));

            FormBorderStyle = FormBorderStyle.None;
            ShowInTaskbar = false;
            TopMost = true;
            StartPosition = FormStartPosition.Manual;
            // Tự scale thủ công để không bị AutoScale nhân đôi.
            AutoScaleMode = AutoScaleMode.None;
            DoubleBuffered = false;

            _scale = DetectScale();
            _font = new Font("Segoe UI", 9.5f * _scale, FontStyle.Bold, GraphicsUnit.Point);
            BuildMetrics();

            _hideTimer = new Timer { Interval = 4000 };
            _hideTimer.Tick += (s, e) => { if (_hovered) RestartHideTimer(); else Hide(); };
            _fadeTimer = new Timer { Interval = 15 };
            _fadeTimer.Tick += (s, e) => FadeTick();

            MouseEnter += (s, e) => { _hovered = true; StopHideTimer(); RenderAndPush(); };
            MouseLeave += (s, e) => { _hovered = false; _pressed = false; RestartHideTimer(); RenderAndPush(); };
            MouseMove += (s, e) =>
            {
                bool inside = _bodyRect.Contains(e.Location);
                if (inside != _hovered) { _hovered = inside; RenderAndPush(); }
            };
            MouseDown += (s, e) =>
            {
                if (e.Button == MouseButtons.Left && _bodyRect.Contains(e.Location))
                {
                    _pressed = true;
                    RenderAndPush();
                }
            };
            MouseUp += (s, e) =>
            {
                if (e.Button != MouseButtons.Left || !_pressed) return;
                _pressed = false;
                RenderAndPush();
                if (!_bodyRect.Contains(e.Location)) return;
                Hide();
                EventHandler handler = TriggerClicked;
                if (handler != null) handler(this, EventArgs.Empty);
            };
            Shown += (s, e) => { RestartHideTimer(); StartFade(); };
        }

        protected override bool ShowWithoutActivation { get { return true; } }

        protected override CreateParams CreateParams
        {
            get
            {
                CreateParams cp = base.CreateParams;
                // Per-pixel alpha + không cướp focus + tool window + topmost.
                cp.ExStyle |= WS_EX_LAYERED | WS_EX_NOACTIVATE | WS_EX_TOOLWINDOW | WS_EX_TOPMOST;
                return cp;
            }
        }

        // ── Metrics ─────────────────────────────────────────────
        void BuildMetrics()
        {
            if (_font != null) _font.Dispose();
            _font = new Font("Segoe UI", 9.5f * _scale, FontStyle.Bold, GraphicsUnit.Point);

            float pad = SHADOW_PAD * _scale;
            float bodyH = BODY_HEIGHT * _scale;
            float badge = 20f * _scale;
            float leftPad = 8f * _scale;
            float gap = 6f * _scale;
            float rightPad = 12f * _scale;

            SizeF textSize = MeasureText(_label, _font);
            float bodyW = leftPad + badge + gap + textSize.Width + rightPad;
            int formW = (int)Math.Ceiling(bodyW + pad * 2f);
            int formH = (int)Math.Ceiling(bodyH + pad * 2f);

            _bodyRect = new RectangleF(pad, pad, bodyW, bodyH);
            ClientSize = new Size(Math.Max(1, formW), Math.Max(1, formH));
        }

        static SizeF MeasureText(string text, Font font)
        {
            using (var bmp = new Bitmap(1, 1))
            using (Graphics g = Graphics.FromImage(bmp))
            using (var fmt = (StringFormat)StringFormat.GenericTypographic.Clone())
            {
                fmt.FormatFlags |= StringFormatFlags.NoWrap | StringFormatFlags.NoClip;
                return g.MeasureString(text, font, PointF.Empty, fmt);
            }
        }

        static float DetectScale()
        {
            try
            {
                using (Graphics g = Graphics.FromHwnd(IntPtr.Zero))
                    return g.DpiX / 96f;
            }
            catch { return 1f; }
        }

        // ── Render ──────────────────────────────────────────────
        protected override void OnHandleCreated(EventArgs e)
        {
            base.OnHandleCreated(e);
            RenderAndPush();
        }

        protected override void OnVisibleChanged(EventArgs e)
        {
            base.OnVisibleChanged(e);
            if (Visible)
            {
                _hovered = false;
                _pressed = false;
                _alpha = 0;
                RenderAndPush();
                StartFade();
            }
        }

        void RenderAndPush()
        {
            if (!IsHandleCreated) return;
            Bitmap next = RenderBitmap();
            if (_surface != null) _surface.Dispose();
            _surface = next;
            PushLayered(_surface, _alpha);
        }

        Bitmap RenderBitmap()
        {
            var bmp = new Bitmap(Math.Max(1, Width), Math.Max(1, Height), PixelFormat.Format32bppPArgb);
            using (Graphics g = Graphics.FromImage(bmp))
            {
                g.SmoothingMode = SmoothingMode.HighQuality;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.CompositingQuality = CompositingQuality.HighQuality;
                // KHÔNG dùng ClearType: sẽ lem viền màu trên nền alpha.
                g.TextRenderingHint = TextRenderingHint.AntiAliasGridFit;
                g.Clear(Color.Transparent);

                float scale = _scale;
                RectangleF body = _bodyRect;
                if (_pressed)
                    body = new RectangleF(body.X + scale, body.Y + scale,
                        Math.Max(1f, body.Width - 2f * scale), Math.Max(1f, body.Height - 2f * scale));

                // Bóng đổ mềm 3 lớp đồng tâm, lệch xuống +2/+4 px, alpha 18 → 12 → 7.
                DrawShadow(g, body, 2f * scale, 18);
                DrawShadow(g, body, 3f * scale, 12);
                DrawShadow(g, body, 4f * scale, 7);

                // Thân nút viên thuốc (bo tròn 100%).
                using (GraphicsPath pill = PillPath(body))
                {
                    Color top = _pressed ? Mix(_accent, Color.Black, 0.06f)
                        : _hovered ? Mix(_accent, Color.White, 0.26f)
                        : Mix(_accent, Color.White, 0.14f);
                    Color bottom = _pressed ? Mix(_accent, Color.Black, 0.18f)
                        : _hovered ? Mix(_accent, Color.Black, 0.04f)
                        : Mix(_accent, Color.Black, 0.10f);

                    using (var brush = new LinearGradientBrush(
                        new PointF(body.Left, body.Top), new PointF(body.Left, body.Bottom), top, bottom))
                    {
                        g.FillPath(brush, pill);
                    }
                    // Viền sáng mảnh rgba(255,255,255,0.22).
                    using (var pen = new Pen(Color.FromArgb(_hovered ? 92 : 56, 255, 255, 255), Math.Max(1f, scale)))
                        g.DrawPath(pen, pill);
                }

                // Huy hiệu logo tròn 20×20, nền trắng mờ 22%.
                float badgeSize = 20f * scale;
                RectangleF badgeRect = new RectangleF(
                    body.X + 8f * scale,
                    body.Y + (body.Height - badgeSize) / 2f,
                    badgeSize, badgeSize);
                using (var badgeBrush = new SolidBrush(Color.FromArgb(56, 255, 255, 255)))
                    g.FillEllipse(badgeBrush, badgeRect);

                DrawLogo(g, badgeRect);

                // Chữ trắng, căn giữa dọc tuyệt đối bằng GenericTypographic.
                float textX = badgeRect.Right + 6f * scale;
                RectangleF textRect = new RectangleF(
                    textX, body.Y, Math.Max(1f, body.Right - textX - 10f * scale), body.Height);
                using (var white = new SolidBrush(Color.White))
                using (var fmt = (StringFormat)StringFormat.GenericTypographic.Clone())
                {
                    fmt.LineAlignment = StringAlignment.Center;
                    fmt.Alignment = StringAlignment.Near;
                    fmt.FormatFlags |= StringFormatFlags.NoWrap | StringFormatFlags.NoClip;
                    g.DrawString(_label, _font, white, textRect, fmt);
                }
            }
            return bmp;
        }

        void DrawShadow(Graphics g, RectangleF body, float dy, int alpha)
        {
            var rect = new RectangleF(body.X, body.Y + dy, body.Width, body.Height);
            using (GraphicsPath path = PillPath(rect))
            using (var brush = new SolidBrush(Color.FromArgb(alpha, 0, 0, 0)))
                g.FillPath(brush, path);
        }

        void DrawLogo(Graphics g, RectangleF badgeRect)
        {
            float inset = 2f * _scale;
            RectangleF inner = new RectangleF(badgeRect.X + inset, badgeRect.Y + inset,
                Math.Max(1f, badgeRect.Width - inset * 2f), Math.Max(1f, badgeRect.Height - inset * 2f));

            try
            {
                if (_logo == null && !String.IsNullOrEmpty(_logoPath) && File.Exists(_logoPath))
                    _logo = Image.FromFile(_logoPath);
            }
            catch { _logo = null; }

            using (var clip = new GraphicsPath())
            {
                clip.AddEllipse(inner);
                GraphicsState state = g.Save();
                try
                {
                    g.SetClip(clip);
                    if (_logo != null)
                    {
                        g.DrawImage(_logo, inner);
                        return;
                    }
                    // Fallback: chữ "C" màu accent.
                    using (var brush = new SolidBrush(_accent))
                    using (var font = new Font("Segoe UI", Math.Max(7f, inner.Height * 0.62f), FontStyle.Bold, GraphicsUnit.Point))
                    using (var fmt = (StringFormat)StringFormat.GenericTypographic.Clone())
                    {
                        fmt.Alignment = StringAlignment.Center;
                        fmt.LineAlignment = StringAlignment.Center;
                        g.DrawString("C", font, brush, inner, fmt);
                    }
                }
                catch { }
                finally { g.Restore(state); }
            }
        }

        static GraphicsPath PillPath(RectangleF r)
        {
            var path = new GraphicsPath();
            float d = Math.Min(r.Height, r.Width);
            float radius = d / 2f;
            if (r.Width <= r.Height)
            {
                path.AddEllipse(r);
                return path;
            }
            path.AddArc(r.Left, r.Top, d, d, 90f, 180f);
            path.AddArc(r.Right - d, r.Top, d, d, 270f, 180f);
            path.CloseFigure();
            return path;
        }

        static Color ParseColor(string value, Color fallback)
        {
            try { return ColorTranslator.FromHtml(value); } catch { return fallback; }
        }

        static Color Mix(Color a, Color b, float t)
        {
            if (t < 0f) t = 0f; else if (t > 1f) t = 1f;
            return Color.FromArgb(
                (int)Math.Round(a.R + (b.R - a.R) * t),
                (int)Math.Round(a.G + (b.G - a.G) * t),
                (int)Math.Round(a.B + (b.B - a.B) * t));
        }

        // ── Layered push / fade ─────────────────────────────────
        void PushLayered(Bitmap bitmap, int alpha)
        {
            if (bitmap == null || !IsHandleCreated) return;
            if (alpha < 0) alpha = 0; else if (alpha > 255) alpha = 255;

            IntPtr screenDc = GetDC(IntPtr.Zero);
            IntPtr memDc = CreateCompatibleDC(screenDc);
            IntPtr hBitmap = IntPtr.Zero;
            IntPtr oldObject = IntPtr.Zero;
            try
            {
                hBitmap = bitmap.GetHbitmap(Color.FromArgb(0));
                oldObject = SelectObject(memDc, hBitmap);

                var dst = new POINT { X = Left, Y = Top };
                var size = new SIZE { CX = bitmap.Width, CY = bitmap.Height };
                var src = new POINT { X = 0, Y = 0 };
                var blend = new BLENDFUNCTION
                {
                    BlendOp = 0,
                    BlendFlags = 0,
                    SourceConstantAlpha = (byte)alpha,
                    AlphaFormat = AC_SRC_ALPHA
                };
                UpdateLayeredWindow(Handle, screenDc, ref dst, ref size, memDc, ref src, 0, ref blend, ULW_ALPHA);
            }
            catch { }
            finally
            {
                if (oldObject != IntPtr.Zero) SelectObject(memDc, oldObject);
                if (hBitmap != IntPtr.Zero) DeleteObject(hBitmap);
                DeleteDC(memDc);
                ReleaseDC(IntPtr.Zero, screenDc);
            }
        }

        void StartFade()
        {
            if (!IsHandleCreated) return;
            _alpha = 0;
            _fadeRunning = true;
            _fadeWatch.Reset();
            _fadeWatch.Start();
            _fadeTimer.Start();
        }

        void FadeTick()
        {
            if (!_fadeRunning || _surface == null)
            {
                _fadeTimer.Stop();
                return;
            }
            double t = _fadeWatch.Elapsed.TotalMilliseconds / FADE_MS;
            if (t >= 1.0)
            {
                _alpha = 255;
                _fadeTimer.Stop();
                _fadeWatch.Stop();
                _fadeRunning = false;
                PushLayered(_surface, _alpha);
                return;
            }
            _alpha = (int)Math.Round(255.0 * t);
            PushLayered(_surface, _alpha);
        }

        void StopHideTimer() { _hideTimer.Stop(); }
        void RestartHideTimer() { _hideTimer.Stop(); _hideTimer.Start(); }

        protected override void OnFormClosing(FormClosingEventArgs e)
        {
            StopAllTimers();
            base.OnFormClosing(e);
        }

        void StopAllTimers()
        {
            try { _hideTimer.Stop(); _hideTimer.Dispose(); } catch { }
            try { _fadeTimer.Stop(); _fadeTimer.Dispose(); } catch { }
            _fadeRunning = false;
        }

        protected override void Dispose(bool disposing)
        {
            if (disposing)
            {
                if (_surface != null) { _surface.Dispose(); _surface = null; }
                if (_logo != null) { _logo.Dispose(); _logo = null; }
                if (_font != null) { _font.Dispose(); _font = null; }
            }
            base.Dispose(disposing);
        }
    }
}
