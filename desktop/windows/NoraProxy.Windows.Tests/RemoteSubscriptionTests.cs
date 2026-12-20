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
        const string vless = "vless://11111111-1111-4111-8111-111111111111@example.invalid:443?security=tls#Germany";
        const string trojan = "trojan://FIXTURE@example.invalid:443#Netherlands";
        string payload = string.Join('\n', vless, "# synthetic", "https://ignored.example.invalid/nested", vless, trojan);
        var parsed = RemoteSubscription.ParsePayload(payload);
        var paused = RemoteSubscription.ParsePayload(vless + "\nopenvpn://test.example.invalid:443");
        Require(paused.Count == 1 && paused.Skipped == 1, "Archived profiles must not enter the active group.");
        static void Require(bool result, string failure) { if (!result) throw new Exception(failure); }
        Require(parsed.Count == 2 && parsed[0].DisplayName == "Germany" && parsed[1].DisplayName == "Netherlands", "Did not parse supported lines, names or deduplicate.");
        var withProviderLabels = RemoteSubscription.ParsePayload(string.Join('\n', vless, "GB 141.24", "Days 4",
            "vless://11111111-1111-4111-8111-111111111111@127.0.0.1:443#GB%20141.24",
            "trojan://FIXTURE@0.0.0.0:443#Days%204",
            "vless://11111111-1111-4111-8111-111111111111@edge.example.invalid:443#GB%20141.24",
            "vless://11111111-1111-4111-8111-111111111111@localhost:443#GB%20Lab"));
        Require(withProviderLabels.Count == 3 && withProviderLabels.Skipped == 0 &&
            withProviderLabels.Any(e => e.DisplayName == "GB 141.24") &&
            withProviderLabels.Any(e => e.DisplayName == "GB Lab"),
            "Provider quota placeholders leaked into Locations, or real profiles were discarded.");
        Require(LocationCountry.Identify("GB 141.24") == null &&
            LocationCountry.Identify("Days 4") == null &&
            LocationCountry.Identify("GB London")?.Code == "GB" &&
            LocationCountry.Identify("GB")?.Code == "GB", "Quota text must not be interpreted as a UK flag.");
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
        var edited = RemoteSubscription.ReplaceSource(saved, source, "نام تازه",
            "https://new.example.invalid/config", RemoteSubscription.ParsePayload(vless + "\n" + trojan));
        Require(edited.Single(e => e.Id == source.Id) is { DisplayName: "نام تازه", Value: "https://new.example.invalid/config" } &&
            edited.Where(e => e.SourceSubscriptionId == source.Id).Select(e => e.Id)
                .SequenceEqual(saved.Where(e => e.SourceSubscriptionId == source.Id).Select(e => e.Id)),
            "A successful source edit lost its identity or unchanged routes.");
        try
        {
            _ = RemoteSubscription.ReplaceSource(saved, source, "نباید ذخیره شود", "https://other.example.invalid/config",
                RemoteSubscription.ParsePayload(vless + "\nunsupported://entry"));
            throw new Exception("Committed an incomplete provider change.");
        }
        catch (InvalidDataException) { }
        Require(saved.Single(e => e.Id == source.Id).Value == source.Value,
            "A failed source edit changed the original group.");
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
            var detail = usage!.Details("اشتراک آزمایشی", 2);
            Require(usage.FetchedAt.HasValue && detail.Contains("بارگیری") &&
                detail.Contains("بارگذاری") && detail.Contains("درصد مصرف: ۵۰٪") &&
                detail.Contains("مسیر قابل‌انتخاب: ۲") && !detail.Contains("https://"),
                "Subscription details were missing, fabricated, or contained a URL.");
            Require(new SubscriptionUsage(null, null, null, long.MaxValue)
                .Details("آزمایشی", 0).Contains("تاریخ انقضا: نامعتبر"),
                "An out-of-range expiry must not crash the Home card.");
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
