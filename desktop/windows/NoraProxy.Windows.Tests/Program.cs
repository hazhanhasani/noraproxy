using NoraProxy.Windows.Core;
using System.Text;

if (args is ["--dynamic-theme"])
{
    WindowsDynamicThemeTests.Run();
    WindowsThemeSkyTests.Run();
    WindowsThemeLocationTests.Run();
    await WindowsThemeForegroundLocationTests.RunAsync();
    WindowsThemeManifestTests.Run();
    return;
}
if (args is ["--sing-box-schema-fixture"])
{
    Console.Write(WindowsSingBoxHysteria2CheckTests.SyntheticConfig());
    return;
}
if (args is ["--xray-owner-smoke", string testDirectory])
{
    await WindowsXraySessionTests.SmokeAsync(testDirectory);
    return;
}
if (args is ["--wireguard-loopback"])
{
    await WindowsWireGuardLoopback.RunAsync();
    return;
}
if (args is ["--openvpn-loopback", string binary])
{
    await WindowsOpenVpnLoopback.RunAsync(binary);
    return;
}
if (args is ["--public-upgrade-state", string mode])
{
    if (!OperatingSystem.IsWindows() ||
        Environment.GetEnvironmentVariable("GITHUB_ACTIONS") != "true" ||
        Environment.GetEnvironmentVariable("RUNNER_ENVIRONMENT") != "github-hosted")
        throw new InvalidOperationException("Use only on a disposable GitHub-hosted Windows runner.");
    var root = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "NoraProxy");
    var storePath = Path.Combine(root, "profiles.dpapi");
    var theme = Path.Combine(root, "appearance.txt");
    var store = new UserSecretStore(storePath);
    // Reserved local values only; no real user URLs, profiles or connections.
    var expected = SubscriptionImport.Parse("https://subscription.invalid/windows-upgrade-fixture\nvless://43f8f6e8-e4fd-4c7a-9c19-180096309877@127.0.0.1:443?security=tls&type=tcp#UpgradeFixture");
    if (expected.Count != 2 || !expected.Any(x => x.Kind == "subscription") || !expected.Any(x => x.Kind == "vless"))
        throw new InvalidOperationException("Upgrade fixture input is no longer accepted.");
    if (mode == "seed")
    {
        if (File.Exists(storePath) || File.Exists(theme))
            throw new InvalidOperationException("The update fixture requires a clean profile store.");
        store.Save(expected);
        File.WriteAllText(theme, "dark");
    }
    else if (mode == "verify")
    {
        var actual = store.Load();
        if (actual.Count != expected.Count || !actual.Select(x => (x.Kind, x.Value))
                .SequenceEqual(expected.Select(x => (x.Kind, x.Value))) || File.ReadAllText(theme) != "dark")
            throw new InvalidOperationException("Saved profile, subscription or appearance was not preserved.");
    }
    else throw new ArgumentException("Expected seed or verify.");
    return;
}
WindowsXrayProfileTests.Run();
WindowsXrayCompatibilityTests.Run();
WindowsSingBoxHysteria2CheckTests.Run();
WindowsXrayVerificationTests.Run();
bool portable = args is ["--portable-core"];
if (!portable) await WindowsXraySessionTests.RunAsync();

if (!portable) await RemoteSubscriptionTests.RunAsync();
ProxyOwnershipTests.Run();
await WindowsTunnelCoordinatorTests.RunAsync();
await WindowsQuickConnectTests.RunAsync();
await WindowsRouteSwitchTests.RunAsync();
WindowsDefaultRouteEvidenceTests.Run();
WindowPlacementPolicyTests.Run();
WindowsLaunchPreferencesTests.Run();
WindowsSettingsSearchTests.Run();
WindowsDynamicThemeTests.Run();
WindowsThemeSkyTests.Run();
WindowsThemeLocationTests.Run();
await WindowsThemeForegroundLocationTests.RunAsync();
WindowsThemeManifestTests.Run();

