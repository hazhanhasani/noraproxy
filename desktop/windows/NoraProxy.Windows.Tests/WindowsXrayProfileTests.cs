using NoraProxy.Windows.Core;
using System.Text.Json.Nodes;

internal static class WindowsXrayProfileTests
{
    internal static void Run()
    {
        const string id = "11111111-1111-4111-8111-111111111111";
        const string host = "edge.example.invalid";
        var sample = $"vless://{id}@{host}:443?type=ws&security=tls&sni={host}&host={host}&path=%2Fnora#Private";
        var json = WindowsXrayProfile.BuildTun(sample);
        var defaults = sample.Replace("#Private", "&headerType=none&allowInsecure=0&insecure=false&skip-cert-verify=0#Private");
        Assert(WindowsXrayProfile.BuildTun(defaults) == json);
        foreach (var option in new[] { "headerType=http", "allowInsecure=true", "insecure=1", "skip-cert-verify=true", "unknown=0" })
        {
            try { WindowsXrayProfile.BuildTun(sample.Replace("#Private", "&" + option)); }
            catch (ArgumentException) { continue; }
            throw new Exception("Unsafe or unsupported option accepted");
        }
        var conf = JsonNode.Parse(json)!;
        static void Assert(bool ok) { if (!ok) throw new Exception("Profile assertion failed"); }
        Assert((string?)conf["inbounds"]![0]!["protocol"] == "tun");
        Assert((string?)conf["inbounds"]![0]!["settings"]!["autoSystemRoutingTable"]![1] == "::/0");
        Assert((string?)conf["outbounds"]![0]!["streamSettings"]!["wsSettings"]!["path"] == "/nora");
        Assert(!json.Contains("allowInsecure") && !json.Contains("#Private") && !json.Contains("freedom"));
        Assert(WindowsXrayProfile.LocalRequest(sample, false, "", "") == sample);
        var strict = WindowsXrayProfile.BrokerConfig(WindowsXrayProfile.LocalRequest(sample, true, "", ""));
        Assert(!strict.Contains("freedom") && strict.Contains("\"all\""));
        var policy = JsonNode.Parse(WindowsXrayProfile.BrokerConfig(
            WindowsXrayProfile.LocalRequest(sample, false, "example.org,edge.test", "firefox.exe")))!;
        var rules = policy["routing"]!["rules"]!;
        Assert((string?)rules[0]!["outboundTag"] == "vpn" && (string?)rules[1]!["outboundTag"] == "vpn");
        Assert((string?)rules[2]!["domain"]![0] == "domain:example.org" && (string?)rules[3]!["process"]![0] == "firefox.exe");
        foreach (var bad in new[] { "regexp:.*", "a..b", "example.com/path", "example.org\n1", "127.0.0.1" })
        {
            try { WindowsXrayProfile.LocalRequest(sample, false, bad, ""); throw new Exception("Invalid domain accepted"); }
            catch (ArgumentException) { }
        }
        foreach (var bad in new[] { "self/", "*.exe", "../foo.exe", "cmd.exe,","firefox.exe\n" })
        {
            try { WindowsXrayProfile.LocalRequest(sample, false, "", bad); throw new Exception("Invalid process accepted"); }
            catch (ArgumentException) { }
        }
        try { WindowsXrayProfile.LocalRequest(sample, true, "example.org", ""); throw new Exception("Guard conflict"); }
        catch (ArgumentException) { }
        var ssh = JsonNode.Parse(WindowsXrayProfile.BrokerConfig("nora-ssh-tun:50701/192.0.2.53"))!;
        var server = ssh["outbounds"]![0]!["settings"]!["servers"]![0]!;
        Assert((string?)server["address"] == "127.0.0.1" && (int?)server["port"] == 50701);
        Assert((string?)ssh["outbounds"]![1]!["settings"]!["rewriteAddress"] == "192.0.2.53");
        Assert((string?)ssh["outbounds"]![1]!["streamSettings"]!["sockopt"]!["dialerProxy"] == "vpn");
        Assert((string?)ssh["routing"]!["rules"]![1]!["outboundTag"] == "deny-udp");
        Assert(!ssh.ToJsonString().Contains("freedom"));
        foreach (var badPort in new[] { "22", "65536", "1234/path", "example.org:1234", "00123", "-1234" })
        {
            try { WindowsXrayProfile.BrokerConfig("nora-ssh-tun:" + badPort + "/1.1.1.1"); throw new Exception("Unsafe SSH endpoint"); }
            catch (ArgumentException) { }
        }
        try { WindowsXrayProfile.BuildTun("nora-ssh-tun:50701/192.0.2.53"); throw new Exception("Internal request accepted as share"); }
        catch (ArgumentException) { }
        var grpc = $"vless://{id}@{host}:443?type=grpc&security=tls&serviceName=nora.fixture&mode=multi&alpn=h2";
        var stream = JsonNode.Parse(WindowsXrayProfile.BuildTun(grpc))!["outbounds"]![0]!["streamSettings"]!;
        Assert((string?)stream["network"] == "grpc" && (string?)stream["security"] == "tls");
        Assert((string?)stream["grpcSettings"]!["serviceName"] == "nora.fixture");
        Assert((bool?)stream["grpcSettings"]!["multiMode"] == true);
        Assert(SubscriptionImport.Parse(grpc).Single().CanTunnel);
        Assert((bool?)JsonNode.Parse(WindowsXrayProfile.BuildTun(grpc.Replace("mode=multi", "mode=gun")))!["outbounds"]![0]!["streamSettings"]!["grpcSettings"]!["multiMode"] == false);
        // A real-world exporter offers h3 alongside TCP ALPN alternatives.
        // Preserve the advertised list and keep the raw TCP transport and TLS intact.
        var mixedAlpn = $"vless://{id}@{host}:443?type=tcp&security=tls&alpn=h3%2Ch2%2Chttp%2F1.1";
        foreach (var link in new[] { mixedAlpn, mixedAlpn.Replace("type=tcp", "type=raw") })
        {
            var mixed = JsonNode.Parse(WindowsXrayProfile.BuildTun(link))!["outbounds"]![0]!["streamSettings"]!;
            Assert((string?)mixed["network"] == "raw" && (string?)mixed["security"] == "tls");
            Assert((string?)mixed["tlsSettings"]!["serverName"] == host);
            Assert(mixed["tlsSettings"]!["alpn"]!.AsArray().Select(p => (string?)p).SequenceEqual(new[] { "h3", "h2", "http/1.1" }));
            Assert(mixed["tlsSettings"]!["allowInsecure"] is null);
            Assert(SubscriptionImport.Parse(link).Single().CanTunnel);
        }
        foreach (var badAlpn in new[] {
            mixedAlpn.Replace("h3%2Ch2%2Chttp%2F1.1", "h3"),
            mixedAlpn.Replace("h3", "unknown"),
            mixedAlpn + "&allowInsecure=1",
            sample.Replace("#Private", "&alpn=h3%2Ch2%2Chttp%2F1.1"),
            grpc.Replace("alpn=h2", "alpn=h3%2Ch2")
        })
        {
            try { WindowsXrayProfile.BuildTun(badAlpn); throw new Exception("Invalid ALPN or TLS override accepted"); }
            catch (XrayCompatibilityException) { }
        }
        // A bounded fragment mask is data only: never forward arbitrary finalmask JSON.
        const string fragmentMask = """{"tcp":[{"type":"fragment","settings":{"packets":"tlshello","length":"100-200","delay":"1-1"}}]}""";
        var fragmentLink = mixedAlpn + "&fm=" + Uri.EscapeDataString(fragmentMask);
        var fragmentStream = JsonNode.Parse(WindowsXrayProfile.BuildTun(fragmentLink))!["outbounds"]![0]!["streamSettings"]!;
        Assert(JsonNode.DeepEquals(fragmentStream["finalmask"], JsonNode.Parse(fragmentMask)));
        Assert((string?)fragmentStream["security"] == "tls" && fragmentStream["tlsSettings"]!["allowInsecure"] is null);
        Assert(SubscriptionImport.Parse(fragmentLink).Single().CanTunnel);
        foreach (var badMask in new[] {
            fragmentMask.Replace("100-200", "0-200"), fragmentMask.Replace("100-200", "200-100"),
            fragmentMask.Replace("1-1", "1-1000"), fragmentMask.Replace("fragment", "header-custom"),
            fragmentMask.Replace("tlshello", "1-20"), fragmentMask.Replace("\"tcp\"", "\"udp\""),
            fragmentMask.Replace("\"delay\":\"1-1\"", "\"delay\":\"1-1\",\"delay\":\"2-2\""),
            fragmentMask.Replace("\"packets\":", "\"extra\":true,\"packets\":")
        })
        {
            try { WindowsXrayProfile.BuildTun(mixedAlpn + "&fm=" + Uri.EscapeDataString(badMask)); throw new Exception("Invalid mask accepted"); }
            catch (XrayCompatibilityException) { }
        }
        try { WindowsXrayProfile.BuildTun(sample.Replace("#Private", "&fm=" + Uri.EscapeDataString(fragmentMask))); throw new Exception("Unsupported transport mask accepted"); }
        catch (XrayCompatibilityException) { }
        var reality = $"vless://{id}@{host}:443?type=tcp&security=reality&flow=xtls-rprx-vision&sni={host}&fp=chrome&pbk="+new string('A', 42)+"E&sid=1234";
        Assert((string?)JsonNode.Parse(WindowsXrayProfile.BuildTun(reality))!["outbounds"]![0]!["streamSettings"]!["realitySettings"]!["shortId"] == "1234");
        // Xray 26.11.9 treats an explicitly empty spiderX as "/" and
        // an empty serverName as the destination address. Exporters emit both.
        Assert(WindowsXrayProfile.BuildTun(reality + "&spx=") == WindowsXrayProfile.BuildTun(reality));
        Assert(WindowsXrayProfile.BuildTun(reality.Replace("&sni=" + host, "&sni=")) == WindowsXrayProfile.BuildTun(reality));
        Assert(WindowsXrayProfile.BuildTun(reality.Replace("fp=chrome", "fp=Chrome")) == WindowsXrayProfile.BuildTun(reality));
        Assert(SubscriptionImport.Parse(reality + "&spx=").Single().CanTunnel);
        Assert(SubscriptionImport.Parse(reality.Replace("&sni=" + host, "")).Single().CanTunnel);
        foreach (var supportedFp in new[] { "360", "qq", "randomizednoalpn" }) {
            var tlsLink = sample.Replace("#Private", "&fp=" + supportedFp);
            Assert((string?)JsonNode.Parse(WindowsXrayProfile.BuildTun(tlsLink))!["outbounds"]![0]!["streamSettings"]!["tlsSettings"]!["fingerprint"] == supportedFp);
        }
        foreach (var (bad, expected) in new[] {
            (reality.Replace("sni=" + host, "sni=bad%20name"), XrayCompatibilityIssue.SecurityServerName),
            (reality.Replace("fp=chrome", "fp=unsafe"), XrayCompatibilityIssue.SecurityFingerprint),
            (reality.Replace("pbk=" + new string('A', 42) + "E", "pbk="), XrayCompatibilityIssue.RealityKey),
            (reality.Replace("sid=1234", "sid=bad"), XrayCompatibilityIssue.RealityShortId),
            (reality + "&spx=relative", XrayCompatibilityIssue.RealitySpiderPath),
            (sample.Replace("#Private", "&alpn=unknown"), XrayCompatibilityIssue.SecurityAlpn)
        }) {
            try { WindowsXrayProfile.BuildTun(bad); throw new Exception("Invalid security parameter accepted"); }
            catch (XrayCompatibilityException ex) { Assert(ex.Issue == expected && !ex.Message.Contains(id) && !ex.Message.Contains(host)); }
        }
        var xhttp = sample.Replace("type=ws", "type=xhttp&mode=stream-up&extra=%7B%7D");
        var xreality = reality.Replace("type=tcp", "type=splithttp&path=%2Fedge").Replace("&flow=xtls-rprx-vision", "");
        var upgrade = sample.Replace("type=ws", "type=httpupgrade");
        var grpcReality = xreality.Replace("type=splithttp&path=%2Fedge", "type=grpc&serviceName=nora&authority=edge.example.invalid");
        JsonNode StreamFor(string link) => JsonNode.Parse(WindowsXrayProfile.BuildTun(link))!["outbounds"]![0]!["streamSettings"]!;
        Assert((string?)StreamFor(xhttp)["xhttpSettings"]!["mode"] == "stream-up");
        Assert((string?)StreamFor(xreality)["xhttpSettings"]!["path"] == "/edge");
        Assert((string?)StreamFor(grpcReality)["grpcSettings"]!["authority"] == host);
        Assert((string?)StreamFor(upgrade)["httpupgradeSettings"]!["host"] == host);
        Assert(SubscriptionImport.Parse(xhttp + "\n" + xreality + "\n" + upgrade).All(e => e.CanTunnel));
        foreach (var bad in new[] {
            xhttp.Replace("stream-up", "invalid"), xhttp.Replace("%7B%7D", "%7B%22foo%22%3A1%7D"),
            xreality + "&flow=xtls-rprx-vision", xreality.Replace("splithttp", "httpupgrade"),
            grpcReality.Replace("authority=edge", "authority=bad%0dedge"), upgrade.Replace("tls", "none")
        })
        {
            try { WindowsXrayProfile.BuildTun(bad); throw new Exception("Invalid extended transport accepted"); }
            catch (ArgumentException) { }
        }
        static string Enc(string text) => Convert.ToBase64String(System.Text.Encoding.UTF8.GetBytes(text));
        string rawVMess = "{\"v\":\"2\",\"add\":\"edge.example.invalid\",\"port\":443,\"id\":\"" + id +
            "\",\"aid\":0,\"net\":\"ws\",\"tls\":\"tls\",\"path\":\"/demo\",\"ps\":\"private-label\"}";
        var vmess = "vmess://" + Enc(rawVMess);
        Assert(WindowsXrayProfile.BuildTun(vmess + "#label") == WindowsXrayProfile.BuildTun(vmess));
        var trojan = $"trojan://fixture%3Apassword@{host}:443?security=tls&type=ws&path=%2Fdemo";
        var ss = "ss://" + Enc("aes-128-gcm:fixture") + $"@{host}:8388#Private";
        Assert(WindowsXrayProfile.BuildTun(ss.Replace("ss://", "shadowsocks://")) == WindowsXrayProfile.BuildTun(ss));
        var oldSs = "ss://" + Enc($"aes-128-gcm:fixture@{host}:8388");
        foreach (var (link, protocol) in new[] { (vmess, "vmess"), (trojan, "trojan"), (ss, "shadowsocks"), (oldSs, "shadowsocks") })
        {
            var outbound = JsonNode.Parse(WindowsXrayProfile.BuildTun(link))!["outbounds"]!.AsArray().Single()!;
            Assert((string?)outbound["protocol"] == protocol);
            Assert(SubscriptionImport.Parse("\uFEFF" + link + "\r\n" + link).Single().CanUseXray);
            Assert(!outbound.ToJsonString().Contains("allowInsecure") && !outbound.ToJsonString().Contains("private-label"));
        }
        Assert((string?)JsonNode.Parse(WindowsXrayProfile.BuildTun(trojan))!["outbounds"]![0]!["settings"]!["servers"]![0]!["password"] == "fixture:password");
        Assert((string?)JsonNode.Parse(WindowsXrayProfile.BuildTun(ss))!["outbounds"]![0]!["settings"]!["servers"]![0]!["method"] == "aes-128-gcm");
        foreach (var bad in new[] {
            "vmess://" + Enc(rawVMess.Replace("\"aid\":0", "\"aid\":32")),
            "vmess://" + Enc(rawVMess.Replace("\"aid\":0", "\"aid\":0,\"routing\":\"injection\"")),
            "vmess://" + Enc(rawVMess.Replace("\"tls\":\"tls\"", "\"tls\":\"none\"")),
            grpc + "&allowInsecure=1", grpc.Replace("alpn=h2", "alpn=http%2F1.1"),
            grpc.Replace("nora.fixture", "nora%2Fother"), grpc.Replace("mode=multi", "mode=other"), grpc + "&flow=xtls-rprx-vision",
            trojan + "&allowInsecure=1", trojan.Replace("security=tls", "security=none"),
            ss.Replace("#Private", "?plugin=unsafe#Private"),
            "ss://" + Enc("rc4-md5:fixture") + $"@{host}:8388",
            "ss://" + Enc("aes-128-gcm:fixture") + $"@evil@{host}:8388"
        })
        {
            try { WindowsXrayProfile.BuildTun(bad); throw new Exception("Accepted unsafe or unsupported input"); }
            catch (ArgumentException ex) { Assert(!ex.Message.Contains(host)); }
        }
        foreach (var invalid in new[] { sample.Replace("security=tls", "security=none"), sample.Replace("sni=", "allowInsecure=1&sni="), sample.Replace("type=ws", "type=grpc"), sample.Replace("type=ws", "type=ws&type=tcp"), sample.Replace(id, "not-a-valid-uuid") })
        {
            try { WindowsXrayProfile.BuildTun(invalid); throw new Exception("Accepted unsupported input"); }
            catch (ArgumentException ex) { Assert(!ex.Message.Contains(host)); }
        }
    }
}
