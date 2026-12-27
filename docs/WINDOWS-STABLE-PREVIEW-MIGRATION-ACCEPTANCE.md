# Windows Stable: migration acceptance from public Preview 0.2.5

This is a non-publishing release-readiness plan. The checked-in helper unlocks no installer
or Windows updater. It validates metadata and, optionally, exact local Preview predecessor
bytes without executing anything.

## Exact predecessors and candidate route

Use public release `windows-preview-v0.2.5`, ID `490295839`, with the two recorded executable
and matching SHA-256 asset pairs in `scripts/nora_windows_stable_migration_preflight.py`.
The verified Windows Preview run was [50663613643](https://github.com/hazhanhasani/noraproxy/actions/runs/50663613643).
It established in-place 0.2.4 → 0.2.5 for both layouts, **not** Inno Preview → MSI Stable.

For the future test use a canonical, non-prerelease `windows-v<version>` newer than 0.2.5.
Main's `WindowsReleaseCatalog.cs` and `site/app.js` both require `NoraProxy-Setup-<version>-win-x64.msi`
and a matching `.sha256` asset. Before integrating the older drafts, align the older portable
verifier (#119) from `NoraProxy-Windows-Setup-<version>-win-x64.msi` and the early candidate resolver
(#111) from its `NoraProxy-Windows-Setup-<version>-win-x64.exe`. Do not publish alias assets or
select a preview artifact to make a Stable link appear.

Metadata-only example (names are an example, not publication or a build):
```sh
python3 scripts/nora_windows_stable_migration_preflight.py \
  --release-json windows-preview-025-release.json \
  --candidate-tag windows-v0.2.6 \
  --candidate-msi-name NoraProxy-Setup-0.2.6-win-x64.msi \
  --candidate-checksum-name NoraProxy-Setup-0.2.6-win-x64.msi.sha256
```
For a saved public release metadata response, its canonical API is
`https://api.github.com/repos/hazhanhasani/noraproxy/releases/tags/windows-preview-v0.2.5`.
In the hosted acceptance preparation, invoke the checker once per layout with
`--kind desktop|combined --preview-exe <exact-file> --preview-checksum <exact-file.sha256>`.
The checker pins release ID, filenames, asset IDs, lengths, canonical URLs and GitHub asset digests.
It does not authenticate the Preview publisher or call the network.

## Existing draft provenance (do not promote these as-is)

- #111 and #112: dedicated candidate identity and deterministic payload-manifest drafts.
- #114 and #118: isolated protected Stable root and fail-closed Preview/Stable updater separation.
- `1c5c9df7bb9602a020e1133e8d331168440f2715`: integrated old dry-run package uses real
  first-party files but an unconditional launch guard. Synthetic rollback MSI is a separate
  identity with inert payload. Neither proves real signed Preview → Stable migration.
- #119 (`c016e29d5b15ade81c42d04e9a18bce840221781`): read-only native verifier is a draft
  on an old conflicting base. Rebase the narrowly reviewed verifier and tests, fixing the one
  canonical filename. Do not copy the dry-run logic into a publish job or remove the guard.
- Main's Windows signing workflow only builds a signed Preview and fails closed before attempting
  signing if the protected signing configuration is missing. This does not produce a signed
  Stable MSI. Check configuration presence without logging secrets; public Windows trust also
  needs verified publisher identity, a trusted timestamp and authenticated build provenance.

## Future signed acceptance — required before any release

1. Produce a **new** reviewed installable Stable MSI with the intended dedicated UpgradeCode and
   protected installation root. Build, sign and timestamp the candidate and first-party EXEs using
   the trusted owner-approved publisher. Do not repurpose the launch-blocked MSI.
2. On two independent clean disposable Windows VMs, select exact per-user and combined Preview
   0.2.5 predecessors and check their published digests before installation. Use only a synthetic
   standard-user profile, subscription and appearance fixture. Record registration, root identity
   and protected file hashes without elevating the Desktop process.
3. Before any MSI execution, verify the **exact signed bytes** using the separately protected
   publisher, signed-MSI hash, frozen manifest hash, native Authenticode and timestamp trust.
   Require normal Stable product scope, valid non-downgrade metadata, expected package identity,
   exact extracted payload mapping, protected ACL and no foreign files / links. Because Preview
   is Inno and Stable is MSI, MSI MajorUpgrade alone cannot safely remove or migrate Preview.
   The final product must define and test authenticated transition or non-interfering coexistence,
   preserving the previous install and preventing simultaneous tunnel owners.
4. Exercise Preview→Stable without prior uninstall. Reopen data as the same standard user and
   confirm byte-for-byte encrypted data and each decrypted synthetic profile, subscription
   and preference. Require correct new AppId/registration and runtime root (not aliases), safe
   rejection on running foreign services/clients, no overwrite outside owned paths, and no
   automatic unsigned download or launch.
5. Check interruption/rollback and uninstall: old Preview stays usable (unless the separately
   reviewed migration intentionally transfers ownership), network/driver cleanup is scoped,
   previously existing data survives, and modified or unrelated entries remain untouched.
   Require exact candidate and sidecar hash readback and native connection/tunnel acceptance.
   Only release after all lanes pass on the same bytes intended for distribution. Deliberately
   verify that an inert MSI, wrong signer, missing timestamp, replaced CAB file, old version, or
   pre-release tag cannot enter publication.

Neither this checklist nor a passing metadata preflight proves signature trust, MSI installation,
profile preservation, a VPN connection, or publication readiness. Nothing here changes GitHub,
Azure or the active release workflow.
