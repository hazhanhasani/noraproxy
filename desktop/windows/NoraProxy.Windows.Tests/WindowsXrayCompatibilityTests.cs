using NoraProxy.Windows.Core;

internal static class WindowsXrayCompatibilityTests
{
    private const string id = "11111111-1111-4111-8111-111111111111";
    private const string privateHost = "private.fixture.invalid";
    private const string privateLabel = "private-label-fixture";

    internal static void Run()
    {
        const string link = "vless://" + id + "@" + privateHost + ":443?security=tls&type=ws#";
        var sample = link + privateLabel;
        var valid = Entry("vless", sample);
        Assert(valid.CanUseXray && valid.CanTunnel && valid.TunnelCompatibilityMessage is null);
        Reject(sample.Replace("type=ws", "type=quic"), XrayCompatibilityIssue.Transport);
        Reject(sample.Replace("security=tls", "security=none"), XrayCompatibilityIssue.SecurityMode);
        Reject(sample.Replace("security=tls", "security=reality"), XrayCompatibilityIssue.TransportSecurityPair);
        Reject(sample.Replace("#", "&allowInsecure=1#"), XrayCompatibilityIssue.CertificateVerification);
        Reject(sample.Replace("#", "&fixturePassword=never-leak-fixture#"), XrayCompatibilityIssue.UnsupportedOption);
        Reject(sample.Replace("#", "&sni=bad%20name#"), XrayCompatibilityIssue.SecurityServerName);
        Reject(sample.Replace("#", "&path=relative#"), XrayCompatibilityIssue.TransportParameters);
        Reject(sample.Replace("#", "&encryption=unsupported#"), XrayCompatibilityIssue.Encryption);
        Reject(sample.Replace(id, "invalid"), XrayCompatibilityIssue.Malformed);

        var ss = "ss://aes-128-gcm:never-leak-fixture@" + privateHost + ":443";
        Reject(ss + "?plugin=unknown", XrayCompatibilityIssue.Plugin, "ss");
        Reject(ss.Replace("aes-128-gcm", "unsupported"), XrayCompatibilityIssue.Encryption, "ss");
        var vmess = "vmess://" + Convert.ToBase64String(System.Text.Encoding.UTF8.GetBytes(
            $"{{\"v\":2,\"add\":\"{privateHost}\",\"port\":443,\"id\":\"{id}\",\"net\":\"grpc\",\"tls\":\"tls\"}}"));
        Reject(vmess, XrayCompatibilityIssue.Transport, "vmess");

        var hy2 = Entry("hy2", "hy2://never-leak-fixture@" + privateHost + ":443");
        var json = Entry("json-vless", "{}");
        Assert(!hy2.CanTunnel && hy2.TunnelCompatibilityMessage!.Contains("Hysteria2", StringComparison.Ordinal));
        Assert(!json.CanTunnel && json.TunnelCompatibilityMessage!.Contains("JSON", StringComparison.Ordinal));
        Assert(!System.Text.Json.JsonSerializer.Serialize(valid).Contains("TunnelCompatibilityMessage", StringComparison.Ordinal));

        static SubscriptionEntry Entry(string kind, string value) =>
            new(Guid.NewGuid(), kind, privateLabel, value, DateTimeOffset.UtcNow);
        static void Assert(bool condition)
        {
            if (!condition) throw new Exception("Windows Xray compatibility assertion failed.");
        }
        static void Reject(string value, XrayCompatibilityIssue expected, string kind = "vless")
        {
            var entry = Entry(kind, value);
            try { WindowsXrayProfile.BuildTun(value); }
            catch (XrayCompatibilityException ex)
            {
                Assert(ex.Issue == expected);
                Assert(!entry.CanTunnel && entry.TunnelCompatibilityMessage == ex.Message);
                Assert(!ex.Message.Contains("private", StringComparison.Ordinal) &&
                       !ex.Message.Contains("never-leak", StringComparison.Ordinal) &&
                       !ex.Message.Contains("fixturePassword", StringComparison.Ordinal) &&
                       !ex.Message.Contains(id, StringComparison.Ordinal));
                return;
            }
            throw new Exception("Windows Xray accepted an incompatible fixture.");
        }
    }
}
