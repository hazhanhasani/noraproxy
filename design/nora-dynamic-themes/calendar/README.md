# Nora Calendar reference and curated seed

This is an offline reference and a separate integration input—not a shipped app calendar, an observed moon calendar, legal holiday advice, a VPN permission gate, or a new admin/transport path. The native first slice already resolves **Yalda, Nowruz and Gregorian New Year**; those IDs are reserved rather than defined twice. A native adapter must merge these candidates with its built-in events with one documented priority policy before enabling them. Color IDs refer only to bundled decorative palettes. They cannot recolor control or VPN status surfaces.

## What evidence is being used

| Seed entry | Evidence and scheduling decision |
| --- | --- |
| Earth Day | [UN General Assembly A/RES/63/278](https://mandates.un.org/mandate/A/RES/63/278): April 22. Global decorative day. |
| Sizdah-be-dar / Nature Day | [Government nomination filed with UNESCO](https://ich.unesco.org/doc/src/30758.pdf#page=7) documents the thirteenth day of Farvardin. Use Persian local date, and represent both names with a single event. Iran only in the first catalog. Do not hard-code April 2. |
| Sadeh / Sada | [UNESCO inscribed element](https://ich.unesco.org/en/RL/sadeh-sada-celebration-01713) describes January 30 and the Iran/Tajikistan manifestations. This seed uses that documented Gregorian day as a decorative window; not a legal holiday declaration or guarantee about every community's practice. |
| Kurdish Newroz | [Kurdistan Regional Government representation](https://sweden.gov.krd/hogtider/) identifies March 21; [KRG's 2026 calendar](https://gov.krd/english/hot-topics/krg-calendar/krg-calendar-2026/) contains a separate multi-day holiday. Seed selects the first day as an editorial window, only with a supplied Iraq / Kurdistan Region coarse region ID. It neither infers ethnicity nor extends a local public-holiday schedule across national borders. |
| Christmas and US Independence Day | [US OPM statutory date list](https://www.opm.gov/frequently-asked-questions/pay-and-leave-faq/pay-administration/what-are-federal-holidays/) lists December 25 and July 4. Schedule the calendar dates only in this US-scoped seed, not an observed federal workday or a religious inference. |
| Halloween and Valentine's Day | [Library of Congress historical collections: October 31](https://www.loc.gov/item/today-in-history/october-31/) and [February 14](https://www.loc.gov/item/today-in-history/february-14/). First seed is US-only. The 18:00 local Halloween start is an editorial choice, not a convention asserted by the source. |
| Chaharshanbe Suri and Mehregan | [UN Nowruz background](https://www.un.org/en/observances/international-nowruz-day) documents the Iranian tradition; [UNESCO Mehregan decision](https://ich.unesco.org/en/Decisions/19.COM/7.b.11) documents a regional harvest window, not one universally transferable festival day. Both are managed templates. Do not extrapolate an exact civil rule or broadcast the UNESCO window for a full month. |
| Ramadan, Eid al-Fitr, Eid al-Adha, Eid al-Ghadir and Ashura | No Gregorian dates are embedded. [Saudi Press Agency's Ramadan crescent process](https://www.spa.gov.sa/en/N2270059) documents an example of authority-driven observation; it is not a worldwide authority. [KRG local calendar](https://gov.krd/salnama-2026/) identifies lunar-based entries as estimates. For all five templates, the owner must supply a new, verifiable local source and exact interval for the intended audience. Eid al-Ghadir deliberately has no static calendar reference until local evidence is supplied. Emergency removals/corrections require reissued approved input. |
| Regional remembrance and Nora brand | No date prescribed. Use a specific local source for remembrance, or an explicit editorial brand authorization. A remembrance always uses a static palette, no flashing, sparks, or celebratory effects. |

A source in the seed documents the date or tradition and never asserts a user's religion, ethnicity, or celebration habits. The source status of a managed interval is a provenance label, not proof of crescent observation. Do not promote a published estimate to a local announcement. Calendar overlays are decoration, and cannot affect VPN, notifications, location permission, or advertising.

## Contract

- **Recurring data:** a bounded civil interval `[startMinute, endMinute)` on a Gregorian or Persian day in the device's supplied IANA time zone. Start inclusive; end exclusive. Validate the actual calendar in the runtime (including explicit Persian capability). A missing or invalid zone suppresses civil recurrences, not UTC-dated managed events. Same local wall-clock window applies during DST; repeated wall-clock minutes have the same active membership.
- **Managed data:** template IDs have no recurrence. Admin supplies `{id,scope,startUtc,endUtc,sourceUrl,sourceStatus}`: canonical whole-second UTC strings ending in `Z`; duration at most 45 days; exact scoped half-open interval. If an authority specifies a local civil time, the admin converts it using the intended IANA zone before signing and can revise it via a new published manifest. An authoritative HTTPS citation is required for each activation (URL checks here are syntax only; publisher verifies provenance and native clients must rely on signed managed data, not on trusting arbitrary URLs). Missing managed dates render nothing. Same-template same-scope overlapping ranges fail validation. More specific scopes can coexist with general ones and use the same priority rules. No global religious or remembrance override.
- **Geography:** match supplied normalized `{country,region?,city?}`. Product region identifiers use stable lowercase slugs; `{country:"IQ",region:"kurdistan-region"}` is not an ISO subdivision code. No geographic context means only genuinely global civil rules or an explicitly global brand schedule can activate. Never use IP, VPN endpoint, locale, calendar preference, or nearby city guessing to derive a scope, ethnicity, or faith. No coordinate data is taken or stored by this reference.
- **Precedence:** higher priority; then exact geographic specificity (city > region > country > global); then ordinal stable event ID. Highest tier reserved for remembrance; no celebratory layer from a lower-ranked event overlaps the winning remembrance.
- **Assets and privacy:** fixed palette/motion IDs only, no external assets or links fetched at render time. Source metadata is for editors and audits. The calendar selector does not log, contact services, or maintain history.

Run the eight reference tests from repository root:

```sh
node --test design/nora-dynamic-themes/calendar/calendar-reference.test.mjs
```

The test's managed dates, URLs, and geography are synthetic examples for boundaries and priority. They are not a publication file.
