namespace NoraProxy.Windows.Core;

internal static class WindowsQuickConnect
{
    internal const int MaximumAttempts = 3;

    // The production delegate owns the session lock and awaits the engine's DisposeAsync.
    // active_route_probe_failed is emitted only after startup; a failed teardown instead
    // escapes as tunnel_stop_failed. Do not retry an uncertain stop or request another
    // elevation after a startup, cancellation, authentication, or permission failure.
    internal static async Task RunAsync(IReadOnlyList<SubscriptionEntry> ranked,
        Func<SubscriptionEntry, Action, CancellationToken, Task> run,
        Func<SubscriptionEntry, bool> selectNext, CancellationToken cancellation)
    {
        int count = Math.Min(ranked.Count, MaximumAttempts);
        for (int i = 0; i < count; i++)
        {
            cancellation.ThrowIfCancellationRequested();
            var entry = ranked[i];
            if (i > 0 && !selectNext(entry))
                throw new TunnelError("فهرست لوکیشن‌ها تغییر کرده است. دوباره سنجش را اجرا کنید.", "invalid_configuration");
            bool verified = false;
            try
            {
                await run(entry, () => verified = true, cancellation);
                return;
            }
            catch (TunnelError error) when (error.Code == "active_route_probe_failed" && !verified &&
                !cancellation.IsCancellationRequested && i + 1 < count)
            {
                // Only return to this loop after the previous run proved route/DNS restoration.
            }
        }
        throw new ArgumentException("At least one ranked route is required.", nameof(ranked));
    }
}
