# NoraProxy Windows 0.2.5 | Unsigned Preview (x64)

This is a manual-install Preview, not Windows Stable. The installers lack an
Authenticode publisher signature. Download the expected installer and its
matching SHA-256 from this GitHub Release. Keep Windows security protections
enabled; the combined installer requests administrator approval. NoraProxy
does not automatically download and run this unsigned update.

- Existing per-user Preview 0.2.4: use the per-user setup.
- Existing combined Preview 0.2.4: disconnect and exit NoraProxy, then use the
  combined Xray setup without uninstalling the previous version.
- Existing runtime-only or other legacy layouts: this release does not certify
  their in-place upgrade. Do not remove the previous install just to retry.

Both 0.2.4 upgrade paths were accepted on disposable Windows CI, including
profile, subscription and settings preservation in those fixtures. The combined
setup also refused a foreign file and a same-version repeat in CI. Rollback
after a partially applied upgrade, user-owned physical devices, and Windows
Stable signing were not validated.
