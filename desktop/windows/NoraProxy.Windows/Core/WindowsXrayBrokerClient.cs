using System.Diagnostics;
using System.IO;
using System.IO.Pipes;

namespace NoraProxy.Windows.Core;

/// <summary>Ends the privileged session when the desktop connection is cancelled or exits.</summary>
internal sealed class WindowsXrayBrokerClient(NamedPipeServerStream pipe, Process broker) : IAsyncDisposable
{
    private readonly object _stopGate = new();
    private Task? _stop;
    private int _stopping;

    internal static async Task<WindowsXrayBrokerClient> StartAsync(string share, CancellationToken token)
    {
        // Validate before showing a Windows consent prompt.
        _ = WindowsXrayProfile.BrokerConfig(share);
        token.ThrowIfCancellationRequested();
        string file = WindowsXrayBrokerProtocol.CheckedBrokerPath();
        var name = WindowsXrayBrokerProtocol.CreatePipeName();
        var pipe = WindowsXrayBrokerProtocol.CreateSameUserServer(name);
        Process? broker = null;
        try
        {
            var info = new ProcessStartInfo(file) {
                UseShellExecute = true, Verb = "runas", WorkingDirectory = WindowsXrayBrokerProtocol.RuntimeDirectory
            };
            info.ArgumentList.Add(name);
            info.ArgumentList.Add(Environment.ProcessId.ToString(System.Globalization.CultureInfo.InvariantCulture));
            broker = await Task.Run(() => Process.Start(info), CancellationToken.None) ?? throw new IOException("موتور اجرا نشد.");
            using var started = CancellationTokenSource.CreateLinkedTokenSource(token);
            started.CancelAfter(TimeSpan.FromSeconds(25));
            await pipe.WaitForConnectionAsync(started.Token);
            WindowsXrayBrokerProtocol.AuthenticatePeer(pipe, (uint)broker.Id, server: true);
            await WindowsXrayBrokerProtocol.WriteShareAsync(pipe, share, started.Token);
            await WindowsXraySession.ExpectStatusAsync(pipe, "BROKER_STARTED\n", started.Token);
            return new WindowsXrayBrokerClient(pipe, broker);
        }
        catch
        {
            pipe.Dispose();
            broker?.Dispose();
            throw;
        }
    }

    internal async Task<bool> TrySwitchAsync(string share, CancellationToken token)
    {
        _ = WindowsXrayProfile.BuildTun(share);
        token.ThrowIfCancellationRequested();
        // Drain this transaction before sending Stop, even if the UI cancels it.
        // Mixing the two replies could turn an unconfirmed stop into a success.
        using var limit = new CancellationTokenSource(TimeSpan.FromSeconds(14));
        await pipe.WriteAsync(new[] { WindowsXrayBrokerProtocol.Switch }, limit.Token);
        await WindowsXrayBrokerProtocol.WriteShareAsync(pipe, share, limit.Token);
        var result = new byte[1];
        await pipe.ReadExactlyAsync(result, limit.Token);
        return result[0] switch {
            WindowsXrayBrokerProtocol.Switched => true,
            WindowsXrayBrokerProtocol.Kept => false,
            _ => throw new IOException("Unexpected broker reply.")
        };
    }

    internal bool IsRunning => Volatile.Read(ref _stopping) == 0 && pipe.IsConnected && !broker.HasExited;

    public ValueTask DisposeAsync()
    {
        lock (_stopGate) return new ValueTask(_stop ??= StopAsync());
    }

    private async Task StopAsync()
    {
        Volatile.Write(ref _stopping, 1);
        try
        {
            using var deadline = new CancellationTokenSource(TimeSpan.FromSeconds(16));
            await pipe.WriteAsync(new[] { WindowsXrayBrokerProtocol.Stop }, deadline.Token);
            await pipe.FlushAsync(deadline.Token);
            await WindowsXraySession.ExpectStatusAsync(pipe, "BROKER_STOPPED\n", deadline.Token);
        }
        finally
        {
            pipe.Dispose();
            broker.Dispose();
        }
    }
}
