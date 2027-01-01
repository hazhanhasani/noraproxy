# Nora Dynamic Themes: Worker and owner dashboard

This component publishes bounded scene rules for the installed native renderer.
A release is inert data; there are no external asset URLs, user location records,
custom code, or runtime scripts in a manifest. The owner can stage and explicitly publish static PNGs. The dashboard presents 17 static previews built from the same seasonal
backgrounds and regional scene paths shipped with the native renderer.
The owner-only `/admin/scene-preview/<sceneId>` route uses a fixed artwork
allowlist and the same Access/CSP/no-store rules as other dashboard content.
The simulator displays the matching draft rule's published PNG when present
(with a bundled fallback), or static built-in artwork. It also retains the
deployed local Android and Windows canvas, weather/place/mode selectors,
calendar navigation, Persian and Islamic dates, and appearance overrides.
Optional colors and intensity are toggled explicitly; editing an old rule
without overrides does not insert defaults. None represents a live screenshot,
measured location or VPN connection. Scene selection in
the gallery only changes the editor; publication still requires its own
confirmed, versioned action. Rebuild thumbnails with
`python3 design/nora-dynamic-themes/export_dashboard_art.py` from the repo root.

## Local validation

From this directory, use Node.js 24 or later:

    node --test worker.test.mjs assets.test.mjs

The tests use real in-memory SQLite with a D1-shaped adapter and Web Crypto
with a key generated only for the test. They do not access Cloudflare or verify
its Access configuration. The application has no Node runtime dependencies.

## Deployment checklist (not applied by this change)

