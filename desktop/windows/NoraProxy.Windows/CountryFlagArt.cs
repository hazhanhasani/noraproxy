using System.IO;
using System.IO.Compression;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace NoraProxy.Windows;

internal static class CountryFlagArt
{
    private static readonly Dictionary<string, ImageSource?> Cache = new();

    public static ImageSource? Load(string code)
    {
        if (Cache.TryGetValue(code, out var cached)) return cached;
        var resource = Application.GetResourceStream(new Uri(
            "pack://application:,,,/NoraProxy;component/Assets/Flags.zip"));
        if (resource is null) return null;
        using var stream = resource.Stream;
        using var archive = new ZipArchive(stream, ZipArchiveMode.Read);
        using var image = archive.GetEntry(code.ToLowerInvariant() + ".png")?.Open();
        if (image is null) return Cache[code] = null;
        using var bytes = new MemoryStream();
        image.CopyTo(bytes);
        bytes.Position = 0;
        var result = new BitmapImage();
        result.BeginInit();
        result.CacheOption = BitmapCacheOption.OnLoad;
        result.StreamSource = bytes;
        result.EndInit();
        result.Freeze();
        return Cache[code] = result;
    }
}
