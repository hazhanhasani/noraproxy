using System.IO;
using System.Net;
using System.Security.Cryptography;
using Renci.SshNet;
using Renci.SshNet.Common;

namespace NoraProxy.Windows.Core;

internal sealed class TunnelError(string text, string code = "native_start_failed") : Exception(text)
{
    internal string Code { get; } = code;
}

internal static class WindowsTunnel
{
    internal static async Task RunAsync(SubscriptionEntry entry, Action<string,string> report, CancellationToken token, string? localXrayRequest = null,
        WindowsRouteSwitch? routes = null, Action? routeVerified = null)
    {
        if (!entry.CanTunnel) throw new TunnelError("کانفیگ یا روش انتقال پشتیبانی نمی‌شود.", "invalid_configuration");
        if (!entry.CanUseXray) NativeProfile.Validate(entry.Kind, entry.Value);
        var directory = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "NoraProxy");
        Directory.CreateDirectory(directory);
        using var owner = new FileStream(Path.Combine(directory, "session.lock"), FileMode.OpenOrCreate,
            FileAccess.ReadWrite, FileShare.None, 1, FileOptions.DeleteOnClose);
        await RunEngineAsync(entry, report, token, item => CreateEngine(item, localXrayRequest), localXrayRequest != null, routes, routeVerified);
    }

    private static IVpnEngine CreateEngine(SubscriptionEntry entry, string? localXrayRequest)
    {
        return entry.Kind switch {
            "vless" or "vmess" or "trojan" or "ss" when entry.CanUseXray => new WindowsXrayTunnel(localXrayRequest ?? entry.Value),
            "ssh" => new WindowsSshVpn(entry.Value),
            "wireguard" when localXrayRequest != null => new WindowsXrayTunnel(localXrayRequest),
            "wireguard" => new WindowsWireGuard(entry.Value),
            _ => throw new TunnelError("موتور این پروتکل در دسترس نیست.")
        };
    }

    // The test seam substitutes only the engine boundary.
    internal static async Task RunEngineAsync(SubscriptionEntry entry, Action<string,string> report,
        CancellationToken token, Func<SubscriptionEntry, IVpnEngine> createEngine, bool usesBroker = false,
        WindowsRouteSwitch? routes = null, Action? routeVerified = null)
    {
        int failures = 0;
        while (true)
        {
            token.ThrowIfCancellationRequested();
            report("در حال اتصال", entry.DisplayName);
            try
            {
                await using IVpnEngine engine = createEngine(entry);
                using var start = CancellationTokenSource.CreateLinkedTokenSource(token);
                start.CancelAfter(TimeSpan.FromSeconds(45));
                await engine.StartAsync(start.Token);
                start.Token.ThrowIfCancellationRequested();
                start.CancelAfter(Timeout.InfiniteTimeSpan);
                long? waiting = Environment.TickCount64, healthy = null;
                string? previous = null;
                int misses = 0;
                bool verifiedOnce = false, kept = false;
                while (true)
                {
                    token.ThrowIfCancellationRequested();
                    string? state;
                    using (var observation = CancellationTokenSource.CreateLinkedTokenSource(token))
                    {
                        observation.CancelAfter(TimeSpan.FromSeconds(30));
                        state = await engine.ObserveAsync(observation.Token);
                        // A native call may return its last result after cancellation.
                        observation.Token.ThrowIfCancellationRequested();
                    }
                    if (state == null)
                    {
                        healthy = null;
                        if (verifiedOnce) misses++;
                        waiting ??= Environment.TickCount64;
                        if (Environment.TickCount64 - waiting >= 45000)
                        {
                            if (usesBroker || entry.CanUseXray || entry.Kind == "ssh") throw new TunnelError("پاسخ امن از مسیر تونل تأیید نشد.", "active_route_probe_failed");
                            if (entry.Kind == "wireguard" && failures >= 3)
                                throw new TunnelError("تبادل کلید همتاها تأیید نشد.", "wireguard_unconfirmed");
                            throw new TimeoutException();
                        }
                        if (previous != null) report("بازیابی اتصال", entry.DisplayName);
                    }
                    else
                    {
                        waiting = null;
                        healthy ??= Environment.TickCount64;
                        if (Environment.TickCount64 - healthy > 60000) failures = 0;
                        if (!verifiedOnce) routeVerified?.Invoke();
                        verifiedOnce = true;
                        misses = 0;
                        if (previous != state) report("VPN متصل", kept ? "سرور جدید پاسخ نداد. مسیر قبلی تأیید شد." : state);
                        kept = false;
                    }
                    previous = state;
                    int delay = state == null ? 800 : 4000;
                    if (routes == null || !entry.CanUseXray || engine is not ILiveXray live)
                    {
                        await Task.Delay(delay, token);
                        continue;
                    }
                    var next = await routes.NextAsync(entry, delay, misses, token);
                    if (next == null || next.Id == entry.Id) continue;
                    var changed = await routes.TryAsync(live, next, token);
                    if (!changed.HasValue) continue;
                    if (changed.Value)
                    {
                        entry = next;
                        waiting = Environment.TickCount64;
                        misses = 0;
                    }
                    // Both a committed trial and a rejected one require fresh
                    // evidence from the adapter before presenting "connected".
                    kept = !changed.Value;
                    previous = null;
                    healthy = null;
                    report("بررسی مسیر", kept ? "سرور جدید پاسخ نداد. در حال بررسی مسیر قبلی…" : entry.DisplayName);
                }
            }
            catch (Exception ex) when (!token.IsCancellationRequested &&
                ex is TimeoutException or IOException or SshConnectionException or System.Net.Sockets.SocketException or OperationCanceledException)
            {
                // Do not loop consent prompts for privileged starts. The live broker
                // already gets a bounded recovery window for interrupted connectivity.
                if (usesBroker || entry.CanUseXray || entry.Kind == "ssh") throw new TunnelError("اتصال موتور برقرار نشد. دوباره تلاش کنید.", "confirmation_timeout");
                if (++failures > 3) throw new TunnelError("تأیید اتصال ممکن نشد. شبکه و سرور را بررسی کنید.", "auto_recovery_failed");
                report("بازیابی اتصال", entry.DisplayName);
                await Task.Delay(TimeSpan.FromSeconds(1 << failures), token);
            }
        }
    }
}

