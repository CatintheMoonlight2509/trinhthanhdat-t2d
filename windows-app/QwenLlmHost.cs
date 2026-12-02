// QwenLlmHost.cs — lazy lifecycle for a local llama-server running the
// Qwen2.5-1.5B-Instruct GGUF model.
//
// The server binary is not bundled: it is located next to the app (or in
// tools/, lib/, llama/, the model directory, or PATH). If no binary or model is
// available the host reports unavailable and TranslationService falls back to
// the online engines. After seven idle minutes the server is stopped so its RAM
// is released.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Net.Http;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using System.Web.Script.Serialization;
using CMkey.Services;

namespace CMkeyCombat
{
    sealed class QwenLlmHost : IDisposable
    {
        const int Port = 8081;
        const string HealthUrl = "http://127.0.0.1:8081/health";
        // Dùng /completion để gửi NGUYÊN chuỗi ChatML do QwenPromptBuilder dựng;
        // /v1/chat/completions sẽ tự chèn template riêng và làm lệch prompt.
        const string CompletionUrl = "http://127.0.0.1:8081/completion";
        static readonly TimeSpan IdleShutdown = TimeSpan.FromMinutes(7);

        readonly object _sync = new object();
        readonly JavaScriptSerializer _serializer = new JavaScriptSerializer();
        readonly HttpClient _http;
        Process _server;
        bool _ownsServer;
        Timer _idleTimer;
        bool _disposed;

        public QwenLlmHost()
        {
            _http = new HttpClient { Timeout = TimeSpan.FromSeconds(60) };
        }

        public static bool ModelInstalled { get { return QwenModelManager.IsInstalled; } }

        public static string ServerBinaryPath { get { return FindServerExecutable(); } }

        public bool IsAvailable
        {
            get { return ModelInstalled && !String.IsNullOrEmpty(FindServerExecutable()); }
        }

        static string FindServerExecutable()
        {
            string baseDir = AppDomain.CurrentDomain.BaseDirectory;
            string[] candidates =
            {
                Path.Combine(baseDir, "llama-server.exe"),
                Path.Combine(baseDir, "tools", "llama-server.exe"),
                Path.Combine(baseDir, "lib", "llama-server.exe"),
                Path.Combine(baseDir, "llama", "llama-server.exe"),
                Path.Combine(QwenModelManager.ModelDirectory, "llama-server.exe")
            };
            foreach (string candidate in candidates)
                if (File.Exists(candidate)) return candidate;

            try
            {
                string path = Environment.GetEnvironmentVariable("PATH");
                if (!String.IsNullOrEmpty(path))
                {
                    foreach (string dir in path.Split(';'))
                    {
                        if (String.IsNullOrWhiteSpace(dir)) continue;
                        string candidate = Path.Combine(dir.Trim(), "llama-server.exe");
                        if (File.Exists(candidate)) return candidate;
                    }
                }
            }
            catch { }
            return null;
        }

        /// <summary>Starts llama-server if needed; false when unavailable.</summary>
        public async Task<bool> EnsureReadyAsync(CancellationToken cancellationToken)
        {
            if (_disposed || !IsAvailable) return false;

            lock (_sync)
            {
                if (_server != null && !_server.HasExited)
                {
                    ArmIdleTimer();
                    return true;
                }
            }

            if (await IsServerRespondingAsync(cancellationToken).ConfigureAwait(false))
            {
                // An externally started server on the same port is fine to reuse.
                ArmIdleTimer();
                return true;
            }

            string exe = FindServerExecutable();
            int threads = Math.Max(2, Environment.ProcessorCount / 2);
            string arguments = "-m \"" + QwenModelManager.ModelPath + "\""
                + " --host 127.0.0.1 --port " + Port
                + " -c 4096 -t " + threads;

            try
            {
                var info = new ProcessStartInfo(exe, arguments)
                {
                    UseShellExecute = false,
                    CreateNoWindow = true,
                    WorkingDirectory = Path.GetDirectoryName(exe)
                };
                var process = Process.Start(info);
                if (process == null) return false;
                lock (_sync)
                {
                    _server = process;
                    _ownsServer = true;
                }
            }
            catch
            {
                return false;
            }

            // llama-server returns 200 on /health once the model is loaded.
            DateTime deadline = DateTime.UtcNow.AddSeconds(60);
            while (DateTime.UtcNow < deadline)
            {
                if (cancellationToken.IsCancellationRequested) return false;
                if (await IsServerRespondingAsync(cancellationToken).ConfigureAwait(false))
                {
                    ArmIdleTimer();
                    return true;
                }
                lock (_sync)
                {
                    if (_server == null || _server.HasExited) return false;
                }
                await Task.Delay(400, cancellationToken).ConfigureAwait(false);
            }
            return false;
        }

