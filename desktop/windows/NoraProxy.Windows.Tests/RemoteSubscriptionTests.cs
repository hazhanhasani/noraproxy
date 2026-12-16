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
        static void Require(bool result, string failure) { if (!result) throw new Exception(failure); }
        Require(parsed.Count == 2 && parsed[0].DisplayName == "Germany" && parsed[1].DisplayName == "Netherlands", "Did not parse supported lines, names or deduplicate.");
        var encoded = Convert.ToBase64String(Encoding.UTF8.GetBytes(payload)).TrimEnd('=').Replace('+', '-').Replace('/', '_');
        Require(RemoteSubscription.ParsePayload(encoded).Count == 2, "URL-safe Base64 subscription failed.");
        var source = SubscriptionImport.Parse("https://sub.example.invalid/config?token=EXAMPLE")[0];
        var manual = SubscriptionImport.Parse(vless)[0];
        var saved = RemoteSubscription.ReplaceGroup([source, manual], source.Id, parsed);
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
            return new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(encoded) };
        })))
        {
            var loaded = await RemoteSubscription.DownloadWithClientAsync(valid, new Uri(source.Value), CancellationToken.None);
            Require(loaded.Count == 2, "Fetch-to-parse did not return configurations.");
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
