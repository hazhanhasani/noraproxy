using System.Net;
using System.Security.Cryptography.X509Certificates;
using System.Text;
using System.Text.RegularExpressions;

namespace NoraProxy.Windows.Core;

/// Validation occurs at import and again immediately before use. Never reflect a parser exception or input in the UI.
public static class NativeProfile
{
    private sealed class OpenVpnDriverCompatibilityException(int line) : ArgumentException(
        $"گزینهٔ درایور OpenVPN در خط {line} با نسخهٔ پایدار ویندوز سازگار نیست. فقط TAP-Windows پشتیبانی می‌شود.");
    internal sealed class SshOptions
    {
        public required Uri Server;
        public required string User;
        public string Dns = "1.1.1.1";
        public string? Password;
        public byte[]? PrivateKey;
        public string? Passphrase;
        public required byte[] Pin;
        public (uint Listen, string Host, uint Target)? Local, Remote;
    }

    private static void Check(bool valid, int line = 0)
    {
        if (!valid) throw new ArgumentException(line > 0
            ? $"گزینه نامعتبر یا پشتیبانی‌نشده در خط {line}"
            : "ساختار پروفایل، کلید یا مشخصات سرور معتبر نیست.");
    }

    internal static void Bound(string text) => Check(Encoding.UTF8.GetByteCount(text) is > 0 and <= 65536 &&
        !text.Any(c => char.IsControl(c) && c is not ('\t' or '\n')));

    public static string? Detect(string text)
    {
        var lines = text.Split('\n').Select(x => x.Trim()).Where(x =>
            x.Length > 0 && !x.StartsWith('#') && !x.StartsWith(';')).ToArray();
        if (lines.Length == 0) return null;
        if (lines[0].StartsWith("ssh://", StringComparison.OrdinalIgnoreCase)) return "ssh";
        if (lines[0].Split('#')[0].Trim().Equals("[Interface]", StringComparison.OrdinalIgnoreCase)) return "wireguard";
        if (!lines[0].Contains("://") && lines.Any(x => x == "client" || Regex.IsMatch(x, @"^remote\s"))) return "openvpn";
        return null;
    }

    internal static void Validate(string kind, string text)
    {
        Bound(text);
        try
        {
            switch (kind)
            {
                case "ssh": ParseSsh(text); break;
                case "wireguard": ParseWireGuard(text); break;
                case "openvpn": ValidateOpenVpn(text); break;
                default: Check(false); break;
            }
        }
        catch (OpenVpnDriverCompatibilityException) { throw; }
        catch (ArgumentException e) when (e.Message.StartsWith("گزینه")) { throw; }
        catch (Exception) { throw new ArgumentException("پروفایل معتبر نیست. کلیدها، اثر انگشت و گزینه‌های اتصال را بررسی کنید."); }
    }

    private static bool Port(string s) => ushort.TryParse(s, out var port) && port > 0;
    private static bool Host(string s) => Uri.CheckHostName(s) is UriHostNameType.Dns or UriHostNameType.IPv4 or UriHostNameType.IPv6;
    private static bool Key(string raw)
    {
        if (raw.Length != 44) return false;
        var key = Convert.FromBase64String(raw);
        try { return key.Length == 32 && key.Any(b => b != 0) && Convert.ToBase64String(key) == raw; }
        finally { System.Security.Cryptography.CryptographicOperations.ZeroMemory(key); }
    }

    internal static SshOptions ParseSsh(string text)
    {
        var uri = new Uri(text, UriKind.Absolute);
        Check(!text.Any(char.IsWhiteSpace) && uri.Scheme == "ssh" && Host(uri.Host) &&
            (uri.Port == -1 || uri.Port is > 0 and <= 65535) && uri.AbsolutePath is "" or "/");
        string Decode(string value)
        {
            var result = Uri.UnescapeDataString(value);
            Check(!string.IsNullOrWhiteSpace(result) && !result.Any(char.IsControl));
            return result;
        }
        var auth = uri.UserInfo.Split(':', 2);
        var opts = new Dictionary<string, string>(StringComparer.Ordinal);
        foreach (var field in uri.Query.TrimStart('?').Split('&'))
        {
            var pair = field.Split('=', 2);
            Check(pair.Length == 2 && pair[0] is "hostkey" or "key" or "passphrase" or "dns" or "local" or "remote");
            opts.Add(pair[0], Decode(pair[1]));
        }
        var pin = opts["hostkey"];
        Check(Regex.IsMatch(pin, "^SHA256:[a-zA-Z0-9+/]{43}=?$"));
        Check((auth.Length == 2) != opts.ContainsKey("key") && (opts.ContainsKey("key") || !opts.ContainsKey("passphrase")));
        (uint, string, uint)? Forward(string direction)
        {
            if (!opts.TryGetValue(direction, out var raw)) return null;
            var parts = raw.Split(':');
            Check(parts.Length == 3 && Port(parts[0]) && Host(parts[1]) && Port(parts[2]) &&
                (direction == "local" || parts[1] == "127.0.0.1"));
            return (uint.Parse(parts[0]), parts[1], uint.Parse(parts[2]));
        }
        string dns = opts.GetValueOrDefault("dns", "1.1.1.1");
        Check(!dns.Contains('%') && IPAddress.TryParse(dns, out _));
        var options = new SshOptions {
            Dns = IPAddress.Parse(dns).ToString(),
            Server = uri, User = Decode(auth[0]), Password = auth.Length == 2 ? Decode(auth[1]) : null,
            PrivateKey = opts.TryGetValue("key", out var key) ? Convert.FromBase64String(key) : null,
            Passphrase = opts.GetValueOrDefault("passphrase"), Pin = Convert.FromBase64String(pin[7..].TrimEnd('=') + "="),
            Local = Forward("local"), Remote = Forward("remote")
        };
        if (options.PrivateKey != null) Check(Encoding.ASCII.GetString(options.PrivateKey).StartsWith("-----BEGIN "));
        return options;
    }