static void Assert(bool value, string message)
{
    if (!value) throw new Exception(message);
}

static void Reject(string input)
{
    try { SubscriptionImport.Parse(input); }
    catch (ArgumentException) { return; }
    throw new Exception("Invalid import was accepted");
}

var cacheFixture = Path.GetTempFileName();
try
{
    var original = Encoding.UTF8.GetBytes("fixture: not an executable");
    var expected = Convert.ToHexString(System.Security.Cryptography.SHA256.HashData(original));
    File.WriteAllBytes(cacheFixture, original);
    Assert(await WindowsUpdateService.HasVerifiedCacheAsync(cacheFixture, expected, CancellationToken.None),
        "Matching installer cache should be reused");
    File.WriteAllText(cacheFixture, "modified");
    Assert(!await WindowsUpdateService.HasVerifiedCacheAsync(cacheFixture, expected, CancellationToken.None),
        "Modified installer cache must be rejected");
    File.Delete(cacheFixture);
    Assert(!await WindowsUpdateService.HasVerifiedCacheAsync(cacheFixture, expected, CancellationToken.None),
        "Missing installer cache must trigger download");
}
finally { File.Delete(cacheFixture); }

Assert(LocationCountry.Identify("FR") is { Code: "FR", Name: "فرانسه" }, "France ISO token");
Assert(LocationCountry.Identify("Relay 🇫🇷 #2")?.Code == "FR", "Country flag metadata");
Assert(LocationCountry.Identify("JP")?.Code == "JP" &&
    LocationCountry.Identify("🇧🇷 São Paulo")?.Code == "BR" &&
    LocationCountry.Identify("ZA")?.Code == "ZA" && LocationCountry.Identify("NZ")?.Code == "NZ",
    "Country coverage should not be limited to France or Europe.");
Assert(LocationCountry.Identify("Germany")?.Code == "DE" &&
    LocationCountry.Identify("ژاپن")?.Code == "JP", "A complete country name can be explicit metadata.");
Assert(LocationCountry.Identify("server-france-01") is null, "Do not guess from a substring");
Assert(LocationCountry.Identify("router in failover") is null, "Do not guess from ordinary words");
Assert(LocationCountry.Identify("FR / DE") is null, "Do not guess from competing countries");
Assert(LocationCountry.Identify("https://example.FR") is null, "Do not infer country from an endpoint");
Assert(LocationCountry.Identify("") is null, "No metadata remains unknown");

var parsed = SubscriptionImport.Parse(
    "https://service.example/path?access_token=PRIVATE\n" +
    "vless://uuid@edge.example:443?security=tls#Germany\n" +
    "trojan://password@edge.example:443#Netherlands\n" +
    "https://service.example/path?access_token=PRIVATE");
