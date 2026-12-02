// ModelDownloader.cs — shared, resilient downloader for the local AI models.
//
// The app targets .NET Framework 4.x, where SocketsHttpHandler does not exist, so
// HttpWebRequest is used with equivalent settings: manual/auto redirects (max 10),
// no decompression, infinite timeouts, 64 KB streaming into a ".part" file and an
// IPv4-first socket binding (a well-known fix for IPv6 blackholes that make
// HuggingFace/Cloudflare fail with "An error occurred while sending the request").
//
// Failures rotate through every mirror URL, write %APPDATA%\CMkey\download.log and
// report the base exception message so the UI can show the real cause.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Text;
using System.Threading;
using System.Threading.Tasks;

namespace CMkeyCombat
{
    sealed class ModelFileSpec
    {
        public string Name;
        public string[] Urls;
        public long MinBytes;
    }

    sealed class ModelSpec
    {
        public string Id;
        public string Directory;
        public string Label;
        public ModelFileSpec[] Files;
    }

    sealed class ModelDownloader : IDisposable
    {
        const int BufferSize = 64 * 1024;

        readonly ModelSpec _spec;
        readonly object _sync = new object();
        CancellationTokenSource _cts;
        HttpWebRequest _activeRequest;
        bool _downloading;
        bool _disposed;

        /// <summary>(percent 0..100, status idle|downloading|ready, speedText)</summary>
        public event Action<double, string, string> ProgressChanged;

        /// <summary>Original error message (base exception) for the UI toast.</summary>
        public event Action<string> Failed;

        static ModelDownloader()
        {
            try
            {
                ServicePointManager.SecurityProtocol |= SecurityProtocolType.Tls12;
            }
            catch { }
        }

        public ModelDownloader(ModelSpec spec)
        {
            _spec = spec;
        }

        public bool IsDownloading { get { return _downloading; } }

        public double CurrentPercent { get; private set; }

        public string FilePath(ModelFileSpec file)
        {
            return Path.Combine(_spec.Directory, file.Name);
        }

        public IEnumerable<string> FilePaths
        {
            get
            {
                foreach (ModelFileSpec file in _spec.Files)
                    yield return FilePath(file);
            }
        }

        public bool IsInstalled
        {
            get
            {
                foreach (ModelFileSpec file in _spec.Files)
                    if (!IsFileComplete(file)) return false;
                return _spec.Files.Length > 0;
            }
        }

        bool IsFileComplete(ModelFileSpec file)
        {
            try
            {
                var info = new FileInfo(FilePath(file));
                long minimum = file.MinBytes > 0 ? file.MinBytes : 1;
                return info.Exists && info.Length >= minimum;
            }
            catch { return false; }
        }

        public void StartDownload()
        {
            if (_disposed) return;
            if (IsInstalled)
            {
                Report(100, "ready", "");
                return;
            }
            if (_downloading) return;

            _downloading = true;
            _cts = new CancellationTokenSource();
            CancellationToken token = _cts.Token;
            Task.Run((Action)(() => DownloadAll(token)));
        }

        void DownloadAll(CancellationToken token)
        {
            try
            {
                Directory.CreateDirectory(_spec.Directory);
                int total = _spec.Files.Length;
                int index = 0;
                foreach (ModelFileSpec file in _spec.Files)
                {
                    if (IsFileComplete(file))
                    {
                        index++;
                        Report(index * 100.0 / total, "downloading", "");
                        continue;
                    }
                    DownloadOneFile(file, index, total, token);
                    index++;
                }
                CurrentPercent = 100;
                Report(100, "ready", "");
            }
            catch (OperationCanceledException)
            {
                CurrentPercent = 0;
                Report(0, "idle", "");
            }
            catch (Exception ex)
            {
                CurrentPercent = 0;
                Exception baseEx = ex.GetBaseException();
                LogFailure(_spec.Label, "", 0, ex);
                Report(0, "idle", "");
                Action<string> failed = Failed;
                if (failed != null)
                {
                    try { failed(baseEx.Message); } catch { }
                }
            }
            finally
            {
                lock (_sync)
                {
                    _downloading = false;
                    _activeRequest = null;
                    if (_cts != null) { _cts.Dispose(); _cts = null; }
                }
            }
        }

