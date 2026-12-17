using System.Text.Json;

namespace NoraProxy.Windows.Core;

/// A session-only counter. Its wire format has no field for user-supplied strings or exceptions.
internal sealed class WindowsReportBatch
{
    internal static readonly Dictionary<string,string> Labels = new() {
        ["invalid_configuration"] = "کانفیگ نامعتبر",
        ["native_start_failed"] = "راه‌اندازی ناموفق موتور",
        ["preparation_failed"] = "اشکال در آماده‌سازی",
        ["confirmation_timeout"] = "پایان مهلت تأیید اتصال",
        ["active_route_probe_failed"] = "تأیید نشدن مسیر تونل",
        ["underlying_network_lost"] = "قطع شبکهٔ اصلی",
        ["auto_recovery_failed"] = "بازیابی ناموفق",
        ["vpn_permission_denied"] = "رد مجوز اتصال",
        ["subscription_refresh_failed"] = "دریافت ناموفق اشتراک",
        ["credential_rejected"] = "رد احراز هویت",
        ["runtime_unavailable"] = "موتور نصب یا تأیید نشد",
        ["tunnel_stop_failed"] = "توقف تأیید نشد",
        ["ssh_host_key_mismatch"] = "اثر انگشت SSH ناسازگار بود",
        ["openvpn_tls_failed"] = "تأیید نشدن گواهی OpenVPN",
        ["wireguard_unconfirmed"] = "تأیید نشدن تبادل کلید WireGuard"
    };
    private readonly Dictionary<string,int> _counts = new();
    private Dictionary<string,int>? _pending;
    private string? _nonce;
    public bool Consented { get; private set; }
    public int Count => _counts.Values.Sum();

    internal void SetConsent(bool enabled)
    {
        Consented = enabled;
        if (!enabled) Clear();
    }
    internal void Clear()
    {
        _counts.Clear();
        _pending = null;
        _nonce = null;
    }
    internal void Record(string code)
    {
        if (Consented && Labels.ContainsKey(code))
            _counts[code] = Math.Min(8, _counts.GetValueOrDefault(code) + 1);
    }
    internal string Summary(bool pending = false) => string.Join("\n",
        (pending ? _pending ?? _counts : _counts).Select(kv => $"{Labels[kv.Key]}  ·  {kv.Value}"));
    internal string Prepare(Version version)
    {
        if (!Consented || Count == 0) throw new InvalidOperationException();
        _nonce ??= Guid.NewGuid().ToString("N");
        _pending ??= new(_counts);
        return JsonSerializer.Serialize(new {
            schema = 2, platform = "windows", app_version = version.ToString(3), batch = _nonce, events = _pending
        });
    }
    internal void Acknowledge()
    {
        if (_pending is null || !Consented) return;
        foreach (var item in _pending)
        {
            var remainder = _counts.GetValueOrDefault(item.Key) - item.Value;
            if (remainder > 0) _counts[item.Key] = remainder;
            else _counts.Remove(item.Key);
        }
        _pending = null;
        _nonce = null;
    }
}
