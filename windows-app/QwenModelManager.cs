// QwenModelManager.cs — model spec for Qwen2.5-1.5B-Instruct Q4_K_M (~1.1 GB).
using System;
using System.IO;

namespace CMkeyCombat
{
    static class QwenModelManager
    {
        public const string ModelId = "qwen2.5-1.5b-q4";
        public const string ModelFileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf";

        // Chỉ coi là "đã tải" khi file tồn tại và lớn hơn 900 MB.
        public const long MinimumBytes = 900L * 1024 * 1024;

        public static readonly ModelSpec Spec = new ModelSpec
        {
            Id = ModelId,
            Label = "Qwen2.5-1.5B",
            Directory = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "CMkey", "models", ModelId),
            Files = new[]
            {
                new ModelFileSpec
                {
                    Name = ModelFileName,
                    MinBytes = MinimumBytes,
                    Urls = new[]
                    {
                        "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf?download=true",
                        "https://hf-mirror.com/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf"
                    }
                }
            }
        };

        public static string ModelDirectory { get { return Spec.Directory; } }
        public static string ModelPath { get { return Path.Combine(Spec.Directory, ModelFileName); } }

        public static bool IsInstalled
        {
            get
            {
                try
                {
                    var info = new FileInfo(ModelPath);
                    return info.Exists && info.Length > MinimumBytes;
                }
                catch { return false; }
            }
        }
    }
}
