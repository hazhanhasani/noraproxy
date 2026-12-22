# Nora weather Worker: private staging composition (not deployed)

`staging-worker.mjs` is a Cloudflare module Worker entrypoint with the existing named SQLite `NoraThemeWeatherAuthority` export. There is intentionally no Wrangler configuration, namespace migration, public route, production mode, real credential, or enabled secret in this repository. Importing the module does not contact MET Norway. Local tests use synthetic JSON, cache, access context, and namespace doubles.

## Stage-only preconditions

| Runtime setting or binding | Required value |
| --- | --- |
| `NORA_WEATHER_MODE` | `staging-enabled` exactly |
| `NORA_WEATHER_PLAN` | `workers-free` exactly, only after confirming the existing account is on Workers Free |
| `NORA_WEATHER_STAGING_SAFETY` | `verified-singleton-budget-v1` exactly, set only after isolated coordination, alarm, perimeter, and quota checks |
| `NORA_WEATHER_ORIGIN` | A canonical, dedicated origin such as `https://nora-theme-weather-staging.<account>.workers.dev`, without a trailing slash, custom port, or URL parameters. It is not the main Nora admin or app domain. |
| `NORA_WEATHER_ACCESS_AUDIENCE` | Actual 64-digit Access application AUD from the dedicated stage app |
| `NORA_WEATHER_STAGING_OWNER` | Exact owner email on that app, checked from trusted `ctx.access.getIdentity()` |
| `NORA_THEME_WEATHER_AUTHORITY` | The single SQLite Durable Object namespace bound to `NoraThemeWeatherAuthority`; never a name-per-colo or name-per-cell |

These settings attest to verified operator decisions; they do not upgrade a plan, demonstrate safety by themselves, or query billing. Missing or nonexact values prevent any upstream work. Protect every stage hostname and preview with an owner-only Cloudflare Access application and verify that the actual Cloudflare-injected audience matches. The Worker does not trust incoming identity headers and never returns or forwards Access identity, cookies, or authorization. The internal cache key path is not a fetch route, and only `POST /v1/weather` may reach the gateway. An absent, wrong, or unavailable Access context cannot reach cache, authority, or MET. The stage must not be used by a public native client or be repointed to the existing release/admin Worker.

## Data handling

The gateway receives the existing canonical 0.25° cell and sends only a normalized forecast to an authorized staging request. No logs, telemetry hooks, request headers forwarded from the caller, location history, Durable Object weather payloads, or provider credentials. Treat both the coarse tile and owner email as sensitive; disable routes' payload/URL logging and auditing of cell or Access values. A successful response includes `X-Nora-Weather-Attribution: MET Norway (CC BY 4.0)` and the standard license link; integration still needs visible attribution, disclosure of coarse cell transmission, and optional foreground consent. This stage is a bounded test service, not an always-available weather dependency.

Cloudflare's Cache API is data-center local and only an advisory cache. The staging wrapper accepts cache keys on the dedicated origin and canonical tile path, and stores only validated normalized, nonempty weather plus the provider validator and timers. It clamps shared retention to the earliest of HTTP freshness, remaining current forecast hour, and a one-hour cap; drops expired/malformed/oversized/no-data entries, never cold-stores old forecasts. This stricter staging setting can reduce 304 cache hit rates, but the coordinator remains authoritative for expiry embargo even when the cache drops a tile. Typed responses are client no-store. There is no duplicated cache namespace, raw provider body archive, history, or fallback uncoordinated fetch path.

## Operational acceptance before enabling

1. Confirm the exact Workers Free account, fixed quota behavior (fresh date/plan), and no paid toggles. Also verify the selected Access protection is available without charges. If any cannot be verified, keep the stage disabled; never change billing automatically.
2. Keep the staging ingress private. In isolated runtime tests with a synthetic provider, verify Access across all routes and unauthenticated previews, same single named authority across colos/update paths, bounded resource load and stable alarms under denial/failure. Put an owner-only perimeter request budget in front of this stage; gateway denial still consumes runtime requests, while the coordinator limits provider starts only.
3. Verify that every upstream attempt is behind the same coordinator, and verify no direct production traffic paths, duplicate namespaces or unobserved variable forwarding. Stored coarse state must expire via cache TTL and authority alarm; an unresolved global hold must not be cleared or bypassed automatically.
4. Only after those checks may the owner explicitly enable a real private-stage provider test with a synthetic permitted area, no user device coordinates. Stop and fall back to the offline appearance on quotas, revocation, provider failure, disabled stage, or missing coverage. No public activation is approved by these tests.

Run: `node --test services/theme-weather/staging.test.mjs services/theme-weather/coordinator.test.mjs services/theme-weather/gateway.test.mjs` on Node 24, plus `node --check services/theme-weather/staging-worker.mjs`. These checks do not prove account plan, actual Cloudflare runtime behavior, multi-colo load, privacy configuration, or provider acceptance.

Official references: [Cloudflare Fetch handler](https://developers.cloudflare.com/workers/runtime-apis/handlers/fetch/), [Cloudflare Worker Access context](https://developers.cloudflare.com/workers/configuration/cloudflare-access/), [Cache API locality](https://developers.cloudflare.com/workers/runtime-apis/cache/), [SQLite Durable Objects and plan limits](https://developers.cloudflare.com/durable-objects/platform/pricing/), [MET Norway service terms and traffic discipline](https://api.met.no/doc/TermsOfService). MET requires identified attribution/contact and limits aggregate traffic; don't run a live synthetic/load test against its provider endpoint.
