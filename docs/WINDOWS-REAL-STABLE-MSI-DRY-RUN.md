# Real stable Windows payload dry run

A dedicated Windows CI branch uses the tested Xray/Wintun staging, the pinned
signed OpenVPN Community user-mode package, and freshly built Stable Windows
desktop and broker to build an x64 per-machine MSI with the stable UpgradeCode.
It uses a reviewed WPF/broker inventory, validates the pinned vendor manifest,
and records all approved bytes in the deterministic payload manifest. WiX uses
transactional MajorUpgrade; the build inspects Windows Installer tables and
exports packaged bytes for hash verification without executing the package.

The candidate has an unconditional launch block: it is a local CI inspection
object, not a release, not publishable, and not safe to distribute as an
installer. No MSI or app artifact is uploaded by this step. Separate hosted
fixture tests exercise rollback and uninstall using only inert files.

Actual stable installation requires protected publisher signing and an
authenticated ownership/upgrade preflight, an owned OpenVPN driver integration,
WireGuard independence, protected installed manifest verification, and signed
real Windows upgrade/rollback and VPN interoperability tests. Do not remove
the unconditional guard to publish or install this dry-run package.
