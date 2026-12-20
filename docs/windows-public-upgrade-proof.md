# Windows public per-user upgrade proof

- The in-app check reads release metadata only. Download is the separate user action, and install requires another confirmation. Unsigned or combined preview links remain browser-only; the test does not grant those packages trust.
- A separate read-only CI workflow installs the pinned public 0.2.4 per-user setup, seeds a synthetic profile, subscription and appearance preference, and applies a locally built 0.2.5 proof fixture without first uninstalling. It compares encrypted bytes, verifies records can still be decrypted, and checks version, registration and absence of privileged runtime. The 0.2.5 build is not retained or released.
- This proof is deliberately separate from public-release permissions. A future stable installer still needs trusted publisher/timestamp validation and the same tests with exact signed candidate bytes. A combined/admin installation is not covered.
