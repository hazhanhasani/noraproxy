# Nora Android settings redesign
- Replace the mobile settings index slab with a Nora visual entry, grouped network and support shortcuts, and direct access to the settings that already exist.
- Replace the inherited Android engine screen's accordion scaffold with a Nora landing screen and one focused editor per category. Keep its VM, preferences, field payloads, validation, conditional rows and settings intents. No VPN runtime or profile changes.
- Patch only pinned mobile UI; guard each known boundary and category and exercise the transform with source-contract tests.
- Extend the existing isolated emulator smoke to exercise opening the engine, navigating into a category, and returning through the Android back stack. Use hosted Gradle/emulator CI on the review branch; do not announce a release.