Assert(parsed.Count == 3, "Duplicate removal and mixed import");
Assert(parsed[0].Kind == "subscription", "HTTPS subscription classification");
Assert(parsed[1].Kind == "vless" && parsed[2].Kind == "trojan", "Share link classification");
Assert(!parsed[0].DisplayName.Contains("PRIVATE"), "Secret leaked in display name");
Reject("http://insecure.example/sub");
Reject("file:///C:/secret");
Reject("https://localhost/private");
Reject("https://user:pass@service.example/file");
Reject("bad input");
Reject(new string('a', 65_537));
var protocol = SubscriptionImport.Parse("vless://11111111-1111-4111-8111-111111111111@example.invalid:443?security=tls&type=ws&path=%2F").Single();
Assert(protocol.CanUseXray && protocol.CanTunnel, "Compatible Windows profiles must be selectable");
Assert(!(protocol with { Value = protocol.Value + "&allowInsecure=1" }).CanTunnel, "Edited profile must be revalidated");
Assert(!WindowsXrayTunnel.OwnedRoutes(10,11,20,20) && !WindowsXrayTunnel.OwnedRoutes(10,10,null,null), "Partial TUN ownership");
Assert(WindowsXrayTunnel.OwnedRoutes(10,10,20,20), "Dual-stack TUN evidence");
Assert(!WindowsXrayTunnel.ValidAnswer("{}"u8.ToArray()), "HTTP success without DNS response");
Assert(!WindowsXrayTunnel.ValidAnswer("""{"Status":3,"Answer":[]}"""u8.ToArray()), "NXDOMAIN is not connection evidence");
Assert(WindowsXrayTunnel.ValidAnswer("""{"Status":0,"Answer":[{"name":"example.com.","type":1,"data":"192.0.2.1"}]}"""u8.ToArray()), "Confirmed DNS response");
WindowsLocalDiagnosticsTests.Run();
var batch = new WindowsReportBatch();
batch.Record("invalid_configuration");
Assert(batch.Count == 0, "Default report collection must be off");
batch.SetConsent(true);
batch.Record("invalid_configuration");
batch.Record("PRIVATE");
var reportJson = batch.Prepare(new Version(0,2,1));
Assert(batch.Count == 1 && !reportJson.Contains("PRIVATE") && reportJson.Contains("windows"), "Allowlisted reports");
batch.Record("native_start_failed");
Assert(batch.Prepare(new Version(0,2,1)) == reportJson, "Retries must reuse the pending receipt");
batch.Acknowledge();
Assert(batch.Count == 1, "New errors must survive acknowledgement");
for(int i=0;i<30;i++) batch.Record("native_start_failed");
Assert(batch.Count == 8, "Event counts must be capped");
batch.SetConsent(false);
Assert(batch.Count == 0, "Withdrawal must clear queued reports");

// Disposable values only. Test failures must not print configuration snippets.
static string MakeKey() => Convert.ToBase64String(System.Security.Cryptography.RandomNumberGenerator.GetBytes(32));
var wg = $"[Interface]\nAddress=10.10.0.2/32,fd00::2/128\nPrivateKey={MakeKey()}\nDNS=10.10.0.1\nMTU=1400\n" +
    $"[Peer]\nPublicKey={MakeKey()}\nEndpoint=example.org:51820\nAllowedIPs=0.0.0.0/0\nPersistentKeepalive=20\n" +
    $"[Peer]\nPublicKey={MakeKey()}\nEndpoint=[2001:db8::1]:51820\nAllowedIPs=::/0";
var native = SubscriptionImport.Parse(wg).Single();
var singlePeer = wg[..wg.LastIndexOf("[Peer]", StringComparison.Ordinal)].Trim();
var embeddedConfig = System.Text.Json.Nodes.JsonNode.Parse(WindowsXrayProfile.BrokerConfig(
    WindowsXrayProfile.WireRequest(singlePeer, true)))!;
var embeddedOutbound = embeddedConfig["outbounds"]![0]!;
Assert((string?)embeddedOutbound["protocol"] == "wireguard" &&
    (int?)embeddedOutbound["settings"]!["peers"]![0]!["keepAlive"] == 20 &&
    (string?)embeddedConfig["inbounds"]![0]!["settings"]!["autoSystemWfpBlockLeak"]![0] == "all",
    "Embedded WireGuard profile mismatch");
foreach (string incompatible in new[] { wg, singlePeer.Replace("0.0.0.0/0", "10.0.0.0/8"), singlePeer + "\nPostUp=invalid" })
{
    try { WindowsXrayProfile.WireRequest(incompatible, false); throw new Exception("Invalid embedded WireGuard input accepted"); }
    catch (ArgumentException) { }
}
Assert(WindowsWireGuard.Confirmed("a\t999\r\nb\t820\r\n", 2, 1000), "Last valid peer handshake was rejected");
foreach (string evidence in new[] {"", "a\t999", "a\t999\nb\t0", "a\t999\nb\t819", "a\t999\na\t999",
    "a\t999\nb\t1001", "a\t999\nb\tunknown"})
    Assert(!WindowsWireGuard.Confirmed(evidence, 2, 1000), "Incomplete or stale peer handshakes were accepted");
