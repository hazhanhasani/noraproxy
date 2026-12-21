using System.IO;
using System.Text.Json;
using System.Windows.Media;

namespace NoraProxy.Windows;

/// <summary>Frozen native fill paths from the bundled authored atlas. Never reads remote sources.</summary>
internal static class NoraBundledThemeScenery
{
    private const string Resource = "NoraProxy.Windows.ThemeSceneries.json";
    private static readonly string[] OrderedRoles = ["far", "mid", "near", "glow"];
    private static readonly HashSet<string> ScenicIds = new([
        "sanandaj", "rasht", "tehran", "isfahan", "shiraz", "tabriz", "caspian", "gulf", "desert"
    ], StringComparer.Ordinal);
    private sealed record Layer(int Tier, Geometry Shape);
    private static readonly IReadOnlyDictionary<string, Layer[]> Empty = new Dictionary<string, Layer[]>();
    private static readonly Lazy<IReadOnlyDictionary<string, Layer[]>> Scenes = new(Load);

    internal static bool HasBundledScene(string sceneId) =>
        ScenicIds.Contains(sceneId) && Scenes.Value.ContainsKey(sceneId);

    internal static void Draw(DrawingContext dc, string sceneId, Color pigment)
    {
        if (!ScenicIds.Contains(sceneId) || !Scenes.Value.TryGetValue(sceneId, out var layers)) return;
        // The illustration viewBox is 320 × 180; the Home artwork's logical box is 100 × 100.
        dc.PushTransform(new ScaleTransform(100d / 320d, 100d / 180d));
        foreach (var layer in layers)
        {
            var alpha = layer.Tier switch { 0 => 38, 1 => 61, 2 => 86, _ => 115 };
            var tint = new SolidColorBrush(Color.FromArgb((byte)alpha, pigment.R, pigment.G, pigment.B));
            tint.Freeze();
            dc.DrawGeometry(tint, null, layer.Shape);
        }
        dc.Pop();
    }

    private static IReadOnlyDictionary<string, Layer[]> Load()
    {
        try
        {
            using var stream = typeof(NoraBundledThemeScenery).Assembly.GetManifestResourceStream(Resource);
            if (stream is null || stream.Length is < 1 or > 32_768) return Empty;
            using var json = JsonDocument.Parse(stream, new JsonDocumentOptions { MaxDepth = 8 });
            var root = json.RootElement;
            if (root.GetProperty("schema").GetInt32() != 1 ||
                !root.GetProperty("viewBox").EnumerateArray().Select(static n => n.GetInt32()).SequenceEqual([0, 0, 320, 180]))
                return Empty;
            var parsed = new Dictionary<string, Layer[]>(StringComparer.Ordinal);
            foreach (var scene in root.GetProperty("scenes").EnumerateObject())
            {
                if (!ScenicIds.Contains(scene.Name)) continue;
                var layers = scene.Value.GetProperty("layers");
                if (layers.GetArrayLength() is < 3 or > 4) continue;
                var items = new List<Layer>();
                foreach (var layer in layers.EnumerateArray())
                {
                    var path = layer.GetProperty("d").GetString();
                    if (layer.GetProperty("role").GetString() != OrderedRoles[items.Count] ||
                        path is not { Length: > 0 and <= 2000 } || !path.EndsWith(" Z", StringComparison.Ordinal) ||
                        path[0] != 'M' || path.Any(c => c is not (>= '0' and <= '9' or ' ' or 'M' or 'L' or 'Q' or 'C' or 'Z')))
                        break;
                    var shape = Geometry.Parse(path);
                    var bounds = shape.Bounds;
                    if (bounds.IsEmpty || bounds.Left < 0 || bounds.Top < 0 || bounds.Right > 320 || bounds.Bottom > 180)
                        break;
                    shape.Freeze();
                    items.Add(new Layer(items.Count, shape));
                }
                if (items.Count == layers.GetArrayLength()) parsed.TryAdd(scene.Name, items.ToArray());
            }
            return parsed;
        }
        catch (Exception ex) when (ex is IOException or JsonException or KeyNotFoundException or
            InvalidOperationException or FormatException or NotSupportedException or ArgumentException)
        {
            return Empty;
        }
    }
}
