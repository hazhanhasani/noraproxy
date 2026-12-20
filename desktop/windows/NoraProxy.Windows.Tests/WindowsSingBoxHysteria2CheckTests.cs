using NoraProxy.Windows.Core;
using System.Text.Json;

internal static class WindowsSingBoxHysteria2CheckTests
{
    private const string FixtureLink =
        "hy2://fixture%3Apassword@127.0.0.1/?sni=peer.example.invalid&insecure=0&obfs=salamander&obfs-password=fixture-obfs#display-only";

    internal static string SyntheticConfig() => WindowsSingBoxHysteria2Check.BuildCheckConfig(FixtureLink);

    internal static void Run()
    {
        using var config = JsonDocument.Parse(SyntheticConfig());
        var root = config.RootElement;
        Assert(!root.TryGetProperty("route", out _) && !root.TryGetProperty("inbounds", out _) &&
               !root.TryGetProperty("dns", out _) && !root.TryGetProperty("experimental", out _));
        var proxy = root.GetProperty("outbounds")[0];
        Assert(root.GetProperty("outbounds").GetArrayLength() == 1 &&
               proxy.GetProperty("type").GetString() == "hysteria2" &&
               proxy.GetProperty("server").GetString() == "127.0.0.1" &&
               proxy.GetProperty("password").GetString() == "fixture:password" &&
               proxy.GetProperty("server_port").GetInt32() == 443);
        var tls = proxy.GetProperty("tls");
        Assert(tls.GetProperty("enabled").GetBoolean() &&
               !tls.GetProperty("insecure").GetBoolean() &&
               tls.GetProperty("server_name").GetString() == "peer.example.invalid");
        var obfs = proxy.GetProperty("obfs");
        Assert(obfs.GetProperty("type").GetString() == "salamander" &&
               obfs.GetProperty("password").GetString() == "fixture-obfs" &&
               !config.RootElement.GetRawText().Contains("display-only", StringComparison.Ordinal));

        using var ipv6 = JsonDocument.Parse(WindowsSingBoxHysteria2Check.BuildCheckConfig(
            "hysteria2://fixture@[::1]:8443?sni=peer.example.invalid"));
        var alternate = ipv6.RootElement.GetProperty("outbounds")[0];
        Assert(alternate.GetProperty("server").GetString() == "::1" &&
               alternate.GetProperty("server_port").GetInt32() == 8443 &&
               !alternate.TryGetProperty("obfs", out _));
        using var named = JsonDocument.Parse(WindowsSingBoxHysteria2Check.BuildCheckConfig(
            "hysteria2://fixture@peer.example.invalid/?"));
        Assert(named.RootElement.GetProperty("outbounds")[0].GetProperty("tls")
               .GetProperty("server_name").GetString() == "peer.example.invalid");

        foreach (string input in new[]
        {
            FixtureLink.Replace("insecure=0", "insecure=1"),
            FixtureLink.Replace("insecure=0", "insecure=true"),
            FixtureLink.Replace("#", "&allowInsecure=0#"),
            FixtureLink.Replace("#", "&pinSHA256=fixture#"),
            FixtureLink.Replace("#", "&ca=%2Ftmp%2Ffixture#"),
            FixtureLink.Replace("#", "&cert_path=%2Ftmp%2Ffixture#"),
            FixtureLink.Replace("#", "&sni=duplicate.example.invalid#"),
            FixtureLink.Replace("#", "&mport=443%2C8443#"),
            FixtureLink.Replace("#", "&upmbps=100#"),
            FixtureLink.Replace("127.0.0.1/", "127.0.0.1:/"),
            FixtureLink.Replace("127.0.0.1/", "127.0.0.1:65536/"),
            FixtureLink.Replace("127.0.0.1/", "127.0.0.1:443,8443/"),
            FixtureLink.Replace("127.0.0.1/", "127.0.0.1/certificate/"),
            FixtureLink.Replace("127.0.0.1/", "[::1%253]/"),
            FixtureLink.Replace("sni=peer.example.invalid", "sni=%0Dpeer.example.invalid"),
            FixtureLink.Replace("sni=peer.example.invalid", "sni=127.0.0.1"),
            FixtureLink.Replace("obfs=salamander", "obfs=gecko"),
            FixtureLink.Replace("&obfs-password=fixture-obfs", ""),
            FixtureLink.Replace("&obfs=salamander", ""),
            FixtureLink.Replace("fixture%3Apassword", "private-fixture%ZZ"),
            FixtureLink.Replace("fixture%3Apassword", "private-fixture%ff"),
            FixtureLink.Replace("fixture%3Apassword", "private-fixture%0A"),
            FixtureLink.Replace("fixture%3Apassword", ""),
            "hy2://fixture@127.0.0.1",
            "tuic://fixture@peer.example.invalid"
        })
        {
            try { WindowsSingBoxHysteria2Check.BuildCheckConfig(input); }
            catch (ArgumentException error)
            {
                Assert(!error.Message.Contains("private-fixture", StringComparison.Ordinal) &&
                       !error.Message.Contains("peer.example.invalid", StringComparison.Ordinal));
                continue;
            }
            throw new Exception("Unsafe or unsupported Hysteria2 fixture accepted.");
        }

        // Passing schema validation does not make the stored link runnable.
        Assert(!SubscriptionImport.Parse(FixtureLink).Single().CanTunnel);
    }

    private static void Assert(bool condition)
    {
        if (!condition) throw new Exception("Windows Hysteria2 schema assertion failed.");
    }
}
