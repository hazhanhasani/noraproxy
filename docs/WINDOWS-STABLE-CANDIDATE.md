# Stable combined Windows candidate prerequisite

The candidate resolver emits build metadata only. It never installs software,
checks the live release feed, authenticates Azure, signs a file, or publishes.
Run its isolated policy tests with:

    pwsh -NoProfile -File desktop/windows/installer/Test-NoraWindowsStableCandidate.ps1

A protected caller must supply the expected Azure Artifact Signing configuration
using the same environment names as the preview pipeline. Call with
`-EnableStableCandidate -Version X.Y.Z -PreviousStableTag windows-vA.B.C` using the
latest verified published stable Windows release. Only after the protected caller
has verified there is no stable Windows release may it pass
`-FirstStableCandidate` instead. The script intentionally has no preview
fallback and emits no signing settings.

The dedicated UpgradeCode is reserved for a future signed MSI product family;
it is not interchangeable with either Inno preview/review AppId. The outer,
signed setup EXE is the release asset and is expected to contain the stable MSI.
Future authored MSI must be per-machine x64, validate an installed related
product's registration, package signer and protected runtime ownership, reject
foreign artifacts, and pass a forced pre-commit rollback and signed in-place
upgrade on clean hosted Windows. Resolver success does not satisfy those
requirements. No unsigned review binary may be promoted to Stable.
