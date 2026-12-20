using System.Buffers.Binary;
using System.Diagnostics;
using System.IO;
using System.Security.Cryptography;
using System.Text;

namespace NoraProxy.Windows.Core;

/// <summary>Owns one verified engine process. Process readiness is not proof of connected traffic.</summary>
internal sealed class WindowsXraySession : IAsyncDisposable
{
    private const int MaxFrame = 64 * 1024;
    private readonly Process _process;
    private readonly Task _discardErrors;
    private readonly object _gate = new();
    private Task? _stop;

    private WindowsXraySession(Process process)
    {
        _process = process;
        _discardErrors = process.StandardError.BaseStream.CopyToAsync(Stream.Null);
    }

    // This method is only for a caller that already owns the installed runtime/elevation boundary.
    // It never invokes runas or resolves a child executable from PATH or the current directory.
    internal static async Task<WindowsXraySession> StartAsync(
        string runtimeDirectory, string verifiedHelperSha256, string configuration, CancellationToken token)
    {
        if (!OperatingSystem.IsWindows() ||
            System.Runtime.InteropServices.RuntimeInformation.ProcessArchitecture != System.Runtime.InteropServices.Architecture.X64)
            throw new PlatformNotSupportedException();
        string directory = Path.GetFullPath(runtimeDirectory);
        string helper = Path.Combine(directory, "nora-xray-helper.exe");
        string driver = Path.Combine(directory, "wintun.dll");
        if (!WindowsXrayRuntime.Matches(helper, verifiedHelperSha256) ||
            !WindowsXrayRuntime.Matches(driver, WindowsXrayRuntime.DriverSha256))
            throw new InvalidDataException("موتور یا درایور تأییدشدهٔ نورا در دسترس نیست.");
        token.ThrowIfCancellationRequested();

        var info = new ProcessStartInfo(helper) {
            WorkingDirectory = directory, UseShellExecute = false, CreateNoWindow = true,
            RedirectStandardInput = true, RedirectStandardOutput = true, RedirectStandardError = true,
            StandardInputEncoding = new UTF8Encoding(false)
        };
        // Inherited engine overrides can refer to mutable locations or unrelated handles.
        foreach (string key in info.Environment.Keys.ToArray())
            if (key.StartsWith("XRAY_", StringComparison.OrdinalIgnoreCase) ||
                key.StartsWith("xray.", StringComparison.OrdinalIgnoreCase))
                info.Environment.Remove(key);
        var process = Process.Start(info) ?? throw new IOException("موتور نورا آغاز نشد.");
        var session = new WindowsXraySession(process);
        try
        {
            using var startDeadline = CancellationTokenSource.CreateLinkedTokenSource(token);
            startDeadline.CancelAfter(TimeSpan.FromSeconds(20));
            await WriteProfileAsync(process.StandardInput.BaseStream, configuration, startDeadline.Token);
            await ExpectStatusAsync(process.StandardOutput.BaseStream, "ENGINE_STARTED\n", startDeadline.Token);
            if (process.HasExited) throw new IOException("موتور پیش از آمادگی متوقف شد.");
            return session;
        }
        catch
        {
            try { await session.DisposeAsync(); }
            catch (IOException) { /* Preserve the startup failure; never report a healthy tunnel. */ }
            throw;
        }
    }

    internal static async Task WriteProfileAsync(Stream input, string profile, CancellationToken token)
    {
        int length = Encoding.UTF8.GetByteCount(profile);
        if (length is <= 0 or > MaxFrame) throw new InvalidDataException("اندازهٔ کانفیگ موتور معتبر نیست.");
        byte[] bytes = Encoding.UTF8.GetBytes(profile);
        byte[] header = new byte[sizeof(uint)];
        BinaryPrimitives.WriteUInt32LittleEndian(header, (uint)length);
        try
        {
            await input.WriteAsync(header, token);
            await input.WriteAsync(bytes, token);
            await input.FlushAsync(token);
        }
        finally { CryptographicOperations.ZeroMemory(bytes); }
    }

    internal static async Task ExpectStatusAsync(Stream output, string marker, CancellationToken token)
    {
        var expected = Encoding.ASCII.GetBytes(marker);
        var input = new byte[1];
        for (int i = 0; i < expected.Length; i++)
        {
            if (await output.ReadAsync(input, token) != 1 || input[0] != expected[i])
                throw new IOException("پاسخ وضعیت موتور نورا معتبر نیست.");
        }
    }

    // A single broker loop serializes commands. Only send the validated outbound
    // profile and never change the TUN, DNS or routing policy once started.
    internal async Task<bool> TrySwitchAsync(string config, CancellationToken token)
    {
        if (!IsRunning) throw new IOException("Engine is not running.");
        var input = _process.StandardInput.BaseStream;
        await input.WriteAsync(new byte[] { (byte)'S' }, token);
        await WriteProfileAsync(input, config, token);
        var output = _process.StandardOutput.BaseStream;
        var marker = new byte[1];
        await output.ReadExactlyAsync(marker, token);
        bool changed = marker[0] switch {
            (byte)'S' => true,
            (byte)'K' => false,
            _ => throw new IOException("Unexpected route reply.")
        };
        await ExpectStatusAsync(output, changed ? "WITCHED\n" : "EPT\n", token);
        return changed;
    }

    internal bool IsRunning
    {
        get
        {
            lock (_gate) return _stop is null && !_process.HasExited;
        }
    }

    public ValueTask DisposeAsync()
    {
        lock (_gate) return new ValueTask(_stop ??= StopCoreAsync());
    }

    private async Task StopCoreAsync()
    {
        bool graceful = false;
        try
        {
            try { _process.StandardInput.Close(); }
            catch (IOException) { }
            using var stopDeadline = new CancellationTokenSource(TimeSpan.FromSeconds(12));
            await ExpectStatusAsync(_process.StandardOutput.BaseStream, "ENGINE_STOPPED\n", stopDeadline.Token);
            await _process.WaitForExitAsync(stopDeadline.Token);
            graceful = _process.ExitCode == 0;
        }
        catch (Exception ex) when (ex is IOException or OperationCanceledException or InvalidOperationException) { }
        finally
        {
            try
            {
                if (!_process.HasExited)
                {
                    try { _process.Kill(entireProcessTree: true); }
                    catch (InvalidOperationException) when (_process.HasExited) { }
                    using var exitDeadline = new CancellationTokenSource(TimeSpan.FromSeconds(4));
                    try { await _process.WaitForExitAsync(exitDeadline.Token); }
                    catch (OperationCanceledException) { }
                }
                using var drainDeadline = new CancellationTokenSource(TimeSpan.FromSeconds(2));
                try { await _discardErrors.WaitAsync(drainDeadline.Token); }
                catch (Exception ex) when (ex is OperationCanceledException or IOException) { }
            }
            finally { _process.Dispose(); }
        }
        if (!graceful) throw new IOException("توقف تمیز موتور تأیید نشد؛ وضعیت شبکه را بررسی کنید.");
    }
}
