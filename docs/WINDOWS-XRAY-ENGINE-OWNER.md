# Desktop Xray engine ownership on Windows 0.2.0

The desktop project now includes the validated Xray profile builder, runtime checks and a bounded process owner for the Windows helper. The owner passes UTF-8 profile bytes over inherited stdin, observes fixed process state records, and closes stdin for a clean shutdown. It never logs the profile or adds credentials to arguments. A timed forced stop is reported as unconfirmed cleanup, not a successful disconnect. The separate Windows CI smoke test drives the same C# owner through Wintun using one isolated benchmark route. CI additionally tests HTTP through VLESS with the synthetic routed peer, a failed authentication attempt, and restoration.

No elevation is initiated by this class. The public per-user installer and the Connect menu remain unchanged. Before enabling system routing from the UI:

- Provision a verified helper and pinned Wintun in an installer-owned location which ordinary users cannot replace, including parent directories. Do not elevate arbitrary code, rely on PATH or trust only a hash read from a mutable runtime package. Bind the broker to the current user and process instance; no generic command endpoint.
- Wire one verified session into the existing Windows coordinator. A start acknowledgement, adapter, route or ping alone is not proof of connection. Validate actual traffic on the intended interface and verify DNS/IPv6 and route/proxy ownership across shutdown, sleep and restart.
- Keep VPN, system proxy and local proxy modes separate. Preserve existing Windows and Android user data. Do not change the public update channel in this branch.

The Windows helper workflow also stages its **tested** build inputs locally on
the runner, verifies the Wintun archive/digest and Authenticode chain, and
publishes only a CI checksum manifest. Installer distribution of executables is
not enabled by this step. Verify licenses and preserve their notices in the
installer. An installer-supplied helper digest and a protected install location
are both required before privileged launch; a mutable sidecar digest is not
a substitute.