    internal static int ParseWireGuard(string text)
    {
        var sections = new List<HashSet<string>>();
        var peers = new HashSet<string>();
        var routes = new HashSet<string>();
        int lineNo = 0;
        foreach (var raw in text.Split('\n'))
        {
            lineNo++;
            var line = raw.Split('#')[0].Trim();
            if (line.Length == 0) continue;
            if (line.StartsWith('['))
            {
                Check(line.Equals(sections.Count == 0 ? "[Interface]" : "[Peer]", StringComparison.OrdinalIgnoreCase) && sections.Count <= 32, lineNo);
                sections.Add(new());
                continue;
            }
            var pair = line.Split('=', 2, StringSplitOptions.TrimEntries);
            Check(sections.Count > 0 && pair.Length == 2 && pair[1].Length > 0, lineNo);
            var (name, value) = (pair[0].ToLowerInvariant(), pair[1]);
            Check(sections[^1].Add(name) || name is "dns" or "address" or "allowedips", lineNo);
            var values = value.Split(',', StringSplitOptions.TrimEntries);
            bool Network(string v)
            {
                var parts = v.Split('/');
                return parts.Length == 2 && IPAddress.TryParse(parts[0], out var ip) && int.TryParse(parts[1], out var prefix) &&
                    prefix >= 0 && prefix <= ip.GetAddressBytes().Length * 8;
            }
            Check(sections.Count == 1 ? name switch {
                "privatekey" => Key(value),
                "address" => values.All(Network),
                "listenport" => ushort.TryParse(value, out _),
                "mtu" => ushort.TryParse(value, out var mtu) && mtu >= 576,
                "dns" => values.All(Host),
                _ => false
            } : name switch {
                "publickey" => Key(value) && peers.Add(value),
                "presharedkey" => Key(value),
                "persistentkeepalive" => ushort.TryParse(value, out _),
                "endpoint" => Uri.TryCreate("wg://" + value, UriKind.Absolute, out var uri) && Host(uri.Host) &&
                    uri.Port is > 0 and <= 65535 && !value.Any(c => c is '/' or '@' or '?' or '#'),
                "allowedips" => values.All(v => Network(v) && routes.Add(v)),
                _ => false
            }, lineNo);
        }
        Check(sections.Count >= 2 && sections[0].IsSupersetOf(["privatekey", "address"]) &&
            sections.Skip(1).All(peer => peer.IsSupersetOf(["publickey", "endpoint", "allowedips"])));
        return peers.Count;
    }

