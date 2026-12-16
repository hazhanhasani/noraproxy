namespace NoraProxy.Windows.Core;

/// <summary>A local import. Entries do not imply a server is connected or verified.</summary>
public sealed record SubscriptionEntry(
    Guid Id, string Kind, string DisplayName, string Value, DateTimeOffset ImportedAt, Guid? SourceSubscriptionId = null)
{
    [System.Text.Json.Serialization.JsonIgnore]
    public bool CanTunnel => Kind is "ssh" or "openvpn" or "wireguard";
    [System.Text.Json.Serialization.JsonIgnore]
    public bool CanRefresh => Kind == "subscription";
    public override string ToString() => DisplayName;
}

