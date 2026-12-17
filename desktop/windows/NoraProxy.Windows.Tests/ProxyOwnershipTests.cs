using NoraProxy.Windows.Core;
using static NoraProxy.Windows.Core.ProxyOwnership;

internal static class ProxyOwnershipTests
{
    internal static void Run()
    {
        static void Assert(bool condition) { if (!condition) throw new Exception("Proxy ownership assertion failed."); }
        var now = DateTimeOffset.UnixEpoch.AddDays(40);
        var owner = Guid.Parse("e57860a1-29d7-4f33-a502-1b0c30ae4549");
        var previous = new Snapshot(Value.Missing, new(Kind.ExpandString, Text: "%DISABLED_ENDPOINT%"),
            new(Kind.String, Text: "intranet"), Value.Missing, Discovery.Disabled);
        var journal = Begin(previous, previous, owner, 2080, listenerVerified: true, now)
            ?? throw new Exception("Expected ownership acquisition.");
        var plan = Apply(journal);
        Assert(plan.Select(s => s.Name).SequenceEqual(new[] { "ProxyServer", "ProxyOverride", "ProxyEnable" }));
        Assert(PlanRecovery(journal, previous, owner, now).Kind == RecoveryKind.NoChanges);
        var partial = previous with { Server = plan[0].Value };
        var undoPartial = PlanRecovery(journal, partial, owner, now);
        Assert(undoPartial.Kind == RecoveryKind.Restore && undoPartial.Steps.Single().Value.Type == Kind.ExpandString);
        var live = partial with { Bypass = plan[1].Value, Enable = plan[2].Value };
        var undo = PlanRecovery(journal, live, owner, now);
        Assert(undo.Steps.Select(s => s.Name).SequenceEqual(new[] { "ProxyEnable", "ProxyOverride", "ProxyServer" }));
        Assert(undo.Steps[0].Value == Value.Missing && undo.Steps[1].Value == previous.Bypass);
        // Interrupted rollback is the same exact prefix as interrupted application.
        var midway = live with { Enable = previous.Enable };
        Assert(PlanRecovery(journal, midway, owner, now).Steps.Count == 2);
        // Non-prefix writes and third-party overrides are never ours.
        Assert(PlanRecovery(journal, previous with { Enable = plan[2].Value }, owner, now).Kind == RecoveryKind.ForeignChanges);
        Assert(PlanRecovery(journal, live with { Server = new(Kind.String, Text: "other.example:8080") }, owner, now).Kind == RecoveryKind.ForeignChanges);
        Assert(PlanRecovery(journal, live with { Bypass = new(Kind.ExpandString, Text: "") }, owner, now).Kind == RecoveryKind.ForeignChanges);
        var pac = previous with { Pac = new(Kind.String, Text: "https://corp.invalid/proxy.pac") };
        Assert(Begin(pac, pac, owner, 2080, true, now) is null);
        Assert(PlanRecovery(journal, live with { Pac = pac.Pac }, owner, now).Kind == RecoveryKind.ForeignChanges);
        var wpad = previous with { AutoDiscovery = Discovery.Enabled };
        Assert(Begin(wpad, wpad, owner, 2080, true, now) is null);
        var unknown = previous with { AutoDiscovery = Discovery.Unknown };
        Assert(Begin(unknown, unknown, owner, 2080, true, now) is null);
        var activeProxy = previous with { Enable = new(Kind.DWord, 1) };
        Assert(Begin(activeProxy, activeProxy, owner, 2080, true, now) is null);
        Assert(Begin(previous, partial, owner, 2080, true, now) is null);
        Assert(Begin(previous, previous, owner, 2080, false, now) is null);
        Assert(Begin(previous, previous, owner, 0, true, now) is null);
        Assert(PlanRecovery(journal, live, Guid.Empty, now).Kind == RecoveryKind.StaleJournal);
        Assert(PlanRecovery(journal, live, owner, now.AddDays(8)).Kind == RecoveryKind.StaleJournal);
    }
}
