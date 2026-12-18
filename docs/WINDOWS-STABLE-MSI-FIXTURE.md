# Windows Installer transaction fixture

This isolated CI test builds three actual WiX Toolset 5.0.2 x64 per-machine MSI
packages: old, new, and an intentionally failing major upgrade. Setup uses
`MajorUpgrade Schedule="afterInstallInitialize"` so the removal of the prior
product is within the Windows Installer transaction. The failing fixture's
immediate error action runs after the InstallFiles sequencing point and records
a fixed reason; CI verifies registration and both original file hashes
after rollback. It also checks opt-in refusal, downgrade refusal, and clean
uninstall. The two inert fixture files must match the canonical payload
manifest from the stable packaging pipeline. They are never executed.

The packages have a fixture-only UpgradeCode, ProductCodes, launcher property,
and installation directory, all distinct from stable/review/preview. CI
collects no MSI artifacts, signs nothing, has no write permissions and never
publishes. Signed production MSI authoring/ownership preflight, package and
publisher authentication, actual production runtime/drivers and signed
upgrade/rollback tests remain separate requirements. Do not reuse the fixture
product identities, error action or inert payload in a release.
