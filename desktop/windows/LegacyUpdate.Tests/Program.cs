using System.Net;
using System.Security.Cryptography;
using System.Text.Json;
using NoraProxy.Windows.Core;

// Exercise the unmodified 0.2.1 parser, cache and SHA-256 checks. Never start setup here.
string setup = Path.GetFullPath(args[0]);
string file = Path.GetFileName(setup);
string version = file["NoraProxy-Setup-".Length..^"-win-x64.exe".Length];
bool live = args.Contains("--live");
if (WindowsUpdateService.CurrentVersion != new Version(0, 2, 1))
    throw new Exception("Test assembly must simulate Windows 0.2.1.");

using var client = live ? new HttpClient() : new HttpClient(new Candidate(setup, version));
using var service = new WindowsUpdateService(client);
var update = await service.CheckAsync();
if (update?.Version != Version.Parse(version) || update.FileName != file || !WindowsUpdateService.IsOfficialDownload(update))
    throw new Exception("0.2.1 could not discover the expected per-user upgrade.");
var downloaded = await service.DownloadVerifiedAsync(update);
static string Digest(string path)
{
    using var stream = File.OpenRead(path);
    return Convert.ToHexString(SHA256.HashData(stream));
}
if (Digest(downloaded) != Digest(setup)) throw new Exception("The verified update differs from the tested installer.");
Console.WriteLine($"0.2.1 verified {file} ({(live ? "GitHub" : "candidate")}) SHA-256 {Digest(downloaded)}");

sealed class Candidate(string setup, string version) : HttpMessageHandler
{
    protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken ct)
    {
        const string repo = "hazhanhasani/noraproxy";
        string tag = "windows-preview-v" + version;
        string prefix = $"https://github.com/{repo}/releases/download/{tag}/";
        string file = Path.GetFileName(setup);
        string bundle = file.Replace("NoraProxy-Setup-", "NoraProxy-Xray-Setup-");
        var assets = new[] { bundle, bundle + ".sha256", file, file + ".sha256" }
            .Select(name => new { name, browser_download_url = prefix + name });
        var url = request.RequestUri!.AbsoluteUri;
        HttpContent content;
        if (url == $"https://api.github.com/repos/{repo}/releases?per_page=50")
            content = new StringContent(JsonSerializer.Serialize(new[] { new { tag_name = tag, draft = false, prerelease = true, assets } }));
        else if (url == prefix + file || url == prefix + file + ".sha256")
            content = new StreamContent(File.OpenRead(url == prefix + file ? setup : setup + ".sha256"));
        else throw new Exception("Unexpected legacy updater URL.");
        return Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK) { Content = content });
    }
}
