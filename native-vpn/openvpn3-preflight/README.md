# OpenVPN 3 host preflight (not shipped)

The first core evaluation targets [OpenVPN 3 Core 3.9](https://github.com/OpenVPN/openvpn3/tree/10c6a56cb17fd015a2d24953c3c42145bbcdea58), pinned by commit. The [upstream license](https://github.com/OpenVPN/openvpn3/blob/10c6a56cb17fd015a2d24953c3c42145bbcdea58/LICENSE.md) offers AGPLv3 or MPL 2.0; dependencies and notices need a separate exact distribution audit. Unlike upstream's Python SWIG CMake target, this workflow links the C++ client API directly. Ubuntu ABI/dependency resolution is not an Android build. No product binary or CI artifact is distributed, and the companion stays in place.

Next Android gate: lock exact NDK, Asio (including any upstream patches), LZ4 and TLS versions before creating an Android shared library; run a JNI load/preflight on two supported ABIs. The Android branch in upstream ovpncli selects its TUN builder; forward protection to VpnService before transport use, fail on rejected protection, and require explicit one-owner transfer of the established TUN descriptor; verify closure on cancellation, failure, and disconnect. Only a separate isolated peer test transferring payload through the resulting TUN can establish connectivity. Do not equate profile acceptance with a successful VPN connection.

The standalone descriptor proof uses a POSIX pipe to verify that cancellation closes
an untransferred descriptor and that a successful one-time transfer remains usable.
CI also cross-links that proof for Android arm64/API 24. This does not link OpenVPN
for Android, call JNI, establish a TUN interface, or change the companion path.

A separate CI step builds OpenSSL 3.5.10 from its pinned official source
(commit `938b2b47eb2a7c2d12fd0f23aa14b560249883ca`, Apache-2.0) with the Android NDK,
then statically links it into the actual OpenVPN 3 arm64/API 24 offline evaluation
executable. The runner checks the ELF architecture and OpenVPN profile evaluator
symbol. Compression is not enabled in this experimental Android build.
This binary is not distributed, invoked on a device, wired to JNI, or included in the APK.

The CI-only JNI bridge exports precisely one entry point for fixed synthetic profile
evaluation. Host JVM calls it directly; the Android ARM64 shared library is
cross-linked and inspected for that export only. It is not run on an Android device
and is not bundled into the application.

CI also runs the x86-64 offline evaluator on a disposable Android 15 emulator.
Its one-run sample APK uses a throwaway test certificate, declares no permissions,
and is never uploaded. Wi-Fi and mobile data are disabled before the fixed JNI call.
This validates the Android JVM/library path only, not a tunnel, VPN permission, or traffic.

A separate CI-only APK asks Android's own VPN consent, limits its TUN to the app
and a single reserved destination, invokes the OpenVPN client protection callback
through JNI, rejects a bad session token, protects a real UDP socket without
connecting or sending, then closes the detached Android TUN descriptor natively.
It is never shipped; no VPN server, DNS or positive tunnel traffic is tested.
