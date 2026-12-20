namespace NoraProxy.Windows.Core;

internal interface ILiveXray
{
    Task<bool> TrySwitchAsync(SubscriptionEntry next, CancellationToken token);
}

// One consumer (the engine loop) owns all broker commands, including Stop.
// A click wakes that loop without racing the periodic connectivity check.
internal sealed class WindowsRouteSwitch(
    Func<SubscriptionEntry, bool> begin,
    Action<SubscriptionEntry, bool> completed,
    Func<SubscriptionEntry, SubscriptionEntry[]>? alternatives = null) : IDisposable
{
    private readonly SemaphoreSlim _signal = new(0, 1);
    private SubscriptionEntry? _requested;
    private readonly HashSet<Guid> _tried = [];
    private long _nextRecovery;

    internal bool Request(SubscriptionEntry entry)
    {
        if (!entry.CanUseXray || Interlocked.CompareExchange(ref _requested, entry, null) != null) return false;
        _signal.Release();
        return true;
    }

    internal async Task<SubscriptionEntry?> NextAsync(SubscriptionEntry active, int delay, int consecutiveMisses,
        CancellationToken token)
    {
        if (await _signal.WaitAsync(delay, token)) return Interlocked.Exchange(ref _requested, null);
        if (consecutiveMisses == 0) _tried.Clear();
        if (alternatives == null || consecutiveMisses < 2 || active.SourceSubscriptionId == null ||
            _tried.Count >= 3 || Environment.TickCount64 < _nextRecovery) return null;
        var next = alternatives(active).FirstOrDefault(candidate =>
            candidate.SourceSubscriptionId == active.SourceSubscriptionId && candidate.Id != active.Id &&
            candidate.CanUseXray && candidate.Value != active.Value && !_tried.Contains(candidate.Id));
        if (next != null) _tried.Add(next.Id);
        return next;
    }

    internal async Task<bool?> TryAsync(ILiveXray live, SubscriptionEntry next, CancellationToken token)
    {
        token.ThrowIfCancellationRequested();
        if (!begin(next)) return null;
        bool accepted = await live.TrySwitchAsync(next, token);
        token.ThrowIfCancellationRequested();
        if (accepted)
        {
            _tried.Clear();
            _nextRecovery = Environment.TickCount64 + 45000;
        }
        completed(next, accepted);
        return accepted;
    }

    public void Dispose() => _signal.Dispose();
}
