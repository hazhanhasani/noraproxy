# Nora theme weather gateway adapter (not deployed)

This directory contains a Fetch API adapter and tests, not a Worker entry point or deploy config. It does not register a route, open a paid plan, read a secret, or provision Cloudflare resources. Tests supply fake MET responses, cache and leases. Run `node --test services/theme-weather/gateway.test.mjs` (Node 24). The checked-in gateway depends on `design/nora-dynamic-themes/climate-reference.mjs`.

## Client contract

- `POST /v1/weather` on the designated origin, `Content-Type: application/json`, body serialized exactly as `{"cell":"y509-x0918"}`. There are no optional fields, URL query parameters, device IDs, or credentials. For locally rounded and consented 0.25° coordinates, encode latitude index `(latitude+90)*4` as three decimal digits, longitude index `(longitude+180)*4` as four. Normalize +180° to -180°. At the poles use longitude index 0720 only (zero degrees). Send nothing before the foreground OS permission and request disclosure; discard location state after loss/revocation.
- A 200 body has `schemaVersion:1`, `provider:"met-no"`, `validUntilMs` (UTC epoch milliseconds, exclusive), and four typed weather attributes: `condition, precipitation, temperature, wind`. Individual properties can be null. A 204 means use the calendar/season/clock theme. Disabled dependencies give 503 without trying the provider; malformed input gives 400. All outbound client responses are `Cache-Control: no-store`. Do not store a history of the returned scene or weather. Follow the client display deadline; never hold a stale weather effect after permission loss.
- Only the current provider forecast hour is considered, not a weather observation, severe-weather warning, or later forecast. Missing/dubious classifications give neutral effects. See the climate reference for dust/blizzard limits instead of inventing them.

## Provider and storage policy

Only one HTTPS origin and route can be called, MET Norway `weatherapi/locationforecast/2.0/compact`. A fixed Nora project/contact User-Agent and JSON Accept are set, redirects are rejected, only the canonical cell is sent, and the proxy neither forwards request identity nor stores/returns the raw response. Body reads are capped (64 bytes client, 512 KiB provider, 4 KiB internal state); live fetch receives a 5-second abort signal. Send MET attribution in the client (e.g. “Weather data: MET Norway, CC BY 4.0”). Tell users in the permission explanation that the rounded cell is sent via Nora to MET, and that the provider has its own access-log policy.

[MET Norway service terms](https://api.met.no/doc/TermsOfService) require identifiable calls, respecting Expires and conditional validation, at most four coordinate decimals, and aggregate traffic below 20 requests/second. [Locationforecast data model](https://docs.api.met.no/doc/locationforecast/datamodel) specifies supported weather fields. Internal cache entries contain current normalized weather, exact validated Last-Modified, and deadlines only. They are shared per tile, never associated with any person, have bounded cache retention, and use a synthetic cache key on the configured service origin that is not a served route. Do not log request bodies, internal cache keys, cell identifiers, provider URLs, or theme locality. Disable Worker sampling/tracing with sensitive data and review provider egress privacy before activation.

Requests wait at least 30 minutes per cell and not before applicable provider cache deadlines. Cached display stops on the earlier applicable forecast/HTTP freshness boundary, even when fetch pacing still prevents refreshing. HTTP Age shortens display freshness; it cannot shorten the upstream embargo. 304 may reuse only the prior typed result with original forecast interval and a valid validator; it cannot extend the weather beyond that interval. A new no-store or private response never persists that weather or validator; pacing still applies. A no-cache response is not displayed from a cache hit without revalidation. 429 and 503 apply global cooldown based on Retry-After and the defensive minimum; other failure modes return no new weather.

## Live deployment is blocked until shared admission is implemented and proven

Importing the module does nothing. Explicit configuration requires a Workers-compatible Cache interface (`match/put/delete`), upstream Fetch function, origin, and authoritative coordinator. [Cloudflare Cache API](https://developers.cloudflare.com/workers/runtime-apis/cache/) is data-center local and is **not** a throttle, single-flight lock, or authoritative state. Do not supply an isolate-local Map, KV eventual-consistency counter, stub, or process rate limit as the gate.

The required coordinator interface is `acquire(cellId, nowMs) -> null | lease` and `lease.finish({notBeforeMs, globalNotBeforeMs}) -> true` when changes are durably confirmed. It must atomically gate every request across all deployed instances, serialize provider requests for the same cell, and persist only temporary scheduling metadata (latest coarse-cell embargo/lease and aggregate counters, never weather history, raw payloads, or client information). Enforce a conservative rolling-window global start cap across egress (e.g. ≤8 in any one-second interval, not one bucket per colo) and provider-wide embargo. Treat unresolved settlements as denied; never allow the same admission to be reused or automatically retry an unproven hold. Only a positive completed settlement allows a fresh representation to be returned. The application provides no permit by default.

Before wiring a concrete service, verify the actual no-cost plan and hard ceilings, run cross-colo concurrency/partition/cold-cache and settlement-failure tests against that coordinator in isolation, set TTL/egress and no-user-data log policy, confirm accepted MET commercial attribution/aggregate traffic, and get maintainer deployment approval. That verification is not part of these synthetic tests and no production provider call was made.

### Production composition and activation

The separate theme Worker composition (`services/theme-worker/entry.mjs`) keeps
`/v1/weather` disabled, with a non-cacheable empty 503 and no provider egress,
until the owner sets the exact string `WEATHER_ENABLED=true` **and** configures
the singleton SQLite Durable Object namespace as `WEATHER_AUTHORITY`.
Missing or misconfigured dependencies are not an invitation to dispatch directly
to MET. Use the existing calendar/season/clock fallback. The setting is an
operator deployment control, not a user-facing toggle.

MET documents no-charge access for advertising-supported apps under its
[usage terms and attribution requirements](https://docs.api.met.no/doc/FAQ).
The account owner must independently accept applicable service terms before
enabling production fetches. Credit MET Norway and identify the effects as a
derived display, not a MET service or severe-weather warning. Keep the approved
singleton, and review the current
[Cloudflare Workers limits](https://developers.cloudflare.com/workers/platform/limits/)
and [Durable Object limits](https://developers.cloudflare.com/durable-objects/platform/limits/)
for the actual Free account. A binding is not evidence that the resource or
deployment is validated. The node entry tests do not contact MET or establish
production activation, cross-location behavior, or live performance.
