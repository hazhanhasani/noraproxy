# NoraProxy for Windows — multi-protocol preview

## Current status

The native WPF x64 preview handles four connection families. Production signing and Android releases are separate.

- **Xray** supports the validated subset of VLESS, VMess, Trojan and Shadowsocks. Install the matching x64 tunnel component separately. The desktop asks for UAC consent for the protected broker. The broker checks the helper and Wintun digests. Connection requires adapter ownership, IPv4 and IPv6 routes, expected resolvers and a successful DNS-over-HTTPS A query for example.com via Cloudflare on the tunnel. A blocked probe or missing IPv6 can prevent confirmation. For stop confirmation, Nora checks that the tunnel adapter is no longer active and compares Windows' IPv4/IPv6 default routes and ordered per-adapter resolvers against the pre-start snapshot. A concurrent network change can make the result unconfirmed; Nora warns rather than asserting restoration or changing another application's routes. This is not a DNS-leak test. Select the compatible filter for links the parser can handle. The filter cannot verify local prerequisites.
- **SSH VPN (experimental)** requires the matching combined desktop and broker. A pinned SSH transport starts before the dual-stack TUN. The broker receives only the local SOCKS port. TCP uses this SSH transport and the DNS resolver uses TCP through it. Other UDP is blocked. A working SSH handshake alone is insufficient to mark the VPN connected. Validate on a disposable Windows machine before relying on it.
- **OpenVPN:** invokes the official OpenVPN Community executable installed at %ProgramFiles%\\OpenVPN\\bin\\openvpn.exe. The app validates the inline profile, starts the official client and monitors its actual initialization, authentication and TLS state. Administrative rights are required.
- **WireGuard:** uses the official WireGuard for Windows manager and wg.exe under %ProgramFiles%\\WireGuard. A temporary configuration is handed to the manager's protected configuration directory for DPAPI conversion, then a tunnel service is installed and peer handshakes are monitored. Administrative rights are required.

OpenVPN and WireGuard route according to their own validated profile directives and installed official clients.

## What is implemented

- Persian RTL WPF interface with Home, Locations, Subscriptions and Settings.
- Offline import and protected DPAPI storage for supported share links and native profiles.
- Bounded parsers for SSH, OpenVPN and WireGuard. Unknown directives, shell hooks, plugins, management endpoints, arbitrary file references and unsupported options fail closed.
- SSH host-key SHA-256 pinning, password or private-key authentication, local and remote TCP port forwarding, local SOCKS5, bounded connection recovery and cleanup.
- OpenVPN profile validation, inline certificate/key/auth blocks, anonymous stdin and output pipes, official-client signature verification, process lifecycle monitoring and cleanup.
- WireGuard multi-peer validation, official-manager handoff, protected configuration conversion, service lifecycle management and handshake-based health checks.
- No fake connected state: the app reports success only after protocol-specific runtime evidence is observed.
- Windows x64 portable ZIP and per-user Inno Setup installer artifacts. The installer itself is unsigned and is not an Android OTA release.

## Required software and privileges

1. Install the official **OpenVPN Community** Windows client for OpenVPN profiles.
2. Install the official **WireGuard for Windows** client for WireGuard profiles.
3. Run NoraProxy elevated when connecting OpenVPN or WireGuard profiles; the installed services and routes require administrator privileges.
4. For SSH VPN, install the matching combined review package and accept the Windows consent prompt. No shell or manual application proxy setting is involved.
5. The `NoraProxy-Xray-Combined-Review-win-x64` PR artifact is a fresh-install-only, unsigned x64 review package for an isolated Windows VM. Its single elevated setup places the desktop in `%ProgramFiles%\NoraProxy\Desktop` and the broker, pinned Xray helper and Wintun in `%ProgramFiles%\NoraProxy\TunnelRuntime`. Start the app normally from its review Start menu shortcut after setup; setup never launches the app as admin. Remove the previous review install in Windows Settings before replacing it. The portable and per-user desktop packages still do not install this runtime. CI checks the installed files and scoped test routes, not end-to-end routing or DNS in a production installation.

NoraProxy checks the official OpenVPN and WireGuard executables with WinVerifyTrust before invoking them. It does not download VPN executables, run arbitrary profile scripts, or accept untrusted command paths.

## Profile constraints

