using System.Security.Principal;
using System.Windows;

namespace NoraProxy.Windows;

public partial class App : Application
{
    private Mutex? _instance;
    private EventWaitHandle? _showExisting;
    private RegisteredWaitHandle? _listener;
    private bool _ownsInstance;

    protected override void OnStartup(StartupEventArgs e)
    {
        var account = WindowsIdentity.GetCurrent().User?.Value
            ?? throw new InvalidOperationException("Windows account is unavailable.");
        var name = @"Local\NoraProxy.Desktop." + account;
        _showExisting = new EventWaitHandle(false, EventResetMode.AutoReset, name + ".Show");
        _instance = new Mutex(false, name + ".Instance");
        try { _ownsInstance = _instance.WaitOne(0); }
        catch (AbandonedMutexException) { _ownsInstance = true; }

        if (!_ownsInstance)
        {
            _showExisting.Set();
            // The secondary launch never constructs a Window.
            Shutdown(0);
            return;
        }

        var dispatcher = Dispatcher;
        _listener = ThreadPool.RegisterWaitForSingleObject(_showExisting, (_, _) =>
        {
            if (dispatcher.HasShutdownStarted) return;
            _ = dispatcher.InvokeAsync(() =>
            {
                if (MainWindow is not { } window) return;
                if (window.WindowState == WindowState.Minimized) window.WindowState = WindowState.Normal;
                window.Show();
                window.Activate();
            });
        }, null, Timeout.Infinite, executeOnlyOnce: false);
        base.OnStartup(e);
        var window = new MainWindow();
        MainWindow = window;
        window.Show();
    }

    protected override void OnExit(ExitEventArgs e)
    {
        _listener?.Unregister(null);
        if (_ownsInstance) _instance?.ReleaseMutex();
        _instance?.Dispose();
        _showExisting?.Dispose();
        base.OnExit(e);
    }
}
