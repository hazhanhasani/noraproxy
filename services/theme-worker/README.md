# Nora Dynamic Themes: Worker and owner dashboard

This component publishes bounded scene rules for the installed native renderer.
A release is inert data; there are no external asset URLs, user location records,
custom code, or runtime scripts in a manifest. Uploading graphics, comparing
real Android and Windows screenshots, and weather simulation are not provided
by this increment. The dashboard's simulator shows the matching draft scene
and a static palette sample, not a render of either app.

## Local validation

From this directory, use Node.js 24 or later:

    node --test worker.test.mjs

The tests use real in-memory SQLite with a D1-shaped adapter and Web Crypto
with a key generated only for the test. They do not access Cloudflare or verify
its Access configuration. The application has no Node runtime dependencies.

## Deployment checklist (not applied by this change)

Use a separate, direct Worker entrypoint, `worker.mjs`, not a Worker Static
Assets router or service binding. Configure a Worker/custom domain that the
owner controls, and the Cloudflare Access self-hosted application on **both**
`/admin` and `/admin/*`, allowing only the exact owner's verified identity.
Public `/v1/themes/manifest.json` must not be behind an account-level Access
policy. Follow the [Cloudflare CLI](https://developers.cloudflare.com/cf/),
[Cloudflare Access](https://developers.cloudflare.com/workers/configuration/cloudflare-access/)
and [Cron Triggers](https://developers.cloudflare.com/workers/configuration/cron-triggers/)
documentation. Set a current compatibility date and a `*/5 * * * *` (UTC)
Cron Trigger. Confirm the existing account plan before adding resources.

Bind an explicit D1 database as `THEME_DB` and apply `schema.sql`. Do not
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
is 30 days. Scheduled checks renew the envelope in its last seven days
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
