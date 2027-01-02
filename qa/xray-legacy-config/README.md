# Legacy Xray custom JSON compatibility

Use only the synthetic fixtures in `tests/fixtures/xray-custom-legacy-equivalence.json`. The app adapts strict, single-endpoint legacy settings at runtime without rewriting the saved raw profile. Multi-endpoint/user, mixed/unknown fields or removed security features require explicit review; they never become an ordinary direct route.

On 2027-01-02 the old and new exact Xray source versions produced byte-identical deterministic **proxy configuration protobufs** for all eight fixtures (authenticated/unauthenticated SOCKS and HTTP, VLESS, VMess, Shadowsocks and Trojan). This is parser equivalence, not proof of live network interoperability. See `equivalence-proof.json`.

Reproduction:
1. Use Kotlin compiler 2.0.21, JVM 17 and Gson 2.15.0 to compile `native-vpn/NoraLegacyCustomConfig.kt` with `Export.kt`; invoke `com.v2ray.ang.ui.main.ExportKt <fixture-file> <flat-output>`.
2. In two disposable Go 1.27.5 directories copy the exact official AndroidLibXrayLite `go.mod` and `go.sum`: old commit `2588aa7d8eb8879a05ba98f263d13faf4facdaf1` (Xray `676eaf66f8f0`), new `3cb2f5d29ed0d70e55749a41c2e5b4eedf4e8a75` (Xray `b1ed35bdafa1`). Old lock SHA-256 `847ea212809db83359836b8011f9078bae275fbaa1e42f6b4bc1a7c3d8e35887`, `bf487366a5abeca5255cf7bf9370a7f4017604d698f013c55579aef47d163eca`; new `845e3dc4d53b72066e2cacf5eac744a6180950ee88b3beea512cc76bde0981b1`, `1e90631f5c9c814b2e1d6a0e1e2eadcefbc826407da346269c6f3627cd69b839`. Copy `compare.go` into each; execute `go run -mod=readonly compare.go <absolute-input-path> > proof.txt`. Use the original fixtures for old and flat output for new. Check the lock files are unchanged.
3. Run `python qa/xray-legacy-config/compare_proofs.py <fixture-file> <old-proof> <new-proof>` and compare the resulting manifest with `equivalence-proof.json`. Both Go commands must exit successfully; comparator accepts only expected deprecation warnings and all exact named digests.
