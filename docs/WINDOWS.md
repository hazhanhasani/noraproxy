# NoraProxy for Windows — multi-protocol preview

## Current status

The native WPF client now has working connection engines for **SSH, OpenVPN and WireGuard**. This is a Windows x64 preview, not yet a signed public release. The Android app, Android signing and Android release pipeline remain separate.

The three protocols do not have identical routing semantics:

- **SSH:** establishes a pinned SSH session and a local SOCKS5 proxy on 127.0.0.1 with a dynamically assigned port. It supports TCP forwarding and configured local/remote port forwards. It does **not** capture all Windows traffic, route UDP, or install a TUN adapter. Applications must explicitly use the displayed SOCKS5 endpoint.
- **OpenVPN:** invokes the official OpenVPN Community executable installed at %ProgramFiles%\\OpenVPN\\bin\\openvpn.exe. The app validates the inline profile, starts the official client and monitors its actual initialization, authentication and TLS state. Administrative rights are required.
- **WireGuard:** uses the official WireGuard for Windows manager and wg.exe under %ProgramFiles%\\WireGuard. A temporary configuration is handed to the manager's protected configuration directory for DPAPI conversion, then a tunnel service is installed and peer handshakes are monitored. Administrative rights are required.

OpenVPN and WireGuard route according to their own validated profile directives and installed official clients. SSH remains an application-level TCP proxy; it must never be described as a system-wide VPN.

## What is implemented

- Persian RTL WPF interface with Home, Locations, Subscriptions and Settings.
- Offline import and protected DPAPI storage for supported share links and native profiles.
- Bounded parsers for SSH, OpenVPN and WireGuard. Unknown directives, shell hooks, plugins, management endpoints, arbitrary file references and unsupported options fail closed.
- SSH host-key SHA-256 pinning, password or private-key authentication, local and remote TCP port forwarding, local SOCKS5, bounded connection recovery and cleanup.
- OpenVPN profile validation, inline certificate/key/auth blocks, isolated temporary config/log files, official-client signature verification, process lifecycle monitoring and cleanup.
- WireGuard multi-peer validation, official-manager handoff, protected configuration conversion, service lifecycle management and handshake-based health checks.
- No fake connected state: the app reports success only after protocol-specific runtime evidence is observed.
- Windows x64 portable ZIP and per-user Inno Setup installer artifacts. The installer itself is unsigned and is not an Android OTA release.

## Required software and privileges

1. Install the official **OpenVPN Community** Windows client for OpenVPN profiles.
2. Install the official **WireGuard for Windows** client for WireGuard profiles.
3. Run NoraProxy elevated when connecting OpenVPN or WireGuard profiles; the installed services and routes require administrator privileges.
4. SSH does not require either client above. It exposes a local SOCKS5 TCP endpoint; configure the target application to use that endpoint.

NoraProxy checks the installed executable's Windows Authenticode trust before invoking it. It does not download VPN executables, run arbitrary profile scripts, or accept untrusted command paths.

## Profile constraints

- Maximum profile size is 64 KiB.
- SSH requires a SHA-256 host-key fingerprint supplied by the server administrator. Never disable host-key validation to make a connection work.
- OpenVPN requires a supported client profile with inline certificate/key/authentication material. External file paths must be resolved and embedded by the user before import. Scripts, plugins, management interfaces and arbitrary file references are rejected.
- WireGuard accepts standard interface/peer keys, addresses, DNS, MTU, endpoint, allowed IPs and keepalive fields. Unsupported directives are rejected.
- SSH UDP forwarding is not implemented. DNS through the SSH bridge is carried over its authenticated TCP channel; arbitrary UDP application traffic is not tunneled.

## Verification

The CI pipeline builds the WPF app, runs import/parser, DPAPI tamper-detection and updater tests, publishes the portable executable, builds the installer, and smoke-tests install/uninstall. A disposable in-process SSH server exercises password and private-key authentication, host-key pinning and SOCKS forwarding on both Android and Windows CI.

The CI does not have the user's private VPN endpoints. End-to-end interoperability against a real OpenVPN or WireGuard provider, ISP-specific routing/DNS behavior, sleep/wake, and physical-device leak testing remain release-acceptance checks and must not be inferred from a successful compile.

## Build (Windows 10/11 x64)

Requires Visual Studio 2026 or .NET SDK 10 with WPF targeting components.

    dotnet build desktop/windows/NoraProxy.Windows/NoraProxy.Windows.csproj -c Release
    dotnet run --project desktop/windows/NoraProxy.Windows.Tests/NoraProxy.Windows.Tests.csproj -c Release
    dotnet publish desktop/windows/NoraProxy.Windows/NoraProxy.Windows.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:PublishTrimmed=false -o out/windows/win-x64

The CI workflow additionally compiles the Inno Setup per-user installer and smoke-tests installation and removal. Windows preview binaries are unsigned; SmartScreen may warn. Verify SHA-256 manifests where provided. Do not treat an unsigned preview as a publisher-authenticated production release.

## Security

Treat imported subscription URLs, SSH credentials, OpenVPN inline secrets and WireGuard private keys as bearer credentials. DPAPI protects saved Windows profiles for the current user. Temporary OpenVPN material is created under the current user's LocalAppData and removed on teardown; WireGuard handoff uses the official manager's protected configuration flow. Do not publish profile contents, passwords, private keys, host addresses or screenshots containing them.

A passing CI build proves compilation and the tests listed above; it does not prove a connection to an arbitrary third-party VPN server or system-wide leak protection.