Assert(native.CanTunnel && native.Kind == "wireguard" && native.Value == wg && !native.ToString().Contains("PrivateKey"),
    "Windows WireGuard multi-peer roundtrip or redaction failed");
Reject(wg + "\nPostUp=untrusted");
Reject(wg.Replace("1400", "99999"));
Reject(wg.Replace("::/0", "::/129"));
Reject(wg.Replace("10.10.0.1", "invalid address"));
Reject(wg.Replace("PublicKey", "Unsupported"));
var ssh = $"ssh://u:PRIVATE@example.org:2222?hostkey=SHA256:{MakeKey().TrimEnd('=')}&local=8080:example.org:443";
var sshEntry = SubscriptionImport.Parse(ssh).Single();
Assert(sshEntry.CanTunnel && sshEntry.Kind == "ssh" && !sshEntry.ToString().Contains("PRIVATE"), "SSH redaction");
Assert(NativeProfile.ParseSsh(ssh + "&dns=192.0.2.53").Dns == "192.0.2.53", "SSH DNS option");
Reject(ssh + "&dns=example.org");
Reject(ssh.Split('?')[0]);
Reject(ssh.Replace("2222", "99999"));
Reject(ssh + "&remote=2222:external.example:22");
Reject(ssh + "&command=invalid");
using var rsa = System.Security.Cryptography.RSA.Create(2048);
var request = new System.Security.Cryptography.X509Certificates.CertificateRequest(
    "CN=fixture", rsa, System.Security.Cryptography.HashAlgorithmName.SHA256,
    System.Security.Cryptography.RSASignaturePadding.Pkcs1);
using var ca = request.CreateSelfSigned(DateTimeOffset.UtcNow.AddMinutes(-1), DateTimeOffset.UtcNow.AddDays(1));
var inline = "client\ndev tun\nremote example.org 1194 udp\nremote-cert-tls server\n" +
    "<auth-user-pass>\nu\nPRIVATE\n</auth-user-pass>\n<ca>\n" + ca.ExportCertificatePem() + "\n</ca>";
var open = SubscriptionImport.Parse(inline).Single();
Assert(!open.CanTunnel && open.IsArchived, "Archived profiles must stay offline");
Assert((open with { Kind = "openvpn-link" }).IsArchived, "Dormant subscription links must stay hidden");
var command = WindowsOpenVpn.Command("openvpn.exe", "test-event");
Assert(command.ArgumentList.Take(2).SequenceEqual(["--config", "stdin"]) &&
    !command.ArgumentList.Contains("--log") && command.RedirectStandardInput && command.RedirectStandardOutput &&
    command.RedirectStandardError && !command.UseShellExecute, "OpenVPN must consume anonymous pipes");
await using (var state = new WindowsOpenVpn(inline))
{
    state.ObserveLine("PUSH: Received control message: Initialization Sequence Completed");
    state.ObserveLine("Initialization Sequence Completed With Errors");
    Assert(!state.IsInitialized, "Untrusted server text or incomplete route setup claimed a connection");
    state.ObserveLine("Initialization Sequence Completed");
    Assert(state.IsInitialized, "OpenVPN success was lost");
    state.ObserveLine("SIGUSR1[soft,ping-restart] received, process restarting");
    Assert(!state.IsInitialized, "OpenVPN stale connection after restart");
    state.ObserveLine("Initialization Sequence Completed");
    state.ObserveLine("Initialization Sequence Completed With Errors");
    Assert(!state.IsInitialized, "OpenVPN kept old evidence after a partial restart");
    state.ObserveLine("Initialization Sequence Completed");
    state.ObserveLine("AUTH_FAILED");
    Assert(!state.IsInitialized, "OpenVPN stale connection after authentication failure");
}
Assert(SubscriptionImport.Parse(inline.Replace("1194 udp", "443 tcp-client")).Single().Kind == "openvpn", "OpenVPN TCP");
Reject(inline + "\nup bad");
Reject(inline + "\nmanagement localhost 55");
Reject(inline + "\nkey other.pem");
Reject(inline + "\nscript-security 2");
Reject(inline + "\nroute-ipv6 fd00::/8 invalid");
Reject(inline + "\nroute 10.1.0.0 255.255.0.0 invalid");
Reject(inline + "\n<tls-auth>\ninvalid\n</tls-auth>");
Reject(inline.Replace("remote-cert-tls server", ""));
Assert(!parsed[0].CanTunnel && !parsed[1].CanTunnel, "Invalid Xray fixtures must stay offline");

