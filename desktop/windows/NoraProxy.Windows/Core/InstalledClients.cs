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

    internal static string Require(string relative) =>
        RequireTrustedExecutable(Path.Combine(Programs, relative));

    internal static string ResolveOpenVpn(string programFiles, Func<string, bool> componentExists,
        Func<string, string> validateOwned, Func<string, string> validateStandalone)
    {
        var component = Path.Combine(WindowsProtectedLayout.RuntimeDirectory(programFiles), "OpenVPN");
        // Never fall back from failed trust, or from a missing stable bundle.
        if (componentExists(component))
            return validateOwned(Path.Combine(component, "bin", "openvpn.exe"));
        if (WindowsProtectedLayout.IsStable)
            throw new IOException("موتور داخلی OpenVPN در نصب پایدار موجود نیست.");
        return validateStandalone(Path.Combine(programFiles, "OpenVPN", "bin", "openvpn.exe"));
    }

    internal static string RequireOpenVpn()
    {
        try
        {
            return ResolveOpenVpn(Programs, ComponentEntryExists, ValidateOwnedOpenVpn, RequireTrustedExecutable);
        }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException or System.Security.SecurityException)
        {
            throw new TunnelError("موتور OpenVPN در بستهٔ امن NoraProxy قابل تأیید نیست. بستهٔ یکپارچهٔ معتبر را نصب کنید.", "runtime_unavailable");
        }
    }

    private static bool ComponentEntryExists(string path)
    {
        // Directory.Exists suppresses access/IO errors, which would silently allow a fallback.
        try { _ = File.GetAttributes(path); return true; }
        catch (FileNotFoundException) { return false; }
        catch (DirectoryNotFoundException) { return false; }
    }

    internal static string ValidateOwnedOpenVpn(string path)
    {
        var trustedPath = WindowsXrayBrokerProtocol.CheckProtectedPath(path, isDirectory: false);
        // The installer provides a flat bin directory. A substituted library, DLL redirection
        // directory, reparse point or user-writable sibling must not execute with tunnel privileges.
        var directory = Path.GetDirectoryName(trustedPath)!;
        foreach (var entry in Directory.EnumerateFileSystemEntries(directory))
        {
            if (entry.Equals(trustedPath, StringComparison.OrdinalIgnoreCase)) continue;
            if ((File.GetAttributes(entry) & (FileAttributes.Directory | FileAttributes.ReparsePoint)) != 0)
                throw new IOException("ساختار پوشهٔ موتور OpenVPN معتبر نیست.");
            _ = WindowsXrayBrokerProtocol.CheckProtectedPath(entry, isDirectory: false);
        }
        return RequireTrustedExecutable(trustedPath);
    }

    private static string RequireTrustedExecutable(string path)
    {
        if (!File.Exists(path)) throw new TunnelError("موتور OpenVPN یا WireGuard در دسترس نیست. بستهٔ مناسب NoraProxy یا مؤلفهٔ رسمی را نصب کنید.", "runtime_unavailable");
        using var identity = WindowsIdentity.GetCurrent();
        if (!new WindowsPrincipal(identity).IsInRole(WindowsBuiltInRole.Administrator))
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
    internal string Diagnostic => phase;
    private volatile string phase = "starting";
    private bool launched;

    public Task StartAsync(CancellationToken cancellation)
    {
        cancellation.ThrowIfCancellationRequested();
        if (WindowsProtectedLayout.IsStable)
            NativeProfile.Validate("openvpn", config);
        return StartProcessAsync(InstalledClient.RequireOpenVpn(), cancellation);
    }

    // OpenVPN 2.6 read_config_file and 2.7 options_parse.c recognize the literal
    // "stdin". Close the anonymous pipe at EOF. Never put keys in argv or on disk.
    internal static ProcessStartInfo Command(string binary, string name)
    {
        var command = InstalledClient.Command(binary, "--config", "stdin", "--service", name, "0",
            "--verb", "3", "--suppress-timestamps");
        // Stable has verified the TAP route, not DCO. This controls local offload only, not TLS.
        if (WindowsProtectedLayout.IsStable) command.ArgumentList.Add("--disable-dco");
        // Dependent system utilities and DLL searches must not use caller-provided PATH entries.
        command.Environment["PATH"] = Environment.GetFolderPath(Environment.SpecialFolder.System);
        return command;
    }

    internal async Task StartProcessAsync(string binary, CancellationToken cancellation)
    {
        cancellation.ThrowIfCancellationRequested();
        var name = @"Global\NoraExit-" + Guid.NewGuid().ToString("N");
        exit = new EventWaitHandle(false, EventResetMode.ManualReset, name);
        process = new Process { StartInfo = Command(binary, name) };
        process.OutputDataReceived += ObserveMessage;
        process.ErrorDataReceived += ObserveMessage;
        launched = process.Start();
        if (!launched) throw new TunnelError("شروع OpenVPN ممکن نیست.");
        process.BeginOutputReadLine();
        process.BeginErrorReadLine();
        byte[] bytes = new UTF8Encoding(false, true).GetBytes(config + "\n");
        try
        {
            await process.StandardInput.BaseStream.WriteAsync(bytes, cancellation);
            await process.StandardInput.BaseStream.FlushAsync(cancellation);
        }
        finally
        {
            CryptographicOperations.ZeroMemory(bytes);
            process.StandardInput.Close();
        }
    }

    private void ObserveMessage(object sender, DataReceivedEventArgs args)
    {
        // Never forward console text to a log, exception, analytics event or view.
        if (args.Data is { } line) ObserveLine(line);
    }

    internal void ObserveLine(string line)
    {
        // Fixed categories only. Do not retain native messages, argument values or certificate subjects.
        if (line.Contains("Options error", StringComparison.OrdinalIgnoreCase)) phase = "configuration";
        else if (line.Contains("OpenSSL:", StringComparison.Ordinal)) phase = "crypto";
        else if (line.Contains("TCP connection established", StringComparison.Ordinal)) phase = "transport";
        else if (line.Contains("TAP-Windows", StringComparison.Ordinal)) phase = "driver";
        else if (line.Contains("VERIFY OK:", StringComparison.Ordinal)) phase = "certificate";
        else if (line.Contains("Peer Connection Initiated", StringComparison.Ordinal)) phase = "peer";
        else if (line.Contains("TLS Error:", StringComparison.Ordinal)) phase = "tls";
        else if (line.Contains("socket bind failed", StringComparison.Ordinal)) phase = "bind";
        else if (line.Contains("Cannot load", StringComparison.Ordinal)) phase = "key-load";
        if (line.Contains("AUTH_FAILED", StringComparison.Ordinal)) authFailed = true;
        if (line.Contains("VERIFY ERROR:", StringComparison.Ordinal)) tlsFailed = true;
        if (line.StartsWith("Initialization Sequence Completed With Errors", StringComparison.OrdinalIgnoreCase) ||
            line.Contains("SIGUSR1", StringComparison.Ordinal) ||
            line.Contains("Restart pause", StringComparison.Ordinal) ||
            line.Contains("SIGTERM", StringComparison.Ordinal) ||
            line.Contains("Inactivity timeout", StringComparison.Ordinal) ||
            line.Contains("Connection reset", StringComparison.Ordinal) ||
            line.Contains("TLS Error:", StringComparison.Ordinal)) online = false;
        // A server message or a partial initialization with route errors is not a connection.
        else if (line == "Initialization Sequence Completed") { online = true; phase = "initialized"; }
    }

    internal bool IsInitialized => online && !authFailed && !tlsFailed;

    public Task<string?> ObserveAsync(CancellationToken cancellation)
    {
        cancellation.ThrowIfCancellationRequested();
        if (authFailed) throw new TunnelError("احراز هویت OpenVPN ناموفق بود.", "credential_rejected");
        if (tlsFailed) throw new TunnelError("گواهی سرور OpenVPN تأیید نشد.", "openvpn_tls_failed");
        if (process == null || process.HasExited) throw new IOException();
        return Task.FromResult(IsInitialized ? "OpenVPN" : null);
    }

    public async ValueTask DisposeAsync()
    {
        try
        {
            exit?.Set();
            if (launched && process is { HasExited: false })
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
        }
    }
}

