using System.IO;

namespace NoraProxy.Windows.Core;

// Shared source compiled into both the desktop and elevated broker. The installation
// channel is an assembly build choice, never selected by environment, flags or profiles.
internal static class WindowsProtectedLayout
{
#if NORA_STABLE_INSTALL
    internal static readonly bool IsStable = true;
    internal const string ProductDirectory = "NoraProxy Stable";
    internal const string PipePrefix = "NoraProxy-Stable-Tun-";
#else
    internal static readonly bool IsStable = false;
    internal const string ProductDirectory = "NoraProxy";
    internal const string PipePrefix = "NoraProxy-Tun-";
#endif

    internal static string RuntimeDirectory(string programFiles)
    {
        if (!Path.IsPathFullyQualified(programFiles))
            throw new IOException("مسیر استاندارد نصب ویندوز قابل تأیید نیست.");
        return Path.Combine(programFiles, ProductDirectory, "TunnelRuntime");
    }
}