The existing integrated deployment uses `entry.mjs` with its publisher
Durable Object and weather authority. For an update of that live Worker,
preserve its existing entry module, bindings, migration tags, configuration,
weather settings, and all unchanged modules byte-for-byte; never substitute
the development entrypoint wholesale. The standalone `worker.mjs` can still
serve a separate theme-only Worker if configured by the owner. Do not add a
new paid Worker, database or Durable Object resource for this update. Configure a Worker/custom domain that the
owner controls, and the Cloudflare Access self-hosted application on **both**
`/admin` and `/admin/*`, allowing only the exact owner's verified identity.
Public `/v1/themes/manifest.json` must not be behind an account-level Access
policy. Follow the [Cloudflare CLI](https://developers.cloudflare.com/cf/),
[Cloudflare Access](https://developers.cloudflare.com/workers/configuration/cloudflare-access/)
and [Cron Triggers](https://developers.cloudflare.com/workers/configuration/cron-triggers/)
documentation. Set a current compatibility date and a `*/5 * * * *` (UTC)
Cron Trigger. Confirm the existing account plan before adding resources.

Bind an explicit D1 database as `THEME_DB` and apply `schema.sql` and additive migration `assets.sql`. Do not
reuse application/VPN or report databases. Configure the exact Access
application audience as `ADMIN_AUD` and authenticated owner's email as
`OWNER_EMAIL`; do not collect extra group or device information. The Worker
uses Cloudflare's trusted invocation context, not a request header claiming
an identity. Set `THEME_KEY_ID` and provision `THEME_SIGNING_PKCS8` as a
Worker secret using the approved key-management process. The secret is the
unpadded base64url representation of the PKCS#8 binary private key for the
P-256 public key pinned for that ID by both clients. Never commit or log
the key, copy it into a review environment, or enable an unpinned production
signer. Test with a separate test key. Clients need the public key only.

For staging, confirm the unauthenticated manifest request is public but the
dashboard HTML, dashboard JavaScript, state and every mutation are denied
both directly and via an alternate Worker route without the correct Access
identity. Confirm the owner's authenticated dashboard can publish a harmless
scene and that both test clients independently verify it. Confirm disabled
Workers preview URLs and no unnecessary route aliases. Avoid request logging
for any public endpoint that may carry user-supplied metadata; the manifest
requires no user geography, body, cookie or query parameter. Use sanitized
service-level availability metrics if enabled. Never add a location input
or provider API for users to the Worker as part of this component.

D1 stores one draft and one scheduled immutable snapshot, an active signed
envelope, and publication history. Each native updater should use bounded
foreground requests, cache the last verified manifest, and add jitter to
refresh; the Worker returns an ETag with 60-second caching of the current
public revision. The [Workers Free limits](https://developers.cloudflare.com/workers/platform/limits/)
and [D1 Free limits](https://developers.cloudflare.com/d1/platform/pricing/)
are shared: public traffic still counts toward Worker requests even if a
client receives 304. D1 Free currently includes 5 million rows read and
100,000 rows written per day, and Workers Free 100,000 requests per day,
at the account level. The component requires no KV or R2 in this increment.
Do not switch plans, enable billed storage, provision resources, or deploy
on production without the applicable authorization and verified configuration.

## Wire protocol

`GET /v1/themes/manifest.json` carries a JSON object with exactly
`schemaVersion: 1`, `keyId`, `payload`, and `signature`. The last two
fields are unpadded base64url. Verify using the public key pinned for
`keyId` and library-standard ECDSA P-256/SHA-256 before parsing the payload.
The signature is exactly 64 bytes, IEEE P1363 `r || s`, not ASN.1 DER. Validate
the exact decoded UTF-8 bytes; do not generate new bytes by parsing or
reserializing before verification. The verified payload contains
`schemaVersion: 1`, an increasing integer `revision`, UTC RFC 3339
`issuedAt` and `expiresAt`, and `rules` (zero to 64 entries). Each rule has
a unique lowercase slug `id`, built-in `sceneId`, inclusive `startsAt` and
exclusive `endsAt` UTC, integer `priority` (0–100), and optional uppercase
two-letter `country`, lowercase slug `region` and `city`. Region and city
filters are permitted only with a country filter. No unknown fields.
The Worker limits a window to 366 days and refuses invalid Gregorian dates.
The HTTP endpoint returns 404 before first publish or after expiration.

Rollback copies the selected **rules** into a newly signed higher revision.
It never replays the old signed envelope. Emergency disable removes a
selected rule or signs an empty rule set, and cancels pending publication.
The built-in fallback is client owned and intentionally remains available.
An offline client cannot receive a revocation immediately; signed expiry
is 30 days. The existing publisher alarm is re-armed after successful owner publication changes; a failed alarm arm retains read-triggered recovery. Scheduled checks renew the envelope in its last seven days
without altering the rule date windows. The dashboard marks publish times
in UTC and makes schedule snapshot behavior explicit. Recheck admin
state after network failure before retrying any change.

## Scope and security notes

The signed manifest proves authenticity and integrity, not that ordinary
users' release history can be queried. The only remotely selected native
code paths are preinstalled scenes. The manifest contains aggregated
audience filters defined by the owner, not a record of where any user was.
Public requests never select a scene on the server. The public route does
not accept geographic parameters, and there is no telemetry route.

## Static asset library

The Access-protected `/admin/assets` page stages, previews and explicitly
publishes immutable PNGs. It does not import URLs, SVG, JPEG, animation, or
metadata. To upload, export a non-interlaced PNG in 8-bit RGB/RGBA with no
metadata (allowed chunks: IHDR, IDAT, IEND); at most 256 KiB and at most
1024×1024 pixels. The Worker checks signature, dimensions, PNG chunk CRCs,
decoded byte count/filter rows, and content digest. The digest is standard
SHA-256 over the original verified bytes, chosen by the Worker. The 48-image
cap limits raw graphic storage to 12 MiB; no image is silently evicted. Use
only purpose-made graphics intended for public distribution, not photos that
could identify a user or reveal private information.

New image bytes are private and never readable through the public API until
the owner explicitly publishes them. Publication makes the exact content
available at `GET /v1/themes/assets/<sha256>.png` with an immutable cache
policy. There is no replace or delete operation in this increment: publishing
is not reversible, and removed links would not revoke bytes already cached.
Versioned rules can be rolled back without losing the immutable graphic. The rule validator permits an optional `asset` SHA-256 digest and accepts
only previously published PNGs on draft save, with a bound of four distinct
images per set of rules. The dashboard preserves existing optional rule
overrides during edits. The native runtime verifies referenced bytes before
accepting a new manifest; the artwork displayed here is a static preview.

The [D1 Limits](https://developers.cloudflare.com/d1/platform/limits/)
document the 2 MB row/Blob ceiling; this component uses approximately
one-eighth of that per asset. D1 converts array buffers to BLOBs and returns
byte arrays, as documented in the [Binding API](https://developers.cloudflare.com/d1/worker-api/).
No KV or R2 is required for this bounded library. Staging must verify the
largest permitted input and CPU/latency with the account's real Workers
limits and a non-production D1 binding before production deployment.
