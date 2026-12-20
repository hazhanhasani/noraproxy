using System;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace NoraProxy.Windows.Core;

/// <summary>Metadata only. A matching checksum asset is not publisher authentication.</summary>
public sealed class WindowsReleaseListing
{
    internal WindowsReleaseListing(string tag, string version, bool isBeta)
    {
        Tag = tag;
        Version = version;
        IsBeta = isBeta;
    }

    public string Tag { get; }
    public string Version { get; }
    public bool IsBeta { get; }
    public Uri? ManualBetaPage => IsBeta
        ? new Uri($"https://github.com/{WindowsReleaseCatalog.Repository}/releases/tag/{Tag}")
        : null;
}

public static class WindowsReleaseCatalog
{
    internal const string Repository = "hazhanhasani/noraproxy";
    private const string Numeric = @"(0|[1-9][0-9]*)";
    private static readonly Regex Canonical = new(
        @"\A" + Numeric + @"\." + Numeric + @"\." + Numeric + @"(?:-beta\.([1-9][0-9]*))?\z",
        RegexOptions.CultureInvariant);

    private sealed record ReleaseVersion(Version Base, int? Beta) : IComparable<ReleaseVersion>
    {
        public int CompareTo(ReleaseVersion? other)
        {
            if (other is null) return 1;
            var comparison = Base.CompareTo(other.Base);
            if (comparison != 0) return comparison;
            return Beta.HasValue == other.Beta.HasValue
                ? Nullable.Compare(Beta, other.Beta)
                : Beta.HasValue ? -1 : 1;
        }
    }

    private static ReleaseVersion? Parse(string text)
    {
        if (text.Length > 55) return null;
        var match = Canonical.Match(text);
        if (!match.Success
            || !Version.TryParse(string.Join(".", match.Groups[1].Value, match.Groups[2].Value,
                match.Groups[3].Value), out var version)) return null;
        if (!match.Groups[4].Success) return new(version, null);
        return int.TryParse(match.Groups[4].Value, out var beta) ? new(version, beta) : null;
    }

    internal static string InstalledReleaseVersion =>
        typeof(WindowsReleaseCatalog).Assembly.GetCustomAttribute<AssemblyInformationalVersionAttribute>()?
            .InformationalVersion ?? WindowsUpdateService.CurrentVersion.ToString();

    public static WindowsReleaseListing? FindLatest(string json, string installedVersion, bool includeBeta = false)
    {
        var installed = Parse(installedVersion.Split('+', 2)[0]);
        if (installed is null || RuntimeInformation.OSArchitecture != Architecture.X64) return null;
        using var doc = JsonDocument.Parse(json);
        if (doc.RootElement.ValueKind != JsonValueKind.Array)
            throw new InvalidDataException("Invalid GitHub releases response.");
        WindowsReleaseListing? latest = null;
        var highest = installed;
        foreach (var release in doc.RootElement.EnumerateArray())
        {
            if (release.ValueKind != JsonValueKind.Object
                || !release.TryGetProperty("tag_name", out var tagNode) || tagNode.ValueKind != JsonValueKind.String
                || !release.TryGetProperty("draft", out var draft) || draft.ValueKind != JsonValueKind.False
                || !release.TryGetProperty("prerelease", out var prerelease)
                || prerelease.ValueKind is not (JsonValueKind.True or JsonValueKind.False)
                || !release.TryGetProperty("assets", out var assets) || assets.ValueKind != JsonValueKind.Array)
                continue;
            var tag = tagNode.GetString()!;
            const string prefix = "windows-v";
            if (!tag.StartsWith(prefix, StringComparison.Ordinal)) continue;
            var text = tag[prefix.Length..];
            var parsed = Parse(text);
            if (parsed is null || parsed.CompareTo(highest) <= 0) continue;
            var isBeta = parsed.Beta.HasValue;
            if (isBeta != prerelease.GetBoolean() || (isBeta && !includeBeta)) continue;

            if (!HasAssetPair(assets, tag, $"NoraProxy-Setup-{text}-win-x64.msi")
                && (!isBeta || !HasAssetPair(assets, tag, $"NoraProxy-Setup-{text}-win-x64.exe")))
                continue;
            latest = new(tag, text, isBeta);
            highest = parsed;
        }
        // Do not hand an asset URL to download or launch until trusted publisher enforcement is available.
        return latest;
    }