if (Environment.GetEnvironmentVariable("NORA_LOOPBACK_SSH") is string uri)
{
    Assert(new Uri(uri).Host == "127.0.0.1", "Integration tests may only use loopback");
    using var timeout = new CancellationTokenSource(15000);
    await using (var engine = new WindowsSsh(uri))
    {
        await engine.StartAsync(timeout.Token);
        Assert(await engine.ObserveAsync(timeout.Token) != null, "SSH server was not ready");
        using var tcp = new System.Net.Sockets.TcpClient();
        await tcp.ConnectAsync("127.0.0.1", engine.ProxyPort, timeout.Token);
        using var stream = tcp.GetStream();
        stream.ReadTimeout = 5000;
        stream.Write([5,1,0]);
        Assert(stream.ReadByte() == 5 && stream.ReadByte() == 0, "SOCKS negotiation");
        stream.Write([5,1,0,1,127,0,0,1,30,1]);
        var result = new byte[10];
        stream.ReadExactly(result);
        Assert(result[1] == 0, "SOCKS forwarding");
        stream.Write("hello"u8);
        stream.ReadExactly(result.AsSpan(0,5));
        Assert("hello"u8.SequenceEqual(result.AsSpan(0,5)), "SOCKS echo");
    }
    var changed = uri.Split("hostkey=")[0] + "hostkey=SHA256:" + MakeKey();
    await using var wrong = new WindowsSsh(changed);
    bool mismatch = false;
    try { await wrong.StartAsync(timeout.Token); }
    catch (TunnelError error) when (error.Message.Contains("اثر انگشت")) { mismatch = true; }
    Assert(mismatch, "Wrong SSH fingerprint was accepted");
}

