# NoraProxy Windows 0.2.6 | Unsigned Preview (x64)

This is a manual-install Preview, not Windows Stable. The installers lack an
Authenticode publisher signature. Download the matching installer and SHA-256
from this GitHub Release. Keep Windows security protections enabled. The
combined installer requires administrator approval; the app does not download
and execute these unsigned updates automatically.

- Existing per-user Preview 0.2.5: run the per-user setup.
- Existing combined Preview 0.2.5: disconnect and exit NoraProxy, then run the
  combined Xray setup without uninstalling the previous version.
- Existing runtime-only or other legacy layouts: this release does not certify
  their in-place upgrade. Do not remove the previous install just to retry.

New: automatic Nora Dynamic Themes with the local calendar, time, season and
consented coarse location; validated signed theme data and optional weather.
Improved parser handling for valid REALITY exporter defaults and clearer TLS
diagnostics. Certificate validation stays enabled; a compatible link is not
proof that a remote server is online or that all Xray features are supported.

Both exact 0.2.5 upgrade paths and preservation of profile/subscription and
appearance are mandatory gates for this publication. Physical-device testing,
complete theme visual/performance coverage and Windows Stable publisher
signing remain separate from this hosted Preview result.