        void DownloadOneFile(ModelFileSpec file, int index, int total, CancellationToken token)
        {
            Exception last = null;
            foreach (string url in file.Urls)
            {
                token.ThrowIfCancellationRequested();
                try
                {
                    DownloadSingle(file, url, index, total, token);
                    return;
                }
                catch (OperationCanceledException) { TryDelete(FilePath(file) + ".part"); throw; }
                catch (Exception ex)
                {
                    // Abort() khi người dùng bấm Hủy sinh WebException — phải nhận
                    // diện là HỦY, không được coi là nguồn lỗi rồi thử mirror tiếp.
                    if (token.IsCancellationRequested)
                    {
                        TryDelete(FilePath(file) + ".part");
                        throw new OperationCanceledException(token);
                    }
                    last = ex;
                    LogFailure(_spec.Label, url, 0, ex);
                    TryDelete(FilePath(file) + ".part");
                }
            }
            if (last != null) throw last;
        }

        void DownloadSingle(ModelFileSpec file, string url, int index, int total, CancellationToken token)
        {
            string finalPath = FilePath(file);
            string partPath = finalPath + ".part";
            TryDelete(partPath);

            HttpWebRequest request = CreateRequest(url);
            long received = 0;
            long contentLength = -1;
            DateTime lastReport = DateTime.UtcNow;
            DateTime lastSample = DateTime.UtcNow;
            long lastSampleBytes = 0;

            using (HttpWebResponse response = OpenWithRedirects(request, token))
            {
                contentLength = response.ContentLength;
                using (Stream input = response.GetResponseStream())
                using (var output = new FileStream(partPath, FileMode.Create, FileAccess.Write,
                    FileShare.None, BufferSize))
                {
                    byte[] buffer = new byte[BufferSize];
                    while (true)
                    {
                        token.ThrowIfCancellationRequested();
                        int read = input.Read(buffer, 0, buffer.Length);
                        if (read <= 0) break;
                        output.Write(buffer, 0, read);
                        received += read;
                        if ((DateTime.UtcNow - lastReport).TotalMilliseconds < 200) continue;
                        lastReport = DateTime.UtcNow;
                        double fileFraction = contentLength > 0
                            ? Math.Min(0.999, received / (double)contentLength) : 0;
                        double percent = (index + fileFraction) * 100.0 / total;
                        CurrentPercent = percent;
                        double seconds = Math.Max(0.001, (DateTime.UtcNow - lastSample).TotalSeconds);
                        double speed = (received - lastSampleBytes) / seconds;
                        lastSample = DateTime.UtcNow;
                        lastSampleBytes = received;
                        Report(percent, "downloading", FormatSpeed(speed));
                    }
                    output.Flush();
                }
            }

            if (received <= 0) throw new IOException("Tệp tải về rỗng (" + file.Name + ")");
            if (File.Exists(finalPath)) File.Delete(finalPath);
            File.Move(partPath, finalPath);
            Report((index + 1) * 100.0 / total, "downloading", "");
        }

        HttpWebResponse OpenWithRedirects(HttpWebRequest request, CancellationToken token)
        {
            string url = request.RequestUri.AbsoluteUri;
            for (int hop = 0; hop <= 10; hop++)
            {
                token.ThrowIfCancellationRequested();
                HttpWebRequest current = hop == 0 ? request : CreateRequest(url);
                lock (_sync) { _activeRequest = current; }
                try
                {
                    return (HttpWebResponse)current.GetResponse();
                }
                catch (WebException ex)
                {
                    if (ex.Status == WebExceptionStatus.RequestCanceled)
                        throw new OperationCanceledException(token);
                    var response = ex.Response as HttpWebResponse;
                    if (response == null) throw;
                    int code = (int)response.StatusCode;
                    string location = response.Headers["Location"];
                    response.Close();
                    // 307/308 are not always auto-followed by HttpWebRequest.
                    if (code >= 300 && code < 400 && !String.IsNullOrEmpty(location))
                    {
                        url = new Uri(new Uri(url), location).AbsoluteUri;
                        continue;
                    }
                    throw;
                }
            }
            throw new WebException("Quá nhiều chuyển hướng cho " + url);
        }

