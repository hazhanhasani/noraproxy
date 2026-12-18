# Fail-closed Windows Stable updater

The compile-time Stable layout never reads the Preview GitHub feed, offers its
EXE, downloads it, or launches it. Settings explicitly report that the Stable
updater is disabled and do not start its background timer. Review still uses
the existing Preview updater and its existing validation, untouched by runtime
configuration or environment values.

The hosted two-channel Windows smoke verifies actual compiled assemblies. A
fake HTTPS handler proves that Stable makes zero requests even when presented
with a valid `windows-preview-v*` release, while Review discovers that release.
Download and launch gates are exercised without writing or running an installer.

Keep Stable update installation disabled until a canonical signed Stable
installer, expected-publisher and timestamp verification at download and launch,
and real migration tests are in place.