internal sealed class WindowsWireGuard(string config) : IVpnEngine
{
    private readonly string name = "Nora" + Guid.NewGuid().ToString("N")[..10];
    private string? manager, tool, path;
    private bool submitted;
    private int expected;

    [DllImport("advapi32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    private static extern IntPtr OpenSCManager(string? machine, string? database, int access);
    [DllImport("advapi32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    private static extern IntPtr OpenService(IntPtr manager, string name, int access);
    [DllImport("advapi32.dll")]
    private static extern bool CloseServiceHandle(IntPtr handle);

    private bool ServiceRemoved()
    {
        var scm = OpenSCManager(null, null, 1); // SC_MANAGER_CONNECT
        if (scm == IntPtr.Zero) throw new IOException();
        try
        {
            var service = OpenService(scm, "WireGuardTunnel$" + name, 4); // SERVICE_QUERY_STATUS
            if (service != IntPtr.Zero)
            {
                CloseServiceHandle(service);
                return false;
            }
            return Marshal.GetLastWin32Error() switch {
                1060 => true, // ERROR_SERVICE_DOES_NOT_EXIST
                1072 => false, // ERROR_SERVICE_MARKED_FOR_DELETE
                _ => throw new IOException()
            };
        }
        finally { CloseServiceHandle(scm); }
    }

    private async Task<bool> InterfaceExistsAsync(CancellationToken token) =>
        (await Run(tool!, token, "show", "interfaces"))
        .Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries).Contains(name, StringComparer.OrdinalIgnoreCase);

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
        // The official installer returns after StartService. Driver enumeration can
        // lag behind the SCM by several seconds, especially on the first install.
        using var limit = CancellationTokenSource.CreateLinkedTokenSource(cancellation);
        limit.CancelAfter(TimeSpan.FromSeconds(20));
        while (!await InterfaceExistsAsync(limit.Token))
        {
            if (ServiceRemoved()) throw new IOException();
            await Task.Delay(350, limit.Token);
        }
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
        return Confirmed(evidence, expected, now) ? "WireGuard" : null;
    }

    internal static bool Confirmed(string output, int expected, long now)
    {
        var peers = output.Split('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries);
        var seen = new HashSet<string>(StringComparer.Ordinal);
        return expected > 0 && peers.Length == expected && peers.All(row =>
            row.Split('\t') is [var peer, var stamp] && peer.Length > 0 && seen.Add(peer) &&
            long.TryParse(stamp, out var t) && t > 0 && now - t is >= 0 and <= 180);
    }

    public async ValueTask DisposeAsync()
    {
        try
        {
            if (submitted)
            {
                using var limit = new CancellationTokenSource(TimeSpan.FromSeconds(20));
                if (!ServiceRemoved()) await Run(manager!, limit.Token, "/uninstalltunnelservice", name);
                while (!ServiceRemoved() || await InterfaceExistsAsync(limit.Token))
                    await Task.Delay(250, limit.Token);
            }
            if (path != null && File.Exists(path)) File.Delete(path);
        }
        catch (Exception) { throw new TunnelError("توقف یا پاک‌سازی WireGuard تأیید نشد. در برنامه اصلی بررسی کنید.", "tunnel_stop_failed"); }
    }
}
