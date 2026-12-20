using NoraProxy.Windows.Core;

internal static class WindowsQuickConnectTests
{
    internal static async Task RunAsync()
    {
        static void Check(bool condition, string message)
        {
            if (!condition) throw new Exception(message);
        }
        var entries = Enumerable.Range(1, 4)
            .Select(i => new SubscriptionEntry(Guid.NewGuid(), "vless", i.ToString(), "fixture", DateTimeOffset.UtcNow))
            .ToArray();

        int attempts = 0;
        var chosen = new List<Guid>();
        await WindowsQuickConnect.RunAsync(entries, (_, markVerified, _) =>
        {
            attempts++;
            if (attempts == 1) throw new TunnelError("fixture", "active_route_probe_failed");
            markVerified();
            return Task.CompletedTask;
        }, next => { chosen.Add(next.Id); return true; }, CancellationToken.None);
        Check(attempts == 2 && chosen.SequenceEqual(new[] { entries[1].Id }),
            "The next ranked route should be tried only after verified cleanup.");

        async Task StopAfter(string code, bool verified)
        {
            attempts = 0;
            try
            {
                await WindowsQuickConnect.RunAsync(entries, (_, markVerified, _) =>
                {
                    attempts++;
                    if (verified) markVerified();
                    throw new TunnelError("fixture", code);
                }, _ => true, CancellationToken.None);
                throw new Exception("The last failure must be propagated.");
            }
            catch (TunnelError error) when (error.Code == code) { }
            Check(attempts == 1, "Do not retry failed cleanup, denied UAC, or a previously verified session.");
        }
        await StopAfter("tunnel_stop_failed", verified: false);
        await StopAfter("vpn_permission_denied", verified: false);
        await StopAfter("active_route_probe_failed", verified: true);

        attempts = 0;
        try
        {
            await WindowsQuickConnect.RunAsync(entries, (_, _, _) =>
            {
                attempts++;
                throw new TunnelError("fixture", "active_route_probe_failed");
            }, _ => true, CancellationToken.None);
        }
        catch (TunnelError error) when (error.Code == "active_route_probe_failed") { }
        Check(attempts == 3, "At most three Xray connection attempts per action.");

        using var cancel = new CancellationTokenSource();
        attempts = 0;
        try
        {
            await WindowsQuickConnect.RunAsync(entries, (_, _, _) =>
            {
                attempts++;
                cancel.Cancel();
                throw new TunnelError("fixture", "active_route_probe_failed");
            }, _ => throw new Exception("Cancellation must not select a new route."), cancel.Token);
        }
        catch (TunnelError error) when (error.Code == "active_route_probe_failed") { }
        Check(attempts == 1, "Cancellation started an alternative route.");
        Console.WriteLine("Windows Quick Connect bounded retry and cleanup policy passed.");
    }
}
