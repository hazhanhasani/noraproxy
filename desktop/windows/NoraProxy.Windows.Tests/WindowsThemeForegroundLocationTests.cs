using NoraProxy.Windows.Core;

internal static class WindowsThemeForegroundLocationTests
{
    internal static async Task RunAsync()
    {
        var now = new DateTimeOffset(2026, 12, 21, 19, 0, 0, TimeSpan.Zero);
        bool active = true;
        var api = new FakeApi { Observation = new(37.2794, 49.5832, 1_500, now.AddSeconds(-1)) };
        var location = new WindowsThemeForegroundLocation(api, () => active, () => now);
        Require(await location.AcquireAsync(false, CancellationToken.None) is null && api.Requested == 0,
            "no OS request until disclosed rationale accepted");
        active = false;
        Require(await location.AcquireAsync(true, CancellationToken.None) is null && api.Requested == 0,
            "background cannot request consent");
        active = true;
        api.Allowed = false;
        Require(await location.AcquireAsync(true, CancellationToken.None) is null && api.Requested == 1 && api.Reads == 0,
            "denial never reads device location");
        api.Allowed = true;
        var sample = await location.AcquireAsync(true, CancellationToken.None);
        Require(sample is { Fix.Latitude: 37.28, Fix.Longitude: 49.58, Fix.AccuracyMeters: 1_500, SameFixArea: null },
            "only normalized local grid and accuracy survive; no guessed area");
        Require(WindowsThemeLocation.ResolveRegionalTheme(sample?.Fix).SceneId == "rasht",
            "quantized synthetic context still reaches authored fallback rules");

        api.OnRead = () => active = false;
        Require(await location.AcquireAsync(true, CancellationToken.None) is null, "late result after foreground lost");
        api.OnRead = null;
        active = true;
        var reads = api.Reads;
        api.OnRequest = () => active = false;
        Require(await location.AcquireAsync(true, CancellationToken.None) is null && api.Reads == reads,
            "app deactivated during consent");
        api.OnRequest = null;
        active = true;

        foreach (var observation in new ThemePlatformFix?[]
        {
            null, new(37.28, 49.59, 1500, now.AddMinutes(-2)), new(37.28, 49.59, 1500, now.AddSeconds(6)),
            new(-91, 49.59, 1500, now), new(37.28, double.NaN, 1500, now),
            new(37.28, 49.59, 0, now), new(37.28, 49.59, 50_001, now)
        })
        {
            api.Observation = observation;
            Require(await location.AcquireAsync(true, CancellationToken.None) is null, "unusable fix falls back");
        }

        api.OnRequest = () => throw new PlatformNotSupportedException();
        Require(await location.AcquireAsync(true, CancellationToken.None) is null, "unsupported platform falls back");
        api.OnRequest = null;
        api.Allowed = false;
        Require(await location.AcquireAsync(true, CancellationToken.None) is null, "permission revoked; no previous fix retained");
        using var cancellation = new CancellationTokenSource();
        cancellation.Cancel();
        var before = api.Requested;
        Require(await location.AcquireAsync(true, cancellation.Token) is null && api.Requested == before,
            "pre-cancelled call never touches Windows");

        api.Allowed = true;
        api.Observation = new ThemePlatformFix(37.2794, 49.5832, 1500, now);
        api.Pending = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var first = location.AcquireAsync(true, CancellationToken.None);
        before = api.Requested;
        Require(await location.AcquireAsync(true, CancellationToken.None) is null && api.Requested == before,
            "a concurrent call cannot create a second OS request");
        api.Pending.SetResult();
        Require(await first is not null, "first operation may finish after rejecting concurrent call");
        Require(WindowsThemeForegroundLocation.RationaleFa.Contains("فقط", StringComparison.Ordinal) &&
            WindowsThemeForegroundLocation.RationaleFa.Contains("ارسال نمی‌شود", StringComparison.Ordinal),
            "rationale describes foreground and no transfer");
        Console.WriteLine("Nora Dynamic Themes: injected Windows location consent and fallback scenarios passed.");
    }

    private sealed class FakeApi : IThemeForegroundLocationBackend
    {
        internal bool Allowed = true;
        internal ThemePlatformFix? Observation;
        internal Action? OnRequest, OnRead;
        internal TaskCompletionSource? Pending;
        internal int Requested, Reads;

        public async Task<bool> RequestAccessAsync(CancellationToken cancellation)
        {
            Requested++;
            OnRequest?.Invoke();
            if (Pending is not null) await Pending.Task.WaitAsync(cancellation);
            return Allowed;
        }

        public Task<ThemePlatformFix?> ReadOnceAsync(CancellationToken cancellation)
        {
            Reads++;
            OnRead?.Invoke();
            return Task.FromResult(Observation);
        }
    }

    private static void Require(bool condition, string scenario)
    {
        if (!condition) throw new InvalidOperationException("Windows theme location gate: " + scenario);
    }
}
