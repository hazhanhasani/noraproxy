using NoraProxy.Windows.Core;

internal static class WindowsSmartLocationTests
{
    private static SubscriptionEntry Entry(string label, string host) => new(Guid.NewGuid(), "vless", label,
        $"vless://6afbc904-c19f-4357-b44e-6725cce65f4f@{host}:443?security=tls", DateTimeOffset.UtcNow);

    internal static async Task RunAsync()
    {
        var slow = Entry("first", "slow.example.com");
        var fast = Entry("second", "fast.example.com");
        var duplicate = Entry("same endpoint", "fast.example.com");
        var local = Entry("local", "127.0.0.1");
        var timeout = Entry("timeout", "timeout.example.com");
        var calls = new System.Collections.Concurrent.ConcurrentBag<string>();
        var result = await WindowsSmartLocation.MeasureAsync([slow, fast, duplicate, local, timeout], (endpoint, ct) =>
        {
            calls.Add(endpoint.Host);
            return Task.FromResult<int?>(endpoint.Host == "fast.example.com" ? 21 :
                endpoint.Host == "slow.example.com" ? 58 : null);
        }, CancellationToken.None);
        if (result?.Entry.Id != fast.Id || result?.Milliseconds != 21 || calls.Count != 3 ||
            calls.Contains("127.0.0.1"))
            throw new InvalidOperationException("Measured TCP ranking, duplicate grouping or local-address filtering failed.");
        var unavailable = await WindowsSmartLocation.MeasureAsync([slow], (_, _) => Task.FromResult<int?>(null), CancellationToken.None);
        if (unavailable is not null) throw new InvalidOperationException("An unmeasured route was selected.");
        using var cts = new CancellationTokenSource();
        cts.Cancel();
        try
        {
            await WindowsSmartLocation.MeasureAsync([slow], (_, _) =>
                throw new InvalidOperationException("Cancelled selection must not probe."), cts.Token);
            throw new InvalidOperationException("Cancellation was not observed.");
        }
        catch (OperationCanceledException) when (cts.IsCancellationRequested) { }
    }
}
