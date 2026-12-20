using System;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Threading;
using System.Threading.Tasks;
using System.Text.Json;
using NoraProxy.Windows.Core;

public static class WindowsReleaseCatalogTests
{
    private static void Assert(bool condition, string message)
    {
        if (!condition) throw new InvalidOperationException(message);
    }

    private static object Release(string tag, bool prerelease = false, bool draft = false,
        string architecture = "x64", bool withHash = true, string? urlTag = null, string extension = "msi")
    {
        var name = $"NoraProxy-Setup-{tag.Replace("windows-v", "")}-win-{architecture}.{extension}";
        var root = $"https://github.com/hazhanhasani/noraproxy/releases/download/{urlTag ?? tag}/";
        var assets = withHash
            ? new [] { new { name, browser_download_url = root + name },
                new { name = name + ".sha256", browser_download_url = root + name + ".sha256" } }
            : new[] { new { name, browser_download_url = root + name } };
        return new { tag_name = tag, prerelease, draft, assets };
    }

    private static string Feed(params object[] entries) => JsonSerializer.Serialize(entries);

    private sealed class ReleaseFeed(string json) : HttpMessageHandler
    {
        public int Requests { get; private set; }

        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken token)
        {
            token.ThrowIfCancellationRequested();
            Requests++;
            Assert(request.RequestUri!.AbsoluteUri ==
                "https://api.github.com/repos/hazhanhasani/noraproxy/releases?per_page=50",
                "Canonical check may only use the repository metadata endpoint.");
            return Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(json) });
        }
    }

    private static async Task TestServiceAsync()
    {
        var tag = "windows-v9.0.0-beta.3";
        using var feed = new ReleaseFeed(Feed(Release(tag, true)));
        using var http = new HttpClient(feed);
        using var service = new WindowsUpdateService(http);
        WindowsReleaseListing? listing = null;
        service.ReleaseCatalogChanged += (_, canonical) => listing = canonical;
        Assert(await service.CheckAsync() is null && listing is null,
            "The Preview updater must not offer Beta until opted in.");
        service.IncludeBetaUpdates = true;
        Assert(await service.CheckAsync() is null && listing?.Tag == tag,
            "Beta is metadata only; it is never returned as an executable candidate.");
        service.IncludeBetaUpdates = false;
        Assert(await service.CheckAsync() is null && listing is null,
            "Opting out clears Beta metadata on refresh.");
        var file = "NoraProxy-Setup-9.0.0-beta.3-win-x64.msi";
        var root = $"https://github.com/hazhanhasani/noraproxy/releases/download/{tag}/";
        var forged = new WindowsUpdate(new Version(9, 0, 0), file, new Uri(root + file), new Uri(root + file + ".sha256"));
        try
        {
            await service.DownloadVerifiedAsync(forged);
            throw new InvalidOperationException("Canonical MSI download must remain outside the Preview updater.");
        }
        catch (InvalidDataException) { }
        try
        {
            await service.OpenInstallerAsync(file, forged, CancellationToken.None);
            throw new InvalidOperationException("Canonical MSI must not be launched from the Preview updater.");
        }
        catch (InvalidDataException) { }
        Assert(feed.Requests == 3, "Fail-closed download performs no installer or checksum request.");
    }

    public static void Run()
    {
        const string stable = "windows-v1.2.3";
        const string beta = "windows-v1.2.4-beta.10";
        var both = Feed(Release(beta, true), Release(stable), Release("windows-v1.2.4-beta.2", true));
        Assert(WindowsReleaseCatalog.FindLatest(both, "1.2.0")?.Tag == stable, "Default OFF finds only Stable.");
        Assert(WindowsReleaseCatalog.FindLatest(both, "1.2.0", true)?.Tag == beta, "Opt-in compares beta counters numerically.");
        Assert(WindowsReleaseCatalog.FindLatest(both, "1.2.0")?.ManualBetaPage is null,
            "Stable never gets an unverified manual release action.");
        var betaExe = Feed(Release(beta, true, extension: "exe"));
        Assert(WindowsReleaseCatalog.FindLatest(betaExe, "1.2.0", true)?.ManualBetaPage?.AbsoluteUri ==
            $"https://github.com/hazhanhasani/noraproxy/releases/tag/{beta}",
            "Opted-in Beta may open its exact GitHub release page, never the setup asset.");
        Assert(WindowsReleaseCatalog.FindLatest(betaExe, "1.2.0") is null,
            "Opt-out does not see manual Beta packages.");
        Assert(WindowsReleaseCatalog.FindLatest(Feed(Release(stable, extension: "exe")), "1.2.0", true) is null,
            "Unsigned/manual Beta packaging is never substituted for Stable.");
        Assert(WindowsReleaseCatalog.FindLatest(both, "1.2.4") is null, "Installed Stable cannot downgrade to same-version beta.");
        Assert(WindowsReleaseCatalog.FindLatest(both, "1.2.4-beta.10+commit", true) is null, "Equal installed Beta is not an update.");
        Assert(WindowsReleaseCatalog.FindLatest(both, "1.2.4-beta.2+commit", true)?.Tag == beta, "Greater beta counter advances.");
        Assert(WindowsReleaseCatalog.FindLatest(Feed(Release("windows-v1.2.4"), Release(beta, true)),
            "1.2.4-beta.10+commit", true)?.Tag == "windows-v1.2.4", "Stable wins against beta at matching version.");
        Assert(WindowsReleaseCatalog.FindLatest(Feed(Release("windows-v1.2.4")),
            "1.2.4-beta.10", false)?.Tag == "windows-v1.2.4", "Opting out still allows strictly newer Stable.");
        Assert(WindowsReleaseCatalog.FindLatest(Feed(Release("windows-preview-v9.0.0"), Release("v9.0.0"),
            Release("android-v9.0.0", true), Release("windows-v9.0.0-beta.1"),
            Release("windows-v9.0.0", true), Release("windows-v9.0.0", draft: true),
            Release("windows-v9.0.0", architecture: "arm64"), Release("windows-v9.0.0", withHash: false),
            Release("windows-v9.0.0", urlTag: "wrong"), Release("windows-v09.0.0"),
            Release("windows-v9.0.0-beta.01", true), Release("windows-v9.0.0-beta.0", true),
            Release("windows-v9.0.0-rc.2", true)), "1.2.0", true) is null, "Reject foreign tags, bad metadata and invalid assets.");
        Assert(WindowsReleaseCatalog.FindLatest(both, "1.2.0-preview+commit", true) is null, "Unknown installed channel fails closed.");
        TestServiceAsync().GetAwaiter().GetResult();
        var temp = Path.Combine(Path.GetTempPath(), "nora-beta-fixture-" + Guid.NewGuid().ToString("N"));
        try
        {
            var setting = new WindowsBetaUpdatePreference(temp);
            Assert(!setting.Load(), "Absent setting defaults OFF.");
            setting.Save(true);
            Assert(new WindowsBetaUpdatePreference(temp).Load(), "Opt-in survives reload.");
            setting.Save(false);
            Assert(!new WindowsBetaUpdatePreference(temp).Load(), "Opt-out survives reload.");
            File.WriteAllText(temp, "uncertain");
            Assert(!setting.Load(), "Corrupt setting fails closed.");
            var notice = new WindowsUpdateNoticePreference(temp + ".notice");
            Assert(!notice.HasSeen(beta), "New versions have not been dismissed.");
            notice.Record(beta);
            Assert(new WindowsUpdateNoticePreference(temp + ".notice").HasSeen(beta), "Dismissal survives reload.");
            Assert(!notice.HasSeen(stable), "A different version still notifies.");
            notice.Record(stable);
            Assert(notice.HasSeen(beta), "Dismissals are independent across channels.");
        }
        finally { File.Delete(temp); File.Delete(temp + ".notice"); }
    }
}
