using System.Buffers.Binary;
using System.Net;
using System.Diagnostics;
using System.IO.Pipes;
using System.Security.Cryptography;
using System.Text;
using NoraProxy.Windows.Core;

internal static class WindowsXraySessionTests
{
    internal static async Task RunAsync()
    {
        string name = WindowsXrayBrokerProtocol.CreatePipeName();
        if (!WindowsXrayBrokerProtocol.AllowedPipeName(name) ||
            WindowsXrayBrokerProtocol.AllowedPipeName(name + "A") ||
            WindowsXrayBrokerProtocol.AllowedPipeName("remote/pipe/foreign") ||
            WindowsXrayBrokerProtocol.AllowedPipeName("NoraProxy-Tun-" + new string('G', 48)))
            throw new Exception("Broker must accept only its local random-name format.");
        const string link = "vless://11111111-1111-4111-8111-111111111111@edge.example.invalid:443?security=tls";
        using var broker = new MemoryStream();
        await WindowsXrayBrokerProtocol.WriteShareAsync(broker, link, CancellationToken.None);
        broker.Position = 0;
        if (await WindowsXrayBrokerProtocol.ReadShareAsync(broker, CancellationToken.None) != link)
            throw new Exception("Broker profile framing changed data.");
        try
        {
            await WindowsXrayBrokerProtocol.ReadShareAsync(new MemoryStream([0xff, 0xff, 0xff, 0xff]), CancellationToken.None);
            throw new Exception("Accepted negative broker length.");
        }
        catch (InvalidDataException) { }

        const string payload = """{"tag":"نورا"}""";
        using var pipe = new MemoryStream();
        await WindowsXraySession.WriteProfileAsync(pipe, payload, CancellationToken.None);
        byte[] frame = pipe.ToArray();
        if (BinaryPrimitives.ReadUInt32LittleEndian(frame) != Encoding.UTF8.GetByteCount(payload) ||
            Encoding.UTF8.GetString(frame.AsSpan(4)) != payload) throw new Exception("Profile frame was not UTF-8.");
        using var replies = new MemoryStream("ENGINE_STARTED\nENGINE_STOPPED\n"u8.ToArray());
        await WindowsXraySession.ExpectStatusAsync(replies, "ENGINE_STARTED\n", CancellationToken.None);
        await WindowsXraySession.ExpectStatusAsync(replies, "ENGINE_STOPPED\n", CancellationToken.None);
        try
        {
            await WindowsXraySession.ExpectStatusAsync(new MemoryStream("ENGINE_START"u8.ToArray()), "ENGINE_STARTED\n", CancellationToken.None);
            throw new Exception("Accepted truncated status.");
        }
        catch (IOException) { }
        try
        {
            await WindowsXraySession.WriteProfileAsync(pipe, new string('a', 65_537), CancellationToken.None);
            throw new Exception("Accepted too large a profile.");
        }
        catch (InvalidDataException) { }
        await VerifySharedBrokerStopAsync(true);
        await VerifySharedBrokerStopAsync(false);
    }

    // No elevated process, network adapter or route changes are involved in this test.
    private static async Task VerifySharedBrokerStopAsync(bool acknowledge)
    {
        string name = Guid.NewGuid().ToString("N");
        using var server = new NamedPipeServerStream(name, PipeDirection.InOut, 1, PipeTransmissionMode.Byte, PipeOptions.Asynchronous);
        using var peer = new NamedPipeClientStream(".", name, PipeDirection.InOut, PipeOptions.Asynchronous);
        using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(5));
        await Task.WhenAll(server.WaitForConnectionAsync(timeout.Token), peer.ConnectAsync(timeout.Token));
        using var process = Process.GetCurrentProcess();
        var session = new WindowsXrayBrokerClient(server, process);

        Task first = session.DisposeAsync().AsTask();
        byte[] request = new byte[1];
        await peer.ReadExactlyAsync(request, timeout.Token);
        if (request[0] != WindowsXrayBrokerProtocol.Stop)
            throw new Exception("The broker client sent an unexpected stop byte.");
        Task duplicate = session.DisposeAsync().AsTask();
        if (!ReferenceEquals(first, duplicate) || duplicate.IsCompleted || session.IsRunning)
            throw new Exception("A repeated broker stop did not wait for the first stop.");

        if (acknowledge)
        {
            await peer.WriteAsync("BROKER_STOPPED\n"u8.ToArray(), timeout.Token);
            await peer.FlushAsync(timeout.Token);
            await Task.WhenAll(first, duplicate).WaitAsync(timeout.Token);
        }
        else
        {
            peer.Dispose();
            foreach (Task attempt in new[] { first, duplicate })
            {
                try
                {
                    await attempt.WaitAsync(timeout.Token);
                    throw new Exception("Missing acknowledgment was treated as successful cleanup.");
                }
                catch (IOException) { }
            }
        }
    }

    internal static async Task SmokeAsync(string testDirectory)
    {
        await RunAsync();
        string path = Path.Combine(testDirectory, "nora-xray-helper.exe");
        string digest = Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(path)));
        const string config = """
            {"log":{"loglevel":"none"},"inbounds":[{"port":0,"protocol":"tun","settings":{"name":"NoraProxyOwnerCi","gateway":["198.18.10.1/30","fd5e:6e6f:7261:10::1/126"],"mtu":1400,"autoSystemRoutingTable":["198.18.7.3/32","fd5e:6e6f:7261:7::3/128"],"autoOutboundsInterface":""}}],"outbounds":[{"protocol":"blackhole"}]}
            """;
        // Use a benchmark IPv4 address and a unique-local IPv6 address. Native queries send no packets.
        var targets = new[] { IPAddress.Parse("198.18.7.3"), IPAddress.Parse("fd5e:6e6f:7261:7::3") };
        var prior = targets.Select(WindowsTunRouteEvidence.BestInterface).ToArray();
        await using var owner = await WindowsXraySession.StartAsync(testDirectory, digest, config, CancellationToken.None);
        if (!owner.IsRunning) throw new IOException("Owned Windows engine was not running.");

        bool UsesOwnedRoute(IPAddress target, uint? previous)
        {
            uint? adapter = WindowsTunRouteEvidence.AdapterInterface("NoraProxyOwnerCi", target.AddressFamily);
            return adapter is not null && adapter != previous
                && WindowsTunRouteEvidence.BestInterface(target) == adapter;
        }

        // Both address families must simultaneously resolve to our adapter, not merely exist in the table.
        for (int attempt = 0; attempt < 20; attempt++)
        {
            if (UsesOwnedRoute(targets[0], prior[0]) && UsesOwnedRoute(targets[1], prior[1])) break;
            await Task.Delay(250);
        }
        for (int i = 0; i < targets.Length; i++)
            if (!UsesOwnedRoute(targets[i], prior[i]))
                throw new IOException($"Windows did not select the owned Wintun route for {targets[i].AddressFamily}.");

        await owner.DisposeAsync();
        if (owner.IsRunning) throw new IOException("Owned Windows engine was not stopped.");
        for (int i = 0; i < targets.Length; i++)
            if (WindowsTunRouteEvidence.BestInterface(targets[i]) != prior[i])
                throw new IOException($"Windows did not restore the previous route for {targets[i].AddressFamily}.");
        Console.WriteLine("Native IPv4 and IPv6 interface selection and restoration verified without an external probe.");
        Console.WriteLine("The Nora desktop owner started a real Wintun helper and received its verified stop.");
    }
}
