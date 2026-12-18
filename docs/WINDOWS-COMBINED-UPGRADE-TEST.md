# Combined Windows installer upgrade check

This is a release gate, not a production installer change. Do not run it on a
developer or customer computer: it is restricted to a clean, elevated,
GitHub-hosted Windows x64 runner. Never download and execute an unsigned
review artifact to satisfy this gate.

Supply two distinct release-like combined installers, both with valid
timestamped Authenticode signatures from the trusted Windows release
publisher. The installed desktop, broker, and uninstaller must also carry the
same verified publisher signature. Use a strictly increasing three-part version
pair, and take the subject from protected release configuration, not from the
candidate's certificate.

```powershell
./scripts/test_windows_combined_upgrade.ps1 -DisposableGitHubRunner `
  -PreviousSetup $previousInstaller -CandidateSetup $candidateInstaller `
  -PreviousVersion 1.0.0 -CandidateVersion 1.0.1 -PublisherSubject $expectedPublisher
```

The check rejects a non-empty foreign Program Files tree without altering it,
installs the prior version, runs the candidate over it, checks publisher and
installed version, verifies preservation of a per-user marker, rejects
downgrades, and verifies clean removal of owned binaries. If the upgrade
returns an error, it reports the upgrade as failed even if prior verified files
and user data remain intact. This checks failure preservation, not a forced
mid-transaction rollback or a real user profile migration.

Status: **BLOCKED** for hosted execution until two signed combined installers
are available. The current review installer deliberately refuses an existing
Program Files installation and is not an eligible signed fixture. A red
upgrade check must not be relabeled as Stable.
