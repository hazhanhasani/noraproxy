# NoraProxy Official Website

A modern, Persian-first, RTL-responsive landing page for the
[NoraProxy Android and Windows VPN](https://github.com/hazhanhasani/noraproxy).
Built with plain HTML, CSS and JavaScript. No npm, CDN, cookies or analytics.

## Live address

Once GitHub Pages is enabled and its deployment succeeds:

**https://hazhanhasani.github.io/noraproxy/**

## One-time setup

The repository administrator needs to enable Pages once:

1. Open repository **Settings → Pages**.
2. Under **Build and deployment**, choose **Source: GitHub Actions**.
3. Open **Actions → Deploy NoraProxy Website**, then select **Run workflow**
   on **main** if it has not already deployed.

Subsequent edits under `site/` on `main` redeploy the site automatically via
`.github/workflows/pages.yml`. The website workflow is separate from the
Android APK/signing workflow and does not publish APK releases.

## Platform-specific releases

The site reads one public GitHub release feed and selects Android stable
and Windows stable/preview independently. It requires exact repository
asset URLs and matching SHA-256 sidecars. Android fallback points to the
verified 0.3.8 release; Windows fallback is the explicitly labeled 0.2.6
preview. Fresh Windows previews need both installers and sidecars. Do not
advance the static fallback until the corresponding release is verified.
The site cannot verify Authenticode in the browser.

The logo is copied from `native-vpn/assets/nora_icon.jpg` at deploy time.

## Local checks

    python3 -m unittest discover -s tests -p 'test_site.py' -v
    node --test tests/site_release_catalog.test.mjs

## Scope

Website content is informational. It does not host VPN traffic,
subscriptions, signing keys or APK mirrors. See [`LICENSE`](../LICENSE)
for open-source license and upstream attribution.

## APK picker and preview

The interactive preview uses fixed examples and never reads device or connection data.
The APK selector defaults to the universal package. Each smaller file must have an exact
matching release URL, a smaller size and a matching checksum asset. Older releases
with one universal APK remain supported. The two WOFF2 weights under fonts/ are
compressed from the Android Vazirmatn fonts and retain their OFL license.

The Pages validation job runs tests/site_browser.py against a local copy of the
site with mocked GitHub responses. The screenshot artifact contains sample data.

## Public Android update catalog

The Pages deployment builds `/noraproxy/android-release-catalog.json` from the
official repository's public Releases metadata using the temporary read-only
Actions token. It publishes only canonical Android stable/beta tags with
all five exact APK/checksum pairs, sizes and available SHA-256 digests, and
current release notes; no credential leaves CI. Invalid latest-track
metadata fails the deployment rather than silently promoting an older tag.
The existing Pages pipeline runs on trusted main website changes and after
a successful native workflow dispatch from this repository's main. This
ordinary static HTTPS JSON is intended as a resilient metadata mirror; APKs
still come exclusively from the official GitHub Releases and the Android app
must verify digest, signer, package, native ABI, version name and increasing
version code before the OS installation confirmation.