        static HttpWebRequest CreateRequest(string url)
        {
            var request = (HttpWebRequest)WebRequest.Create(url);
            request.AllowAutoRedirect = true;
            request.MaximumAutomaticRedirections = 10;
            request.AutomaticDecompression = DecompressionMethods.None;
            request.UserAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) CMkey/2.9.45";
            request.Accept = "*/*";
            request.KeepAlive = false;
            try { request.Proxy = null; } catch { }
            try { request.Timeout = System.Threading.Timeout.Infinite; } catch { request.Timeout = 300000; }
            try { request.ReadWriteTimeout = 300000; } catch { }

            // IPv4-first: bind a local IPv4 socket so a broken IPv6 route to
            // HuggingFace/Cloudflare cannot hang or abort the request.
            try
            {
                request.ServicePoint.BindIPEndPointDelegate = (servicePoint, remoteEndPoint, retryCount) =>
                    new IPEndPoint(IPAddress.Any, 0);
                request.ServicePoint.Expect100Continue = false;
            }
            catch { }
            return request;
        }

        static string FormatSpeed(double bytesPerSecond)
        {
            if (bytesPerSecond >= 1024 * 1024)
                return (bytesPerSecond / (1024 * 1024)).ToString("0.0", System.Globalization.CultureInfo.InvariantCulture) + " MB/s";
            if (bytesPerSecond >= 1024)
                return (bytesPerSecond / 1024).ToString("0.0", System.Globalization.CultureInfo.InvariantCulture) + " KB/s";
            return ((long)bytesPerSecond) + " B/s";
        }

        public void Cancel()
        {
            CancellationTokenSource cts;
            HttpWebRequest request;
            lock (_sync)
            {
                cts = _cts;
                request = _activeRequest;
            }
            try { if (cts != null) cts.Cancel(); } catch { }
            try { if (request != null) request.Abort(); } catch { }
            CurrentPercent = 0;
            Report(0, "idle", "");
        }

        public void Delete()
        {
            Cancel();
            foreach (string path in FilePaths)
            {
                TryDelete(path);
                TryDelete(path + ".part");
            }
            CurrentPercent = 0;
            Report(0, "idle", "");
        }

        static void TryDelete(string path)
        {
            try { if (File.Exists(path)) File.Delete(path); } catch { }
        }

        void Report(double percent, string status, string speed)
        {
            Action<double, string, string> handler = ProgressChanged;
            if (handler == null) return;
            try { handler(percent, status, speed); } catch { }
        }

        public void ReportCurrentState()
        {
            if (IsInstalled) Report(100, "ready", "");
            else if (_downloading) Report(CurrentPercent, "downloading", "");
            else Report(0, "idle", "");
        }

        static void LogFailure(string label, string url, int statusCode, Exception ex)
        {
            try
            {
                string dir = Path.Combine(
                    Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "CMkey");
                Directory.CreateDirectory(dir);
                var sb = new StringBuilder();
                sb.AppendLine("==== " + DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss", System.Globalization.CultureInfo.InvariantCulture)
                    + " [" + label + "] ====");
                if (!String.IsNullOrEmpty(url)) sb.AppendLine("URL: " + url);
                if (statusCode != 0) sb.AppendLine("HTTP: " + statusCode);
                Exception baseEx = ex.GetBaseException();
                sb.AppendLine("Base: " + baseEx.GetType().Name + ": " + baseEx.Message);
                sb.AppendLine(ex.ToString());
                sb.AppendLine();
                File.AppendAllText(Path.Combine(dir, "download.log"), sb.ToString(), Encoding.UTF8);
            }
            catch { }
        }

        public void Dispose()
        {
            _disposed = true;
            Cancel();
        }
    }
}