    private static bool HasAssetPair(JsonElement assets, string tag, string installer)
    {
        var checksum = installer + ".sha256";
        var baseUrl = $"https://github.com/{Repository}/releases/download/{tag}/";
        var installers = 0;
        var checksums = 0;
        foreach (var asset in assets.EnumerateArray())
        {
            if (asset.ValueKind != JsonValueKind.Object
                || !asset.TryGetProperty("name", out var assetName) || assetName.ValueKind != JsonValueKind.String
                || !asset.TryGetProperty("browser_download_url", out var url) || url.ValueKind != JsonValueKind.String)
                continue;
            if (assetName.GetString() == installer) installers += url.GetString() == baseUrl + installer ? 1 : 2;
            if (assetName.GetString() == checksum) checksums += url.GetString() == baseUrl + checksum ? 1 : 2;
        }
        return installers == 1 && checksums == 1;
    }
}

public sealed class WindowsBetaUpdatePreference(string path)
{
    internal static WindowsBetaUpdatePreference ForUser() => new(Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "NoraProxy", "include-beta-updates"));

    public bool Load()
    {
        try
        {
            using var file = File.OpenRead(path);
            return file.Length == 1 && file.ReadByte() == '1';
        }
        catch (IOException) { return false; }
        catch (UnauthorizedAccessException) { return false; }
    }

    public void Save(bool enabled)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(Path.GetFullPath(path))!);
        var temporary = path + "." + Guid.NewGuid().ToString("N") + ".part";
        try
        {
            using (var stream = new FileStream(temporary, FileMode.CreateNew, FileAccess.Write, FileShare.None))
                stream.WriteByte(enabled ? (byte)'1' : (byte)'0');
            File.Move(temporary, path, overwrite: true);
        }
        finally { if (File.Exists(temporary)) File.Delete(temporary); }
    }
}

internal sealed class WindowsUpdateNoticePreference(string path)
{
    internal static WindowsUpdateNoticePreference ForUser() => new(Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "NoraProxy", "seen-update-notices"));

    private static bool IsTag(string value) =>
        value.Length is > 0 and <= 72 &&
        Regex.IsMatch(value, @"\Awindows-(?:preview-)?v[0-9]+\.[0-9]+\.[0-9]+(?:-beta\.[1-9][0-9]*)?\z",
            RegexOptions.CultureInvariant);

    private string[] Read()
    {
        try
        {
            if (new FileInfo(path).Length > 4_096) return [];
            return Array.FindAll(File.ReadAllLines(path), IsTag);
        }
        catch (IOException) { return []; }
        catch (UnauthorizedAccessException) { return []; }
    }

    internal bool HasSeen(string tag) => IsTag(tag) && Array.IndexOf(Read(), tag) >= 0;

    internal void Record(string tag)
    {
        if (!IsTag(tag)) throw new ArgumentException("Not a Windows release tag.", nameof(tag));
        var entries = Read();
        if (Array.IndexOf(entries, tag) >= 0) return;
        Directory.CreateDirectory(Path.GetDirectoryName(Path.GetFullPath(path))!);
        var temporary = path + "." + Guid.NewGuid().ToString("N") + ".part";
        try
        {
            using (var stream = new FileStream(temporary, FileMode.CreateNew, FileAccess.Write, FileShare.None))
            using (var writer = new StreamWriter(stream))
            {
                foreach (var existing in entries[Math.Max(0, entries.Length - 31)..]) writer.WriteLine(existing);
                writer.WriteLine(tag);
            }
            File.Move(temporary, path, overwrite: true);
        }
        finally { if (File.Exists(temporary)) File.Delete(temporary); }
    }
}
