using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Security.Principal;
using System.Text;
using System.Text.RegularExpressions;

namespace NoraProxy.Windows.Core;

/// Fixed, administrator-controlled installation paths. No PATH lookup, script runner, or profile arguments.
internal static class InstalledClient
{
    internal static readonly string Programs = Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles);

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    private struct TrustFile
    {
        public uint Size;
        [MarshalAs(UnmanagedType.LPWStr)] public string Path;
        public IntPtr Handle, Subject;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct TrustData
    {
        public uint Size;
        public IntPtr Callback, Client;
        public uint Ui, Revocation, Choice;
        public IntPtr File;
        public uint Action;
        public IntPtr State, Url;
        public uint Flags, Context;
        public IntPtr Signature;
    }

    [DllImport("wintrust.dll", ExactSpelling = true)]
    private static extern int WinVerifyTrust(IntPtr window, ref Guid action, ref TrustData data);

    internal static string Require(string relative)
    {
        var path = Path.Combine(Programs, relative);
        if (!File.Exists(path)) throw new TunnelError("برنامه رسمی " + Path.GetFileName(path) + " نصب نیست.", "runtime_unavailable");
        if (!new WindowsPrincipal(WindowsIdentity.GetCurrent()).IsInRole(WindowsBuiltInRole.Administrator))
            throw new TunnelError("برای مدیریت تونل نصب‌شده دسترسی مدیر ویندوز لازم است.", "vpn_permission_denied");
        var file = new TrustFile { Size = (uint)Marshal.SizeOf<TrustFile>(), Path = path };
        var ptr = Marshal.AllocHGlobal(Marshal.SizeOf<TrustFile>());
        try
        {
            Marshal.StructureToPtr(file, ptr, false);
            var data = new TrustData { Size = (uint)Marshal.SizeOf<TrustData>(), Ui = 2, Choice = 1, File = ptr };
            var action = new Guid("00AAC56B-CD44-11D0-8CC2-00C04FC295EE");
            if (WinVerifyTrust(new IntPtr(-1), ref action, ref data) != 0)
                throw new TunnelError("امضای برنامه نصب‌شده تأیید نشد.", "runtime_unavailable");
        }
        finally
        {
            Marshal.DestroyStructure<TrustFile>(ptr);
            Marshal.FreeHGlobal(ptr);
        }
        return path;
    }

    internal static ProcessStartInfo Command(string path, params string[] arguments)
    {
        var start = new ProcessStartInfo(path) {
            WorkingDirectory = Path.GetDirectoryName(path)!, UseShellExecute = false,
            RedirectStandardInput = true, RedirectStandardOutput = true, RedirectStandardError = true,
            StandardInputEncoding = new UTF8Encoding(false), CreateNoWindow = true
        };
        foreach (var argument in arguments) start.ArgumentList.Add(argument);
        return start;
    }
}

internal sealed class WindowsOpenVpn(string config) : IVpnEngine
{
    private Process? process;
    private EventWaitHandle? exit;
    private volatile bool online;
    private volatile bool authFailed;
    private volatile bool tlsFailed;
    private string? configPath;
    private string? logPath;
    private long logPosition;

