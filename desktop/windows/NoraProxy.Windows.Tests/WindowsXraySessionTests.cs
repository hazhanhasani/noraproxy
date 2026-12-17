using System.Buffers.Binary;
using System.Net;
using System.Net.Sockets;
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
    }

    internal static async Task SmokeAsync(string testDirectory)
    {
        string path = Path.Combine(testDirectory, "nora-xray-helper.exe");
        string digest = Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(path)));
        const string config = """
            {"log":{"loglevel":"none"},"inbounds":[{"port":0,"protocol":"tun","settings":{"name":"NoraProxyOwnerCi","gateway":["198.18.10.1/30"],"mtu":1400,"autoSystemRoutingTable":["198.18.7.3/32"],"autoOutboundsInterface":""}}],"outbounds":[{"protocol":"blackhole"}]}
            """;
        // Benchmark range is exclusively a CI route; the native query sends no packets.
        var target = IPAddress.Parse("198.18.7.3");
        uint? prior = WindowsTunRouteEvidence.BestInterface(target);
        await using var owner = await WindowsXraySession.StartAsync(testDirectory, digest, config, CancellationToken.None);
        if (!owner.IsRunning) throw new IOException("Owned Windows engine was not running.");
        uint? adapter = null;
        for (int attempt = 0; attempt < 12; attempt++)
        {
            adapter = WindowsTunRouteEvidence.AdapterInterface("NoraProxyOwnerCi", AddressFamily.InterNetwork);
            if (adapter is not null && WindowsTunRouteEvidence.BestInterface(target) == adapter) break;
            await Task.Delay(250);
        }
        if (adapter is null || WindowsTunRouteEvidence.BestInterface(target) != adapter || adapter == prior)
            throw new IOException("Windows did not select the owned Wintun route.");
        await owner.DisposeAsync();
        if (owner.IsRunning) throw new IOException("Owned Windows engine was not stopped.");
        if (WindowsTunRouteEvidence.BestInterface(target) != prior)
            throw new IOException("Windows did not restore the previous selected interface.");
        Console.WriteLine("Native best-interface selection and restoration verified without an external probe.");
        Console.WriteLine("The Nora desktop owner started a real Wintun helper and received its verified stop.");
    }
}
