using System.Globalization;
using System.IO;
using System.Text.Json;

namespace NoraProxy.Windows.Core;

internal enum WindowsDiagnosticMode { Off, Launch, Always }
internal enum WindowsDiagnosticLevel { Error, Warning, Info, Debug }
internal sealed record WindowsDiagnosticEvent(DateTimeOffset Time, string Code);

/// Local-only storage for fixed event codes, never raw messages, config or endpoints.
internal sealed class WindowsLocalDiagnostics
{
    private const int MaxEntries = 240;
    private const int MaxBytes = 32_768;
    private const int Format = 1;
    private static readonly TimeSpan Retention = TimeSpan.FromDays(7);
    private static readonly Dictionary<string, (WindowsDiagnosticLevel Level, string Text)> LocalCodes =
        new(StringComparer.Ordinal)
        {
            ["underlying_network_lost"] = (WindowsDiagnosticLevel.Warning, "قطع شبکهٔ اصلی"),
            ["vpn_permission_denied"] = (WindowsDiagnosticLevel.Warning, "رد مجوز اتصال"),
            ["subscription_refresh_failed"] = (WindowsDiagnosticLevel.Warning, "دریافت ناموفق اشتراک"),
            ["connection_verified"] = (WindowsDiagnosticLevel.Info, "مسیر اتصال تأیید شد"),
            ["connection_stopped"] = (WindowsDiagnosticLevel.Info, "اتصال قطع شد"),
            ["connection_requested"] = (WindowsDiagnosticLevel.Debug, "درخواست اتصال ثبت شد")
        };
    private sealed record FileState(int Version, WindowsDiagnosticEvent[] Entries);
    private readonly string _path;
    private List<WindowsDiagnosticEvent> _entries = [];
    internal WindowsDiagnosticMode Mode { get; private set; }

    internal WindowsLocalDiagnostics(string path)
    {
        _path = path;
        try
        {
            using var stream = File.OpenRead(_path);
            if (stream.Length is <= 0 or > MaxBytes) return;
            var bytes = new byte[(int)stream.Length];
            stream.ReadExactly(bytes);
            if (stream.ReadByte() != -1) return;
            var state = JsonSerializer.Deserialize<FileState>(bytes);
            if (state is not { Version: Format, Entries: not null }) return;
            Mode = WindowsDiagnosticMode.Always;
            _entries = Clean(state.Entries, DateTimeOffset.UtcNow);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or JsonException) { }
    }

    private static List<WindowsDiagnosticEvent> Clean(IEnumerable<WindowsDiagnosticEvent> events, DateTimeOffset now) =>
        events.Where(e => e?.Code is { } code && TryDescribe(code, out _) &&
            e.Time >= now - Retention && e.Time <= now + TimeSpan.FromMinutes(5)).TakeLast(MaxEntries).ToList();

    internal static bool TryDescribe(string code, out (WindowsDiagnosticLevel Level, string Text) display)
    {
        if (LocalCodes.TryGetValue(code, out display)) return true;
        if (WindowsReportBatch.Labels.TryGetValue(code, out var label))
        {
            display = (WindowsDiagnosticLevel.Error, label);
            return true;
        }
        return false;
    }

    internal bool TrySetMode(WindowsDiagnosticMode mode, DateTimeOffset now)
    {
        if (!Enum.IsDefined(mode)) return false;
        if (mode == Mode) return true;
        var entries = mode != WindowsDiagnosticMode.Off &&
            !(Mode == WindowsDiagnosticMode.Always && mode == WindowsDiagnosticMode.Launch)
            ? Clean(_entries, now) : [];
        try
        {
            if (mode == WindowsDiagnosticMode.Always) Save(entries);
            else DeletePersisted();
            _entries = entries;
            Mode = mode;
            return true;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { return false; }
    }

    internal bool Record(string code, DateTimeOffset now)
    {
        if (Mode == WindowsDiagnosticMode.Off || !TryDescribe(code, out _)) return true;
        var prior = _entries.LastOrDefault();
        if (prior?.Code == code && now >= prior.Time && now - prior.Time < TimeSpan.FromSeconds(2))
            return true;
        _entries.Add(new(now.ToUniversalTime(), code));
        _entries = Clean(_entries, now);
        if (Mode != WindowsDiagnosticMode.Always) return true;
        try { Save(_entries); return true; }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { return false; }
    }

    internal bool TryClear()
    {
        try
        {
            if (Mode == WindowsDiagnosticMode.Always) Save([]);
            else if (Mode == WindowsDiagnosticMode.Off) DeletePersisted();
            _entries.Clear();
            return true;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { return false; }
    }

    internal IReadOnlyList<WindowsDiagnosticEvent> Snapshot(DateTimeOffset now,
        WindowsDiagnosticLevel? level = null, string? search = null) =>
        Clean(_entries, now).Where(e =>
        {
            if (!TryDescribe(e.Code, out var display) || (level is not null && display.Level != level))
                return false;
            return string.IsNullOrWhiteSpace(search) ||
                e.Code.Contains(search, StringComparison.OrdinalIgnoreCase) ||
                display.Text.Contains(search, StringComparison.OrdinalIgnoreCase);
        }).Reverse().ToArray();

    internal static string FormatLine(WindowsDiagnosticEvent e, bool local)
    {
        if (!TryDescribe(e.Code, out var display)) return "";
        return local
            ? $"{e.Time.ToLocalTime().ToString("yyyy-MM-dd HH:mm:ss zzz", CultureInfo.InvariantCulture)}  |  {display.Level}  |  {display.Text}"
            : $"{e.Time.ToUniversalTime():O}\t{display.Level}\t{e.Code}";
    }

    private void DeletePersisted()
    {
        try { File.Delete(_path); }
        catch (DirectoryNotFoundException) { }
    }

    private void Save(List<WindowsDiagnosticEvent> events)
    {
        string directory = Path.GetDirectoryName(_path)!;
        Directory.CreateDirectory(directory);
        var bytes = JsonSerializer.SerializeToUtf8Bytes(new FileState(Format, events.ToArray()));
        if (bytes.Length > MaxBytes) throw new IOException("Local diagnostic retention bound.");
        string temp = _path + "." + Guid.NewGuid().ToString("N") + ".tmp";
        try
        {
            File.WriteAllBytes(temp, bytes);
            File.Move(temp, _path, true);
        }
        finally
        {
            try { File.Delete(temp); }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { }
        }
    }
}