internal sealed class WindowsSshVpn(string text) : IVpnEngine
{
    private readonly WindowsSsh transport = new(text);
    private WindowsXrayTunnel? tunnel;

    public async Task StartAsync(CancellationToken cancellation)
    {
        // Establish the pinned SSH transport on the original network before TUN.
        await transport.StartAsync(cancellation);
        cancellation.ThrowIfCancellationRequested();
        tunnel = new WindowsXrayTunnel(WindowsXrayProfile.SshPrefix +
            transport.ProxyPort.ToString(System.Globalization.CultureInfo.InvariantCulture) + "/" + transport.Dns);
        await tunnel.StartAsync(cancellation);
    }

    public async Task<string?> ObserveAsync(CancellationToken cancellation)
    {
        await transport.ObserveAsync(cancellation);
        if (tunnel == null || await tunnel.ObserveAsync(cancellation) == null) return null;
        await transport.ObserveAsync(cancellation);
        return "SSH VPN · مسیر و پاسخ تأیید شد · TCP و DNS";
    }

    public async ValueTask DisposeAsync()
    {
        try { if (tunnel != null) await tunnel.DisposeAsync(); }
        finally { await transport.DisposeAsync(); }
    }
}

internal sealed class WindowsSsh(string text) : IVpnEngine
{
    // RSA keys are usable with SHA-2. Do not send an initial SHA-1 request to servers
    // that disconnect clients immediately on a disabled public key algorithm.
    private sealed class ModernKey(PrivateKeyFile key) : IPrivateKeySource
    {
        public IReadOnlyCollection<Renci.SshNet.Security.HostAlgorithm> HostKeyAlgorithms { get; } =
            key.HostKeyAlgorithms.Where(algorithm => algorithm.Name is not ("ssh-rsa" or "ssh-dss")).ToArray();
        public void Dispose() => key.Dispose();
    }

    private SshClient? client;
    private PrivateKeyFile? key;
    private ForwardedPortDynamic? socks;
    internal string Dns { get; private set; } = "1.1.1.1";
    internal int ProxyPort => checked((int)(socks?.BoundPort ?? 0));

    public async Task StartAsync(CancellationToken cancellation)
    {
        var spec = NativeProfile.ParseSsh(text);
        Dns = spec.Dns;
        AuthenticationMethod method;
        if (spec.PrivateKey != null)
        {
            try
            {
                using var stream = new MemoryStream(spec.PrivateKey);
                key = new PrivateKeyFile(stream, spec.Passphrase);
                method = new PrivateKeyAuthenticationMethod(spec.User, new ModernKey(key));
            }
            finally { CryptographicOperations.ZeroMemory(spec.PrivateKey); }
        }
        else method = new PasswordAuthenticationMethod(spec.User, spec.Password!);
        var info = new ConnectionInfo(spec.Server.IdnHost, spec.Server.Port == -1 ? 22 : spec.Server.Port, spec.User, method)
            { Timeout = TimeSpan.FromSeconds(15), RetryAttempts = 1 };
        info.HostKeyAlgorithms.Remove("ssh-rsa");
        info.HostKeyAlgorithms.Remove("ssh-dss");
        client = new SshClient(info) { KeepAliveInterval = TimeSpan.FromSeconds(20) };
        bool mismatch = false;
        client.HostKeyReceived += (_, args) => {
            args.CanTrust = CryptographicOperations.FixedTimeEquals(spec.Pin, SHA256.HashData(args.HostKey));
            mismatch = !args.CanTrust;
        };
        try
        {
            try { await client.ConnectAsync(cancellation); }
            catch (Exception) when (mismatch) { throw new TunnelError("اثر انگشت SSH با سرور مطابقت ندارد.", "ssh_host_key_mismatch"); }
            catch (SshAuthenticationException) { throw new TunnelError("احراز هویت SSH ناموفق بود.", "credential_rejected"); }
        }
        finally { CryptographicOperations.ZeroMemory(spec.Pin); }
        socks = new ForwardedPortDynamic("127.0.0.1", 0);
        client.AddForwardedPort(socks);
        socks.Start();
        if (spec.Local is { } local)
        {
            var port = new ForwardedPortLocal("127.0.0.1", local.Listen, local.Host, local.Target);
            client.AddForwardedPort(port);
            port.Start();
        }
        if (spec.Remote is { } remote)
        {
            var port = new ForwardedPortRemote("127.0.0.1", remote.Listen, remote.Host, remote.Target);
            client.AddForwardedPort(port);
            port.Start();
        }
    }

    public Task<string?> ObserveAsync(CancellationToken cancellation)
    {
        cancellation.ThrowIfCancellationRequested();
        if (client?.IsConnected != true || socks?.IsStarted != true || !client.ForwardedPorts.All(x => x.IsStarted))
            throw new IOException();
        return Task.FromResult<string?>($"SOCKS5 · 127.0.0.1:{socks.BoundPort} · فقط برنامه‌های دارای تنظیم پروکسی");
    }

    public ValueTask DisposeAsync()
    {
        client?.Dispose();
        key?.Dispose();
        return ValueTask.CompletedTask;
    }
}
