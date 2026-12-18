# Combined Windows Review upgrade (candidate-only)

The historical combined package used the machine-wide Inno identity
`{269AF8CC-65D4-48A4-9D22-6C873A7ABCCB}` and protected x64
`%ProgramFiles%\NoraProxy\{Desktop,TunnelRuntime}` directories. The desktop-only
per-user Preview identity and the independent production MSI are not upgraded
by this mechanism.

An opted-in combined Review candidate uses the same registration and files,
but will accept an existing root only if the expected old numeric version
is strictly lower than the candidate, the fixed 64-bit HKLM registration
matches, the protected paths and ACLs are safe, and the complete old payload
matches a manifest embedded in the native guard. Unknown files, reparse
points, hardlinks, user-writable files, an unregistered copy, or mismatched
previous hashes are refused. The two exact Inno uninstaller files are
checked for ownership and safe type/link count instead of hash because
Inno generates them; the upgrade guard does not run them. Do not copy
historical hashes from a user's writable live install. Capture them from an
authenticated previous package/build provenance.

The default combined and runtime-only Review packages remain unchanged.
The automated disposable Windows proof builds the original Review setup
layout with the real 0.2.2 WPF desktop, existing pinned Xray/Wintun and
broker, installs a separate 0.2.3 candidate over it, and uses a synthetic
same-user DPAPI profile. These are fixture versions, not a byte-for-byte
match of an unknown owner-installed historical installer. No candidate
installer is uploaded or published by the fixture. The guard does not
replace ordinary admin consent and does not attest production signing,
complete transactional rollback, or upgrade on an owner's device.

Historical Windows machines may inherit a Terminal Server User ACE on the
exact machine-wide uninstall registration (the standard inherited effective
`0x0003001f` and inherited propagation `0xc0010000`). The launcher never
accepts this as trusted authority. It verifies the complete protected previous
product first, then, only in installer preflight mode, protects that one
authenticated leaf from inheritance and removes only those known inherited
Terminal Server entries. Explicit effective writes, unknown mutable grants,
subkeys, redirects, foreign content and altered payloads remain unsupported.
The parent key, vendor executables and profile data are not changed by
preflight, and it never runs the previous uninstaller.

Preflight intentionally does not restore a legacy write grant if setup is
interrupted. The old registration and existing app must remain usable with
the hardened leaf. A disposable fault fixture stops after preflight and
examines old registration, uninstall and profile SHA-256, broker verification
and unchanged parent ACL; its own replay of the captured ACL is solely to
exercise the full installer from the original legacy state. This is not a
claim of transactional application-file rollback after an arbitrary later
installer failure.

Inno can retry the Program Files parent before the last deferred child removal.
The opt-in candidate's uninstaller therefore recognizes the protected parent
before uninstall using this package's exact desktop and broker SHA-256, intended
machine registration and fixed path. After Inno finishes, it removes only
that same re-opened volume/file identity with the Windows empty-directory
handle disposition, when the application registry entry is gone. It never
traverses the tree or follows a link. A stale/replaced/nonempty parent remains
untouched, including foreign files. Fixture checks retain the entire DPAPI blob
through uninstall and prove that an unrelated sentinel remains untouched.

The separate archived proof opts into the exact GitHub Actions artifact
`17229505957` (workflow `50301456735`, source `3cd4d943ae02b575e14d78b2c78388e9c197463a`).
It validates the outer archive pin and inner installer SHA-256, installs it
on a fresh disposable runner, and builds the candidate identity from that
witnessed baseline only. Its installed binaries are not downloaded or
launched on any owner's device. The native candidate still rejects other
historical payloads unless they have been independently pinned and tested.
