using System;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;

namespace CMkeyCombat
{
    /// <summary>
    /// Extracts the WebView2 managed/native runtime and UI from embedded resources.
    /// Nothing in the portable release depends on files beside CMkey.exe.
    /// </summary>
    static class PortableRuntime
    {
        const string VERSION = "v2.9.45";
        const string APP_DIR = "CMkey";
        public const string HOST_NAME = "cmkey.local";

        public static readonly string RuntimeDirectory = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            APP_DIR, "runtime", VERSION);
        public static readonly string UiDirectory = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            APP_DIR, "ui", VERSION);
        public static readonly string UserDataDirectory = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            APP_DIR, "WebView2");

        [DllImport("kernel32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
        static extern bool SetDllDirectory(string lpPathName);

        public static void Prepare()
        {
            Directory.CreateDirectory(RuntimeDirectory);
            Directory.CreateDirectory(UiDirectory);
            Directory.CreateDirectory(UserDataDirectory);
            SetDllDirectory(RuntimeDirectory);

            Extract("CMkey.Runtime.Core.dll", Path.Combine(RuntimeDirectory,
                "Microsoft.Web.WebView2.Core.dll"));
            Extract("CMkey.Runtime.WinForms.dll", Path.Combine(RuntimeDirectory,
                "Microsoft.Web.WebView2.WinForms.dll"));
            Extract("CMkey.Runtime.Loader.dll", Path.Combine(RuntimeDirectory,
                "WebView2Loader.dll"));

            Extract("CMkey.Ui.Main.html", Path.Combine(UiDirectory, "cmkey.html"));
            Extract("CMkey.Ui.Translate.html", Path.Combine(UiDirectory,
                "cmkey_translate_popup.html"));
            Extract("CMkey.Ui.Logo.png", Path.Combine(UiDirectory, "cmkey_logo.png"));
            Extract("CMkey.Logo.png", Path.Combine(UiDirectory, "CMkey-logo.png"));
        }

        static void Extract(string resourceName, string outputPath)
        {
            using (Stream input = Assembly.GetExecutingAssembly()
                .GetManifestResourceStream(resourceName))
            {
                if (input == null)
                    throw new FileNotFoundException("Embedded CMkey resource is missing: " + resourceName);
                var existing = new FileInfo(outputPath);
                // Luôn giải nén lại resource của cùng phiên bản. Chỉ kiểm tra kích
                // thước có thể giữ lại HTML cũ khi nội dung thay đổi nhưng độ dài
                // trùng nhau, làm WebView preview lệch với bộ biến đổi trong EXE.
                input.Position = 0;
                using (var output = File.Create(outputPath))
                    input.CopyTo(output);
            }
        }

        public static Assembly ResolveManagedAssembly(string assemblyName)
        {
            string fileName;
            try { fileName = new AssemblyName(assemblyName).Name + ".dll"; }
            catch { return null; }
            string path = Path.Combine(RuntimeDirectory, fileName);
            if (!File.Exists(path)) return null;
            try { return Assembly.LoadFrom(path); }
            catch (Exception ex)
            {
                LogStartupError("AssemblyResolve: " + fileName, ex);
                return null;
            }
        }

        public static void LogStartupError(string source, Exception ex)
        {
            try
            {
                string directory = Path.Combine(
                    Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), APP_DIR);
                Directory.CreateDirectory(directory);
                string text = "==== " + DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss",
                    System.Globalization.CultureInfo.InvariantCulture) + " [" + source + "] ===="
                    + Environment.NewLine + (ex == null ? "(no exception object)" : ex.ToString())
                    + Environment.NewLine + Environment.NewLine;
                File.AppendAllText(Path.Combine(directory, "startup_error.log"), text, Encoding.UTF8);
            }
            catch { }
        }
    }
}
