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
        var conf = JsonNode.Parse(json)!;
        static void Assert(bool ok) { if (!ok) throw new Exception("Profile assertion failed"); }
        Assert((string?)conf["inbounds"]![0]!["protocol"] == "tun");
        Assert((string?)conf["inbounds"]![0]!["settings"]!["autoSystemRoutingTable"]![1] == "::/0");
        Assert((string?)conf["outbounds"]![0]!["streamSettings"]!["wsSettings"]!["path"] == "/nora");
        Assert(!json.Contains("allowInsecure") && !json.Contains("#Private") && !json.Contains("freedom"));
        var reality = $"vless://{id}@{host}:443?type=tcp&security=reality&flow=xtls-rprx-vision&sni={host}&fp=chrome&pbk="+new string('A', 42)+"E&sid=1234";
        Assert((string?)JsonNode.Parse(WindowsXrayProfile.BuildTun(reality))!["outbounds"]![0]!["streamSettings"]!["realitySettings"]!["shortId"] == "1234");
        foreach (var invalid in new[] { sample.Replace("security=tls", "security=none"), sample.Replace("sni=", "allowInsecure=1&sni="), sample.Replace("type=ws", "type=grpc"), sample.Replace("type=ws", "type=ws&type=tcp"), sample.Replace(id, "not-a-valid-uuid") })
        {
            try { WindowsXrayProfile.BuildTun(invalid); throw new Exception("Accepted unsupported input"); }
            catch (ArgumentException ex) { Assert(!ex.Message.Contains(host)); }
        }
    }
}
