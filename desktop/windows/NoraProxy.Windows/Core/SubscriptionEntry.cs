namespace NoraProxy.Windows.Core;

/// <summary>A local import. Entries do not imply a server is connected or verified.</summary>
public sealed record SubscriptionEntry(
    Guid Id, string Kind, string DisplayName, string Value, DateTimeOffset ImportedAt, Guid? SourceSubscriptionId = null)
{
    [System.Text.Json.Serialization.JsonIgnore]
    internal bool IsArchived => Kind is "openvpn" or "openvpn-link" or "json-openvpn-link";
    [System.Text.Json.Serialization.JsonIgnore]
    public bool CanTunnel => Kind is "ssh" or "wireguard"
        ? SourceSubscriptionId is null && NativeProfile.Detect(Value) == Kind : CanUseXray;

    [System.Text.Json.Serialization.JsonInclude]
    internal SubscriptionUsage? Usage { get; init; }

    private static readonly System.Runtime.CompilerServices.ConditionalWeakTable<SubscriptionEntry, Eligibility> Checked = new();
    private sealed record Eligibility(XrayCompatibilityIssue? Failure);
    private bool IsXrayLink => Kind is "vless" or "vmess" or "ss" or "trojan";
    private Eligibility XrayEligibility => Checked.GetValue(this, static entry =>
    {
        try
        {
            _ = WindowsXrayProfile.BuildTun(entry.Value);
            return new Eligibility(null);
        }
        catch (XrayCompatibilityException error) { return new Eligibility(error.Issue); }
        catch (Exception) { return new Eligibility(XrayCompatibilityIssue.Malformed); }
    });

    [System.Text.Json.Serialization.JsonIgnore]
    public bool CanUseXray => IsXrayLink && XrayEligibility.Failure is null;

    [System.Text.Json.Serialization.JsonIgnore]
    internal string? TunnelCompatibilityMessage
    {
        get
        {
            if (IsXrayLink)
                return XrayEligibility.Failure is { } issue ? XrayCompatibilityException.Describe(issue) : null;
            if (CanTunnel) return null;
            if (IsArchived) return "این پروفایل بایگانی شده و به اتصال اضافه نمی‌شود.";
            if (Kind.StartsWith("json-", StringComparison.Ordinal))
                return "پروفایل JSON ذخیره شده است؛ برای اتصال، یک لینک پشتیبانی‌شده وارد کنید.";
            return Kind switch
            {
                "hysteria2" or "hy2" => "اتصال Hysteria2 در نسخهٔ ویندوز نورا فعال نیست.",
                "tuic" => "اتصال TUIC در نسخهٔ ویندوز نورا فعال نیست.",
                "ssh" or "wireguard" => "برای اتصال، این پروفایل را جداگانه و به‌صورت معتبر وارد کنید.",
                _ => "این نوع کانفیگ در ویندوز به اتصال اضافه نمی‌شود."
            };
        }
    }
    [System.Text.Json.Serialization.JsonIgnore]
    public bool CanRefresh => Kind == "subscription";
    public override string ToString() => DisplayName;
}

