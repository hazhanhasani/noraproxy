# Read-only Windows Stable artifact verification

This is one release gate, not publication or proof of a working VPN. Run
scripts/verify_windows_stable_artifact.ps1 on a clean Windows worker against the
same signed bytes intended for distribution. It never invokes msiexec, signs,
uploads, creates a tag, or needs an Azure login. Expected publisher subject is
protected configuration; do not print it.

Give the wrapper the SHA-256 of the final signed MSI, the frozen payload
manifest, and the separately trusted WiX executable. These values must come
from protected build provenance, not be inferred from files downloaded from
the same location as the candidate. Supply the newest existing non-draft,
non-prerelease windows-v release tag from a complete repository release listing
(or FirstStable only after verifying the namespace is empty). Android v and
Windows preview tags are separate and are never valid previous Windows tags.

The release assets are NoraProxy-Windows-Setup-VERSION-win-x64.msi and its
.sha256 sidecar. The independent payload manifest must be named
stable-payload.json. A product build must use the stable MSI UpgradeCode, the
dedicated first-party paths, transactional MajorUpgrade, the WiX downgrade
launch condition, and deterministic WiX file IDs. A CAB with the same digest
multiset but files exchanged between identities fails verification. A
launch-blocked dry-run MSI fails even if its bytes are signed.

The portable Python CLI verifies metadata and exact bytes; it never claims
Windows trust. The Windows wrapper adds native Authenticode trust, timestamps,
expected publisher checks for the MSI, executable, broker and first-party
helper, and a read-only WiX cabinet export. Vendor files are verified against
the frozen manifest here; keep the separate vendor signer/genuine input checks
when staging them. Publish only after install/upgrade/downgrade/rollback,
driver ownership and protocol traffic checks pass. Use a non-prerelease
windows-v tag without changing the repository-wide Android Latest pointer.
