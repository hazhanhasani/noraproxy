using System.Net;
using System.Net.Http;
using System.Text;
using NoraProxy.Windows.Core;

internal static class RemoteSubscriptionTests
{
    private sealed class Script(Func<int, Uri, HttpResponseMessage> reply) : HttpMessageHandler
    {
        private int calls;
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken token) =>
            Task.FromResult(reply(++calls, request.RequestUri!));
    }

    internal static async Task RunAsync()
    {
        string PanelKey() => Convert.ToBase64String(System.Security.Cryptography.RandomNumberGenerator.GetBytes(32));
        string fixture = $"[Interface]\nAddress=10.10.0.2/32\nPrivateKey={PanelKey()}\n[Peer]\nPublicKey={PanelKey()}\nEndpoint=example.org:51820\nAllowedIPs=0.0.0.0/0";
        string json = System.Text.Json.JsonSerializer.Serialize(new { data = new { configs = new[] {
            new { protocol = "wireguard", config = fixture, remark = "Panel" }
        } } });
        var panel = SubscriptionImport.Parse("matelink://import?url=https://example.org/api/sub/demo").Single();
        using (var client = new HttpClient(new Script((_, _) => new HttpResponseMessage(HttpStatusCode.OK) {
            Content = new StringContent(json, Encoding.UTF8, "application/json")
        })))
        {
            foreach (var address in new[] { panel.Value, "https://example.org/ordinary" })
            {
                var response = await RemoteSubscription.DownloadWithClientAsync(client, new Uri(address), CancellationToken.None);
                var child = RemoteSubscription.ReplaceGroup([panel], panel.Id, response).Single(x => x.SourceSubscriptionId == panel.Id);
                Require(child.CanTunnel == (address == panel.Value), "Unexpected panel eligibility");
            }
        }
        const string vless = "vless://11111111-1111-4111-8111-111111111111@example.invalid:443?security=tls#Germany";
        const string trojan = "trojan://FIXTURE@example.invalid:443#Netherlands";
        string payload = string.Join('\n', vless, "# synthetic", "https://ignored.example.invalid/nested", vless, trojan);
        var parsed = RemoteSubscription.ParsePayload(payload);
        var paused = RemoteSubscription.ParsePayload(vless + "\nopenvpn://test.example.invalid:443");
        Require(paused.Count == 1 && paused.Skipped == 1, "Archived profiles must not enter the active group.");
        static void Require(bool result, string failure) { if (!result) throw new Exception(failure); }
        Require(parsed.Count == 2 && parsed[0].DisplayName == "Germany" && parsed[1].DisplayName == "Netherlands", "Did not parse supported lines, names or deduplicate.");
        var encoded = Convert.ToBase64String(Encoding.UTF8.GetBytes(payload)).TrimEnd('=').Replace('+', '-').Replace('/', '_');
        Require(RemoteSubscription.ParsePayload(encoded).Count == 2, "URL-safe Base64 subscription failed.");
        var offline = Convert.ToBase64String(Encoding.UTF8.GetBytes(vless + "\n" + trojan));
        Require(SubscriptionImport.Parse(offline).Count == 2, "Offline import must preserve both profiles.");
        Require(WindowsXrayProfile.Endpoint(vless) == ("example.invalid", 443), "Wrong VLESS probe destination.");
        Require(WindowsXrayProfile.Endpoint(trojan) == ("example.invalid", 443), "Wrong Trojan probe destination.");
        try
        {
            using var unexpected = await RemoteSubscription.ConnectEndpointAsync("127.0.0.1", 443, CancellationToken.None);
            throw new Exception("Private destination allowed.");
        }
        catch (HttpRequestException) { }
        string B64(string value) => Convert.ToBase64String(Encoding.UTF8.GetBytes(value)).TrimEnd('=');
        string vmess = "vmess://" + B64("""{"add":"vm.example.invalid","port":"443","id":"fixture","ps":"🇫🇷 Paris"}""");
        string ss = "ss://" + B64("aes-256-gcm:fixture") + "@edge.example.invalid:443#SS";
        string ssLegacy = "ss://" + B64("aes-256-gcm:fixture@legacy.example.invalid:443") + "#Legacy";
        var mixed = RemoteSubscription.ParsePayload(string.Join('\n', vless, vmess, ss, ssLegacy, trojan,
            "hy2://fixture@edge.example.invalid:443#HY", "tuic://fixture@edge.example.invalid:8443#TU",
            "socks5://edge.example.invalid:1080#SOCKS", "not-a-profile", "file:///private"));
        Require(mixed.Count == 8 && mixed.Skipped == 2 && mixed[1].DisplayName == "🇫🇷 Paris" &&
            mixed.Any(e => e.Kind == "hysteria2") && mixed.Any(e => e.Kind == "socks5"), "Mixed links weren't classified accurately.");
        var structured = RemoteSubscription.ParsePayload("""
            {"outbounds":[{"protocol":"vmess","tag":"NL","settings":{}},{"protocol":"freedom"},
            {"type":"trojan","tag":"FR","server":"edge.example.invalid"}],"routing":{"rules":[]}}
            """);
        Require(structured.Count == 2 && structured.Skipped == 1 && structured[0].Kind == "json-vmess" &&
            !structured.Any(e => e.CanTunnel || e.Value.Contains("routing")), "Structured data was not isolated from engines.");
        var source = SubscriptionImport.Parse("https://sub.example.invalid/config?token=EXAMPLE")[0];
        var manual = SubscriptionImport.Parse(vless)[0];
        var saved = RemoteSubscription.ReplaceGroup([source, manual], source.Id, parsed);
        var incomplete = RemoteSubscription.ReplaceGroup(saved, source.Id, RemoteSubscription.ParsePayload(vless + "\nunsupported://entry"));
        Require(incomplete.Any(e => e.Kind == "trojan"), "Partial response deleted prior profile.");
        var refreshed = RemoteSubscription.ReplaceGroup(saved, source.Id, RemoteSubscription.ParsePayload(vless));
        Require(refreshed.Count == 3 && refreshed.Any(e => e.Id == manual.Id) &&
            refreshed.Single(e => e.SourceSubscriptionId == source.Id).Id == saved.Single(e => e.SourceSubscriptionId == source.Id && e.Kind == "vless").Id,
            "Refresh replaced a stable ID or touched a manually imported profile.");
        Require(!RemoteSubscription.IsPublic(IPAddress.Parse("127.0.0.1")) &&
            !RemoteSubscription.IsPublic(IPAddress.Parse("::ffff:10.0.0.1")) &&
            !RemoteSubscription.IsPublic(IPAddress.Parse("169.254.169.254")) &&
            !RemoteSubscription.IsPublic(IPAddress.Parse("fd00::1")) &&
            RemoteSubscription.IsPublic(IPAddress.Parse("1.1.1.1")), "Address policy failed.");
        using (var valid = new HttpClient(new Script((n, uri) =>
        {
            if (n == 1)
            {
                var redirect = new HttpResponseMessage(HttpStatusCode.Redirect);
                redirect.Headers.Location = new Uri("/same-host", UriKind.Relative);
                return redirect;
            }
            Require(uri.AbsolutePath == "/same-host", "Did not follow bounded same-origin redirect.");
            var response = new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(encoded) };
            response.Headers.TryAddWithoutValidation("Subscription-Userinfo",
                "upload=512; download=512; total=2048; expire=87401");
            return response;
        })))
        {
            var loaded = await RemoteSubscription.DownloadWithClientAsync(valid, new Uri(source.Value), CancellationToken.None);
            Require(loaded.Count == 2, "Fetch-to-parse did not return configurations.");
            var usage = RemoteSubscription.ReplaceGroup([source], source.Id, loaded).Single(e => e.Id == source.Id).Usage;
            Require(usage?.Traffic() == "۱٫۰ کیلوبایت باقی‌مانده" && usage.Percent == 50 &&
                usage.Validity(1000) == "۲ روز باقی‌مانده" && usage.Validity(87401) == "منقضی شده",
                "Quota, usage percentage, expiry or Persian formatting diverged from Android.");
            Require(SubscriptionUsage.Parse(["total=1; total=2"]) == null &&
                SubscriptionUsage.Parse(["expire=-10"]) == null && SubscriptionUsage.Parse(["total=1" + new string('0', 1100)]) == null,
                "Malformed usage metadata accepted.");
            Require(SubscriptionUsage.Parse(["total=0; expire=0"])?.Traffic() == "حجم نامحدود" &&
                SubscriptionUsage.Parse(["upload=9223372036854775807;download=9;total=2048"])?.Percent == 100,
                "Unlimited or saturated usage failed.");
        }
        using (var bad = new HttpClient(new Script((n, _) =>
        {
            Require(n == 1, "Followed an unsafe redirect.");
            var redirect = new HttpResponseMessage(HttpStatusCode.Redirect);
            redirect.Headers.Location = new Uri("https://other.example.invalid/destination");
            return redirect;
        })))
        {
            try
            {
                await RemoteSubscription.DownloadWithClientAsync(bad, new Uri(source.Value), CancellationToken.None);
                throw new Exception("Accepted a cross-origin redirect.");
            }
            catch (InvalidDataException) { }
        }
        try { RemoteSubscription.ParsePayload("not a configuration"); throw new Exception("Accepted invalid subscription."); }
        catch (InvalidDataException) { }
        Console.WriteLine("Windows remote subscription transfer, decoding, address policy and group replacement tests passed.");
    }
}
