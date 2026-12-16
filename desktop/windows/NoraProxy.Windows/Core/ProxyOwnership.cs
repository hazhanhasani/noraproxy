namespace NoraProxy.Windows.Core;

/// <summary>Pure recovery policy. This module never reads or mutates Windows settings.</summary>
internal static class ProxyOwnership
{
    internal enum Kind { Missing, DWord, String, ExpandString }
    internal enum Discovery { Unknown, Disabled, Enabled }
    internal enum RecoveryKind { NoChanges, Restore, ForeignChanges, StaleJournal }

    internal sealed record Value(Kind Type, uint Dword = 0, string? Text = null)
    {
        public static readonly Value Missing = new(Kind.Missing);
        internal bool IsWellFormed => Type switch
        {
            Kind.Missing => Dword == 0 && Text is null,
            Kind.DWord => Text is null,
            Kind.String or Kind.ExpandString => Dword == 0 && Text is { Length: <= 4096 } && !Text.Contains('\0'),
            _ => false
        };
    }

    internal sealed record Snapshot(Value Enable, Value Server, Value Bypass, Value Pac, Discovery AutoDiscovery)
    {
        internal bool IsWellFormed => new[] { Enable, Server, Bypass, Pac }.All(x => x.IsWellFormed) &&
            Enable.Type is Kind.Missing or Kind.DWord &&
            new[] { Server, Bypass, Pac }.All(x => x.Type is Kind.Missing or Kind.String or Kind.ExpandString);
    }

    // Owner is a durable per-acquisition token from the single, per-user writer. It is not a process ID.
    internal sealed record Journal(Guid Owner, int LoopbackPort, Snapshot Prior, DateTimeOffset CreatedAt);
    internal sealed record Step(string Name, Value Expected, Value Value);
    internal sealed record Recovery(RecoveryKind Kind, IReadOnlyList<Step> Steps);

    private static bool CanAcquire(Snapshot snapshot) =>
        snapshot.IsWellFormed && snapshot.Enable.Dword == 0 &&
        string.IsNullOrEmpty(snapshot.Pac.Text) && snapshot.AutoDiscovery == Discovery.Disabled;

    internal static Journal? Begin(
        Snapshot observed, Snapshot immediatelyBefore, Guid owner, int loopbackPort,
        bool listenerVerified, DateTimeOffset now)
    {
        if (!listenerVerified || observed != immediatelyBefore || owner == Guid.Empty || loopbackPort is < 1 or > 65535 ||
            !CanAcquire(observed)) return null;
        return new Journal(owner, loopbackPort, observed, now);
    }

    private static Snapshot Targets(Journal journal) => journal.Prior with
    {
        Enable = new(Kind.DWord, 1),
        Server = new(Kind.String, Text: FormattableString.Invariant($"127.0.0.1:{journal.LoopbackPort}")),
        Bypass = new(Kind.String, Text: "")
    };

    private static IEnumerable<(string Name, Value Before, Value After)> Fields(Journal journal)
    {
        var target = Targets(journal);
        // Enable last. Rollback therefore disables first; both directions use the same prefix recovery.
        yield return ("ProxyServer", journal.Prior.Server, target.Server);
        yield return ("ProxyOverride", journal.Prior.Bypass, target.Bypass);
        yield return ("ProxyEnable", journal.Prior.Enable, target.Enable);
    }

    internal static IReadOnlyList<Step> Apply(Journal journal)
    {
        if (!IsValid(journal)) throw new ArgumentException("Invalid proxy ownership journal.");
        return Fields(journal).Where(x => x.Before != x.After)
            .Select(x => new Step(x.Name, x.Before, x.After)).ToArray();
    }

    private static bool IsValid(Journal journal) =>
        journal.Owner != Guid.Empty && journal.LoopbackPort is >= 1 and <= 65535 && CanAcquire(journal.Prior);

    internal static Recovery PlanRecovery(Journal journal, Snapshot current, Guid expectedOwner, DateTimeOffset now)
    {
        var age = now - journal.CreatedAt;
        if (!IsValid(journal) || journal.Owner != expectedOwner || age < TimeSpan.Zero || age > TimeSpan.FromDays(7))
            return new(RecoveryKind.StaleJournal, []);

        // Accept only the exact whole snapshot represented by a write prefix. A PAC or any
        // other external change (even a different registry type) is not ours to roll back.
        var state = journal.Prior;
        if (state == current) return new(RecoveryKind.NoChanges, []);
        var completed = new List<Step>(3);
        foreach (var step in Apply(journal))
        {
            state = step.Name switch
            {
                "ProxyServer" => state with { Server = step.Value },
                "ProxyOverride" => state with { Bypass = step.Value },
                "ProxyEnable" => state with { Enable = step.Value },
                _ => throw new InvalidOperationException()
            };
            completed.Add(new Step(step.Name, step.Value, step.Expected));
            if (state == current)
            {
                completed.Reverse();
                return new(RecoveryKind.Restore, completed);
            }
        }
        return new(RecoveryKind.ForeignChanges, []);
    }
}
