using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;

namespace NoraProxy.Windows.Core;

internal static class RemoteSubscription
{
    private const int MaxBytes = 512 * 1024;
    private static readonly UTF8Encoding SafeUtf8 = new(false, true);

    internal static async Task<IReadOnlyList<SubscriptionEntry>> DownloadAsync(string link, CancellationToken cancellation)
    {
        if (!Uri.TryCreate(link, UriKind.Absolute, out var original) || !AllowedUrl(original))
            throw new ArgumentException("فقط آدرس عمومی HTTPS برای تازه‌سازی اشتراک پشتیبانی می‌شود.");
        using var handler = new SocketsHttpHandler
        {
            AllowAutoRedirect = false, UseCookies = false, UseProxy = false,
            AutomaticDecompression = DecompressionMethods.GZip | DecompressionMethods.Deflate | DecompressionMethods.Brotli,
            MaxResponseHeadersLength = 16, ConnectTimeout = TimeSpan.FromSeconds(8),
            ConnectCallback = ConnectPublicAsync
        };
        using var http = new HttpClient(handler);
        return await DownloadWithClientAsync(http, original, cancellation);
    }

    internal static async Task<IReadOnlyList<SubscriptionEntry>> DownloadWithClientAsync(
        HttpClient http, Uri original, CancellationToken cancellation)
    {
        if (!AllowedUrl(original)) throw new InvalidDataException("آدرس اشتراک مجاز نیست.");
        using var deadline = CancellationTokenSource.CreateLinkedTokenSource(cancellation);
        deadline.CancelAfter(TimeSpan.FromSeconds(20));
        var token = deadline.Token;
        var target = original;
        for (int redirect = 0; redirect <= 3; redirect++)
        {
            using var request = new HttpRequestMessage(HttpMethod.Get, target);
            request.Headers.UserAgent.ParseAdd("NoraProxy-Windows");
            using var response = await http.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, token);
            if ((int)response.StatusCode is 301 or 302 or 303 or 307 or 308)
            {
                if (redirect == 3 || response.Headers.Location is not Uri loc ||
                    !Uri.TryCreate(target, loc, out var next) || !AllowedUrl(next) ||
                    !string.Equals(next.IdnHost, original.IdnHost, StringComparison.OrdinalIgnoreCase) ||
                    next.Port != original.Port)
                    throw new InvalidDataException("اشتراک به آدرس دیگری هدایت شد؛ آدرس نهایی HTTPS را وارد کنید.");
                target = next;
                continue;
            }
            if (!response.IsSuccessStatusCode) throw new InvalidDataException("سرور اشتراک پاسخ موفق نداد.");
            if (response.Content.Headers.ContentLength > MaxBytes) throw new InvalidDataException("پاسخ اشتراک بیش از حد بزرگ است.");
            if (string.Equals(response.Content.Headers.ContentType?.MediaType, "text/html", StringComparison.OrdinalIgnoreCase))
                throw new InvalidDataException("لینک به‌جای کانفیگ، صفحهٔ وب بازگرداند.");
            using var data = new MemoryStream();
            await using var stream = await response.Content.ReadAsStreamAsync(token);
            byte[] buffer = new byte[8192];
            try
            {
                int size;
                while ((size = await stream.ReadAsync(buffer, token)) != 0)
                {
                    if (data.Length + size > MaxBytes) throw new InvalidDataException("پاسخ اشتراک بیش از حد بزرگ است.");
                    data.Write(buffer, 0, size);
                }
                return ParsePayload(SafeUtf8.GetString(data.GetBuffer(), 0, (int)data.Length));
            }
            finally
            {
                CryptographicOperations.ZeroMemory(buffer);
                CryptographicOperations.ZeroMemory(data.GetBuffer());
            }
        }
        throw new InvalidDataException("تعداد تغییر مسیر اشتراک بیش از حد است.");
    }

    internal static IReadOnlyList<SubscriptionEntry> ParsePayload(string body)
    {
        if (body.Length > MaxBytes) throw new InvalidDataException("متن اشتراک بیش از حد بزرگ است.");
        var text = body.TrimStart('\uFEFF').Trim();
        if (!text.Contains("://", StringComparison.Ordinal))
        {
            try
            {
                string base64 = string.Concat(text.Where(c => !char.IsWhiteSpace(c))).Replace('-', '+').Replace('_', '/');
                if (base64.Length % 4 != 0) base64 = base64.PadRight((base64.Length + 3) / 4 * 4, '=');
                byte[] decoded = Convert.FromBase64String(base64);
                try { text = SafeUtf8.GetString(decoded).TrimStart('\uFEFF').Trim(); }
                finally { CryptographicOperations.ZeroMemory(decoded); }
            }
            catch (Exception ex) when (ex is FormatException or DecoderFallbackException) { }
        }

        var entries = new List<SubscriptionEntry>();
        var seen = new HashSet<string>(StringComparer.Ordinal);
        foreach (string line in text.Split('\n', StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries))
        {
            if (line.Length is < 8 or > 8192 || line.StartsWith('#') || !seen.Add(line)) continue;
            try
            {
                if (!Uri.TryCreate(line, UriKind.Absolute, out var uri) || uri.Scheme == Uri.UriSchemeHttps) continue;
                var parsed = SubscriptionImport.Parse(line);
                if (parsed.Count != 1 || parsed[0].Kind == "subscription") continue;
                var entry = parsed[0];
                string name = Uri.UnescapeDataString(uri.Fragment.TrimStart('#')).Trim();
                // Only user-facing titles come from fragments; never display URI credentials or nested URLs.
                name = string.Concat(name.EnumerateRunes().Where(r => Rune.GetUnicodeCategory(r) is not
                    (System.Globalization.UnicodeCategory.Control or System.Globalization.UnicodeCategory.Format))
                    .Take(60).Select(r => r.ToString()));
                if (name.Length == 0 || name.Contains("://", StringComparison.Ordinal))
                    name = $"کانفیگ {entry.Kind.ToUpperInvariant()} {entries.Count + 1}";
                entries.Add(entry with { DisplayName = name });
                if (entries.Count > 500) throw new InvalidDataException("بیش از ۵۰۰ کانفیگ در این اشتراک وجود دارد.");
            }
            catch (ArgumentException) { /* Skip unsupported individual entries; do not erase old data. */ }
        }
        if (entries.Count == 0) throw new InvalidDataException("هیچ کانفیگ پشتیبانی‌شده‌ای در این اشتراک پیدا نشد.");
        return entries;
    }

    internal static IReadOnlyList<SubscriptionEntry> ReplaceGroup(
        IReadOnlyList<SubscriptionEntry> current, Guid sourceId, IReadOnlyList<SubscriptionEntry> fresh)
    {
        if (fresh.Count == 0 || !current.Any(e => e.Id == sourceId && e.Kind == "subscription"))
            throw new InvalidDataException("اشتراک برای جایگزینی معتبر نیست.");
        var prior = current.Where(e => e.SourceSubscriptionId == sourceId)
            .GroupBy(e => (e.Kind, e.Value)).ToDictionary(g => g.Key, g => g.First());
        return current.Where(e => e.SourceSubscriptionId != sourceId).Concat(fresh.Select(e =>
            prior.TryGetValue((e.Kind, e.Value), out var priorEntry)
                ? priorEntry : e with { SourceSubscriptionId = sourceId })).ToArray();
    }

    private static bool AllowedUrl(Uri uri) =>
        uri.IsAbsoluteUri && uri.Scheme == Uri.UriSchemeHttps && uri.UserInfo.Length == 0 &&
        uri.Host.Length != 0 && !uri.IsLoopback &&
        (!IPAddress.TryParse(uri.IdnHost.Trim('[', ']'), out var address) || IsPublic(address));

    internal static bool IsPublic(IPAddress address)
    {
        if (address.IsIPv4MappedToIPv6) address = address.MapToIPv4();
        var b = address.GetAddressBytes();
        if (b.Length == 4)
            return b[0] is > 0 and < 224 and not (10 or 127) &&
                !(b[0] == 100 && b[1] is >= 64 and <= 127) &&
                !(b[0] == 169 && b[1] == 254) &&
                !(b[0] == 172 && b[1] is >= 16 and <= 31) &&
                !(b[0] == 192 && (b[1] == 168 || b[1] == 0 && b[2] is 0 or 2)) &&
                !(b[0] == 198 && (b[1] is 18 or 19 || b[1] == 51 && b[2] == 100)) &&
                !(b[0] == 203 && b[1] == 0 && b[2] == 113);
        return b.Length == 16 && (b[0] & 0xE0) == 0x20 &&
            !(b[0] == 0x20 && b[1] == 1 && (b[2] == 0 || b[2] == 0x0D && b[3] == 0xB8)) &&
            !(b[0] == 0x20 && b[1] == 2);
    }

    private static async ValueTask<Stream> ConnectPublicAsync(SocketsHttpConnectionContext context, CancellationToken token)
    {
        var addresses = await Dns.GetHostAddressesAsync(context.DnsEndPoint.Host, token);
        if (addresses.Length == 0 || addresses.Any(a => !IsPublic(a)))
            throw new HttpRequestException("نشانی اشتراک عمومی نیست.");
        foreach (var address in addresses.Take(8))
        {
            var socket = new Socket(address.AddressFamily, SocketType.Stream, ProtocolType.Tcp) { NoDelay = true };
            try
            {
                await socket.ConnectAsync(new IPEndPoint(address, context.DnsEndPoint.Port), token);
                return new NetworkStream(socket, ownsSocket: true);
            }
            catch (SocketException) { socket.Dispose(); }
            catch { socket.Dispose(); throw; }
        }
        throw new HttpRequestException("ارتباط با سرور اشتراک برقرار نشد.");
    }
}
