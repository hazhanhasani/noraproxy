# Windows per-user proxy ownership policy (not activated)

The policy is pure, with one synthetic fixture suite. It does not query or
write the registry, launch a helper, or expose a setting. Inspired by the
ownership cleanup patterns in the pinned Windows reference audit, but does
not treat "clear proxy" as "restore previous state".

Before any integration, read the authoritative current-user WinINet connection
flags, including PAC and autodiscovery, and the exact raw registry values/types
for the four modeled keys. Do not buffer or expand REG_EXPAND_SZ. Refuse active
proxies, enabled or unknown autodiscovery, non-empty PAC, unsupported value
types, and mismatches between the two acquisitions. This is scoped to the
current user and intended default connection; other connection scopes are
unsupported until separately implemented and tested.

Only after verifying the loopback listener, acquire the cross-process per-user
writer lock. Store the previous snapshot and separate trusted acquisition
token in a private, validated, durable journal before setting anything.
Serialize writers, re-read the *whole* expected snapshot before each change,
write server/bypass before enabling, and verify the final value. Refresh and
verify WinINet settings in the same user context. A local application may race
with writes; if any full-snapshot comparison changes unexpectedly, stop and
preserve the journal rather than altering foreign settings.

Recovery accepts only exact prefixes of the original write plan. This also
covers crashes during reverse-order restoration; missing keys are deleted and
present keys restored with their exact types. A mismatched ownership token,
out-of-range lease, or unexpected snapshot performs no changes and warrants
an explicit recovery warning; do not delete its only forensic record. Clear
the journal only after verified restoration with the prior snapshot. Retries
and Windows notification must not keep the VPN connection alive.

Before wiring up: disposable user or VM only, test pre-existing disabled
proxy settings, PAC/WPAD, concurrent edit, partial writes, crash/restart,
failed restoration, exact type/missing-key survival, and no effect on RAS or
other users. WPF controls may only appear after that gate passes.
