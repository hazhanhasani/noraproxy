// Release-gate prototype restricted to the test assembly: no operating-system effects.
internal static class WindowsRuntimeUpgradePlannerTests
{
    private enum Active { Missing, VerifiedPrevious, Candidate, Other }
    private enum Readiness { NotChecked, Passed, Failed }
    private enum Journal { None, Prepared, PreviousSaved, CandidateActivated }
    private enum Decision
    {
        WaitForMaintenance, Refuse, PrepareJournal, SavePrevious, ActivateCandidate, CheckCandidate,
        Commit, RestorePrevious, VerifyRestoredPrevious, KeepBackupAndBlock
    }

    private sealed record Snapshot(
        Journal Phase, Active Current, bool VerifiedBackup, bool AuthenticatedManifest,
        bool CompleteMatchingStagedPayload, bool StrictlyNewerVersion, bool ProtectedLayout,
        bool HoldsMachineBarrier, bool NoSessions, Readiness Check);

    // Every value represents evidence supplied by a future privileged transition driver.
    // The test model never opens a file, trusts a certificate, or performs the decision.
    private static Decision Next(Snapshot s)
    {
        if (!s.HoldsMachineBarrier || !s.NoSessions) return Decision.WaitForMaintenance;
        if (!s.ProtectedLayout) return Decision.KeepBackupAndBlock;
        bool candidate = s.AuthenticatedManifest && s.CompleteMatchingStagedPayload && s.StrictlyNewerVersion;

        return (s.Phase, s.Current) switch
        {
            (Journal.None, Active.VerifiedPrevious) when !s.VerifiedBackup =>
                candidate ? Decision.PrepareJournal : Decision.Refuse,
            (Journal.Prepared, Active.VerifiedPrevious) when !s.VerifiedBackup =>
                candidate ? Decision.SavePrevious : Decision.Refuse,
            // A crash can happen after the directory move but before the journal update.
            (Journal.Prepared, Active.Missing) when s.VerifiedBackup => Decision.RestorePrevious,
            (Journal.PreviousSaved, Active.Missing) when s.VerifiedBackup =>
                candidate ? Decision.ActivateCandidate : Decision.RestorePrevious,
            // Never commit when activation cannot be reconciled with the journal.
            (Journal.PreviousSaved, Active.Candidate) when s.VerifiedBackup => Decision.RestorePrevious,
            (Journal.CandidateActivated, Active.Candidate) when s.VerifiedBackup =>
                !candidate || s.Check == Readiness.Failed ? Decision.RestorePrevious :
                s.Check == Readiness.Passed ? Decision.Commit : Decision.CheckCandidate,
            (Journal.CandidateActivated, Active.Missing) when s.VerifiedBackup => Decision.RestorePrevious,
            (Journal.PreviousSaved or Journal.CandidateActivated, Active.VerifiedPrevious) =>
                Decision.VerifyRestoredPrevious,
            _ => Decision.KeepBackupAndBlock
        };
    }

    internal static void Run()
    {
        var ready = new Snapshot(Journal.None, Active.VerifiedPrevious, false, true, true, true,
            true, true, true, Readiness.NotChecked);
        Expect(ready, Decision.PrepareJournal);
        Expect(ready with { Phase = Journal.Prepared }, Decision.SavePrevious);
        Expect(ready with { AuthenticatedManifest = false }, Decision.Refuse);
        Expect(ready with { CompleteMatchingStagedPayload = false }, Decision.Refuse);
        Expect(ready with { StrictlyNewerVersion = false }, Decision.Refuse);
        Expect(ready with { NoSessions = false }, Decision.WaitForMaintenance);
        Expect(ready with { HoldsMachineBarrier = false }, Decision.WaitForMaintenance);
        Expect(ready with { ProtectedLayout = false }, Decision.KeepBackupAndBlock);

        var backup = ready with { Phase = Journal.PreviousSaved, Current = Active.Missing, VerifiedBackup = true };
        Expect(backup with { Phase = Journal.Prepared }, Decision.RestorePrevious);
        Expect(backup, Decision.ActivateCandidate);
        Expect(backup with { CompleteMatchingStagedPayload = false }, Decision.RestorePrevious);
        Expect(backup with { VerifiedBackup = false }, Decision.KeepBackupAndBlock);
        Expect(backup with { Current = Active.Candidate }, Decision.RestorePrevious);

        var active = backup with { Phase = Journal.CandidateActivated, Current = Active.Candidate };
        Expect(active, Decision.CheckCandidate);
        Expect(active with { Check = Readiness.Passed }, Decision.Commit);
        Expect(active with { Check = Readiness.Passed, AuthenticatedManifest = false }, Decision.RestorePrevious);
        Expect(active with { Check = Readiness.Failed }, Decision.RestorePrevious);
        Expect(active with { VerifiedBackup = false, Check = Readiness.Passed }, Decision.KeepBackupAndBlock);
        Expect(active with { Current = Active.VerifiedPrevious }, Decision.VerifyRestoredPrevious);
        Expect(active with { Current = Active.Other }, Decision.KeepBackupAndBlock);
        Console.WriteLine("Pure runtime upgrade decision matrix passed (no real upgrade).");
    }

    private static void Expect(Snapshot state, Decision expected)
    {
        var decision = Next(state);
        if (decision != expected) throw new Exception($"Runtime upgrade decision: expected {expected}, got {decision}.");
    }
}
