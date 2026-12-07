# NoraProxy Home Promotions

NoraProxy 0.2.41 supports a mixed home-page rotation: first-party Nora feature
promotions plus clearly disclosed commercial sponsor banners. The catalog is
public, read-only GitHub content; these banners do not use an ad-network SDK,
user profile or tracking identifier.

## Upload a Nora feature banner

1. Open `assets/ads/` on GitHub, choose **Add file → Upload files**, select a
   `.webp`, `.png`, `.jpg`, or `.jpeg` image, and commit it on `main`.
2. The [Sync NoraProxy Promotional Banners workflow](../../.github/workflows/sync-nora-ads.yml)
   scans uploaded files and updates `manifest.json` automatically.
3. New image uploads are registered as Nora feature promotions by default.
   Reopen NoraProxy after its 15-minute promotions cache interval; image-only
   changes do not require an APK rebuild, reinstall or server login.

## Add a commercial sponsor

1. Upload the sponsor artwork into `assets/ads/` and commit it on `main`.
2. Wait for the sync workflow to register the image.
3. Edit that image's entry in `manifest.json` and add the three fields below:

```json
{
  "kind": "sponsored",
  "advertiser": "نام کسب‌وکار",
  "target": "https://example.com/landing"
}
```

Keep the existing `id`, `file`, `sha`, `title`, and `enabled` fields.
The app requires a non-empty advertiser name and a valid HTTPS destination;
otherwise the commercial banner is omitted. The home strip displays a clear
label: «تبلیغ • نام کسب‌وکار». The sync workflow preserves this metadata.

## Built-in Nora promotions and rotation

Four native Nora feature cards are defined in the top-level `nativePromos`
array: Quick Settings connection tile, Smart route selection, the connection
status widget, and per-provider subscription identity. They are drawn by the
app and do not need image files.

When at least one valid sponsor is configured, rotation interleaves **two Nora
feature promotions followed by one commercial banner**. If no sponsor is
configured, all Nora feature promotions rotate normally. The rotation interval
is controlled by `rotationSeconds` (3–30 seconds).

## Artwork and safety limits

**Recommended image:** 1200 × 320 px (wide 3.75:1), compressed WebP, ideally
under 200 KiB. The maximum app download size is 2 MiB per image, and the
Android decoder accepts images up to 4096 × 2048 px. Use filenames containing
ASCII letters/digits, dots, underscores or hyphens only; no `..` sequences.

The catalog has no fixed banner-count limit. Existing display order is preserved
and new valid images are appended. Current builds load one banner at a time and
use a disk cache with a byte budget. The manifest itself is limited to 2 MiB.
Offline launches use cached images; with no valid images, the app shows a
non-clickable placeholder.

Only HTTPS destinations are allowed. Never put API keys, personal information,
subscription URLs or secrets in the manifest. Only upload artwork you are
authorized to use. The upload automation runs only for changes committed to
`main`; feature-branch uploads are not visible in the published application.
