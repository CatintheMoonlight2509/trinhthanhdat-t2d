// NllbModelManager.cs — model spec for the Offline 1 engine (NLLB-200 distilled
// 600M, ONNX int8). Files come from the Xenova conversion; all links were checked
// to answer HTTP 302/307. Note: the app still lacks an ONNX/CTranslate2 runtime,
// so the package is downloadable but translation for Offline 1 falls back online.
using System;
using System.IO;

namespace CMkeyCombat
{
    static class NllbModelManager
    {
        public const string ModelId = "nllb-200-distilled-600m-int8";

        const string Repo = "Xenova/nllb-200-distilled-600M";

        static readonly string[] PrimaryBase =
        {
            "https://huggingface.co/" + Repo + "/resolve/main/",
            "https://hf-mirror.com/" + Repo + "/resolve/main/"
        };

        static ModelFileSpec MakeFile(string name, string path)
        {
            var urls = new string[PrimaryBase.Length];
            for (int i = 0; i < PrimaryBase.Length; i++)
                urls[i] = PrimaryBase[i] + path + (i == 0 ? "?download=true" : "");
            return new ModelFileSpec { Name = name, Urls = urls };
        }

        public static readonly ModelSpec Spec = new ModelSpec
        {
            Id = ModelId,
            Label = "NLLB-200",
            Directory = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "CMkey", "models", ModelId),
            Files = new[]
            {
                MakeFile("encoder_model_quantized.onnx", "onnx/encoder_model_quantized.onnx"),
                MakeFile("decoder_model_merged_quantized.onnx", "onnx/decoder_model_merged_quantized.onnx"),
                MakeFile("tokenizer.json", "tokenizer.json"),
                MakeFile("tokenizer_config.json", "tokenizer_config.json"),
                MakeFile("config.json", "config.json")
            }
        };

        public static string ModelDirectory { get { return Spec.Directory; } }
        public static bool IsInstalled { get { return Directory.Exists(ModelDirectory); } }
    }
}
