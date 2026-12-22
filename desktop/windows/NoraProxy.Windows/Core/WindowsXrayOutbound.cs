using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace NoraProxy.Windows.Core;

internal static partial class WindowsXrayProfile
{
    private static Guid UserId(string value) =>
        Guid.TryParseExact(value, "D", out var id) && id != Guid.Empty ? id : throw Invalid();

    private static string Secret(string value) =>
        value.Length is > 0 and <= 512 && !value.Any(char.IsControl) ? value : throw Invalid();

    private static string DecodeBase64(string value)
    {
        if (value.Length is < 1 or > 8192 || value.Any(c => !char.IsAsciiLetterOrDigit(c) && c is not ('-' or '_' or '+' or '/' or '=')))
            throw Invalid();
        try
        {
            var normalized = value.Replace('-', '+').Replace('_', '/');
            var bytes = Convert.FromBase64String(normalized.PadRight((normalized.Length + 3) / 4 * 4, '='));
            try { return new UTF8Encoding(false, true).GetString(bytes); }
            finally { System.Security.Cryptography.CryptographicOperations.ZeroMemory(bytes); }
        }
        catch (Exception ex) when (ex is FormatException or DecoderFallbackException) { throw Invalid(); }
    }

    private static JsonObject BuildVMess(string raw)
    {
        try
        {
            using var document = JsonDocument.Parse(DecodeBase64(raw), new JsonDocumentOptions { MaxDepth = 2 });
            if (document.RootElement.ValueKind != JsonValueKind.Object) throw Invalid();
            var fields = new Dictionary<string, string>(StringComparer.Ordinal);
            foreach (var item in document.RootElement.EnumerateObject())
            {
                var value = item.Value.ValueKind switch
                {
                    JsonValueKind.String => item.Value.GetString()!,
                    JsonValueKind.Number when item.Name is "port" or "aid" or "v" => item.Value.GetRawText(),
                    _ => throw Invalid()
                };
                if (value.Any(char.IsControl) || !fields.TryAdd(item.Name, value)) throw Invalid();
            }
            string Take(string key, string fallback = "") => fields.Remove(key, out var value) ? value : fallback;
            string version = Take("v", "2"), host = Take("add").Trim('[', ']'), cipher = Take("scy", "auto");
            string transport = Take("net", "tcp"), path = Take("path"), outerHost = Take("host");
            string tls = Take("tls"), sni = Take("sni"), alpn = Take("alpn"), fp = Take("fp");
            var id = UserId(Take("id"));
            _ = Take("ps"); // Display data does not enter the core config.
            if (version != "2" || !Host(host) || !int.TryParse(Take("port"), out var port) ||
                port is < 1 or > 65535 || Take("aid", "0") != "0")
                throw Invalid();
            if (Take("type", "none") is not ("none" or "")) throw Invalid(XrayCompatibilityIssue.TransportParameters);
            if (cipher is not ("auto" or "aes-128-gcm" or "chacha20-poly1305")) throw Invalid(XrayCompatibilityIssue.Encryption);
            if (transport is not ("tcp" or "raw" or "ws")) throw Invalid(XrayCompatibilityIssue.Transport);
            if (tls != "tls") throw Invalid(XrayCompatibilityIssue.SecurityMode);
            foreach (var flag in new[] { "allowInsecure", "insecure", "skip-cert-verify" })
                if (fields.TryGetValue(flag, out var value) && value is not ("0" or "false"))
                    throw Invalid(XrayCompatibilityIssue.CertificateVerification);
            if (fields.Count != 0) throw Invalid(XrayCompatibilityIssue.UnsupportedOption);
            if (sni.Length == 0) sni = host;
            if (!Host(sni)) throw Invalid(XrayCompatibilityIssue.SecurityServerName);
            fp = fp.ToLowerInvariant();
            if (!KnownFingerprint(fp)) throw Invalid(XrayCompatibilityIssue.SecurityFingerprint);
            var tlsSettings = new JsonObject { ["serverName"] = sni };
            if (fp.Length > 0) tlsSettings["fingerprint"] = fp;
            if (alpn.Length > 0)
            {
                var values = alpn.Split(',');
                if (values.Any(x => x is not ("h2" or "http/1.1"))) throw Invalid(XrayCompatibilityIssue.SecurityAlpn);
                tlsSettings["alpn"] = JsonSerializer.SerializeToNode(values);
            }
            var stream = new JsonObject { ["network"] = transport == "ws" ? "ws" : "raw", ["security"] = "tls", ["tlsSettings"] = tlsSettings };
            if (transport == "ws")
            {
                if (path.Length == 0) path = "/";
                if (!path.StartsWith('/') || path.Length > 2048 || (outerHost.Length != 0 && !Host(outerHost)))
                    throw Invalid(XrayCompatibilityIssue.TransportParameters);
                var ws = new JsonObject { ["path"] = path };
                if (outerHost.Length > 0) ws["host"] = outerHost;
                stream["wsSettings"] = ws;
            }
            else if (path.Length != 0 || outerHost.Length != 0) throw Invalid(XrayCompatibilityIssue.TransportParameters);
            return new JsonObject {
                ["protocol"] = "vmess", ["tag"] = "vpn", ["streamSettings"] = stream,
                ["settings"] = new JsonObject { ["vnext"] = new JsonArray(new JsonObject {
                    ["address"] = host, ["port"] = port, ["users"] = new JsonArray(new JsonObject {
                        ["id"] = id.ToString("D"), ["alterId"] = 0, ["security"] = cipher
                    })
                }) }
            };
        }
        catch (JsonException) { throw Invalid(); }
    }

