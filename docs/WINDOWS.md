# NoraProxy for Windows — multi-protocol preview

## Windows 0.2.6 preview

Download just one installer from the [Windows 0.2.6 release](https://github.com/hazhanhasani/noraproxy/releases/tag/windows-preview-v0.2.6). Both installers are unsigned; Windows may show **Unknown publisher**. Keep security enabled and check the matching SHA-256 file before running the installer. This is a manual-install preview, not Windows Stable.

- **Existing per-user 0.2.5:** Download and manually run [NoraProxy-Setup-0.2.6-win-x64.exe](https://github.com/hazhanhasani/noraproxy/releases/download/windows-preview-v0.2.6/NoraProxy-Setup-0.2.6-win-x64.exe). [SHA-256](https://github.com/hazhanhasani/noraproxy/releases/download/windows-preview-v0.2.6/NoraProxy-Setup-0.2.6-win-x64.exe.sha256).
- **Existing combined 0.2.5, or a fresh install with Xray:** Download and manually run [NoraProxy-Xray-Setup-0.2.6-win-x64.exe](https://github.com/hazhanhasani/noraproxy/releases/download/windows-preview-v0.2.6/NoraProxy-Xray-Setup-0.2.6-win-x64.exe). [SHA-256](https://github.com/hazhanhasani/noraproxy/releases/download/windows-preview-v0.2.6/NoraProxy-Xray-Setup-0.2.6-win-x64.exe.sha256). The combined installer requires administrator approval; start the installed app normally afterward.

For either supported upgrade, disconnect, exit NoraProxy, and run the matching installer **without uninstalling 0.2.5**. Release CI verified that both layouts retain profiles, subscriptions and settings. Runtime-only and other legacy layouts were not verified for in-place upgrade; do not uninstall just to retry.

### Choosing a location

- While disconnected, the Locations page can compare TCP connection times for the visible Xray list. Six requests run at a time for up to 30 seconds. Only public endpoints qualify. The fastest completed response is offered for a normal, verified connection. A TCP response alone cannot confirm a VPN.
- During an Xray connection, select a different eligible Xray location. The broker validates the share link again. The helper keeps the adapter, DNS, protection and routing rules, and tests the candidate with a separate HTTPS DNS request for example.com via Cloudflare. A failed trial leaves the current outbound in place. Successful handoff closes old flows, so applications may reconnect. The app checks both route families and performs a fresh tunnel probe before showing a connected state. Changing engine families still requires confirmation and can leave a gap in VPN protection.
- Under Settings → Privacy you can opt into recovery after two missed checks of a previously working Xray connection. Nora tries up to three other profiles in that subscription only. Closing the app or disconnecting cancels the session. A network change invalidates the last verification.
- The Home chart samples the NoraProxy adapter while verified. It keeps at most 40 samples in memory. It does not show system-wide traffic or provider billing.
- Local domain and process exclusions apply to ordinary Xray profiles. Matching traffic can leave the tunnel. Do not combine exclusions with the optional stronger WFP policy. Protection lasts only while that engine is running. Settings in this panel last for the current launch.

The [TunRay 0.2.11 release](https://github.com/Mahan-Imanian/tunray/releases/tag/v0.2.11) informed the switching, recovery, traffic display and packaging design. This implementation uses NoraProxy's own Windows client and pinned Xray core. It does not include TunRay code or binaries.

## Current status

The native WPF x64 preview handles three connection families. Production signing and Android releases are separate.

- **Xray** supports the validated subset of VLESS, VMess, Trojan and Shadowsocks. VLESS now includes XHTTP and gRPC with TLS or REALITY and HTTPUpgrade with TLS. Arbitrary nested XHTTP configuration remains unsupported. Choose the combined x64 installer. The per-user desktop alone has no tunnel runtime. The desktop asks for UAC consent for the protected broker. The broker checks the helper and Wintun digests. Connection requires adapter ownership, IPv4 and IPv6 routes, expected resolvers and a successful DNS-over-HTTPS A query for example.com via Cloudflare on the tunnel. A blocked probe or missing IPv6 can prevent confirmation. For stop confirmation, Nora checks that the tunnel adapter is no longer active and compares Windows' IPv4/IPv6 default routes and ordered per-adapter resolvers against the pre-start snapshot. A concurrent network change can make the result unconfirmed; Nora warns rather than asserting restoration or changing another application's routes. This is not a DNS-leak test. Select the compatible filter for links the parser can handle. The filter cannot verify local prerequisites.
- **SSH VPN (experimental)** requires the matching combined desktop and broker. A pinned SSH transport starts before the dual-stack TUN. The broker receives only the local SOCKS port. TCP uses this SSH transport and the DNS resolver uses TCP through it. Other UDP is blocked. A working SSH handshake alone is insufficient to mark the VPN connected. Validate on a disposable Windows machine before relying on it.
- **WireGuard** has an experimental embedded option in Settings → Privacy. It requires the combined package, one peer with a default IPv4 route, optional IPv6 default, no listening port and MTU 1280–1500. It uses the engine DNS instead of profile DNS, and IPv6 may be unavailable on IPv4-only profiles. The separate manager mode uses the official WireGuard for Windows manager and wg.exe under %ProgramFiles%\\WireGuard. A temporary configuration is handed to the manager's protected configuration directory for DPAPI conversion, then a tunnel service is installed and peer handshakes are monitored. Administrative rights are required.


## What is implemented
- Check TCP setup time for a selected Xray server from Locations. The measurement includes DNS and uses the current network. It does not authenticate or prove VPN connectivity.
- Import complete Base64 or JSON lists from local files. Structured JSON objects are for display only. Imported files never trigger nested subscription downloads.
- Refresh all subscriptions sequentially with cancellation. Completed updates are saved independently. A failed download leaves that group intact.

- Persian RTL WPF interface with Home, Locations, Subscriptions and Settings.
- Offline import and protected DPAPI storage for supported share links and native profiles.
- Bounded parsers for SSH and WireGuard. Unknown directives, shell hooks, plugins, management endpoints, arbitrary file references and unsupported options fail closed.
- SSH host-key SHA-256 pinning, password or private-key authentication, local and remote TCP port forwarding, local SOCKS5, bounded connection recovery and cleanup.
- WireGuard multi-peer validation, official-manager handoff, protected configuration conversion, service lifecycle management and handshake-based health checks.
- No fake connected state: the app reports success only after protocol-specific runtime evidence is observed.
- Windows x64 portable ZIP and per-user Inno Setup installer artifacts. The installer itself is unsigned and is not an Android OTA release.

## Installer choices

The [public 0.2.6 release job](https://github.com/hazhanhasani/noraproxy/actions/runs/51008867890) tested both installers against their exact public 0.2.5 predecessors, verified preservation of user data, and published the tested files and checksums. Historical checks against 0.2.1 are separate. The legacy updater is compiled from its pinned source and must verify the desktop installer. The protected client only offers combined release pages. A per-user client can also discover a newer combined-only release for manual migration. Unsigned updates use the GitHub release page for manual download and installation; they are not automatically executed. The signed in-app installation path still checks the file and Authenticode. The preview does not replace the stable Android release.

## Required software and privileges

1. Install the matching protected runtime for Xray.
2. Use the embedded option for compatible WireGuard profiles or install the official **WireGuard for Windows** client for manager mode.
3. Only for manager mode, run NoraProxy elevated when connecting WireGuard profiles; the installed services and routes require administrator privileges.
4. For SSH VPN, install the matching combined review package and accept the Windows consent prompt. No shell or manual application proxy setting is involved.
5. The `NoraProxy-Xray-Combined-Review-win-x64` PR artifact is a fresh-install-only, unsigned x64 review package for an isolated Windows VM. Its single elevated setup places the desktop in `%ProgramFiles%\NoraProxy\Desktop` and the broker, pinned Xray helper and Wintun in `%ProgramFiles%\NoraProxy\TunnelRuntime`. Start the app normally from its review Start menu shortcut after setup; setup never launches the app as admin. Remove the previous review install in Windows Settings before replacing it. The portable and per-user desktop packages still do not install this runtime. CI checks the installed files and scoped test routes, not end-to-end routing or DNS in a production installation.

NoraProxy checks the official WireGuard executables with WinVerifyTrust before invoking them. It does not download VPN executables, run arbitrary profile scripts, or accept untrusted command paths.

## Profile constraints

- Maximum profile size is 64 KiB.
- SSH requires a SHA-256 host-key fingerprint supplied by the server administrator. Never disable host-key validation to make a connection work.
- WireGuard accepts standard interface/peer keys, addresses, DNS, MTU, endpoint, allowed IPs and keepalive fields. Unsupported directives are rejected.
- Check DNS and TCP traffic on both address families, cancellation, underlay changes and restoration. No kill switch is promised.

## Windows report center

Open Settings and select the report center. Consent starts off for every launch. Enable it before reproducing an issue. Review the counts and confirm before sending. Leaving consent off sends nothing. Disabling consent discards unsent events. A retry reuses the pending receipt ID. The Windows request contains only fixed error counters, the release version, platform, schema version and a random report ID. HTTP 202 acknowledges the report. The recipient can see network metadata such as the source IP at transport time.

Deploy the matching receiver and private dashboard together before enabling production review. The dashboard can filter reports by platform. Version 1 Android submissions still use the Android schema. Windows submissions use version 2 without Android API or Android-only usage fields. Run `node --test docs/bug-reports-worker/*.test.mjs` locally before deployment. Keep the existing authenticated access controls. No production deployment occurs in the Windows build.

## Verification

The CI pipeline builds the WPF app, runs import/parser, DPAPI tamper-detection and updater tests, publishes the portable executable, builds the installer, and smoke-tests install/uninstall. A disposable in-process SSH server exercises password and private-key authentication, host-key pinning and SOCKS forwarding on both Android and Windows CI.

The CI does not have the user's private VPN endpoints. End-to-end interoperability against a real WireGuard provider, ISP-specific routing/DNS behavior, sleep/wake, and physical-device leak testing remain release-acceptance checks and must not be inferred from a successful compile.

## Build (Windows 10/11 x64)

Requires Visual Studio 2026 or .NET SDK 10 with WPF targeting components.

    dotnet build desktop/windows/NoraProxy.Windows/NoraProxy.Windows.csproj -c Release
    dotnet run --project desktop/windows/NoraProxy.Windows.Tests/NoraProxy.Windows.Tests.csproj -c Release
    dotnet publish desktop/windows/NoraProxy.Windows/NoraProxy.Windows.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:PublishTrimmed=false -o out/windows/win-x64

The CI workflow additionally compiles the Inno Setup per-user installer and smoke-tests installation and removal. Windows preview binaries are unsigned. SmartScreen may warn. Verify SHA-256 manifests where provided. Do not treat an unsigned preview as a publisher-authenticated production release.

## Security

Treat imported subscription URLs, SSH credentials and WireGuard private keys as bearer credentials. DPAPI protects saved Windows profiles for the current user. WireGuard manager mode writes a short-lived plaintext file under the official manager's protected configuration directory for DPAPI conversion. An interrupted or crashed session may require manual service cleanup. Do not publish profile contents, passwords, private keys, host addresses or screenshots containing them.

A passing CI build proves compilation and the tests listed above. It does not prove a connection to an arbitrary third-party VPN server or system-wide leak protection.
