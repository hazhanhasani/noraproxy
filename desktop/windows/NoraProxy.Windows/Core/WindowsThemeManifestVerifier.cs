using System.Globalization;
using System.Security.Cryptography;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace NoraProxy.Windows.Core;

internal sealed record WindowsThemeRule(
    string Id, string SceneId, int Priority, DateTimeOffset StartsAt, DateTimeOffset EndsAt,
    string? Country, string? Region, string? City, ThemeLayer Layer);

internal sealed record WindowsThemeManifest(
    long Revision, DateTimeOffset IssuedAt, DateTimeOffset ExpiresAt, IReadOnlyList<WindowsThemeRule> Rules);

/// <summary>Verify Worker-compatible theme data with an independently trusted key pin.
/// This parser neither fetches nor activates a manifest. A future caller must commit the
/// accepted revision together with the exact envelope in its persistent cache.
/// </summary>
internal static class WindowsThemeManifestVerifier
{
    private const int MaxEnvelope = 66_000, MaxPayload = 49_152, MaxRules = 64;
    private const long MaxRevision = 9_007_199_254_740_991;
    private const string P256Oid = "1.2.840.10045.3.1.7";
    private static readonly JsonDocumentOptions JsonOptions = new() { MaxDepth = 5 };
    private static readonly string[] EnvelopeKeys = ["schemaVersion", "keyId", "payload", "signature"];
    private static readonly string[] PayloadKeys = ["schemaVersion", "revision", "issuedAt", "expiresAt", "rules"];
    private static readonly string[] RuleKeys = ["id", "sceneId", "priority", "startsAt", "endsAt"];
    private static readonly string[] GeographicKeys = ["country", "region", "city", "light", "dark", "effect", "intensity", "weather", "asset"];
    private static readonly HashSet<string> Scenes = new([
        "nora", "yalda", "nowruz", "new-year", "spring", "summer", "autumn", "winter",
        "sanandaj", "rasht", "tehran", "isfahan", "shiraz", "tabriz", "caspian", "gulf", "desert"
    ], StringComparer.Ordinal);
    private static readonly string[] UtcFormats = [
        "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss.fff'Z'"
    ];

    internal static bool TryAcceptFresh(ReadOnlySpan<byte> envelope, string pinnedKeyId,
        ReadOnlySpan<byte> pinnedSpki, DateTimeOffset now, long highestAcceptedRevision,
        out WindowsThemeManifest? manifest) =>
        TryVerify(envelope, pinnedKeyId, pinnedSpki, now, highestAcceptedRevision, cached: false, out manifest);

    internal static bool TryRevalidateCached(ReadOnlySpan<byte> envelope, string pinnedKeyId,
        ReadOnlySpan<byte> pinnedSpki, DateTimeOffset now, long highestAcceptedRevision,
        out WindowsThemeManifest? manifest) =>
        TryVerify(envelope, pinnedKeyId, pinnedSpki, now, highestAcceptedRevision, cached: true, out manifest);

    private static bool TryVerify(ReadOnlySpan<byte> envelope, string pinnedKeyId, ReadOnlySpan<byte> pinnedSpki,
        DateTimeOffset now, long floor, bool cached, out WindowsThemeManifest? manifest)
    {
        manifest = null;
        if (envelope.Length is < 1 or > MaxEnvelope || pinnedSpki.Length is < 1 or > 256 ||
            floor is < 0 or > MaxRevision || !Matches(pinnedKeyId, @"\A[a-z0-9-]{1,32}\z")) return false;
        try
        {
            using var outer = JsonDocument.Parse(envelope.ToArray(), JsonOptions);
            var root = outer.RootElement;
            if (!Exact(root, EnvelopeKeys) || !Number(root, "schemaVersion", out var schema) || schema != 1 ||
                !string.Equals(Str(root, "keyId"), pinnedKeyId, StringComparison.Ordinal) ||
                !TryDecode(Str(root, "payload"), MaxPayload, out var body) ||
                !TryDecode(Str(root, "signature"), 64, out var signature) || signature.Length != 64)
                return false;

            using var signer = ECDsa.Create();
            signer.ImportSubjectPublicKeyInfo(pinnedSpki, out var bytesRead);
            if (bytesRead != pinnedSpki.Length || signer.KeySize != 256 ||
                signer.ExportParameters(false).Curve.Oid.Value != P256Oid ||
                !signer.VerifyData(body, signature, HashAlgorithmName.SHA256, DSASignatureFormat.IeeeP1363FixedFieldConcatenation))
                return false;

            using var payload = JsonDocument.Parse(body, JsonOptions);
            root = payload.RootElement;
            if (!Exact(root, PayloadKeys) || !Number(root, "schemaVersion", out schema) || schema != 1 ||
                !Number(root, "revision", out var revision) || revision is < 1 or > MaxRevision ||
                (cached ? revision != floor : revision <= floor) ||
                !Utc(Str(root, "issuedAt"), out var issued) || !Utc(Str(root, "expiresAt"), out var expires) ||
                issued > now || expires <= now || expires <= issued || expires - issued > TimeSpan.FromDays(30) ||
                !TryReadRules(root.GetProperty("rules"), out var rules))
                return false;

            manifest = new WindowsThemeManifest(revision, issued, expires, rules);
            return true;
        }
        catch (Exception ex) when (ex is JsonException or ArgumentException or FormatException or
            CryptographicException or NotSupportedException or InvalidOperationException)
        {
            return false;
        }
    }

