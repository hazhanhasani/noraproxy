namespace NoraProxy.Windows.Core;

/// A successful private data-path probe belongs to one dual-stack adapter and
/// one network generation. The network event handlers only increment the
/// generation; the engine's serialized observer owns the cache.
internal sealed class WindowsXrayVerification
{
    internal readonly record struct Route(uint IPv4, uint IPv6, string AdapterId);
    internal readonly record struct Stamp(Route? Route, long Generation);
    private const long LifetimeMilliseconds = 45_000;
    private long _generation;
    private Stamp? _verified;
    private long _expires;

    internal void NetworkChanged() => Interlocked.Increment(ref _generation);
    internal Stamp Capture(Route? route) => new(
        route is { IPv4: > 0, IPv6: > 0 } proof && !string.IsNullOrEmpty(proof.AdapterId) ? route : null,
        Volatile.Read(ref _generation));

    internal bool CanReuse(Stamp current, long now) =>
        current.Route is not null && _verified == current && now < _expires &&
        current.Generation == Volatile.Read(ref _generation);

    internal bool Record(Stamp before, Stamp after, long now)
    {
        Clear();
        if (before.Route is null || before != after || after.Generation != Volatile.Read(ref _generation))
            return false;
        _verified = after;
        _expires = now + LifetimeMilliseconds;
        return CanReuse(after, now);
    }

    internal void Clear() => _verified = null;
}