    private static JsonObject BuildShadowsocks(string raw)
    {
        raw = raw.Split('#', 2)[0];
        if (raw.Contains('?')) throw Invalid(XrayCompatibilityIssue.Plugin); // SIP002 plugins are not executed.
        int at = raw.LastIndexOf('@');
        string userInfo;
        string endpoint;
        if (at < 0)
        {
            var decoded = DecodeBase64(raw);
            at = decoded.LastIndexOf('@');
            if (at < 1) throw Invalid();
            userInfo = decoded[..at];
            endpoint = decoded[(at + 1)..];
        }
        else
        {
            userInfo = Uri.UnescapeDataString(raw[..at]);
            if (!userInfo.Contains(':')) userInfo = DecodeBase64(userInfo);
            endpoint = raw[(at + 1)..];
        }
        var fields = userInfo.Split(':', 2);
        if (fields.Length != 2) throw Invalid();
        if (fields[0] is not ("aes-128-gcm" or "aes-256-gcm" or "chacha20-ietf-poly1305"))
            throw Invalid(XrayCompatibilityIssue.Encryption);
        if (!Uri.TryCreate("ss://" + endpoint, UriKind.Absolute, out var uri) ||
            uri.UserInfo.Length != 0 || uri.Port is < 1 or > 65535 || !Host(uri.IdnHost.Trim('[', ']')) ||
            uri.AbsolutePath is not ("" or "/") || uri.Query.Length != 0 || uri.Fragment.Length != 0)
            throw Invalid();
        var outbound = ServerOutbound("shadowsocks", "password", Secret(fields[1]), uri, null);
        outbound["settings"]!["servers"]![0]!["method"] = fields[0];
        return outbound;
    }

    private static JsonObject ServerOutbound(string protocol, string field, string value, Uri uri, JsonObject? stream)
    {
        var outbound = new JsonObject {
            ["protocol"] = protocol, ["tag"] = "vpn",
            ["settings"] = new JsonObject { ["servers"] = new JsonArray(new JsonObject {
                ["address"] = uri.IdnHost.Trim('[', ']'), ["port"] = uri.Port, [field] = value
            }) }
        };
        if (stream is not null) outbound["streamSettings"] = stream;
        return outbound;
    }
}
