namespace NoraProxy.Windows.Core;

/// <summary>A local import. Entries do not imply a server is connected or verified.</summary>
public sealed record SubscriptionEntry(
    Guid Id, string Kind, string DisplayName, string Value, DateTimeOffset ImportedAt, Guid? SourceSubscriptionId = null)
{
    [System.Text.Json.Serialization.JsonIgnore]
    internal bool IsArchived => Kind is "openvpn" or "openvpn-link" or "json-openvpn-link";
    [System.Text.Json.Serialization.JsonIgnore]
    public bool CanTunnel => Kind switch {
        "ssh" => SourceSubscriptionId is null && NativeProfile.Detect(Value) == Kind,
        "wireguard" => (SourceSubscriptionId is null || IsPanelWireGuard) && NativeProfile.Detect(Value) == Kind,
        _ => CanUseXray
    };

    [System.Text.Json.Serialization.JsonInclude]
    internal bool IsPanelWireGuard { get; init; }

    [System.Text.Json.Serialization.JsonInclude]
    internal SubscriptionUsage? Usage { get; init; }

    private static readonly System.Runtime.CompilerServices.ConditionalWeakTable<SubscriptionEntry, Eligibility> Checked = new();
    private sealed record Eligibility(bool Allowed);
    [System.Text.Json.Serialization.JsonIgnore]
    public bool CanUseXray => Kind is "vless" or "vmess" or "ss" or "trojan" && Checked.GetValue(this, static entry =>
    {
        try
        {
            _ = WindowsXrayProfile.BuildTun(entry.Value);
            return new Eligibility(true);
        }
        catch (Exception) { return new Eligibility(false); }
    }).Allowed;
    [System.Text.Json.Serialization.JsonIgnore]
    public bool CanRefresh => Kind == "subscription";
    public override string ToString() => DisplayName;
}

