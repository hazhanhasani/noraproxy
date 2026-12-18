# Protected Windows signing smoke

This workflow is manual and requires explicitly selecting `sign_inert_fixtures`,
the protected `main` ref of this repository, and the existing protected
`windows-release` environment. It has no publish, artifact upload, installer
execution or production package paths. It builds a no-op local executable and
an inert, install-blocked MSI; signs the two files and checks trusted Windows
Authenticode status, exact publisher subject, timestamp and SHA-256. It then
removes both local fixtures and checksums. This is not a release dispatch.

The labels mirror the existing publisher workflow:
`NORA_SIGN_ENDPOINT`, `NORA_SIGN_ACCOUNT`, `NORA_SIGN_CERTIFICATE_PROFILE`,
`NORA_SIGN_PUBLISHER_SUBJECT`, `NORA_AZURE_CLIENT_ID`, `NORA_AZURE_TENANT_ID`,
and `NORA_AZURE_SUBSCRIPTION_ID`. The diagnostic tests only Boolean presence
and agreement of the effective configuration variables and identically named
masked secrets. Authenticated steps use only the masked copies. This preserves
the existing preview configuration without printing variable values, and avoids
accidentally testing a different profile. Do not paste these values into logs
or chat, and do not change the protected environment without authorization.

Use the Azure Artifact Signing **Public Trust** profile and an Entra federated
identity scoped to the GitHub repository and `windows-release` environment;
give that identity Artifact Signing Certificate Profile Signer on the intended
profile. Missing configuration, mismatched mirrors, Azure auth/RBAC failure,
untrusted signatures and failed SHA-256 are separately distinguishable.
A skipped or undispatched job is not evidence of missing configuration.