    // OpenVPN's --config option takes a file path, not stdin. Keep a per-session,
    // randomly named file under the current user's LocalAppData and remove it on teardown.
    // The profile parser rejects external file references and scripts before this point.
    internal static string CreateSessionConfig(string value)
    {
        var directory = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "NoraProxy", "sessions");
        Directory.CreateDirectory(directory);
        var path = Path.Combine(directory, "NoraProxy-OpenVPN-" + Guid.NewGuid().ToString("N") + ".ovpn");
        var bytes = new UTF8Encoding(false, true).GetBytes(value);
        try
        {
            using var stream = new FileStream(path, FileMode.CreateNew, FileAccess.Write, FileShare.Read,
                4096, FileOptions.WriteThrough);
            stream.Write(bytes);
            stream.Flush(true);
            File.SetAttributes(path, FileAttributes.Hidden);
            return path;
        }
        catch
        {
            try { File.Delete(path); } catch { }
            throw;
        }
        finally { CryptographicOperations.ZeroMemory(bytes); }
    }

    public async Task StartAsync(CancellationToken cancellation)
    {
        cancellation.ThrowIfCancellationRequested();
        var binary = InstalledClient.Require(@"OpenVPN\bin\openvpn.exe");
        configPath = CreateSessionConfig(config);
        logPath = Path.ChangeExtension(configPath, ".log");
        var name = @"Global\NoraExit-" + Guid.NewGuid().ToString("N");
        exit = new EventWaitHandle(false, EventResetMode.ManualReset, name);
        process = new Process { StartInfo = InstalledClient.Command(binary, "--config", configPath,
            "--log", logPath, "--service", name, "0", "--verb", "3") };
        process.OutputDataReceived += ObserveMessage;
        process.ErrorDataReceived += ObserveMessage;
        if (!process.Start()) throw new TunnelError("شروع OpenVPN ممکن نیست.");
        process.BeginOutputReadLine();
        process.BeginErrorReadLine();
        await Task.CompletedTask;
    }

    private void ObserveMessage(object sender, DataReceivedEventArgs args)
    {
        // Never forward console text to a log, exception, analytics event or view.
        if (args.Data is { } line) ObserveLine(line);
    }

    private void ObserveLine(string line)
    {
        if (line.Contains("AUTH_FAILED", StringComparison.Ordinal)) authFailed = true;
        if (line.Contains("VERIFY ERROR:", StringComparison.Ordinal)) tlsFailed = true;
        if (line.Contains("SIGUSR1", StringComparison.Ordinal) ||
            line.Contains("Restart pause", StringComparison.Ordinal) ||
            line.Contains("SIGTERM", StringComparison.Ordinal)) online = false;
        else if (line.Contains("Initialization Sequence Completed", StringComparison.Ordinal))
            online = true;
    }

    private void ReadLog()
    {
        if (logPath == null || !File.Exists(logPath)) return;
        using var stream = new FileStream(logPath, FileMode.Open, FileAccess.Read,
            FileShare.ReadWrite | FileShare.Delete);
        if (stream.Length < logPosition) logPosition = 0;
        stream.Position = logPosition;
        using var reader = new StreamReader(stream, Encoding.UTF8, true, 4096, leaveOpen: true);
        while (reader.ReadLine() is { } line) ObserveLine(line);
        logPosition = stream.Position;
    }

    public Task<string?> ObserveAsync(CancellationToken cancellation)
    {
        cancellation.ThrowIfCancellationRequested();
        ReadLog();
        if (authFailed) throw new TunnelError("احراز هویت OpenVPN ناموفق بود.", "credential_rejected");
        if (tlsFailed) throw new TunnelError("گواهی سرور OpenVPN تأیید نشد.", "openvpn_tls_failed");
        if (process == null || process.HasExited) throw new IOException();
        return Task.FromResult(online ? "OpenVPN" : null);
    }

    public async ValueTask DisposeAsync()
    {
        try
        {
            exit?.Set();
            if (process is { HasExited: false })
            {
                using var deadline = new CancellationTokenSource(7000);
                try { await process.WaitForExitAsync(deadline.Token); }
                catch (OperationCanceledException)
                {
                    if (!process.HasExited) process.Kill();
                    throw new TunnelError("توقف عادی OpenVPN تأیید نشد. مسیرها و DNS را بررسی کنید.", "tunnel_stop_failed");
                }
            }
        }
        finally
        {
            process?.Dispose();
            exit?.Dispose();
            try
            {
                if (configPath != null && File.Exists(configPath)) File.Delete(configPath);
                if (logPath != null && File.Exists(logPath)) File.Delete(logPath);
            }
            catch { throw new TunnelError("پاک‌سازی فایل‌های موقت OpenVPN انجام نشد.", "tunnel_stop_failed"); }
            configPath = null;
            logPath = null;
        }
    }
}

