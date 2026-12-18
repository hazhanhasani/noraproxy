using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using NoraProxy.Windows.Core;

internal static class WindowsOpenVpnChannelTests
{
    internal static void Run(bool stable)
    {
        using var key = RSA.Create(2048);
        var request = new CertificateRequest("CN=fixture", key, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);
        using var ca = request.CreateSelfSigned(DateTimeOffset.UtcNow.AddMinutes(-1), DateTimeOffset.UtcNow.AddHours(1));
        var profile = "client\ndev tun\nremote example.invalid 1194 udp\nremote-cert-tls server\ntls-version-min 1.2\n" +
            "<auth-user-pass>\nu\nfixture-password\n</auth-user-pass>\n<ca>\n" + ca.ExportCertificatePem() + "\n</ca>\n";
        NativeProfile.Validate("openvpn", profile);
        var command = WindowsOpenVpn.Command("openvpn.exe", "test-event");
        Assert(command.ArgumentList.Count(x => x == "--disable-dco") == (stable ? 1 : 0),
            "Only Stable must force vetted user-mode OpenVPN transport.");
        Assert(command.ArgumentList.Take(2).SequenceEqual(["--config", "stdin"]) && command.RedirectStandardInput &&
            !command.ArgumentList.Any(x => x.Contains("fixture-password")), "Credentials and config must remain on stdin.");
        if (stable)
        {
            NativeProfile.Validate("openvpn", profile + "windows-driver tap-windows6\ndisable-dco\n");
            Reject(profile + "windows-driver ovpn-dco\n", true);
            Reject(profile + "windows-driver wintun\n", true);
            Reject(profile + "windows-driver tap-windows6\nwindows-driver ovpn-dco\n", true);
            Reject(profile + "windows-driver ovpn-dco\nwindows-driver tap-windows6\n", true);
            Reject(profile + "dev-node foreign-adapter\n", true);
            Reject(profile + "--windows-driver ovpn-dco\n", true);
            Reject(profile + "disable-dco yes\n", true);
            Reject(profile + "enable-dco\n", true);
        }
        else
        {
            // Preserve the current Preview/Review import allowlist, not a new driver policy.
            Reject(profile + "windows-driver tap-windows6\n", false);
            Reject(profile + "windows-driver ovpn-dco\n", false);
            Reject(profile + "disable-dco\n", false);
        }
        Reject(profile.Replace("remote-cert-tls server", "remote-cert-tls client"), false);
        Reject(profile.Replace("tls-version-min 1.2", "tls-version-min 1.0"), false);
        Console.WriteLine("PASS: compiled Windows OpenVPN channel and TLS policy.");
    }

    private static void Reject(string profile, bool expectedDriverExplanation)
    {
        try { NativeProfile.Validate("openvpn", profile); }
        catch (ArgumentException error)
        {
            Assert(!error.Message.Contains("fixture-password") &&
                (!expectedDriverExplanation || error.Message.Contains("TAP-Windows")),
                "Must report driver compatibility without leaking supplied profile contents.");
            return;
        }
        throw new InvalidOperationException("An unsupported OpenVPN profile was accepted.");
    }
    private static void Assert(bool value, string message)
    {
        if (!value) throw new InvalidOperationException(message);
    }
}
