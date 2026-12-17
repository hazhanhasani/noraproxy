namespace NoraProxy.Windows.Core;

/// <summary>A local import. Entries do not imply a server is connected or verified.</summary>
public sealed record SubscriptionEntry(
    Guid Id, string Kind, string DisplayName, string Value, DateTimeOffset ImportedAt, Guid? SourceSubscriptionId = null)
{
    [System.Text.Json.Serialization.JsonIgnore]
    public bool CanTunnel => Kind is "ssh" or "openvpn" or "wireguard"
        ? Checked.GetValue(this, static entry => {
            try {
                if (NativeProfile.Detect(entry.Value) != entry.Kind) return new Eligibility(false);
                NativeProfile.Validate(entry.Kind, entry.Value);
                if (entry.SourceSubscriptionId.HasValue && entry.Kind == "ssh")
                {
                    var profile = NativeProfile.ParseSsh(entry.Value);
                    if (profile.Local != null || profile.Remote != null) return new Eligibility(false);
                }
                return new Eligibility(true);
            } catch (ArgumentException) { return new Eligibility(false); }
        }).Allowed : CanUseXray;

    [System.Text.Json.Serialization.JsonInclude]
    internal SubscriptionUsage? Usage { get; init; }

    private static readonly System.Runtime.CompilerServices.ConditionalWeakTable<SubscriptionEntry, Eligibility> Checked = new();
    private sealed record Eligibility(bool Allowed);
    [System.Text.Json.Serialization.JsonIgnore]
    public bool CanUseXray => Kind is "vless" or "vmess" or "ss" or "trojan" or "hysteria2" or "hy2" && Checked.GetValue(this, static entry =>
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

