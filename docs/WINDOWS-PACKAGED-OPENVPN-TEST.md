# Vendor-signed OpenVPN from the Stable cabinet

The disposable Windows branch reuses the dry-run real candidate. It extracts
only the pinned, approved vendor executable, DLLs, and inventory by exact MSI
cabinet file ID and checks each canonical digest. It stages those vendor bits
under a fresh admin-owned Stable runtime folder, never installs the Nora MSI
or copies the Nora app/broker into Program Files, and runs the actual Stable
resolver and existing TCP/UDP loopbacks.

The routed leg switches the existing scoped TAP fixture to use the exact
cabinet executable. The executable must be Authenticode-valid and byte-for-byte
equal to the client temporarily installed by the pinned signed vendor MSI.
That vendor MSI alone supplies the scoped TAP adapter driver, with existing
ownership/driver-selection, route, underlay DNS, and uninstall guards. Cleanup
removes the fixture and protected staging; no product files or artifacts are
published. This is not production driver integration, WireGuard independence,
provider acceptance, or a signed installer result.
