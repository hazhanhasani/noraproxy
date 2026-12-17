using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using System.Text.Json.Nodes;

namespace NoraProxy.Windows.Core;

internal static class RouteLatency
{
    internal static DnsEndPoint? Endpoint(SubscriptionEntry entry)
    {
        if (!entry.CanTunnel || entry.Kind is "wireguard" or "hy2" or "hysteria2") return null;
        if (entry.Kind == "ssh")
        {
            var uri = new Uri(entry.Value);
            return new DnsEndPoint(uri.IdnHost.Trim('[', ']'), uri.Port < 0 ? 22 : uri.Port);
        }
        if (entry.Kind == "openvpn")
        {
            var options = entry.Value.Split('\n').Select(line => line.Split((char[]?)null,
                StringSplitOptions.RemoveEmptyEntries)).Where(parts => parts.Length > 1).ToArray();
            var remote = options.FirstOrDefault(parts => parts[0] == "remote");
            if (remote is null) return null;
            var proto = remote.ElementAtOrDefault(3) ?? options.FirstOrDefault(parts => parts[0] == "proto")?[1];
            if (proto?.StartsWith("tcp", StringComparison.Ordinal) != true ||
                !int.TryParse(remote.ElementAtOrDefault(2), out var port) || port is < 1 or > 65535) return null;
            return new DnsEndPoint(remote[1].Trim('[', ']'), port);
        }
        if (!entry.CanUseXray) return null;
        var settings = JsonNode.Parse(WindowsXrayProfile.BuildTun(entry.Value))!["outbounds"]![0]!["settings"]!;
        var peer = (settings["vnext"] ?? settings["servers"])?[0];
        return peer is null ? null : new DnsEndPoint((string)peer["address"]!, (int)peer["port"]!);
    }

    internal static async Task<int?> MeasureAsync(DnsEndPoint target, CancellationToken cancellation)
    {
        using var deadline = CancellationTokenSource.CreateLinkedTokenSource(cancellation);
        deadline.CancelAfter(TimeSpan.FromSeconds(3));
        try
        {
            var addresses = await Dns.GetHostAddressesAsync(target.Host, deadline.Token);
            if (addresses.Length == 0 || !addresses.All(RemoteSubscription.IsPublic)) return null;
            using var socket = new Socket(addresses[0].AddressFamily, SocketType.Stream, ProtocolType.Tcp);
            var start = Stopwatch.GetTimestamp();
            await socket.ConnectAsync(new IPEndPoint(addresses[0], target.Port), deadline.Token);
            return Math.Max(1, (int)Stopwatch.GetElapsedTime(start).TotalMilliseconds);
        }
        catch (SocketException) { return null; }
        catch (OperationCanceledException) when (!cancellation.IsCancellationRequested) { return null; }
    }
}