internal sealed class WindowsWireGuard(string config) : IVpnEngine
{
    private readonly string name = "Nora" + Guid.NewGuid().ToString("N")[..10];
    private string? manager, tool, path;
    private bool submitted;
    private int expected;

    public async Task StartAsync(CancellationToken cancellation)
    {
        expected = NativeProfile.ParseWireGuard(config);
        manager = InstalledClient.Require(@"WireGuard\wireguard.exe");
        tool = InstalledClient.Require(@"WireGuard\wg.exe");
        var directory = Path.Combine(InstalledClient.Programs, @"WireGuard\Data\Configurations");
        if (!Directory.Exists(directory)) throw new TunnelError("مدیر WireGuard ویندوز در دسترس نیست.");
        // Only use the installed manager's protected drop directory, never a user temp folder.
        // Wait for LocalSystem DPAPI conversion before registering a tunnel service.
        var drop = Path.Combine(directory, name + ".conf");
        var temp = drop + ".tmp";
        path = drop + ".dpapi";
        try
        {
            await using (var stream = new FileStream(temp, FileMode.CreateNew, FileAccess.Write, FileShare.None))
            {
                var bytes = Encoding.UTF8.GetBytes(config);
                try { await stream.WriteAsync(bytes, cancellation); }
                finally { System.Security.Cryptography.CryptographicOperations.ZeroMemory(bytes); }
            }
            File.Move(temp, drop);
            for (var n = 0; n < 50 && (File.Exists(drop) || !File.Exists(path)); n++)
                await Task.Delay(150, cancellation);
            if (File.Exists(drop) || !File.Exists(path)) throw new TunnelError("رمزگذاری توسط مدیر WireGuard انجام نشد.");
        }
        finally { File.Delete(temp); File.Delete(drop); }
        cancellation.ThrowIfCancellationRequested();
        submitted = true;
        await Run(manager, CancellationToken.None, "/installtunnelservice", path);
    }

    private static async Task<string> Run(string exe, CancellationToken token, params string[] args)
    {
        using var limit = CancellationTokenSource.CreateLinkedTokenSource(token);
        limit.CancelAfter(TimeSpan.FromSeconds(15));
        using var p = Process.Start(InstalledClient.Command(exe, args)) ?? throw new IOException();
        p.StandardInput.Close();
        var output = p.StandardOutput.ReadToEndAsync(limit.Token);
        var errors = p.StandardError.BaseStream.CopyToAsync(Stream.Null, limit.Token);
        try
        {
            await p.WaitForExitAsync(limit.Token);
            await errors;
            if (p.ExitCode != 0) throw new IOException();
            return await output;
        }
        finally { if (!p.HasExited) p.Kill(); }
    }

    public async Task<string?> ObserveAsync(CancellationToken cancellation)
    {
        var evidence = await Run(tool!, cancellation, "show", name, "latest-handshakes");
        var now = DateTimeOffset.UtcNow.ToUnixTimeSeconds();
        var peers = evidence.Split('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries);
        return peers.Length == expected && peers.All(x => long.TryParse(x.Split('\t').Last(), out var t)
            && t > 0 && now - t is >= 0 and <= 180) ? "WireGuard" : null;
    }

    public async ValueTask DisposeAsync()
    {
        try
        {
            if (submitted) await Run(manager!, CancellationToken.None, "/uninstalltunnelservice", name);
            if (path != null && File.Exists(path)) File.Delete(path);
        }
        catch (Exception) { throw new TunnelError("توقف یا پاک‌سازی WireGuard تأیید نشد. در برنامه اصلی بررسی کنید.", "tunnel_stop_failed"); }
    }
}
