# Trusted publisher for NoraProxy Windows

The signed Windows release workflow prepares Authenticode for NoraProxy.exe and the setup
EXE (SHA-256 with an RFC 3161 timestamp). Build-only CI does not receive signing
credentials. A signed release signs the app
before the installer is built, signs the installer, verifies both expected
publisher subjects and timestamps, passes install/start/uninstall checks, then
computes the updater hash from the final signed installer bytes.

## Unsigned test distribution

The owner can separately publish the 0.2.4 desktop upgrade and combined setup as an unsigned GitHub pre-release. The main branch push must explicitly contain the release marker from the workflow, or the owner must enter the matching preview tag in the manual unsigned input with signing off. The publication job consumes the two tested artifacts from that run, checks each SHA-256 again and refuses tag replacement. It cannot access signing credentials. The 0.2.1 client can verify the upgrade checksum and open setup after confirmation. The upgrade asks separately before launching the hash-checked runtime setup with UAC. Starting in 0.2.4, unsigned preview announcements open the release page for manual installation. In-app execution still requires Authenticode. The signed build never embeds an unsigned runtime setup. Use a new version for a later signed build.

## Owner provisioning (required, not performed by the workflow)
- Use a verified Azure Artifact Signing Public Trust profile, or adapt the
  signing steps to an existing legitimately issued code-signing certificate
  with hardware-backed/managed keys. Do not use a self-signed or private-trust
  signature as a public publisher identity.
- Create the protected GitHub `windows-release` environment restricted to the
  main branch and the release owner. Federate the Azure identity to that
  environment only. Grant its signer role on only the required certificate
  profile. Do not add a PFX, password, private key, or long-lived client secret.
- Set environment variables `NORA_AZURE_CLIENT_ID`, `NORA_AZURE_TENANT_ID`,
  `NORA_AZURE_SUBSCRIPTION_ID`, `NORA_SIGN_ENDPOINT`, `NORA_SIGN_ACCOUNT`,
  `NORA_SIGN_CERTIFICATE_PROFILE`, and the exact verified certificate Subject as
  `NORA_SIGN_PUBLISHER_SUBJECT`. Keep `windows-ci` credential-free.
- Before first public use, validate the profile subject and certificate chain
  using a separate non-release test artifact. Run protected release manually
  from main only after the branch passes. Check the GitHub assets, signed bytes,
  SHA-256, upgrade path and Windows Publisher display. An Authenticode signature
  does not guarantee SmartScreen reputation or suppress every warning.

The existing 0.1.7 assets remain unchanged. Signing does not backfill previously
published binaries. See [Microsoft provisioning](https://learn.microsoft.com/en-us/azure/artifact-signing/quickstart)
and [Microsoft SignTool](https://learn.microsoft.com/en-us/windows/win32/seccrypto/using-signtool-to-sign-a-file).
