using System.Diagnostics;
using System.IO;
using System.Security.Cryptography;
using System.Text;

namespace NoraProxy.Windows.Core;

/// <summary>Checks the pinned engine and configuration before a Windows TUN session can be started.</summary>
internal static class WindowsXrayRuntime
{
    internal const string CoreSha256 = "1ca7a2cf61ba2c5d20b21a80d405b57933939751081cb289f07bd8ddf7cc3185";
    internal const string DriverSha256 = "e5da8447dc2c320edc0fc52fa01885c103de8c118481f683643cacc3220dafce";

    internal static bool Matches(string path, string sha256)
    {
        try
        {
            if ((File.GetAttributes(path) & (FileAttributes.ReparsePoint | FileAttributes.Directory)) != 0)
                return false;
            using var stream = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.Read);
            return stream.Length is > 0 and <= 64L * 1024 * 1024 &&
                CryptographicOperations.FixedTimeEquals(SHA256.HashData(stream), Convert.FromHexString(sha256));
        }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException or FormatException)
        {
            return false;
        }
    }

    internal static async Task ValidateTunAsync(string shareLink, CancellationToken cancellationToken)
    {
        if (!OperatingSystem.IsWindows() || System.Runtime.InteropServices.RuntimeInformation.ProcessArchitecture
            != System.Runtime.InteropServices.Architecture.X64)
            throw new PlatformNotSupportedException("این موتور برای ویندوز ۶۴ بیتی آماده شده است.");

        string config = WindowsXrayProfile.BuildTun(shareLink);
        cancellationToken.ThrowIfCancellationRequested();
        string directory = Path.Combine(AppContext.BaseDirectory, "runtime", "xray");
        string binary = Path.Combine(directory, "xray.exe");
        string driver = Path.Combine(directory, "wintun.dll");
        if (!Matches(binary, CoreSha256) || !Matches(driver, DriverSha256))
            throw new InvalidOperationException("موتور یا درایور تأییدشدهٔ نورا در بسته موجود نیست.");

        var start = new ProcessStartInfo {
            FileName = binary, WorkingDirectory = directory, UseShellExecute = false,
            RedirectStandardInput = true, RedirectStandardOutput = true, RedirectStandardError = true,
            StandardInputEncoding = new UTF8Encoding(false), CreateNoWindow = true
        };
        start.ArgumentList.Add("run");
        start.ArgumentList.Add("-test");
        start.ArgumentList.Add("-config");
        start.ArgumentList.Add("stdin:");
        // Do not print or retain engine output: even startup errors can contain server/profile details.
        start.Environment.Remove("xray.location.asset");
        start.Environment.Remove("XRAY_LOCATION_ASSET");
        using var process = new Process { StartInfo = start };
        process.OutputDataReceived += static (_, _) => { };
        process.ErrorDataReceived += static (_, _) => { };
        if (!process.Start()) throw new InvalidOperationException("موتور نورا آغاز نشد.");
        using var timeout = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
        timeout.CancelAfter(TimeSpan.FromSeconds(12));
        try
        {
            process.BeginOutputReadLine();
            process.BeginErrorReadLine();
            await process.StandardInput.WriteAsync(config.AsMemory(), timeout.Token);
            await process.StandardInput.FlushAsync(timeout.Token);
            process.StandardInput.Close();
            await process.WaitForExitAsync(timeout.Token);
            if (process.ExitCode != 0) throw new InvalidOperationException("موتور نورا کانفیگ را نپذیرفت.");
        }
        finally
        {
            if (!process.HasExited)
            {
                try { process.Kill(entireProcessTree: true); }
                catch (InvalidOperationException) when (process.HasExited) { }
                using var cleanup = new CancellationTokenSource(TimeSpan.FromSeconds(3));
                await process.WaitForExitAsync(cleanup.Token);
            }
        }
    }
}
