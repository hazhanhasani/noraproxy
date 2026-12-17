namespace NoraProxy.Windows.Core;

/// A successful start creates the owned session. ObserveAsync independently confirms it.
internal interface IVpnEngine : IAsyncDisposable
{
    Task StartAsync(CancellationToken cancellation);
    Task<string?> ObserveAsync(CancellationToken cancellation);
}
