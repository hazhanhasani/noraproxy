namespace NoraProxy.Windows.Core;

/// <summary>A local import. Entries do not imply a server is connected or verified.</summary>
public sealed record SubscriptionEntry(
    Guid Id, string Kind, string DisplayName, string Value, DateTimeOffset ImportedAt, Guid? SourceSubscriptionId = null)
{
    // A temporary desktop presentation/connection policy, never a storage schema change.
    [System.Text.Json.Serialization.JsonIgnore]
    internal bool IsVisible => !Kind.Equals("openvpn", StringComparison.OrdinalIgnoreCase) &&
        !Kind.Equals("openvpn-link", StringComparison.OrdinalIgnoreCase);

    [System.Text.Json.Serialization.JsonIgnore]
    public bool CanTunnel => IsVisible && (Kind is "ssh" or "wireguard"
        ? SourceSubscriptionId is null && NativeProfile.Detect(Value) == Kind : CanUseXray);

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

