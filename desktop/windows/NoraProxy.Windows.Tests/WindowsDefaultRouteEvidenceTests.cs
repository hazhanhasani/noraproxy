using NoraProxy.Windows.Core;
using System.Runtime.InteropServices;

internal static class WindowsDefaultRouteEvidenceTests
{
    internal static void Run()
    {
        var ipv4 = new WindowsDefaultRouteEvidence.DefaultRoute(2, 1, "192.0.2.1", 10, 3);
        var ipv6 = new WindowsDefaultRouteEvidence.DefaultRoute(23, 1, "2001:db8::1", 10, 3);
        var owned = ipv4 with { Luid = 2 };
        var first = new WindowsDefaultRouteEvidence.DnsOrder("one", "192.0.2.53,2001:db8::53");
        var second = new WindowsDefaultRouteEvidence.DnsOrder("two", "");
        var before = new WindowsDefaultRouteEvidence.Snapshot([ipv4, ipv6], [first, second]);

        Require(WindowsDefaultRouteEvidence.Restored(before, new([ipv6, ipv4], [second, first]), false),
            "identical state with different enumeration order");
        Require(!WindowsDefaultRouteEvidence.Restored(before, before, true), "owned adapter still active");
        Require(!WindowsDefaultRouteEvidence.Restored(before, new([ipv4, ipv6, owned], [first, second]), false),
            "extra default route still present");
        Require(!WindowsDefaultRouteEvidence.Restored(before, new([ipv4, ipv4], [first, second]), false),
            "missing IPv6 or duplicate default route");
        Require(!WindowsDefaultRouteEvidence.Restored(before,
            new([ipv4, ipv6], [first with { OrderedResolvers = "2001:db8::53,192.0.2.53" }, second]), false),
            "DNS server selection order changed");
        Require(!WindowsDefaultRouteEvidence.Restored(before, new([ipv4, ipv6], [first]), false),
            "network handover makes restoration unconfirmed rather than falsely successful");

        if (OperatingSystem.IsWindows() && RuntimeInformation.ProcessArchitecture == Architecture.X64)
        {
            Require(WindowsDefaultRouteEvidence.NativeLayoutIsSupported, "Windows x64 route structure layout");
            var snapshot = WindowsDefaultRouteEvidence.Capture("NoraProxy");
            if (Environment.GetEnvironmentVariable("RUNNER_ENVIRONMENT") == "github-hosted")
                Require(snapshot.Routes.Any(route => route.Family == 2), "hosted Windows has a real IPv4 default route");
        }
        Console.WriteLine("Windows read-only default-route and resolver snapshot evidence passed.");
    }

    private static void Require(bool success, string scenario)
    {
        if (!success) throw new Exception($"Windows network restoration fixture: {scenario}.");
    }
}
