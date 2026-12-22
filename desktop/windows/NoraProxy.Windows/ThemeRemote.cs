using System.IO;
using System.Net;
using System.Net.Http;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Windows.Media.Imaging;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

internal sealed record ThemeForecast(string? Effect, DateTimeOffset Until);
internal sealed record ThemeDelivery(WindowsThemeManifest Manifest, IReadOnlyDictionary<string, BitmapSource> Images);

/// <summary>Fixed-origin public data only. No app proxy settings, accounts, logs or system cookies.</summary>
internal sealed class ThemeRemote
{
    private static readonly HttpClient Http = new(new HttpClientHandler
    {
        AllowAutoRedirect = false, UseCookies = false, UseDefaultCredentials = false
    }) { Timeout = TimeSpan.FromSeconds(10) };

    private readonly string _origin, _keyId;
    private readonly byte[] _spki;
    private readonly string _root = Path.Combine(Environment.GetFolderPath(
        Environment.SpecialFolder.LocalApplicationData), "NoraProxy", "DynamicThemes");
    private readonly SemaphoreSlim _gate = new(1,1);
    private long _nextPoll;
    internal ThemeRemote()
    {
        using var r = new StreamReader(typeof(ThemeRemote).Assembly.GetManifestResourceStream("Nora.service.txt")!);
        _origin = r.ReadLine()!;
        _keyId = r.ReadLine()!;
        _spki = Convert.FromBase64String(r.ReadLine()!);
    }

    private async Task<byte[]?> ReadAsync(string path, int limit, CancellationToken token, string? cell = null)
    {
        using var timeout = CancellationTokenSource.CreateLinkedTokenSource(token);
        timeout.CancelAfter(TimeSpan.FromSeconds(10));
        using var request = new HttpRequestMessage(cell is null ? HttpMethod.Get : HttpMethod.Post, _origin + path);
        if (cell is not null) request.Content = new StringContent(JsonSerializer.Serialize(new {cell}), Encoding.UTF8, "application/json");
        using var response = await Http.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, timeout.Token);
        if (response.StatusCode != HttpStatusCode.OK || response.Content.Headers.ContentLength > limit) return null;
        await using var stream = await response.Content.ReadAsStreamAsync(timeout.Token);
        var buffer = new byte[limit+1];
        var n = await stream.ReadAtLeastAsync(buffer, buffer.Length, false, timeout.Token);
        return n > limit ? null : buffer[..n];
    }

    internal async Task<ThemeForecast?> ForecastAsync(string cell, CancellationToken ct)
    {
        var data = await ReadAsync("/v1/weather", 2048, ct, cell);
        if (data is null) return null;
        using var doc = JsonDocument.Parse(data, new JsonDocumentOptions { MaxDepth = 4 });
        var root = doc.RootElement;
        if (root.GetProperty("schemaVersion").GetInt32()!=1 || root.GetProperty("provider").GetString()!="met-no") return null;
        var until = DateTimeOffset.FromUnixTimeMilliseconds(root.GetProperty("validUntilMs").GetInt64());
        if (until <= DateTimeOffset.UtcNow || until > DateTimeOffset.UtcNow.AddHours(1)) return null;
        var w = root.GetProperty("weather");
        string? Read(string k) => w.GetProperty(k).GetString();
        return new ThemeForecast(WindowsThemeLayers.Weather(Read("condition"),Read("precipitation"),Read("wind"),Read("temperature")),until);
    }

    private static BitmapSource? Decode(byte[]? bytes, string digest)
    {
        if (bytes is not {Length: >=57 and <=262144} || Convert.ToHexStringLower(SHA256.HashData(bytes)) != digest) return null;
        using var stream = new MemoryStream(bytes, false);
        var decoder = new PngBitmapDecoder(stream, BitmapCreateOptions.PreservePixelFormat, BitmapCacheOption.OnLoad);
        if (decoder.Frames.Count != 1) return null;
        var image = decoder.Frames[0];
        if (image.PixelWidth is < 1 or > 1024 || image.PixelHeight is < 1 or > 1024) return null;
        image.Freeze();
        return image;
    }

    private static byte[]? FileBytes(string file,int limit) =>
        File.Exists(file) && new FileInfo(file).Length <= limit ? File.ReadAllBytes(file) : null;

    private static void Replace(string file, byte[] bytes)
    {
        using (var stream = new FileStream(file+".part", FileMode.Create, FileAccess.Write, FileShare.None))
        {
            stream.Write(bytes);
            stream.Flush(true);
        }
        File.Move(file+".part",file,true);
    }

    internal async Task<ThemeDelivery?> LoadAsync(bool network, CancellationToken ct)
    {
        await _gate.WaitAsync(ct);
        try
        {
            Directory.CreateDirectory(_root);
            var file = Path.Combine(_root, "signed.bin");
            var cache = FileBytes(file,66008);
            long floor = 0;
            WindowsThemeManifest? target = null;
            if (File.Exists(file))
            {
                if (cache is not {Length: > 8}) return null;
                floor = BitConverter.ToInt64(cache);
                WindowsThemeManifestVerifier.TryRevalidateCached(cache.AsSpan(8), _keyId, _spki,
                    DateTimeOffset.UtcNow, floor, out target);
            }
            byte[]? newer = null;
            if (network && _nextPoll <= Environment.TickCount64)
            {
                _nextPoll = Environment.TickCount64 + Random.Shared.Next(300000,360000);
                var envelope = await ReadAsync("/v1/themes/manifest.json",66000,ct);
                if (envelope is not null && WindowsThemeManifestVerifier.TryAcceptFresh(envelope,_keyId,_spki,
                    DateTimeOffset.UtcNow,floor,out var next))
                {
                    target = next;
                    newer = envelope;
                }
            }
            if (target is null) return null;
            var needed = target.Rules.Select(r=>r.Layer.Asset).OfType<string>().Distinct().ToArray();
            if (needed.Length > 4) return null;
            var images = new Dictionary<string,BitmapSource>();
            foreach (var digest in needed)
            {
                var png = Path.Combine(_root,digest+".png");
                var image = Decode(FileBytes(png,262144),digest);
                if (image is null && network)
                {
                    var bytes = await ReadAsync("/v1/themes/assets/"+digest+".png",262144,ct);
                    image = Decode(bytes,digest);
                    if (image != null) Replace(png,bytes!);
                }
                if (image is null) return null;
                images.Add(digest,image);
            }
            ct.ThrowIfCancellationRequested();
            if (newer != null) Replace(file,[..BitConverter.GetBytes(target.Revision), ..newer]);
            foreach (var image in Directory.EnumerateFiles(_root,"*.png"))
                if (!images.ContainsKey(Path.GetFileNameWithoutExtension(image))) File.Delete(image);
            return new ThemeDelivery(target,images);
        }
        finally { _gate.Release(); }
    }
}
