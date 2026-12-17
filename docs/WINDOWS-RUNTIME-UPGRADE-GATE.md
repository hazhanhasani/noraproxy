# Windows protected runtime upgrade: release gate

The current review installer is **fresh-install only**. It refuses to modify an existing Program Files Nora root. The per-user application must not install a driver, elevate itself, or perform a runtime update. The hosted refusal rehearsal stages a differently versioned test installer and checks the existing payload and ACLs; this is not a successful upgrade or rollback test.

## Trust prerequisites

- Do not infer trust from a checksum on the same download page. A future upgrade manifest must bind the release channel, architecture, strictly newer numeric version and the hashes of the complete payload (broker, helper, driver and required notices). Verify it against an independently provisioned trust anchor for Nora release provenance with rotation and revocation rules. No trust anchor or paid publisher signing is assumed available.
- Authenticode, when configured and approved, verifies the publisher and timestamp of an executable; it does not replace the identity, version and downgrade checks on the upgrade manifest. Keep the official Wintun driver bytes/signature unmodified. If signing the helper, pin the **final signed helper bytes** when compiling the broker; then sign the broker and compute the final payload manifest. Do not rely on an unreviewed alternate signer.
- Keep the installed review runtime fresh-only until a real tested signed/authenticated update chain exists. Never silently replace a signed runtime with an unsigned review build. Real users must explicitly approve an administrative runtime install or upgrade.

## Candidate transaction

1. Download without elevation. Trusted installer copies to a newly created, administrator/System-owned staging directory on the same volume under the protected Program Files Nora parent. Reject reparse points, writable ancestors, unexpected entries and hashes before execution. Never use a caller-provided active path, service command or elevation target.
2. Acquire one machine-wide installer/broker session barrier using a namespace and ACLs restricted to trusted administrators/System. Hold it throughout validation, replacement, rollback and health check. Broker sessions must acquire the same barrier; the desktop’s per-user lock does not protect another account’s session. Abort safely if any runtime session is active, including concurrent startup. Do not kill another session.
3. Record an authenticated, bounded local recovery journal before changing the active path. Move the old tree to a protected sibling backup, then activate the staged tree at the fixed runtime path. Treat this as a recoverable multi-step transaction, not as one atomic directory exchange. After the candidate is in the final path, use the protected broker readiness check without touching network settings.
4. Commit only after readiness succeeds. On any failure restore the previous trusted directory and check readiness before releasing the barrier. If recovery cannot verify either payload, block connections and preserve the backup for manual recovery. Delete only transaction-owned paths after validation; do not recurse into user files or reparse points. Keep ACLs, pins and the current per-user application unchanged.

## Release evidence still required

On a disposable x64 Windows VM, exercise an authorized real vN to vN+1 upgrade and ordinary-user GUI connectivity before and after. Separately test active-session and concurrent start refusal across user accounts; bad signer/manifest/hash, wrong architecture, reparse and writable staging rejection; simulated interruption before activation and before/after health check; rollback restoring prior content, ownership, readiness and network state; and a clean uninstall. Confirm candidate identity/rollback from actual attached packages, not just version strings or a pure mock. Record platform/build and exact job results. Do not publish a recovery/upgrade path from successful fresh install alone.
