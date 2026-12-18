using System.Collections.Concurrent;
using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using System.Text.Json.Nodes;

namespace NoraProxy.Windows.Core;

/// <summary>A user-initiated TCP endpoint check, not an Xray connection or throughput test.</summary>
internal static class WindowsSmartLocation
{
    internal const int MaxEndpoints = 48;
    internal readonly record struct Endpoint(string Host, int Port);
    internal sealed record Result(SubscriptionEntry Entry, int Milliseconds);

    private static Endpoint? Extract(SubscriptionEntry entry)
    {
        if (!entry.CanUseXray) return null;
        // Reuse the production validator to read only its selected endpoint. Credentials
        // stay local, are not written to a file, and are never sent by the TCP measurement.
        var settings = JsonNode.Parse(WindowsXrayProfile.BuildTun(entry.Value))?["outbounds"]?[0]?["settings"];
        var remote = settings?["vnext"]?[0] ?? settings?["servers"]?[0];
        string? host = remote?["address"]?.GetValue<string>()?.ToLowerInvariant();
        if (host is null || host.EndsWith(".local", StringComparison.Ordinal) ||
            host.EndsWith(".localhost", StringComparison.Ordinal) ||
            (IPAddress.TryParse(host, out var ip) ? !RemoteSubscription.IsPublic(ip) : !host.Contains('.')))
            return null;
        int? port = remote?["port"]?.GetValue<int>();
        return port is >= 1 and <= 65535 ? new Endpoint(host, port.Value) : null;
    }

    internal static async Task<Result?> MeasureAsync(IEnumerable<SubscriptionEntry> entries,
        Func<Endpoint, CancellationToken, Task<int?>> probe, CancellationToken token)
    {
        token.ThrowIfCancellationRequested();
        var targets = new Dictionary<Endpoint, (SubscriptionEntry Entry, int Index)>();
        foreach (var entry in entries.Take(512))
        {
            token.ThrowIfCancellationRequested();
            if (Extract(entry) is not { } endpoint) continue;
            targets.TryAdd(endpoint, (entry, targets.Count));
            if (targets.Count >= MaxEndpoints) break;
        }
        using var deadline = CancellationTokenSource.CreateLinkedTokenSource(token);
        deadline.CancelAfter(TimeSpan.FromSeconds(18));
        var results = new ConcurrentBag<(Result Result, int Index)>();
        try
        {
            await Parallel.ForEachAsync(targets, new ParallelOptions {
                MaxDegreeOfParallelism = 6, CancellationToken = deadline.Token
            }, async (item, ct) =>
            {
                int? ms = await probe(item.Key, ct);
                if (ms is >= 0 and <= 3000)
                    results.Add((new Result(item.Value.Entry, ms.Value), item.Value.Index));
            });
        }
        catch (OperationCanceledException) when (!token.IsCancellationRequested && deadline.IsCancellationRequested) { }
        token.ThrowIfCancellationRequested();
        return results.OrderBy(x => x.Result.Milliseconds).ThenBy(x => x.Index)
            .Select(x => x.Result).FirstOrDefault();
    }

    internal static async Task<int?> ProbeAsync(Endpoint endpoint, CancellationToken token)
    {
        using var budget = CancellationTokenSource.CreateLinkedTokenSource(token);
        budget.CancelAfter(TimeSpan.FromSeconds(3));
        try
        {
            IPAddress[] addresses = await Dns.GetHostAddressesAsync(endpoint.Host, budget.Token);
            if (addresses.Length == 0 || addresses.Any(address => !RemoteSubscription.IsPublic(address))) return null;
            foreach (var address in addresses.Take(4))
            {
                using var socket = new Socket(address.AddressFamily, SocketType.Stream, ProtocolType.Tcp);
                var elapsed = Stopwatch.StartNew();
                try
                {
                    // Connect to a previously checked IP, not a freshly resolved hostname.
                    await socket.ConnectAsync(new IPEndPoint(address, endpoint.Port), budget.Token);
                    return (int)elapsed.ElapsedMilliseconds;
                }
                catch (SocketException) { }
            }
        }
        catch (SocketException) { }
        catch (OperationCanceledException) when (!token.IsCancellationRequested && budget.IsCancellationRequested) { }
        return null;
    }
}
