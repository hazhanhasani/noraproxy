# Windows UI port from signed Android Nora 0.2.44

Reference source: [NoraMainScreen.kt](https://github.com/hazhanhasani/noraproxy/blob/v0.2.44/native-vpn/NoraMainScreen.kt) and [NoraVisuals.kt](https://github.com/hazhanhasani/noraproxy/blob/v0.2.44/native-vpn/NoraVisuals.kt).

This checkpoint ports the semantic theme selector, hero hierarchy, decorative
orbit geometry and finite connection-state motion, page entrance (260 ms) and
tab indicator (240 ms). OS reduced motion bypasses those transitions. It does not
claim feature or visual parity for the location quality tools and country drill-in,
subscription groups/import dialog, or Settings categories/details. Android-only
capabilities must not be represented as working Windows buttons.

Compare the same sanitized fixtures in the official Android 0.2.44 APK and the
Windows test build at compact and maximized sizes, 100% and 150% DPI, light and
dark including live theme switches. Capture the connected/disconnected/failure
hero and theme button focus/selection, then the four tabs, profile empty/import
states, and update/privacy pages. Require screenshots or direct Windows review
before claiming the new UI matches. Desktop fullscreen, shortcut, updater and
existing connection behavior remain distinct platform checks.
