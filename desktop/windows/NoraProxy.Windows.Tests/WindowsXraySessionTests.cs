using System.Buffers.Binary;
using System.Security.Cryptography;
using System.Text;
using NoraProxy.Windows.Core;

internal static class WindowsXraySessionTests
{
    internal static async Task RunAsync()
    {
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
        await using var owner = await WindowsXraySession.StartAsync(testDirectory, digest, config, CancellationToken.None);
        if (!owner.IsRunning) throw new IOException("Owned Windows engine was not running.");
        await owner.DisposeAsync();
        if (owner.IsRunning) throw new IOException("Owned Windows engine was not stopped.");
        Console.WriteLine("The Nora desktop owner started a real Wintun helper and received its verified stop.");
    }
}