    // Only inline material is accepted. No file names, escaping, nested configs, hooks or management options.
    internal static void ValidateOpenVpn(string text)
    {
        var seen = new HashSet<string>();
        var lines = text.Split('\n');
        for (int i = 0; i < lines.Length; i++)
        {
            var line = lines[i].Trim();
            if (line.Length == 0 || line[0] is ';' or '#') continue;
            if (line.StartsWith('<'))
            {
                var name = line.Trim('<', '>');
                Check(name is "ca" or "key" or "cert" or "tls-crypt" or "tls-crypt-v2" or "tls-auth" or "auth-user-pass", i+1);
                Check(line == $"<{name}>" && seen.Add(name), i+1);
                var body = new List<string>();
                while (++i < lines.Length && lines[i] != $"</{name}>")
                {
                    Check(!lines[i].Contains('<') && !lines[i].Contains('>') && lines[i].Length < 2048, i+1);
                    body.Add(lines[i]);
                }
                Check(i < lines.Length && body.Count > 0, i+1);
                var data = string.Join("\n", body);
                if (name is "ca" or "cert")
                {
                    using var certificate = X509Certificate2.CreateFromPem(data);
                    Check(certificate.NotAfter > DateTime.Now && certificate.NotBefore <= DateTime.Now, i+1);
                }
                if (name == "key") Check(Regex.IsMatch(data, @"(?m)^-----BEGIN (?:RSA |EC |ENCRYPTED )?PRIVATE KEY-----$") &&
                    data.EndsWith("PRIVATE KEY-----", StringComparison.Ordinal), i+1);
                if (name is "tls-auth" or "tls-crypt")
                    Check(data.Contains("BEGIN OpenVPN Static key V1") && data.Contains("END OpenVPN Static key V1"), i+1);
                if (name == "tls-crypt-v2")
                    Check(data.Contains("BEGIN OpenVPN tls-crypt-v2 client key") && data.Contains("END OpenVPN tls-crypt-v2 client key"), i+1);
                if (name == "auth-user-pass") Check(body.Count == 2 && body.All(x => x.Trim().Length != 0), i+1);
                continue;
            }
            Check(line.Length < 1024 && Regex.IsMatch(line, @"^[A-Za-z0-9_.:/+ \t-]+$"), i+1);
            var fields = line.Split([' ', '\t'], StringSplitOptions.RemoveEmptyEntries);
            string option = fields[0], value = fields.Length == 2 ? fields[1] : "";
            if (WindowsProtectedLayout.IsStable && option.TrimStart('-') is
                "windows-driver" or "dev-node" or "disable-dco" or "enable-dco" or "dco")
            {
                bool compatible = (option == "windows-driver" && value == "tap-windows6" ||
                    option == "disable-dco" && fields.Length == 1) && seen.Add(option);
                if (!compatible)
                    throw new OpenVpnDriverCompatibilityException(i + 1);
                continue;
            }
            Check(seen.Add(option) || option is "route" or "route-ipv6" or "remote" or "dhcp-option", i+1);
            bool Protocol(string s) => s is "tcp-client" or "tcp" or "udp" or "udp4" or "udp6" or "tcp4-client" or "tcp6-client";
            Check(option switch {
                "client" or "nobind" or "persist-key" or "persist-tun" or "auth-nocache" or "remote-random" or "pull" or "route-nopull" or "block-outside-dns" => fields.Length == 1,
                "dev" => value == "tun",
                "remote" => fields.Length is >= 2 and <= 4 && Host(fields[1]) &&
                    (fields.Length < 3 || Port(fields[2])) && (fields.Length < 4 || Protocol(fields[3])),
                "proto" => Protocol(value),
                "remote-cert-tls" => value == "server",
                "tls-version-min" or "tls-version-max" => value is "1.2" or "1.3",
                "key-direction" => value is "0" or "1",
                "resolv-retry" => value == "infinite" || uint.TryParse(value, out _),
                "server-poll-timeout" => int.TryParse(value, out var pollSeconds) && pollSeconds > 0,
                "connect-retry" => fields.Length is 2 or 3 &&
                    fields.Skip(1).All(x => int.TryParse(x, out var seconds) && seconds > 0),
                "verb" => value is "0" or "1" or "2" or "3" or "4",
                "auth" or "cipher" or "data-ciphers" or "data-ciphers-fallback" or "tls-cipher" or "tls-ciphersuites" =>
                    value.Length > 0 && !value.Contains("none", StringComparison.OrdinalIgnoreCase),
                "redirect-gateway" => fields.Skip(1).All(x => x is "def1" or "ipv6" or "bypass-dhcp" or "bypass-dns"),
                "route" => fields.Length is >= 2 and <= 5 && Uri.CheckHostName(fields[1]) == UriHostNameType.IPv4 &&
                    (fields.Length < 3 || Uri.CheckHostName(fields[2]) == UriHostNameType.IPv4) &&
                    (fields.Length < 4 || fields[3] is "vpn_gateway" or "net_gateway" || Uri.CheckHostName(fields[3]) == UriHostNameType.IPv4) &&
                    (fields.Length < 5 || uint.TryParse(fields[4], out _)),
                "route-ipv6" => fields.Length is >= 2 and <= 4 && fields[1].Contains(':') && IPNetwork.TryParse(fields[1], out _) &&
                    (fields.Length < 3 || Uri.CheckHostName(fields[2]) == UriHostNameType.IPv6) &&
                    (fields.Length < 4 || uint.TryParse(fields[3], out _)),
                "dhcp-option" => fields.Length == 3 && fields[1] is "DNS" or "DNS6" && IPAddress.TryParse(fields[2], out _),
                "ping" or "ping-restart" or "reneg-sec" or "connect-timeout" or "tun-mtu" => uint.TryParse(value, out _),
                "port" => Port(value),
                "keepalive" => fields.Length == 3 && fields.Skip(1).All(x => uint.TryParse(x, out _)),
                "explicit-exit-notify" => fields.Length == 1 || uint.TryParse(value, out _),
                "verify-x509-name" => fields.Length == 2 || fields.Length == 3 && fields[2] is "name" or "name-prefix" or "subject",
                _ => false
            }, i+1);
        }
        Check(seen.IsSupersetOf(["client","remote","dev","ca","remote-cert-tls"]) &&
            seen.Contains("key") == seen.Contains("cert") && (seen.Contains("cert") || seen.Contains("auth-user-pass")) &&
            seen.Count(name => name is "tls-auth" or "tls-crypt" or "tls-crypt-v2") <= 1);
    }
}
