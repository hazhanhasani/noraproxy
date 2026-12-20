using System.ComponentModel;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text.Json;

namespace NoraProxy.Windows.Core;

internal sealed class WindowsXrayTunnel(string share) : IVpnEngine, ILiveXray
{
    private WindowsXrayBrokerClient? _broker;
    private readonly WindowsXrayVerification _verification = new();
    private bool _watchingAddresses;
    private bool _watchingAvailability;
    private WindowsDefaultRouteEvidence.Snapshot? _beforeStart;

    private static readonly IPAddress Target = IPAddress.Parse("1.1.1.1");
    private static readonly IPAddress V6 = IPAddress.Parse("2606:4700:4700::1111");

    public async Task StartAsync(CancellationToken cancellation)
    {
        cancellation.ThrowIfCancellationRequested();
        if (!OperatingSystem.IsWindows() || !Environment.Is64BitProcess)
            throw new TunnelError("برای تونل Xray نسخهٔ ۶۴ بیتی ویندوز لازم است.", "runtime_unavailable");
        if (NetworkInterface.GetAllNetworkInterfaces().Any(n => n.Name.Equals("NoraProxy", StringComparison.OrdinalIgnoreCase)))
            throw new TunnelError("رابط نورا از قبل در حال استفاده است. وضعیت اتصال قبلی را بررسی کنید.", "preparation_failed");
        try { _ = WindowsXrayBrokerProtocol.CheckedBrokerPath(); }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            throw new TunnelError("موتور امن نصب یا تأیید نشد. بستهٔ موتور ویندوز همین نسخه را بررسی کنید.", "runtime_unavailable");
        }
        // Capture existing host state before asking for UAC or starting the protected broker.
        try
        {
            _beforeStart = WindowsDefaultRouteEvidence.Capture("NoraProxy");
            NetworkChange.NetworkAddressChanged += OnNetworkAddressChanged;
            _watchingAddresses = true;
            NetworkChange.NetworkAvailabilityChanged += OnNetworkAvailabilityChanged;
            _watchingAvailability = true;
        }
        catch (Exception ex) when (ex is IOException or NetworkInformationException or PlatformNotSupportedException)
        {
            StopWatchingNetwork();
            throw new TunnelError("وضعیت اولیهٔ مسیر و DNS قابل بررسی نیست.", "preparation_failed");
        }
        try { _broker = await WindowsXrayBrokerClient.StartAsync(share, cancellation); }
        catch (Win32Exception ex) when (ex.NativeErrorCode == 1223)
        {
            throw new TunnelError("مجوز اجرای موتور تأیید نشد.", "vpn_permission_denied");
        }
        catch (OperationCanceledException) when (cancellation.IsCancellationRequested) { throw; }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or Win32Exception or OperationCanceledException)
        {
            throw new TunnelError("ارتباط امن با موتور برقرار نشد. نصب و مجوز ویندوز را بررسی کنید.");
        }
    }

    internal static bool OwnedRoutes(uint? v4, uint? best4, uint? v6, uint? best6) =>
        v4 is > 0 && v4 == best4 && v6 is > 0 && v6 == best6;

    private void OnNetworkAddressChanged(object? sender, EventArgs args) => _verification.NetworkChanged();
    private void OnNetworkAvailabilityChanged(object? sender, NetworkAvailabilityEventArgs args) => _verification.NetworkChanged();

    private void StopWatchingNetwork()
    {
        try { if (_watchingAddresses) NetworkChange.NetworkAddressChanged -= OnNetworkAddressChanged; }
        catch (Exception e) when (e is NetworkInformationException or PlatformNotSupportedException) { }
        try { if (_watchingAvailability) NetworkChange.NetworkAvailabilityChanged -= OnNetworkAvailabilityChanged; }
        catch (Exception e) when (e is NetworkInformationException or PlatformNotSupportedException) { }
        _watchingAddresses = _watchingAvailability = false;
    }

    private static WindowsXrayVerification.Route? OwnedInterface()
    {
        var index = WindowsTunRouteEvidence.AdapterInterface("NoraProxy", AddressFamily.InterNetwork);
        var index6 = WindowsTunRouteEvidence.AdapterInterface("NoraProxy", AddressFamily.InterNetworkV6);
        if (!OwnedRoutes(index, WindowsTunRouteEvidence.BestInterface(Target), index6, WindowsTunRouteEvidence.BestInterface(V6)))
            return null;
        var adapter = NetworkInterface.GetAllNetworkInterfaces().FirstOrDefault(n =>
            n.OperationalStatus == OperationalStatus.Up && string.Equals(n.Name, "NoraProxy", StringComparison.OrdinalIgnoreCase));
        if (adapter is null || index is null || index6 is null) return null;
        var properties = adapter.GetIPProperties();
        // Bind both observed indices to the same named adapter identity, not to
        // a merely matching index discovered before a network transition.
        if (properties.GetIPv4Properties()?.Index != index || properties.GetIPv6Properties()?.Index != index6 ||
            !properties.DnsAddresses.Contains(Target) || !properties.DnsAddresses.Contains(V6)) return null;
        return new WindowsXrayVerification.Route(index.Value, index6.Value, adapter.Id);
    }

    internal static bool ValidAnswer(ReadOnlyMemory<byte> response)
    {
        try
        {
            using var json = JsonDocument.Parse(response, new JsonDocumentOptions { MaxDepth = 8 });
            var root = json.RootElement;
            return root.ValueKind == JsonValueKind.Object &&
                root.TryGetProperty("Status", out var status) && status.ValueKind == JsonValueKind.Number &&
                status.TryGetInt32(out int code) && code == 0 &&
                root.TryGetProperty("Answer", out var replies) && replies.ValueKind == JsonValueKind.Array &&
                replies.EnumerateArray().Any(a => a.ValueKind == JsonValueKind.Object &&
                    a.TryGetProperty("name", out var n) && n.ValueKind == JsonValueKind.String &&
                    n.GetString()?.TrimEnd('.').Equals("example.com", StringComparison.OrdinalIgnoreCase) == true &&
                    a.TryGetProperty("type", out var type) && type.ValueKind == JsonValueKind.Number &&
                    type.TryGetInt32(out var record) && record == 1 &&
                    a.TryGetProperty("data", out var ip) && ip.ValueKind == JsonValueKind.String &&
                    IPAddress.TryParse(ip.GetString(), out var parsed) && parsed.AddressFamily == AddressFamily.InterNetwork);
        }
        catch (JsonException) { return false; }
    }

    // IP_UNICAST_IF takes a Windows interface index in network byte order. No system
    // proxy, automatic redirect, external hostname lookup or alternate socket is used.
    private static async Task<bool> ProbeAsync(uint index, CancellationToken token)
    {
        using var limit = CancellationTokenSource.CreateLinkedTokenSource(token);
        limit.CancelAfter(TimeSpan.FromSeconds(7));
        using var handler = new SocketsHttpHandler {
            UseCookies = false, UseProxy = false, AllowAutoRedirect = false,
            MaxResponseHeadersLength = 16,
            ConnectCallback = async (_, ct) =>
            {
                var socket = new Socket(AddressFamily.InterNetwork, SocketType.Stream, ProtocolType.Tcp);
                try
                {
                    socket.SetSocketOption(SocketOptionLevel.IP, (SocketOptionName)31, IPAddress.HostToNetworkOrder(checked((int)index)));
                    await socket.ConnectAsync(new IPEndPoint(Target, 443), ct);
                    return new NetworkStream(socket, ownsSocket: true);
                }
                catch { socket.Dispose(); throw; }
            }
        };
        using var http = new HttpClient(handler) { MaxResponseContentBufferSize = 16384 };
        try
        {
            using var request = new HttpRequestMessage(HttpMethod.Get,
                "https://cloudflare-dns.com/dns-query?name=example.com&type=A");
            request.Headers.Accept.ParseAdd("application/dns-json");
            using var response = await http.SendAsync(request, limit.Token);
            return response.StatusCode == HttpStatusCode.OK &&
                ValidAnswer(await response.Content.ReadAsByteArrayAsync(limit.Token));
        }
        catch (OperationCanceledException) when (!token.IsCancellationRequested) { return false; }
        catch (Exception e) when (e is IOException or HttpRequestException or SocketException) { return false; }
    }

    public async Task<bool> TrySwitchAsync(SubscriptionEntry next, CancellationToken token)
    {
        if (!next.CanUseXray || !WindowsXrayProfile.SupportsSwitch(share) ||
            _broker?.IsRunning != true || OwnedInterface() == null) return false;
        _verification.Clear();
        return await _broker.TrySwitchAsync(next.Value, token);
    }

    public async Task<string?> ObserveAsync(CancellationToken cancellation)
    {
        cancellation.ThrowIfCancellationRequested();
        var broker = _broker;
        if (broker?.IsRunning != true)
            throw new TunnelError("ارتباط با موتور قطع شد. اتصال را دوباره برقرار کنید.", "underlying_network_lost");
        var before = _verification.Capture(OwnedInterface());
        if (before.Route is not { } route) { _verification.Clear(); return null; }
        if (_verification.CanReuse(before, Environment.TickCount64)) return "Xray · مسیر و پاسخ تأیید شد";
        if (!await ProbeAsync(route.IPv4, cancellation) || broker.IsRunning != true ||
            !_verification.Record(before, _verification.Capture(OwnedInterface()), Environment.TickCount64))
        {
            _verification.Clear();
            return null;
        }
        return "Xray · مسیر و پاسخ تأیید شد";
    }

    public async ValueTask DisposeAsync()
    {
        StopWatchingNetwork();
        _verification.Clear();
        var broker = Interlocked.Exchange(ref _broker, null);
        if (broker == null) return;
        try
        {
            await broker.DisposeAsync();
            for (int i = 0; i < 30; i++)
            {
                bool ownedAdapterStillUp = NetworkInterface.GetAllNetworkInterfaces().Any(n =>
                    n.OperationalStatus == OperationalStatus.Up &&
                    string.Equals(n.Name, "NoraProxy", StringComparison.OrdinalIgnoreCase));
                if (!ownedAdapterStillUp && _beforeStart is { } before)
                {
                    try
                    {
                        if (WindowsDefaultRouteEvidence.Restored(before,
                                WindowsDefaultRouteEvidence.Capture("NoraProxy"), ownedAdapterStillUp)) return;
                    }
                    catch (Exception e) when (e is IOException or NetworkInformationException) { }
                }
                await Task.Delay(150);
            }
        }
        catch (Exception) { /* Surface only a fixed message. */ }
        throw new TunnelError("بازگشت مسیرهای پیش‌فرض و DNS پس از قطع تأیید نشد. وضعیت شبکهٔ ویندوز را بررسی کنید.", "tunnel_stop_failed");
    }
}
