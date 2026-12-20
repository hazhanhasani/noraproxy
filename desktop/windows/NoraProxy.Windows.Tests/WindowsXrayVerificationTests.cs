using NoraProxy.Windows.Core;

internal static class WindowsXrayVerificationTests
{
    internal static void Run()
    {
        var proof = new WindowsXrayVerification();
        var route = new WindowsXrayVerification.Route(10, 20, "adapter");
        var first = proof.Capture(route);
        Require(!proof.CanReuse(first, 1_000), "Owned routes alone cannot establish data-path evidence.");
        Require(proof.Record(first, first, 1_000), "Fresh proof must be accepted.");
        Require(proof.CanReuse(first, 45_999), "Matching proof may be reused within its original lifetime.");
        Require(!proof.CanReuse(first, 46_000), "Expired evidence cannot be reused.");
        Require(!proof.CanReuse(proof.Capture(route with { IPv6 = 22 }), 1_001), "IPv6 ownership changed.");
        Require(!proof.CanReuse(proof.Capture(route with { AdapterId = "replacement" }), 1_001), "The TUN adapter was replaced.");
        Require(!proof.CanReuse(proof.Capture(null), 1_001), "Lost routes cannot reuse connection evidence.");

        proof.NetworkChanged();
        Require(!proof.CanReuse(first, 1_002), "Even an identical old stamp must be invalid after a network change.");
        var updated = proof.Capture(route);
        Require(!proof.CanReuse(updated, 1_002), "Identical indices after a network change need a fresh probe.");
        Require(!proof.Record(first, updated, 1_002), "A probe spanning a network event must be discarded.");
        Require(!proof.Record(updated, proof.Capture(route with { IPv6 = 23 }), 1_002), "A concurrent route change must discard the probe.");
        Require(!proof.Record(updated, proof.Capture(null), 1_002), "A probe finishing without owned routes cannot pass.");
        Require(proof.Record(updated, updated, 1_003) && proof.CanReuse(updated, 1_004), "Fresh evidence after recovery is usable.");
        proof.Clear();
        Require(!proof.CanReuse(updated, 1_005), "Losing probe evidence must fail closed.");

        static void Require(bool pass, string message)
        {
            if (!pass) throw new InvalidOperationException(message);
        }
    }
}
