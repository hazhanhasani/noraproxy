using NoraProxy.Windows.Core;
using System.Diagnostics;
using System.Net;
using System.Net.Sockets;

internal static class WindowsWireGuardLoopback
{
    internal static async Task RunAsync()
    {
        if (Environment.GetEnvironmentVariable("RUNNER_ENVIRONMENT") != "github-hosted" ||
            Environment.GetEnvironmentVariable("GITHUB_ACTIONS") != "true")
            throw new InvalidOperationException("Requires a disposable hosted Windows agent.");
        using var limit = new CancellationTokenSource(TimeSpan.FromSeconds(75));
        var binary = InstalledClient.Require(@"WireGuard\wg.exe");

        async Task<string> Key(string command, string? input = null)
        {
            using var tool = Process.Start(InstalledClient.Command(binary, command)) ?? throw new IOException();
            if (input != null) await tool.StandardInput.WriteLineAsync(input);
            tool.StandardInput.Close();
            var value = (await tool.StandardOutput.ReadToEndAsync(limit.Token)).Trim();
            await tool.WaitForExitAsync(limit.Token);
            if (tool.ExitCode != 0 || value.Length != 44) throw new Exception("Test key generation failed.");
            return value;
        }

        string a = await Key("genkey"), b = await Key("genkey");
        string pubA = await Key("pubkey", a), pubB = await Key("pubkey", b);
        using var first = new UdpClient(new IPEndPoint(IPAddress.Loopback, 0));
        using var second = new UdpClient(new IPEndPoint(IPAddress.Loopback, 0));
        int portA = ((IPEndPoint)first.Client.LocalEndPoint!).Port;
        int portB = ((IPEndPoint)second.Client.LocalEndPoint!).Port;
        first.Close();
        second.Close();

        static string Config(int local, int other, int listen, int endpoint, string key, string peer) =>
            $"[Interface]\nPrivateKey = {key}\nListenPort = {listen}\nAddress = 198.18.92.{local}/32\n" +
            $"[Peer]\nPublicKey = {peer}\nEndpoint = 127.0.0.1:{endpoint}\n" +
            // Both interfaces live on the same host. Never install a peer route for
            // an address owned by the other local adapter during a handshake test.
            $"AllowedIPs = 198.18.93.{other}/32\nPersistentKeepalive = 2\n";
        var profileA = SubscriptionImport.Parse(Config(1, 2, portA, portB, a, pubB)).Single();
        var profileB = SubscriptionImport.Parse(Config(2, 1, portB, portA, b, pubA)).Single();
        for (int cycle = 1; cycle <= 2; cycle++)
        {
            await using var left = new WindowsWireGuard(profileA.Value);
            await using var right = new WindowsWireGuard(profileB.Value);
            Console.WriteLine($"WireGuard fixture cycle {cycle}, peer A: starting.");
            await left.StartAsync(limit.Token);
            if (await left.ObserveAsync(limit.Token) != null) throw new Exception("Claimed a handshake without a peer.");
            Console.WriteLine($"WireGuard fixture cycle {cycle}, peer B: starting.");
            await right.StartAsync(limit.Token);
            while (await left.ObserveAsync(limit.Token) == null || await right.ObserveAsync(limit.Token) == null)
                await Task.Delay(750, limit.Token);
            Console.WriteLine($"Official WireGuard manager converted both configurations and both local peers confirmed handshakes in cycle {cycle}.");
        }
    }
}