        async Task<bool> IsServerRespondingAsync(CancellationToken cancellationToken)
        {
            try
            {
                using (HttpResponseMessage response = await _http.GetAsync(HealthUrl, cancellationToken)
                    .ConfigureAwait(false))
                {
                    return response.IsSuccessStatusCode;
                }
            }
            catch { return false; }
        }

        // Gửi NGUYÊN chuỗi ChatML do QwenPromptBuilder dựng (system + few-shot +
        // user cuối) qua endpoint /completion của llama-server, kèm đúng các tham
        // số lấy từ payload. Trả về VĂN BẢN THÔ — TranslationService sẽ gọi
        // QwenPromptBuilder.CleanModelOutput trước khi gửi về WebView2.
        public async Task<string> TranslateRawAsync(QwenPromptPayload prompt, CancellationToken cancellationToken)
        {
            if (prompt == null) return null;
            if (!await EnsureReadyAsync(cancellationToken).ConfigureAwait(false)) return null;
            ArmIdleTimer();

            try
            {
                var body = new Dictionary<string, object>
                {
                    { "prompt", prompt.Prompt },
                    { "temperature", prompt.Temperature },
                    { "top_p", prompt.TopP },
                    { "repeat_penalty", prompt.RepeatPenalty },
                    { "n_predict", prompt.MaxTokens },
                    { "stop", prompt.StopSequences },
                    // Giữ cache System Prompt + Few-Shot giữa các lần dịch
                    // (llama-server bỏ qua phần prefix đã xử lý → nhanh hơn 2–3 lần).
                    { "cache_prompt", true },
                    { "stream", false }
                };
                string json = _serializer.Serialize(body);
                using (var content = new StringContent(json, Encoding.UTF8, "application/json"))
                using (HttpResponseMessage response = await _http.PostAsync(CompletionUrl, content, cancellationToken)
                    .ConfigureAwait(false))
                {
                    if (!response.IsSuccessStatusCode) return null;
                    string raw = await response.Content.ReadAsStringAsync().ConfigureAwait(false);
                    return ExtractCompletionContent(raw);
                }
            }
            catch (OperationCanceledException) { return null; }
            catch { return null; }
        }

        string ExtractCompletionContent(string json)
        {
            try
            {
                var parsed = _serializer.DeserializeObject(json) as Dictionary<string, object>;
                if (parsed == null) return null;
                object value;
                if (parsed.TryGetValue("content", out value)) return value as string;
                return null;
            }
            catch { return null; }
        }

        void ArmIdleTimer()
        {
            lock (_sync)
            {
                if (_idleTimer == null)
                    _idleTimer = new Timer(OnIdleElapsed, null, Timeout.Infinite, Timeout.Infinite);
                _idleTimer.Change(IdleShutdown, Timeout.InfiniteTimeSpan);
            }
        }

        void OnIdleElapsed(object state)
        {
            StopServer();
        }

        public void StopServer()
        {
            Process process;
            bool owned;
            lock (_sync)
            {
                process = _server;
                owned = _ownsServer;
                _server = null;
                _ownsServer = false;
            }
            if (process == null || !owned) return;
            try
            {
                if (!process.HasExited)
                {
                    process.Kill();
                    process.WaitForExit(4000);
                }
            }
            catch { }
            try { process.Dispose(); } catch { }
        }

        public void Dispose()
        {
            _disposed = true;
            lock (_sync)
            {
                if (_idleTimer != null) { _idleTimer.Dispose(); _idleTimer = null; }
            }
            StopServer();
            try { _http.Dispose(); } catch { }
        }
    }
}
