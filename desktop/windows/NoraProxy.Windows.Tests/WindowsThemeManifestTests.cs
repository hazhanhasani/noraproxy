using NoraProxy.Windows.Core;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Globalization;

internal static class WindowsThemeManifestTests
{
    internal static void Run()
    {
        using var key = ECDsa.Create(ECCurve.NamedCurves.nistP256);
        using var otherKey = ECDsa.Create(ECCurve.NamedCurves.nistP256);
        using var wrongCurve = ECDsa.Create(ECCurve.NamedCurves.nistP384);
        var keyBytes = key.ExportSubjectPublicKeyInfo();
        const string id = "ci-theme";
        var now = new DateTimeOffset(2026, 12, 21, 0, 0, 0, TimeSpan.Zero);
        var issued = now.AddDays(-1);
        var end = issued.AddDays(30);

        string Utc(DateTimeOffset value) => value.ToString("yyyy-MM-dd'T'HH:mm:ss.fff'Z'", CultureInfo.InvariantCulture);
        byte[] Payload(long revision = 2, DateTimeOffset? start = null, DateTimeOffset? expires = null,
            string? rules = null) => Encoding.UTF8.GetBytes(
            $$"""{"schemaVersion":1,"revision":{{revision}},"issuedAt":"{{Utc(start ?? issued)}}","expiresAt":"{{Utc(expires ?? end)}}","rules":{{rules ?? "[]"}} }""");

        byte[] Wrap(byte[] body, byte[]? signedBody = null, string keyId = id)
        {
            var signature = key.SignData(signedBody ?? body, HashAlgorithmName.SHA256,
                DSASignatureFormat.IeeeP1363FixedFieldConcatenation);
            return JsonSerializer.SerializeToUtf8Bytes(new { schemaVersion = 1, keyId,
                payload = Url(body), signature = Url(signature) });
        }

        bool Fresh(byte[] envelope, long floor = 1) =>
            WindowsThemeManifestVerifier.TryAcceptFresh(envelope, id, keyBytes, now, floor, out _);

        const string yalda = """{"id":"winter-y","sceneId":"yalda","priority":100,"startsAt":"2026-12-20T11:00:00Z","endsAt":"2026-12-21T11:00:00.123Z","country":"IR","region":"kurdistan","city":"sanandaj"}""";
        var accepted = Wrap(Payload(rules: "[" + yalda + "]"));
        Check(WindowsThemeManifestVerifier.TryAcceptFresh(accepted, id, keyBytes, now, 1, out var manifest) &&
              manifest is { Revision: 2, Rules.Count: 1 } &&
              manifest.Rules[0] is { SceneId: "yalda", Country: "IR", City: "sanandaj", Priority: 100 },
            "valid Worker envelope");
        Check(!Fresh(accepted, 2) && !Fresh(accepted, 3), "fresh duplicate or replay");
        Check(WindowsThemeManifestVerifier.TryRevalidateCached(accepted, id, keyBytes, now, 2, out _),
            "exact cached floor");
        Check(!WindowsThemeManifestVerifier.TryRevalidateCached(accepted, id, keyBytes, now, 1, out _) &&
              !WindowsThemeManifestVerifier.TryRevalidateCached(accepted, id, keyBytes, now, 3, out _),
            "incorrect cached floor");
        Check(WindowsThemeManifestVerifier.TryAcceptFresh(Wrap(Payload(3)), id, keyBytes, now, 2, out _),
            "newer revision");
        Check(!Fresh(Wrap(Payload(3), Payload(2))), "tampered payload");
        Check(!Fresh(Wrap(Payload(), keyId: "not-the-pin")), "unknown key id");
        Check(!WindowsThemeManifestVerifier.TryAcceptFresh(accepted, id, otherKey.ExportSubjectPublicKeyInfo(), now, 1, out _) &&
              !WindowsThemeManifestVerifier.TryAcceptFresh(accepted, id, wrongCurve.ExportSubjectPublicKeyInfo(), now, 1, out _) &&
              !WindowsThemeManifestVerifier.TryAcceptFresh(accepted, id, [1, 2, 3], now, 1, out _),
            "wrong key, curve or invalid SPKI");
        Check(!Fresh(Wrap(Payload(start: now.AddDays(-1), expires: now))), "expiry boundary");
        Check(!WindowsThemeManifestVerifier.TryRevalidateCached(accepted, id, keyBytes, end, 2, out _),
            "expired cached envelope");
        Check(!Fresh(Wrap(Payload(start: now.AddSeconds(1), expires: now.AddDays(29)))), "future issue");
        Check(!Fresh(Wrap(Payload(expires: issued.AddDays(31)))), "excessive lifetime");
        Check(!Fresh(Wrap(Payload(0)), 0), "nonpositive revision");
        Check(!Fresh(Wrap(Payload(9_007_199_254_740_992))), "noninteroperable revision");
        Check(!Fresh(Wrap(Payload(rules: "[" + yalda + "," + yalda + "]"))), "duplicate rule id");
        Check(!Fresh(Wrap(Payload(rules: "[" + yalda.Replace("\"country\":\"IR\",", "") + "]"))), "region without country");
        Check(!Fresh(Wrap(Payload(rules: "[" + yalda.Replace("\"yalda\"", "\"unregistered\"") + "]"))), "unknown scene");
        Check(!Fresh(Wrap(Payload(rules: "[" + yalda.Replace("\"priority\":100", "\"priority\":100,\"priority\":90") + "]"))),
            "duplicate property");
        Check(!Fresh(Wrap(Payload(rules: "[" + yalda.Replace("2026-12-21T11:00:00.123Z", "2026-02-30T11:00:00Z") + "]"))),
            "invalid calendar value");
        Check(!Fresh(Wrap(Payload(rules: "[" + yalda.Replace("\"sceneId\":\"yalda\"", "\"sceneId\":\"yalda\",\"url\":\"https://example.invalid\"") + "]"))),
            "unknown field");
        Check(!Fresh(new byte[66_001]) && !Fresh(Wrap(new byte[49_153])), "oversized raw bytes");

        var lexical = Encoding.UTF8.GetString(accepted);
        var duplicateEnvelope = lexical.Insert(1, "\"schemaVersion\":1,");
        Check(!Fresh(Encoding.UTF8.GetBytes(duplicateEnvelope)), "duplicate envelope property");
        var padded = JsonSerializer.SerializeToUtf8Bytes(new { schemaVersion = 1, keyId = id, payload = Url(Payload()) + "=",
            signature = Url(key.SignData(Payload(), HashAlgorithmName.SHA256, DSASignatureFormat.IeeeP1363FixedFieldConcatenation)) });
        Check(!Fresh(padded), "noncanonical Base64URL");
        Console.WriteLine("Nora Dynamic Themes: native signed-manifest acceptance scenarios passed.");
    }

    private static string Url(byte[] data) => Convert.ToBase64String(data).TrimEnd('=').Replace('+', '-').Replace('/', '_');

    private static void Check(bool result, string scenario)
    {
        if (!result) throw new InvalidOperationException($"Windows theme manifest contract: {scenario}.");
    }
}
