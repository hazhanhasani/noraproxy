using NoraProxy.Windows.Core;

internal static class WindowsRouteSwitchTests
{
    internal static async Task RunAsync()
    {
        var meter = new WindowsTunnelRate();
        if (meter.Add(new WindowsTunnelRate.Sample("a", 0, 0, 0)) != null ||
            meter.Add(new WindowsTunnelRate.Sample("a", 200, 400, 2000)) != new WindowsTunnelRate.Rate(100, 200) ||
            meter.Add(new WindowsTunnelRate.Sample("a", 1, 0, 3000)) != null ||
            meter.Add(new WindowsTunnelRate.Sample("b", 200, 400, 4000)) != null || meter.History.Count != 0)
            throw new Exception("Traffic counters used an invalid interval or another interface");
        for (int i = 1; i <= 50; i++) meter.Add(new WindowsTunnelRate.Sample("b", 200 + i, 400 + i, 4000 + i * 1000));
        if (meter.History.Count != 40) throw new Exception("Unbounded rate history");
        var source = Guid.NewGuid();
        SubscriptionEntry Location(string host) => SubscriptionImport.Parse(
            $"vless://11111111-1111-4111-8111-111111111111@{host}.invalid:443?security=tls").Single()
            with { SourceSubscriptionId = source };
        var first = Location("one");
        var second = Location("two");
        var other = Location("other") with { SourceSubscriptionId = Guid.NewGuid() };
        var disabled = Location("disabled") with { Kind = "ssh" };

        foreach (bool accept in new[] { false, true })
        {
            using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(4));
            var engine = new Engine(accept);
            bool? applied = null;
            using var routes = new WindowsRouteSwitch(next => next == second, (_, accepted) => applied = accepted);
            if (routes.Request(disabled) || !routes.Request(second) || routes.Request(other))
                throw new Exception("Invalid or concurrent switch accepted");
            var states = new List<string>();
            try
            {
                await WindowsTunnel.RunEngineAsync(first, (title, _) => {
                    states.Add(title);
                    if (title == "VPN متصل" && states.Count > 2) timeout.Cancel();
                }, timeout.Token, _ => engine, routes: routes);
                throw new Exception("Expected stop after second verification");
            }
            catch (OperationCanceledException) when (timeout.IsCancellationRequested) { }
            if (!states.SequenceEqual(new[] { "در حال اتصال", "VPN متصل", "بررسی مسیر", "VPN متصل" }) ||
                applied != accept || engine.Starts != 1 || engine.Checks != 2 || engine.Trials != 1 || engine.Stops != 1)
                throw new Exception("Expected one engine, one trial and fresh evidence after each decision");
        }

        var third = Location("three");
        var fourth = Location("four");
        var fifth = Location("five");
        using var auto = new WindowsRouteSwitch(_ => true, (_, _) => { },
            _ => [first, other, disabled, second, third, fourth, fifth]);
        var token = CancellationToken.None;
        if (await auto.NextAsync(first, 0, 1, token) != null ||
            await auto.NextAsync(first with { SourceSubscriptionId = null }, 0, 2, token) != null ||
            await auto.NextAsync(first, 0, 2, token) != second)
            throw new Exception("Recovery did not honor the active group or evidence threshold");
        for (int attempt = 0; attempt < 2; attempt++)
            if (await auto.NextAsync(first, 0, 3, token) is not { } next || next == second)
                throw new Exception("Missing alternative or repeated candidate");
        if (await auto.NextAsync(first, 0, 4, token) != null) throw new Exception("Recovery was not bounded");

        using var stop = new CancellationTokenSource();
        var late = new Engine(true) { DuringSwitch = () => stop.Cancel() };
        using var canceled = new WindowsRouteSwitch(_ => true, (_, _) => throw new Exception("Late commit after cancellation"));
        try
        {
            await canceled.TryAsync(late, second, stop.Token);
            throw new Exception("Lost cancellation");
        }
        catch (OperationCanceledException) when (stop.IsCancellationRequested) { }
        Console.WriteLine("Live route acceptance, rejection, evidence, group limits and cancellation verified.");
    }

    private sealed class Engine(bool accept) : IVpnEngine, ILiveXray
    {
        internal int Starts, Trials, Checks, Stops;
        internal Action? DuringSwitch { get; init; }
        public Task StartAsync(CancellationToken token) { Starts++; return Task.CompletedTask; }
        public Task<string?> ObserveAsync(CancellationToken token) { Checks++; return Task.FromResult<string?>("verified"); }
        public Task<bool> TrySwitchAsync(SubscriptionEntry next, CancellationToken token)
        {
            Trials++;
            DuringSwitch?.Invoke();
            return Task.FromResult(accept);
        }
        public ValueTask DisposeAsync() { Stops++; return ValueTask.CompletedTask; }
    }
}
