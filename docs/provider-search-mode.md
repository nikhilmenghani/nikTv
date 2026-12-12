# IPTV provider search mode

Implemented 2026-12-04.

Settings → Library & backup → Search, cache & initial load → **Automatic provider search** controls the behavior for the current viewing profile. It is off by default, including profiles without a saved value. The preference uses portable profile settings and participates in the existing GitHub sync and backup flows.

## Manual mode (default)

- Typing filters the device's memory/disk caches after the existing 220 ms debounce.
- Typing, changing the content-type filter, and opening Search do not fetch provider category metadata or start the delayed provider fallback.
- An unfinished cached search cannot trigger provider pagination until Search is submitted.
- Pressing Search checks IPTV when cached coverage is incomplete, even if cached matches already exist. A complete cached search can be reused; Search provider again explicitly forces a fresh lookup.
- After submission, the existing enabled-category coverage, provider pagination, recovery, and rate-limit handling remain in use. All still covers every enabled content category.

### How Stalker searches all enabled categories

For a search such as **Age of Ultron** across Movies, NikTV checks the provider’s wildcard results and each enabled movie category. Some portals omit titles from the wildcard response. Subsequent pages query only categories that still have more results. A failed category remains eligible for retry, and an unchanged page of provider IDs ends pagination for that category. Items filtered out on one page do not hide matches on a later page.

NikTV saves category progress with the query, profile and filter settings. A change to the category or parental settings invalidates the old coverage. Searches that differ only in case or extra spaces can share progress. In an offline fixture with 20 single-page categories, one five-page category and a single-page wildcard, this reduced page requests from 110 to 26 while retaining every result. Actual savings depend on the provider’s page lengths.

## Automatic mode

Enabling the switch restores the previous cache-first behavior: local preview while typing, followed by the existing 900 ms delayed provider fallback when needed. Disabling automatic search while that fallback is waiting prevents the pending request and clears its local loading indicator.

The setting applies to the shared IPTV search implementation for Stalker and Xtream, across Easy/Standard, mobile, mobile landscape, tablet, and TV layouts. It does not change Torrent or Sports search policies.

## Targeted verification

`ManualProviderSearchDeviceTest` passed all four tests on the tablet, using only a loopback fixture server:

1. Manual typing, content-type changes, and unfinished cached pagination make no provider requests; explicit submission reaches the fixture despite local matches.
2. Automatic mode restores fallback; disabling it prevents a waiting fallback from issuing a request.
3. The production settings control toggles with D-pad OK and retains focus and bounds across phone, short landscape, tablet, and TV layout fixtures.
4. The preference defaults to manual, remains profile-specific, enters the portable sync outbox, and responds to a merged remote value.

No live content provider was contacted during these tests. The normal Dev APK built successfully and was installed on the tablet. Release publication and live-provider validation were not performed for this change.