if (portable) { Console.WriteLine("Portable Windows engine and profile tests passed."); return; }
var folder = Path.Combine(Path.GetTempPath(), "noraproxy-test-" + Guid.NewGuid().ToString("N"));
try
{
    var path = Path.Combine(folder, "profiles.dpapi");
    var store = new UserSecretStore(path);
    Assert(store.Load().Count == 0, "New local encrypted store must be empty");
    store.Save(parsed.Select((e, i) => i == 0 ? e with { Usage = new SubscriptionUsage(1, 2, 3, 0) } : e)
        .Concat([native, sshEntry, open]));
    var ciphertext = File.ReadAllBytes(path);
    Assert(!Encoding.UTF8.GetString(ciphertext).Contains("PRIVATE"), "Subscription token exposed in disk bytes");
    var restored = store.Load();
    Assert(restored.Count == 6 && restored[0].Value.Contains("PRIVATE") && restored[3].Value == wg && restored[4].Value == ssh, "DPAPI roundtrip failed");
    Assert(restored[0].Usage?.Percent == 100 && restored[1].Usage == null, "Per-subscription metadata did not survive DPAPI");
    ciphertext[^1] ^= 0x7f;
    File.WriteAllBytes(path, ciphertext);
    var tamperRejected = false;
    try { store.Load(); } catch (Exception) { tamperRejected = true; }
    Assert(tamperRejected, "Tampered profile was not rejected");
}
finally
{
    if (Directory.Exists(folder)) Directory.Delete(folder, recursive: true);
}
// Installer updates must come only from the Windows preview release namespace.
// Android releases and unexpected third-party download URLs are ignored.
string Fixture(string tag, bool withInstaller = true, bool withHash = true, bool tampered = false, bool unsignedPair = false)
{
    var file = $"NoraProxy-Setup-{tag.Replace("windows-preview-v", "")}-win-x64.exe";
    var origin = $"https://github.com/hazhanhasani/noraproxy/releases/download/{tag}/";
    var assets = new List<object>();
    if (withInstaller)
        assets.Add(new { name = file, browser_download_url =
            (tampered ? "https://untrusted.example/installer.exe" : origin + file) });
    if (withHash)
        assets.Add(new { name = file + ".sha256", browser_download_url = origin + file + ".sha256" });
    if (unsignedPair)
    {
        var bundleFile = file.Replace("NoraProxy-Setup-", "NoraProxy-Xray-Setup-");
        assets.Add(new { name = bundleFile, browser_download_url = origin + bundleFile });
        assets.Add(new { name = bundleFile + ".sha256", browser_download_url = origin + bundleFile + ".sha256" });
    }
    return System.Text.Json.JsonSerializer.Serialize(new[]
    {
        new { name = unsignedPair ? "NoraProxy Windows • Unsigned Preview (x64)" : "Windows",
            tag_name = tag, draft = false, prerelease = true, assets }
    });
}
WindowsReleaseCatalogTests.Run();
var installed = WindowsUpdateService.CurrentVersion;
var assemblyVersion = typeof(WindowsUpdateService).Assembly.GetName().Version!;
Assert(installed == new Version(assemblyVersion.Major, assemblyVersion.Minor, assemblyVersion.Build),
    "Windows updater and application version must match.");
const string windowsUiRelease = "windows-preview-v0.1.6";
Assert(WindowsUpdateService.FindLatest(Fixture(windowsUiRelease), new Version(0, 1, 5))?.Version
    == new Version(0, 1, 6), "Existing Windows 0.1.5 installs must find the UI update.");
Assert(WindowsUpdateService.FindLatest(Fixture("windows-preview-v0.1.9"), new Version(0, 1, 8))?.Version
    == new Version(0, 1, 9), "Existing Windows 0.1.8 installs must find the window fix.");
Assert(WindowsUpdateService.FindLatest(Fixture($"windows-preview-v{installed}"), installed) is null,
    "Never offer a reinstall of the current app version.");
Assert(WindowsUpdateService.FindLatest(Fixture("windows-preview-v0.2.0"), new Version(0, 1, 9))?.Version
    == new Version(0, 2, 0), "Existing Windows 0.1.9 installs must find release 0.2.0.");
Assert(WindowsUpdateService.FindLatest(Fixture("windows-preview-v0.2.1"), new Version(0, 2, 0))?.Version
    == new Version(0, 2, 1), "Existing Windows 0.2.0 installs must find the subscription fix.");
var nextVersion = new Version(installed.Major, installed.Minor, installed.Build + 1);
var nextTag = $"windows-preview-v{nextVersion}";
Assert(WindowsUpdateService.FindLatest(Fixture(nextTag), installed)?.Version == nextVersion,
    "Discover a newer Windows-only release.");
Assert(WindowsUpdateService.FindLatest(Fixture("windows-preview-v0.1.1"), installed) is null,
    "Never downgrade.");
Assert(WindowsUpdateService.FindLatest(Fixture("v1.0.0"), installed) is null,
    "Never install an Android APK as a Windows update.");
Assert(WindowsUpdateService.FindLatest(Fixture(nextTag, tampered: true), installed) is null,
    "Reject a release asset that points away from the official GitHub repository.");
