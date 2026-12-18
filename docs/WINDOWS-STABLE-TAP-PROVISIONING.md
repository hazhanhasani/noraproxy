# Stable TAP provisioning ownership gate

This read-only policy permits fresh provisioning only when the pinned vendor
package has authenticated and the host has no existing OpenVPN product,
related driver package or TAP device. A verified existing matching TAP
installation may be reused without installer mutation. Partial, overlapping,
unknown or foreign states block. The policy never authorizes removal of any
pre-existing driver, adapter or vendor product; an owned journal is mandatory
for a genuinely fresh operation.

The Windows CI fixture exercises the real signed vendor package, the
registration/feature state, a uniquely identified TAP adapter, a loopback TLS
route and controlled rollback to the clean baseline. The fixture can remove
its own fresh registration because it witnessed the clean host, checked the
exact MSI ProductCode and owned adapter GUID, and verified network restoration.
That is **not** product authorization to uninstall a shared driver.

The production installer still needs to supply authenticated live inventory,
persist and validate its protected rollback journal, keep upstream signatures
intact, and integrate rollback-safe vendor provisioning without touching
external ownership. This policy requires no particular signing provider and
does not publish, install or uninstall anything itself.
