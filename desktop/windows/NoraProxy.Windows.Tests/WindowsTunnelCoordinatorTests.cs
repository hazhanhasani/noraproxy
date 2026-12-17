using NoraProxy.Windows.Core;

internal static class WindowsTunnelCoordinatorTests
{
    internal static async Task RunAsync()
    {
        var entry = SubscriptionImport.Parse("vless://11111111-1111-4111-8111-111111111111@example.invalid:443?security=tls&type=ws&path=%2F").Single();
        using var cancel = new CancellationTokenSource(TimeSpan.FromSeconds(10));
        var engine = new Engine();
        var states = new System.Collections.Concurrent.ConcurrentQueue<string>();
        var session = WindowsTunnel.RunEngineAsync(entry, (state, _) =>
        {
            states.Enqueue(state);
            if (state == "VPN متصل") cancel.Cancel();
        }, cancel.Token, actual => ReferenceEquals(actual, entry) ? engine : throw new InvalidOperationException("The selected profile changed."));
        await engine.Observing.Task.WaitAsync(TimeSpan.FromSeconds(3));
        if (states.Contains("VPN متصل")) throw new Exception("Engine start alone was reported online.");
        engine.Evidence.TrySetResult("confirmed test route");
        await engine.Disposing.Task.WaitAsync(TimeSpan.FromSeconds(3));
        if (session.IsCompleted || !states.Contains("VPN متصل"))
            throw new Exception("Cancellation completed before the confirmed session's cleanup.");
        engine.Cleanup.TrySetResult();
        try { await session.WaitAsync(TimeSpan.FromSeconds(3)); throw new Exception("Canceled session completed without cancellation."); }
        catch (OperationCanceledException) when (cancel.IsCancellationRequested) { }

        foreach (var kind in new[] { "ssh", "wireguard", "openvpn", "vless" })
        {
            using var stop = new CancellationTokenSource(TimeSpan.FromSeconds(5));
            var delayed = new Engine { LateResult = true };
            delayed.Cleanup.SetResult();
            states.Clear();
            var pending = WindowsTunnel.RunEngineAsync(entry with { Kind = kind },
                (state, _) => states.Enqueue(state), stop.Token, _ => delayed);
            await delayed.Observing.Task.WaitAsync(TimeSpan.FromSeconds(2));
            stop.Cancel();
            delayed.Evidence.SetResult("stale");
            try { await pending.WaitAsync(TimeSpan.FromSeconds(2)); throw new Exception("Cancellation lost"); }
            catch (OperationCanceledException) when (stop.IsCancellationRequested) { }
            if (!delayed.Disposing.Task.IsCompletedSuccessfully || states.Count != 1 || states.Single() != "در حال اتصال")
                throw new Exception($"Late {kind} evidence escaped cancellation or cleanup was skipped");
        }

        var failing = new Engine(new System.IO.IOException("synthetic start failure"));
        failing.Cleanup.TrySetResult();
        states.Clear();
        int attempts = 0;
        try
        {
            await WindowsTunnel.RunEngineAsync(entry, (state, _) => states.Enqueue(state),
                CancellationToken.None, _ => { attempts++; return failing; });
            throw new Exception("Failed Xray start was accepted.");
        }
        catch (TunnelError error) when (error.Code == "confirmation_timeout") { }
        if (attempts != 1 || states.Contains("VPN متصل") || !failing.Disposing.Task.IsCompletedSuccessfully)
            throw new Exception("Failed start skipped cleanup, retried consent, or reported online.");
        Console.WriteLine("Windows coordinator waits for evidence and cleanup, and reports Xray start failure without retrying.");
    }

    private sealed class Engine(Exception? startFailure = null) : IVpnEngine
    {
        internal readonly TaskCompletionSource Observing = new(TaskCreationOptions.RunContinuationsAsynchronously);
        internal readonly TaskCompletionSource Disposing = new(TaskCreationOptions.RunContinuationsAsynchronously);
        internal readonly TaskCompletionSource Cleanup = new(TaskCreationOptions.RunContinuationsAsynchronously);
        internal readonly TaskCompletionSource<string?> Evidence = new(TaskCreationOptions.RunContinuationsAsynchronously);

        internal bool LateResult { get; init; }
        public Task StartAsync(CancellationToken token) =>
            startFailure is null ? Task.CompletedTask : Task.FromException(startFailure);

        public async Task<string?> ObserveAsync(CancellationToken token)
        {
            Observing.TrySetResult();
            return LateResult ? await Evidence.Task : await Evidence.Task.WaitAsync(token);
        }

        public async ValueTask DisposeAsync()
        {
            Disposing.TrySetResult();
            await Cleanup.Task;
        }
    }
}