Assert(WindowsUpdateService.FindLatest(Fixture(nextTag, withHash: false), installed) is null,
    "Reject a release without an integrity manifest.");
var combinedJson = Fixture(nextTag).Replace("NoraProxy-Setup-", "NoraProxy-Xray-Setup-");
var combined = WindowsUpdateService.FindLatest(combinedJson, installed, combined: true);
Assert(combined?.Version == nextVersion && !WindowsUpdateService.IsOfficialDownload(combined),
    "Combined package must be discoverable but never eligible for in-place per-user execution.");
Assert(WindowsUpdateService.FindLatest(combinedJson, installed) == null &&
    WindowsUpdateService.FindLatest(Fixture(nextTag), installed, combined: true) == null &&
    WindowsUpdateService.FindLatest(Fixture(nextTag, withHash: false).Replace("NoraProxy-Setup-", "NoraProxy-Xray-Setup-"),
        installed, combined: true) == null, "Combined channel isolation or integrity failed.");
// A legacy install must see a combined-only release, but may never execute it in place.
var oldDesktop = new Version(0, 2, 1);
var firstBundle = Fixture("windows-preview-v0.2.3").Replace("NoraProxy-Setup-", "NoraProxy-Xray-Setup-");
var migration = WindowsUpdateService.SelectUpdate(firstBundle, oldDesktop, combined: false);
Assert(migration is { ReleasePageOnly: true, IsBundle: true } && migration.Version == new Version(0, 2, 3)
    && !WindowsUpdateService.IsOfficialDownload(migration), "Offer manual migration from 0.2.1 to 0.2.3.");
string Together(string a, string b) => a[..^1] + "," + b[1..];
var dualPreview = Fixture(nextTag, unsignedPair: true);
var manual = WindowsUpdateService.SelectUpdate(dualPreview, installed, combined: false);
Assert(manual is { IsBundle: false, ReleasePageOnly: true } && !WindowsUpdateService.IsOfficialDownload(manual),
    "Preview desktop installer is visible but cannot be auto-executed.");
Assert(WindowsUpdateService.SelectUpdate(dualPreview, installed, combined: true)
    is { IsBundle: true, ReleasePageOnly: true }, "Protected installs always stay on the bundle.");
Assert(WindowsUpdateService.SelectUpdate(Together(Fixture("windows-preview-v0.2.2"), firstBundle), oldDesktop, false)
    == migration, "Newer bundle takes precedence over an obsolete desktop release.");
Assert(WindowsUpdateService.SelectUpdate(Fixture(nextTag), installed, true) == null
    && WindowsUpdateService.SelectUpdate(Fixture(nextTag, withHash: false).Replace("NoraProxy-Setup-", "NoraProxy-Xray-Setup-"), installed, false) == null
    && WindowsUpdateService.SelectUpdate(combinedJson.Replace("https://github.com/", "https://untrusted.example/"), installed, false) == null,
    "Never cross-install, accept an unpaired manifest, or trust an unrelated URL.");
var official = WindowsUpdateService.FindLatest(Fixture(nextTag), installed)!;
Assert(WindowsUpdateService.IsOfficialDownload(official), "Official release download locator.");
var sha = new string('a', 64);
Assert(WindowsUpdateService.ParseChecksum(sha + "  " + official.FileName + "\n",
    official.FileName) == sha, "Parse official SHA-256 manifest.");
Assert(WindowsUpdateService.MatchesChecksum(sha, sha.ToUpperInvariant()), "Equal hashes compare.");
Assert(!WindowsUpdateService.MatchesChecksum(sha, new string('b', 64)), "Different hashes rejected.");
var malformedRejected = false;
try { WindowsUpdateService.ParseChecksum(sha + "  other-installer.exe\n", official.FileName); }
catch (InvalidDataException) { malformedRejected = true; }
Assert(malformedRejected, "Do not verify a different installer file.");
Console.WriteLine("NoraProxy Windows UI/update and DPAPI/import integration tests passed.");


