using System.Buffers.Binary;
using System.IO;
using System.IO.Pipes;
using System.Runtime.InteropServices;
using System.Security.AccessControl;
using System.Security.Cryptography;
using System.Security.Principal;
using System.Text;
using Microsoft.Win32.SafeHandles;

namespace NoraProxy.Windows.Core;

/// <summary>Single-use, local, user-bound transport for the narrowly-scoped TUN broker.</summary>
internal static class WindowsXrayBrokerProtocol
{
    private const string Prefix = "NoraProxy-Tun-";
    internal const string BrokerExe = "NoraProxy.TunnelBroker.exe";
    internal const byte Stop = 1;
    internal const byte Switch = 2;
    internal const byte Kept = 3;
    internal const byte Switched = 4;
    internal const int MaxShare = 8192;
    private static readonly UTF8Encoding Utf8 = new(false, true);

    internal static string CreatePipeName() => Prefix + Convert.ToHexString(RandomNumberGenerator.GetBytes(24));

    internal static bool AllowedPipeName(string name) =>
        name.StartsWith(Prefix, StringComparison.Ordinal) && name.Length == Prefix.Length + 48 &&
        name.AsSpan(Prefix.Length).IndexOfAnyExcept("0123456789ABCDEF") < 0;

    internal static string RuntimeDirectory => Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "NoraProxy", "TunnelRuntime");

    internal static string CheckedBrokerPath() =>
        CheckProtectedPath(Path.Combine(RuntimeDirectory, BrokerExe), isDirectory: false);

    internal static string CheckProtectedPath(string path, bool isDirectory)
    {
        string programFiles = Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles);
        string full = Path.GetFullPath(path);
        if (string.IsNullOrWhiteSpace(programFiles) ||
            !full.StartsWith(Path.GetFullPath(RuntimeDirectory).TrimEnd(Path.DirectorySeparatorChar) + Path.DirectorySeparatorChar,
                StringComparison.OrdinalIgnoreCase) &&
            !full.Equals(Path.GetFullPath(RuntimeDirectory), StringComparison.OrdinalIgnoreCase))
            throw new IOException("مسیر نصب امن موتور قابل تأیید نیست.");

        var directory = isDirectory ? new DirectoryInfo(full) : new FileInfo(full).Directory;
        while (directory is not null)
        {
            if (!directory.Exists || (directory.Attributes & FileAttributes.ReparsePoint) != 0)
                throw new IOException("مسیر نصب موتور نباید به پوشهٔ دیگری هدایت شود.");
            AssertTrustedAcl(directory.GetAccessControl(AccessControlSections.Owner | AccessControlSections.Access));
            if (directory.FullName.Equals(programFiles, StringComparison.OrdinalIgnoreCase)) break;
            directory = directory.Parent;
        }
        if (directory is null) throw new IOException("پوشهٔ استاندارد نصب موتور پیدا نشد.");
        if (!isDirectory)
        {
            var file = new FileInfo(full);
            if (!file.Exists || (file.Attributes & FileAttributes.ReparsePoint) != 0)
                throw new IOException("فایل موتور در مسیر امن وجود ندارد.");
            AssertTrustedAcl(file.GetAccessControl(AccessControlSections.Owner | AccessControlSections.Access));
        }
        return full;
    }

    private static void AssertTrustedAcl(FileSystemSecurity security)
    {
        var owner = security.GetOwner(typeof(SecurityIdentifier)) as SecurityIdentifier;
        if (owner is null || !IsTrustedOwner(owner))
            throw new IOException("مالک فایل موتور یا پوشهٔ نصب معتبر نیست.");
        var write = FileSystemRights.WriteData | FileSystemRights.AppendData | FileSystemRights.WriteAttributes |
            FileSystemRights.WriteExtendedAttributes | FileSystemRights.Delete | FileSystemRights.DeleteSubdirectoriesAndFiles |
            FileSystemRights.ChangePermissions | FileSystemRights.TakeOwnership;
        foreach (FileSystemAccessRule rule in security.GetAccessRules(true, true, typeof(SecurityIdentifier)))
        {
            if (rule.AccessControlType == AccessControlType.Allow && (rule.FileSystemRights & write) != 0 &&
                (rule.PropagationFlags & PropagationFlags.InheritOnly) == 0 &&
                rule.IdentityReference is SecurityIdentifier sid && !IsTrustedOwner(sid))
                throw new IOException("فایل موتور یا پوشهٔ نصب برای کاربر عادی قابل تغییر است.");
        }
    }

    private static bool IsTrustedOwner(SecurityIdentifier sid) =>
        sid.IsWellKnown(WellKnownSidType.LocalSystemSid) || sid.IsWellKnown(WellKnownSidType.BuiltinAdministratorsSid) ||
        sid.Value == "S-1-5-80-956008885-3418522649-1831038044-1853292631-2271478464"; // Windows TrustedInstaller.

    internal static NamedPipeServerStream CreateSameUserServer(string name)
    {
        if (!AllowedPipeName(name)) throw new ArgumentException(nameof(name));
        using var identity = WindowsIdentity.GetCurrent();
        var user = identity.User ?? throw new UnauthorizedAccessException();
        var security = new PipeSecurity();
        security.SetOwner(user);
        security.SetAccessRuleProtection(true, false);
        security.AddAccessRule(new PipeAccessRule(user, PipeAccessRights.FullControl, AccessControlType.Allow));
        return NamedPipeServerStreamAcl.Create(name, PipeDirection.InOut, 1, PipeTransmissionMode.Byte,
            PipeOptions.Asynchronous | PipeOptions.WriteThrough, 4096, 4096, security);
    }

    internal static void AuthenticatePeer(PipeStream pipe, uint pid, bool server)
    {
        uint other;
        bool found = server ? GetNamedPipeClientProcessId(pipe.SafePipeHandle, out other)
                            : GetNamedPipeServerProcessId(pipe.SafePipeHandle, out other);
        if (!found || other != pid) throw new UnauthorizedAccessException("فرایند مقابل معتبر نیست.");
    }

    internal static void AuthenticatePipeOwner(NamedPipeClientStream pipe)
    {
        using var identity = WindowsIdentity.GetCurrent();
        var owner = pipe.GetAccessControl().GetOwner(typeof(SecurityIdentifier));
        if (identity.User is null || !identity.User.Equals(owner))
            throw new UnauthorizedAccessException("نشست موتور متعلق به همین کاربر ویندوز نیست.");
    }

    internal static async Task WriteShareAsync(Stream pipe, string share, CancellationToken token)
    {
        int length = Utf8.GetByteCount(share);
        if (length is <= 0 or > MaxShare) throw new InvalidDataException("اندازهٔ پروفایل مجاز نیست.");
        var header = new byte[4];
        var content = Utf8.GetBytes(share);
        BinaryPrimitives.WriteInt32LittleEndian(header, length);
        try
        {
            await pipe.WriteAsync(header, token);
            await pipe.WriteAsync(content, token);
            await pipe.FlushAsync(token);
        }
        finally { CryptographicOperations.ZeroMemory(content); }
    }

    internal static async Task<string> ReadShareAsync(Stream pipe, CancellationToken token)
    {
        var header = new byte[4];
        await pipe.ReadExactlyAsync(header, token);
        int length = BinaryPrimitives.ReadInt32LittleEndian(header);
        if (length is <= 0 or > MaxShare) throw new InvalidDataException("اندازهٔ پروفایل مجاز نیست.");
        var data = new byte[length];
        try
        {
            await pipe.ReadExactlyAsync(data, token);
            return Utf8.GetString(data);
        }
        finally { CryptographicOperations.ZeroMemory(data); }
    }

    [DllImport("kernel32.dll", SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool GetNamedPipeClientProcessId(SafePipeHandle pipe, out uint clientId);
    [DllImport("kernel32.dll", SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool GetNamedPipeServerProcessId(SafePipeHandle pipe, out uint serverId);
}