- Maximum profile size is 64 KiB.
- SSH requires a SHA-256 host-key fingerprint supplied by the server administrator. Never disable host-key validation to make a connection work.
- OpenVPN requires a supported client profile with inline certificate/key/authentication material. External file paths must be resolved and embedded by the user before import. Scripts, plugins, management interfaces and arbitrary file references are rejected.
- WireGuard accepts standard interface/peer keys, addresses, DNS, MTU, endpoint, allowed IPs and keepalive fields. Unsupported directives are rejected.
- Check DNS and TCP traffic on both address families, cancellation, underlay changes and restoration. No kill switch is promised.

## Windows report center

Open Settings and select the report center. Consent starts off for every launch. Enable it before reproducing an issue. Review the counts and confirm before sending. Leaving consent off sends nothing. Disabling consent discards unsent events. A retry reuses the pending receipt ID. The Windows request contains only fixed error counters, the release version, platform, schema version and a random report ID. HTTP 202 acknowledges the report. The recipient can see network metadata such as the source IP at transport time.

Deploy the matching receiver and private dashboard together before enabling production review. The dashboard can filter reports by platform. Version 1 Android submissions still use the Android schema. Windows submissions use version 2 without Android API or Android-only usage fields. Run `node --test docs/bug-reports-worker/*.test.mjs` locally before deployment. Keep the existing authenticated access controls. No production deployment occurs in the Windows build.

## Verification

The CI pipeline builds the WPF app, runs import/parser, DPAPI tamper-detection and updater tests, publishes the portable executable, builds the installer, and smoke-tests install/uninstall. A disposable in-process SSH server exercises password and private-key authentication, host-key pinning and SOCKS forwarding on both Android and Windows CI.

The CI does not have the user's private VPN endpoints. End-to-end interoperability against a real OpenVPN or WireGuard provider, ISP-specific routing/DNS behavior, sleep/wake, and physical-device leak testing remain release-acceptance checks and must not be inferred from a successful compile.

## Build (Windows 10/11 x64)

Requires Visual Studio 2026 or .NET SDK 10 with WPF targeting components.

    dotnet build desktop/windows/NoraProxy.Windows/NoraProxy.Windows.csproj -c Release
    dotnet run --project desktop/windows/NoraProxy.Windows.Tests/NoraProxy.Windows.Tests.csproj -c Release
    dotnet publish desktop/windows/NoraProxy.Windows/NoraProxy.Windows.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:PublishTrimmed=false -o out/windows/win-x64

The CI workflow additionally compiles the Inno Setup per-user installer and smoke-tests installation and removal. Windows preview binaries are unsigned. SmartScreen may warn. Verify SHA-256 manifests where provided. Do not treat an unsigned preview as a publisher-authenticated production release.

## Security

Treat imported subscription URLs, SSH credentials, OpenVPN inline secrets and WireGuard private keys as bearer credentials. DPAPI protects saved Windows profiles for the current user. OpenVPN is started with `--config stdin` and without a log file. WireGuard writes a short-lived plaintext file under the official manager's protected configuration directory for DPAPI conversion. An interrupted or crashed session may require manual service cleanup. Do not publish profile contents, passwords, private keys, host addresses or screenshots containing them.

A passing CI build proves compilation and the tests listed above. It does not prove a connection to an arbitrary third-party VPN server or system-wide leak protection.

### Stable and Beta update preference

In Settings → Updates, enabling Beta adds Beta to the existing Stable search.
The default is off. Changing the setting restarts discovery and clears the old
pending download/installer selection. The app does not install automatically.

Canonical Windows releases use `windows-vX.Y.Z` (non-prerelease) or
`windows-vX.Y.Z-beta.N` (GitHub prerelease), with the exact x64 setup filename
`NoraProxy-Setup-<version>-win-x64.msi` and sibling `.sha256` release asset.
The installed informational version determines precedence; Beta numbering is
numeric, and Stable for the same base version takes precedence over Beta.
A canonical Beta may alternatively publish a matching x64 `.exe` plus checksum;
when selected, a separate confirmation opens only the exact GitHub release page
in the browser. The app does not download the Beta, execute it, or attest to its
publisher. Historical `windows-preview-v*` EXE packages remain only in the separate
manual Preview action; Android tags and those historical tags never enter
Stable/Beta discovery.

The canonical catalog is metadata-only. Its entries do not give the app a
download or installer execution path until runtime publisher/timestamp checks,
package validation and a public-trust signer are configured. Successful
metadata discovery or release checksum availability alone does not establish a
trusted, installable public Windows release.
