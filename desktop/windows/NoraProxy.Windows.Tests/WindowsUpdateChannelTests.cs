using System.IO;
using System.Net;
using System.Net.Http;
using System.Text.Json;
using NoraProxy.Windows.Core;

internal static class WindowsUpdateChannelTests
{
    internal static async Task RunAsync(bool stable)
    {
        var installed = WindowsUpdateService.CurrentVersion;
        var newer = new Version(installed.Major, installed.Minor, installed.Build + 1);
        var tag = $"windows-preview-v{newer}";
        var name = $"NoraProxy-Setup-{newer}-win-x64.exe";
        var url = $"https://github.com/hazhanhasani/noraproxy/releases/download/{tag}/{name}";
        var fixture = new WindowsUpdate(newer, name, new Uri(url), new Uri(url + ".sha256"));
        var input = JsonSerializer.Serialize(new[] { new {
            tag_name = tag, draft = false, prerelease = true,
            assets = new[] { new { name, browser_download_url = url },
                new { name = name + ".sha256", browser_download_url = url + ".sha256" } }
        } });
        using var handler = new FixtureFeed(input);
        using var http = new HttpClient(handler);
        using var service = new WindowsUpdateService(http);
        Require(WindowsUpdateService.PreviewUpdatesEnabled != stable, "Wrong compiled updater channel.");
        if (stable)
        {
            Require(WindowsUpdateService.FindLatest(input, installed) is null, "Stable offered a Preview release.");
            Require(!WindowsUpdateService.IsOfficialDownload(fixture), "Stable trusted a Preview locator.");
            await RejectAsync<InvalidOperationException>(() => service.CheckAsync());
            await RejectAsync<InvalidDataException>(() => service.DownloadVerifiedAsync(fixture));
            await RejectAsync<InvalidDataException>(() => {
                WindowsUpdateService.OpenInstaller("A:\\NoraNeverLaunch.exe", fixture);
                return Task.CompletedTask;
            }, "cannot launch a Preview installer");
            Require(handler.Requests == 0, "Stable accessed a Preview network endpoint.");
        }
        else
        {
            var selected = await service.CheckAsync();
            Require(selected == fixture && handler.Requests == 1, "Review no longer discovers Preview updates.");
        }
        Console.WriteLine("PASS: compiled Windows updater channel policy.");
    }

    private static async Task RejectAsync<T>(Func<Task> action, string? messagePart = null) where T : Exception
    {
        try { await action(); }
        catch (T error) when (messagePart is null || error.Message.Contains(messagePart, StringComparison.Ordinal)) { return; }
        throw new InvalidOperationException("The update operation did not fail closed.");
    }
    private static void Require(bool value, string message)
    {
        if (!value) throw new InvalidOperationException(message);
    }
    private sealed class FixtureFeed(string body) : HttpMessageHandler
    {
        internal int Requests { get; private set; }
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            Requests++;
            if (request.RequestUri?.AbsoluteUri != "https://api.github.com/repos/hazhanhasani/noraproxy/releases?per_page=50")
                throw new InvalidOperationException("Unexpected update endpoint requested.");
            return Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(body) });
        }
    }
}
