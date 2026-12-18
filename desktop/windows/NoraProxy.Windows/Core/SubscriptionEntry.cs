namespace NoraProxy.Windows.Core;

/// <summary>A local import. Entries do not imply a server is connected or verified.</summary>
public sealed record SubscriptionEntry(
    Guid Id, string Kind, string DisplayName, string Value, DateTimeOffset ImportedAt, Guid? SourceSubscriptionId = null)
{
    [System.Text.Json.Serialization.JsonIgnore]
    public bool CanTunnel => Kind is "ssh" or "openvpn" or "wireguard"
        ? SourceSubscriptionId is null && NativeProfile.Detect(Value) == Kind : CanUseXray;

    [System.Text.Json.Serialization.JsonInclude]
    internal SubscriptionUsage? Usage { get; init; }

    private static readonly System.Runtime.CompilerServices.ConditionalWeakTable<SubscriptionEntry, Eligibility> Checked = new();
    private sealed record Eligibility(string? Issue);
    private bool IsXrayKind => Kind is "vless" or "vmess" or "ss" or "trojan";
    private Eligibility XrayEligibility =>
        Checked.GetValue(this, static entry => new(WindowsXrayProfile.CompatibilityIssue(entry.Value)));

    [System.Text.Json.Serialization.JsonIgnore]
    public bool CanUseXray => IsXrayKind && XrayEligibility.Issue is null;

    [System.Text.Json.Serialization.JsonIgnore]
    internal string? CompatibilityIssue => Kind switch
    {
        "vless" or "vmess" or "ss" or "trojan" => XrayEligibility.Issue,
        "hysteria2" or "hy2" => "موتور Windows هنوز از Hysteria2 پشتیبانی نمی‌کند.",
        "tuic" => "موتور Windows هنوز از TUIC پشتیبانی نمی‌کند.",
        "ssh" or "openvpn" or "wireguard" when SourceSubscriptionId is not null =>
            "برای اتصال، این پروفایل بومی را جدا از اشتراک وارد کنید.",
        "ssh" or "openvpn" or "wireguard" => CanTunnel ? null : "قالب یا گزینه‌های پروفایل بومی معتبر نیست.",
        _ => "این نوع مسیر در موتور ویندوز قابل اتصال نیست."
    };
    [System.Text.Json.Serialization.JsonIgnore]
    public bool CanRefresh => Kind == "subscription";
    public override string ToString() => DisplayName;
}

