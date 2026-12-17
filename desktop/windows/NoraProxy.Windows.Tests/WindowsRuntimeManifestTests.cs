using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;

// Test-assembly prototype only. No Nora signing identity or production trust anchor.
internal static class WindowsRuntimeManifestTests
{
    private const string Channel = "nora-runtime-review";
    private const string Architecture = "win-x64";
    private static readonly string[] Names =
    [
        "NoraProxy.TunnelBroker.exe", "nora-xray-helper.exe", "wintun.dll",
        "notices/Modules.txt", "notices/NoraProxy.txt", "notices/Sources.txt",
        "notices/Wintun.txt", "notices/Xray-Core.txt"
    ];

    private static Version? ParseVersion(string value)
    {
        if (value.Length is < 5 or > 13 ||
            !Regex.IsMatch(value, @"\A(?:0|[1-9][0-9]{0,8})\.[0-9]\.[0-9]\z"))
            return null;
        return Version.TryParse(value, out var version) ? version : null;
    }

    private static byte[] Canonical(string candidate, string channel, string architecture,
        IReadOnlyDictionary<string, byte[]> payload)
    {
        var message = new StringBuilder("NORA-RUNTIME-MANIFEST-V1\n")
            .Append("channel=").Append(channel).Append('\n')
            .Append("architecture=").Append(architecture).Append('\n')
            .Append("version=").Append(candidate).Append('\n');
        foreach (var name in Names)
            message.Append(name).Append('=').Append(Convert.ToHexString(SHA256.HashData(payload[name]))).Append('\n');
        return Encoding.UTF8.GetBytes(message.ToString());
    }

    private static bool Verify(string installed, string candidate, IReadOnlyDictionary<string, byte[]> payload,
        byte[] manifest, byte[] signature, ReadOnlySpan<byte> trustedPublicKey)
    {
        var current = ParseVersion(installed);
        var next = ParseVersion(candidate);
        if (current is null || next is null || next.CompareTo(current) <= 0 ||
            signature.Length != 64 || manifest.Length > 4096 ||
            payload.Count != Names.Length || !payload.Keys.ToHashSet(StringComparer.Ordinal).SetEquals(Names))
            return false;
        // Byte equality to a fixed canonical representation binds every name/hash and avoids
        // alternative path spellings, serialization ambiguities, duplicates and extra entries.
        if (!CryptographicOperations.FixedTimeEquals(manifest, Canonical(candidate, Channel, Architecture, payload)))
            return false;

        try
        {
            using var verification = ECDsa.Create();
            verification.ImportSubjectPublicKeyInfo(trustedPublicKey, out int used);
            if (used != trustedPublicKey.Length ||
                verification.ExportParameters(false).Curve.Oid.Value != "1.2.840.10045.3.1.7")
                return false;
            return verification.VerifyData(manifest, signature, HashAlgorithmName.SHA256,
                DSASignatureFormat.IeeeP1363FixedFieldConcatenation);
        }
        catch (CryptographicException) { return false; }
    }

    internal static void Run()
    {
        // Ephemeral local fixture keys only. The key passed as trust input is independent
        // of the manifest and payload under test; the untrusted signer cannot choose it.
        using var trustedSigner = ECDsa.Create(ECCurve.NamedCurves.nistP256);
        using var untrustedSigner = ECDsa.Create(ECCurve.NamedCurves.nistP256);
        var anchor = trustedSigner.ExportSubjectPublicKeyInfo();
        static byte[] Sign(ECDsa signer, byte[] message) =>
            signer.SignData(message, HashAlgorithmName.SHA256, DSASignatureFormat.IeeeP1363FixedFieldConcatenation);
        var files = Names.ToDictionary(n => n, n => Encoding.UTF8.GetBytes("synthetic runtime: " + n), StringComparer.Ordinal);
        var manifest = Canonical("0.2.3", Channel, Architecture, files);
        var signature = Sign(trustedSigner, manifest);
        Check(Verify("0.2.2", "0.2.3", files, manifest, signature, anchor), "trusted complete newer artifact");
        var corruptedSignature = signature.ToArray();
        corruptedSignature[0] ^= 0x80;
        Check(!Verify("0.2.2", "0.2.3", files, manifest, corruptedSignature, anchor), "altered signature");
        Check(!Verify("0.2.4", "0.2.3", files, manifest, signature, anchor), "downgrade");
        Check(!Verify("0.2.3", "0.2.3", files, manifest, signature, anchor), "same release replay");
        Check(!Verify("0.2.2", "0.2.10", files, manifest, signature, anchor), "invalid split version");
        Check(!Verify("0.2.2", "0.2.4", files, manifest, signature, anchor), "version substitution");
        Check(!Verify("0.2.2", "0.2.3", files, manifest, Sign(untrustedSigner, manifest), anchor), "untrusted signer");
        Check(!Verify("0.2.2", "0.2.3", files, manifest, signature, [.. anchor, 0]), "anchor with trailing bytes");
        foreach (var metadata in new byte[][] {
            Canonical("0.2.3", "other-channel", Architecture, files),
            Canonical("0.2.3", Channel, "win-arm64", files),
            [.. manifest, (byte)'\n']
        })
            Check(!Verify("0.2.2", "0.2.3", files, metadata, Sign(trustedSigner, metadata), anchor), "wrong metadata");
        var tampered = new Dictionary<string, byte[]>(files, StringComparer.Ordinal) { ["wintun.dll"] = [0] };
        Check(!Verify("0.2.2", "0.2.3", tampered, manifest, signature, anchor), "changed driver");
        foreach (var bad in new[] { "../wintun.dll", "Wintun.dll", "notices\\Wintun.txt" })
        {
            var renamed = new Dictionary<string, byte[]>(files, StringComparer.Ordinal);
            var original = bad.StartsWith("notices", StringComparison.Ordinal) ? "notices/Wintun.txt" : "wintun.dll";
            renamed[bad] = renamed[original];
            renamed.Remove(original);
            Check(!Verify("0.2.2", "0.2.3", renamed, manifest, signature, anchor), "noncanonical payload name");
        }
        Console.WriteLine("Synthetic Windows runtime manifest tests passed (independent ephemeral fixture key; no production signing).");
    }

    private static void Check(bool success, string scenario)
    {
        if (!success) throw new Exception($"Runtime manifest fixture failed: {scenario}.");
    }
}
