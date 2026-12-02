// ClipboardMonitor.cs — global Windows clipboard change listener.
//
// A hidden message-only window receives WM_CLIPBOARDUPDATE via
// AddClipboardFormatListener, so CMkey learns about clipboard changes made in
// any application without polling.
using System;
using System.Runtime.InteropServices;
using System.Windows.Forms;

namespace CMkeyCombat
{
    sealed class ClipboardMonitor : NativeWindow, IDisposable
    {
        const int WM_CLIPBOARDUPDATE = 0x031D;
        const int HWND_MESSAGE = -3;

        [DllImport("user32.dll", SetLastError = true)]
        static extern bool AddClipboardFormatListener(IntPtr hwnd);

        [DllImport("user32.dll", SetLastError = true)]
        static extern bool RemoveClipboardFormatListener(IntPtr hwnd);

        bool _started;
        bool _disposed;

        public event Action ClipboardChanged;

        public void Start()
        {
            if (_started || _disposed) return;
            CreateHandle(new CreateParams
            {
                Caption = "CMkeyClipboardMonitor",
                Parent = new IntPtr(HWND_MESSAGE)
            });
            if (Handle == IntPtr.Zero) return;
            if (!AddClipboardFormatListener(Handle)) return;
            _started = true;
        }

        protected override void WndProc(ref Message m)
        {
            if (m.Msg == WM_CLIPBOARDUPDATE)
            {
                Action handler = ClipboardChanged;
                if (handler != null)
                {
                    try { handler(); } catch { }
                }
                return;
            }
            base.WndProc(ref m);
        }

        public void Dispose()
        {
            if (_disposed) return;
            _disposed = true;
            try
            {
                if (_started && Handle != IntPtr.Zero)
                    RemoveClipboardFormatListener(Handle);
            }
            catch { }
            _started = false;
            try { DestroyHandle(); } catch { }
        }
    }
}
