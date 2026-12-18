# Stable Windows OpenVPN transport capability

The signed vendor OpenVPN binary extracted from the real candidate cabinet
passed Stable resolver/ACL checks, TCP and UDP TLS loopbacks, and a scoped
Windows TAP mutual-TLS route with adapter/MSI cleanup. That test temporarily
installs a vendor TAP feature on a clean runner; it does not prove that a
production installer will provision or remove a shared driver correctly.

DCO is not enabled for the compiled Stable app: the separate hosted DCO
fixture did not pass even with a working, separately owned TAP test peer.
Stable passes OpenVPN `--disable-dco` to select the verified user-mode path,
not to change authentication, certificate validation, cipher rules, or any TLS
setting. A profile requesting ovpn-dco, Wintun, an arbitrary adapter, or
conflicting driver directives gets an explicit TAP compatibility error before
the engine is started. The matching optional controls
`windows-driver tap-windows6` and argument-less `disable-dco` are accepted.
Review behavior and the existing TLS and stdin restrictions are unchanged.

The package still requires a signed install/driver-ownership path, real-provider
and device tests, and an approved signing identity. This change does not
implement independent WireGuard support or authorize release.