    private static bool TryReadRules(JsonElement array, out IReadOnlyList<WindowsThemeRule> rules)
    {
        rules = [];
        if (array.ValueKind != JsonValueKind.Array || array.GetArrayLength() > MaxRules) return false;
        var list = new List<WindowsThemeRule>(array.GetArrayLength());
        var ids = new HashSet<string>(StringComparer.Ordinal);
        foreach (var rule in array.EnumerateArray())
        {
            if (!Exact(rule, RuleKeys, GeographicKeys)) return false;
            var id = Str(rule, "id");
            var scene = Str(rule, "sceneId");
            if (id is null || scene is null || !Matches(id, @"\A[a-z][a-z0-9-]{0,47}\z") || !ids.Add(id) ||
                !Scenes.Contains(scene) || !Number(rule, "priority", out var priority) || priority is < 0 or > 100 ||
                !Utc(Str(rule, "startsAt"), out var starts) || !Utc(Str(rule, "endsAt"), out var ends) ||
                ends <= starts || ends - starts > TimeSpan.FromDays(366))
                return false;
            var country = Str(rule, "country");
            var region = Str(rule, "region");
            var city = Str(rule, "city");
            if ((rule.TryGetProperty("country", out _) && !Matches(country, @"\A[A-Z]{2}\z")) ||
                (rule.TryGetProperty("region", out _) && (country is null || !Matches(region, @"\A[a-z0-9-]{1,40}\z"))) ||
                (rule.TryGetProperty("city", out _) && (country is null || !Matches(city, @"\A[a-z0-9-]{1,40}\z"))))
                return false;
            var light = Str(rule, "light");
            var dark = Str(rule, "dark");
            var effect = Str(rule, "effect") ?? "auto";
            var weather = Str(rule, "weather") ?? "show";
            var asset = Str(rule, "asset");
            long intensity = 36;
            if ((rule.TryGetProperty("light", out _) && !Matches(light, @"\A[A-F0-9]{6}\z")) ||
                (rule.TryGetProperty("dark", out _) && !Matches(dark, @"\A[A-F0-9]{6}\z")) ||
                (rule.TryGetProperty("effect", out _) && Str(rule,"effect") is null) ||
                effect is not ("auto" or "seeds" or "petals" or "leaves" or "snow" or "stars" or "sparks" or "still" or "dust") ||
                (rule.TryGetProperty("weather", out _) && Str(rule,"weather") is null) ||
                weather is not ("show" or "hide") ||
                (rule.TryGetProperty("asset", out _) && (asset is not { Length: 64 } || !Regex.IsMatch(asset, @"\A[a-f0-9]{64}\z"))) ||
                (rule.TryGetProperty("intensity", out _) && (!Number(rule,"intensity",out intensity) || intensity is < 0 or > 100)))
                return false;
            list.Add(new WindowsThemeRule(id, scene, (int)priority, starts, ends, country, region, city,
                new ThemeLayer(scene, light, dark, effect, (int)intensity, weather == "show", asset, id)));
        }
        rules = list.AsReadOnly();
        return true;
    }

    private static bool Exact(JsonElement element, string[] required, string[]? optional = null)
    {
        if (element.ValueKind != JsonValueKind.Object) return false;
        var seen = new HashSet<string>(StringComparer.Ordinal);
        foreach (var property in element.EnumerateObject())
            if ((!required.Contains(property.Name, StringComparer.Ordinal) &&
                 optional?.Contains(property.Name, StringComparer.Ordinal) != true) || !seen.Add(property.Name))
                return false;
        return required.All(seen.Contains);
    }

    private static string? Str(JsonElement element, string name) =>
        element.TryGetProperty(name, out var value) && value.ValueKind == JsonValueKind.String ? value.GetString() : null;

    private static bool Number(JsonElement element, string name, out long number)
    {
        number = 0;
        return element.TryGetProperty(name, out var value) && value.ValueKind == JsonValueKind.Number &&
            value.TryGetInt64(out number);
    }

    private static bool Matches(string? value, string pattern) =>
        value is { Length: <= 48 } && Regex.IsMatch(value, pattern, RegexOptions.CultureInvariant);

    private static bool Utc(string? value, out DateTimeOffset result)
    {
        result = default;
        return value is { Length: 20 or 24 } && value.StartsWith("20", StringComparison.Ordinal) &&
            DateTimeOffset.TryParseExact(value, UtcFormats, CultureInfo.InvariantCulture,
                DateTimeStyles.AssumeUniversal | DateTimeStyles.AdjustToUniversal, out result);
    }

    private static bool TryDecode(string? encoded, int maxBytes, out byte[] bytes)
    {
        bytes = [];
        var maxEncoded = (maxBytes * 4 + 2) / 3;
        if (encoded is null || encoded.Length < 1 || encoded.Length > maxEncoded || encoded.Length % 4 == 1)
            return false;
        foreach (char ch in encoded)
            if (ch is not (>= 'a' and <= 'z' or >= 'A' and <= 'Z' or >= '0' and <= '9' or '-' or '_'))
                return false;
        var standard = encoded.Replace('-', '+').Replace('_', '/');
        var decoded = Convert.FromBase64String(standard.PadRight(((standard.Length + 3) / 4) * 4, '='));
        if (decoded.Length > maxBytes ||
            Convert.ToBase64String(decoded).TrimEnd('=').Replace('+', '-').Replace('/', '_') != encoded)
            return false;
        bytes = decoded;
        return true;
    }
}
