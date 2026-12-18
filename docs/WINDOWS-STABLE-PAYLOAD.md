# Stable Windows combined payload manifest

The stable packaging build can create a compact, deterministic manifest of
exactly the staged files it will install. It must supply an independently
reviewed expected file list from pinned build configuration, not derive it by
glob/walking the untrusted stage. The stage must be freshly created, owned by
the protected build and immutable to other writers between staging, hashing,
MSI embedding and final signature verification.

```powershell
$manifest = ./desktop/windows/installer/New-NoraWindowsStablePayloadManifest.ps1 `
    -StageRoot $stage -ProductVersion $candidate.ProductVersion -ExpectedFiles $inventory
$manifest | Set-Content -LiteralPath $manifestOutsideStage -Encoding utf8NoBOM
pwsh -NoProfile -File desktop/windows/installer/Test-NoraWindowsStablePayloadManifest.ps1
```

The root layout is the protected product's `Desktop/` and `TunnelRuntime/`
subtrees. List files using case-exact forward-slash paths, including the app
and broker, all reviewed DLLs/native engines and notices. The version is MSI
compatible and the UpgradeCode matches the distinct stable candidate identity.
Manifest entries contain only a relative path, byte count and SHA-256 digest.
The manifest is written outside the inventoried stage to avoid self-reference.

Checksums are not proof of publisher trust, install ownership, rollback or
driver provenance. Future release wiring must authenticate the executable
publishers and protect the manifest with the signed installer, and verify
matched files against that authenticated manifest. No installer is built,
signed, run or published by this builder.
