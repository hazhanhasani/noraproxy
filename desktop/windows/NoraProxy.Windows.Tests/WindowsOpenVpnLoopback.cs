using NoraProxy.Windows.Core;
using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;

internal static class WindowsOpenVpnLoopback
{
    // Use real TLS and throwaway keys, without installing a network adapter or altering routes.
    internal static async Task RunAsync(string binary)
    {
        using var rootKey = RSA.Create(2048);
        var rootRequest = Request("NoraTestCA", rootKey);
        rootRequest.CertificateExtensions.Add(new X509BasicConstraintsExtension(true, false, 0, true));
        rootRequest.CertificateExtensions.Add(new X509KeyUsageExtension(
            X509KeyUsageFlags.KeyCertSign | X509KeyUsageFlags.CrlSign, true));
        var now = DateTimeOffset.UtcNow;
        using var root = rootRequest.CreateSelfSigned(now.AddMinutes(-5), now.AddHours(1));

        string Identity(bool server)
        {
            using var key = RSA.Create(2048);
            var request = Request(server ? "NoraTestServer" : "NoraTestClient", key);
            request.CertificateExtensions.Add(new X509BasicConstraintsExtension(false, false, 0, true));
            request.CertificateExtensions.Add(new X509KeyUsageExtension(
                X509KeyUsageFlags.DigitalSignature | X509KeyUsageFlags.KeyEncipherment, true));
            request.CertificateExtensions.Add(new X509EnhancedKeyUsageExtension(
                new OidCollection { new Oid(server ? "1.3.6.1.5.5.7.3.1" : "1.3.6.1.5.5.7.3.2") }, false));
            using var cert = request.Create(root, now.AddMinutes(-1), now.AddMinutes(30),
                RandomNumberGenerator.GetBytes(16));
            return "<ca>\n" + root.ExportCertificatePem() + "\n</ca>\n<cert>\n" +
                cert.ExportCertificatePem() + "\n</cert>\n<key>\n" + key.ExportPkcs8PrivateKeyPem() + "\n</key>\n";
        }

        string clientId = Identity(false), serverId = Identity(true);
        foreach (bool tcp in new[] {true, false})
        {
            string transport = tcp ? "tcp" : "udp";
            using var socket = new Socket(AddressFamily.InterNetwork, tcp ? SocketType.Stream : SocketType.Dgram,
                tcp ? ProtocolType.Tcp : ProtocolType.Udp);
            socket.Bind(new IPEndPoint(IPAddress.Loopback, 0));
            int port = ((IPEndPoint)socket.LocalEndPoint!).Port;
            socket.Close();
            using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(35));
            // 2.7 validates dev null as TUN on Windows even when OS configuration is disabled.
            string common = "dev null\nifconfig-noexec\nroute-noexec\ndisable-dco\ndata-ciphers AES-256-GCM\ndata-ciphers-fallback AES-256-GCM\n";
            string remote = $"nobind\nremote 127.0.0.1 {port}\nremote-cert-tls server\nproto " +
                (tcp ? "tcp-client" : "udp") + "\n";
            // Validate the corresponding tun profile. Change only device/routing and
            // pull mode for the point-to-point TLS test in this disposable process.
            string profile = "client\ndev tun\n" + remote +
                "server-poll-timeout 5\nconnect-retry 2 60\n" + clientId;
            NativeProfile.Validate("openvpn", profile);
            void Reject(string before, string after)
            {
                try { NativeProfile.Validate("openvpn", profile.Replace(before, after, StringComparison.Ordinal)); }
                catch (ArgumentException) { return; }
                throw new InvalidOperationException("OpenVPN profile accepted an invalid timeout or retry directive.");
            }
            Reject("server-poll-timeout 5", "server-poll-timeout 0");
            Reject("server-poll-timeout 5", "server-poll-timeout 999999999999");
            Reject("connect-retry 2 60", "connect-retry 2 -1");
            Reject("connect-retry 2 60", "connect-retry 1 2 3");
            await using var server = new WindowsOpenVpn(common + $"ifconfig 198.18.11.1 198.18.11.2\ntls-server\ndh none\nlocal 127.0.0.1\nport {port}\nproto " +
                (tcp ? "tcp-server" : "udp") + "\n" + serverId);
            await using var client = new WindowsOpenVpn(common + "ifconfig 198.18.11.2 198.18.11.1\ntls-client\n" + remote + clientId);
            await server.StartProcessAsync(binary, timeout.Token);
            await Task.Delay(750, timeout.Token);
            await client.StartProcessAsync(binary, timeout.Token);
            try
            {
                while (await client.ObserveAsync(timeout.Token) is null)
                {
                    await server.ObserveAsync(timeout.Token);
                    await Task.Delay(200, timeout.Token);
                }
            }
            catch
            {
                Console.WriteLine($"OpenVPN {transport} categories (server, client) = {server.Diagnostic}, {client.Diagnostic}");
                throw;
            }
            Console.WriteLine("OpenVPN mutual TLS completed over local " + transport + " through anonymous pipes.");
        }
    }

    private static CertificateRequest Request(string name, RSA key) =>
        new("CN=" + name, key, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);
}
