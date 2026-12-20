using System.IO.Pipes;
using System.Reflection;
using System.Security.Principal;
using NoraProxy.Windows.Core;

bool checkRuntime = args is ["--check-installed-runtime"];
var pipeName = args.Length == 2 ? args[0] : "";
uint parentPid = 0;
if (!checkRuntime && (args.Length != 2 || !WindowsXrayBrokerProtocol.AllowedPipeName(pipeName) ||
    !uint.TryParse(args[1], out parentPid) || parentPid == 0))
    return 2;
try
{
    using var identity = WindowsIdentity.GetCurrent();
    if (!new WindowsPrincipal(identity).IsInRole(WindowsBuiltInRole.Administrator) ||
        !StringComparer.OrdinalIgnoreCase.Equals(Environment.ProcessPath, WindowsXrayBrokerProtocol.CheckedBrokerPath()))
        return 3;

    string runtime = WindowsXrayBrokerProtocol.CheckProtectedPath(WindowsXrayBrokerProtocol.RuntimeDirectory, true);
    string helper = WindowsXrayBrokerProtocol.CheckProtectedPath(Path.Combine(runtime, "nora-xray-helper.exe"), false);
    string driver = WindowsXrayBrokerProtocol.CheckProtectedPath(Path.Combine(runtime, "wintun.dll"), false);
    string? digest = Assembly.GetExecutingAssembly().GetCustomAttributes<AssemblyMetadataAttribute>()
        .Single(x => x.Key == "NoraXrayHelperSha256").Value;
    if (digest is null || !WindowsXrayRuntime.Matches(helper, digest) ||
        !WindowsXrayRuntime.Matches(driver, WindowsXrayRuntime.DriverSha256)) return 4;
    // Dry readiness check opens no pipe, starts no engine, and never changes network settings.
    if (checkRuntime) return 0;

    using var pipe = new NamedPipeClientStream(".", pipeName, PipeDirection.InOut, PipeOptions.Asynchronous,
        TokenImpersonationLevel.Identification);
    using var startup = new CancellationTokenSource(TimeSpan.FromSeconds(22));
    await pipe.ConnectAsync(startup.Token);
    WindowsXrayBrokerProtocol.AuthenticatePeer(pipe, parentPid, server: false);
    WindowsXrayBrokerProtocol.AuthenticatePipeOwner(pipe);

    // No caller-supplied JSON, executable path, ports for management endpoints, or arbitrary command.
    string share = await WindowsXrayBrokerProtocol.ReadShareAsync(pipe, startup.Token);
    string config = WindowsXrayProfile.BrokerConfig(share);
    await using var engine = await WindowsXraySession.StartAsync(runtime, digest, config, startup.Token);
    await pipe.WriteAsync("BROKER_STARTED\n"u8.ToArray(), startup.Token);
    await pipe.FlushAsync(startup.Token);

    // Parent death closes the pipe, which disposes the owned engine; never reconnect on its own.
    var request = new byte[1];
    while (true)
    {
        int count = await pipe.ReadAsync(request);
        if (count == 0) return 0;
        if (request[0] == WindowsXrayBrokerProtocol.Stop) break;
        if (request[0] != WindowsXrayBrokerProtocol.Switch || !WindowsXrayProfile.SupportsSwitch(share)) return 5;
        using var deadline = new CancellationTokenSource(TimeSpan.FromSeconds(12));
        string candidate = await WindowsXrayBrokerProtocol.ReadShareAsync(pipe, deadline.Token);
        // BuildTun accepts only supported share links, including when policy is enabled.
        // The helper installs just the outbound, preserving the original policy.
        var validated = WindowsXrayProfile.BuildTun(candidate);
        bool changed = await engine.TrySwitchAsync(validated, deadline.Token);
        await pipe.WriteAsync(new[] { changed ? WindowsXrayBrokerProtocol.Switched : WindowsXrayBrokerProtocol.Kept }, deadline.Token);
    }
    await engine.DisposeAsync();
    using var reply = new CancellationTokenSource(TimeSpan.FromSeconds(3));
    await pipe.WriteAsync("BROKER_STOPPED\n"u8.ToArray(), reply.Token);
    return 0;
}
catch (Exception)
{
    // Do not disclose private endpoint URIs or credentials through process output.
    return 1;
}
