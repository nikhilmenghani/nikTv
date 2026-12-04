# 1337x torrent source

1337x joins the existing Torrent portal source list for movies, episodes/season packs, and Advanced Search (All files, Movies, Series). It uses the shared result cards, source options, preparation dialog, player and offline-download flows. IPTV search and authentication are unchanged.

## Request flow

- One first-page search per query, using `/search/{query}/1/` for unrestricted search or `/category-search/{query}/{Movies|TV}/1/` for scoped searches. Query text is encoded as one path segment.
- Episode-specific and season-pack queries retain the repository's existing behavior.
- Search rows provide title, category, size, seeders and a detail URL. No per-row detail requests are made during search.
- Selecting a result for playback/download, or selecting a next-episode prefetch candidate, resolves its detail page to a validated magnet. Resolved magnets are cached in memory (up to 100 entries).
- All 1337x request starts share a three-second pacing gate. No automatic redirect/mirror traversal or request retries are added. HTTP 429, verification pages, unsupported pages and missing/invalid magnets are surfaced as errors while other providers remain usable.
- Only HTTPS detail URLs on `1337x.to` with a valid `/torrent/{numeric ID}/{slug}/` path are resolved. Search pages and magnets use bounded response reads and cancellable HTTP calls.

The search-row identity remains its detail URL when the magnet becomes available, so two unresolved rows cannot share an empty-hash lazy key or lose their focus target. Download workers receive the resolved magnet, rather than an HTML detail URL. Existing title/year/episode matching, seeder validation and content exclusions remain in place.

## Reference and verification

The public search-row selectors and separate detail-page magnet flow were checked against [Jackett's maintained 1337x definition](https://github.com/Jackett/Jackett/blob/master/src/Jackett.Common/Definitions/1337x.yml). No third-party plugin code is executed by NikTV.

Targeted offline tests cover query encoding and scopes; row parsing and sizes; stable identities; title/episode matching; malformed rows and content exclusions; file/media classification; valid/ambiguous magnets; destination validation; deferred resolution and cache reuse; and blocked-provider isolation without retries. Existing repository and next-episode prefetch policy tests are included.

All 43 targeted unit tests passed. `LeetxFocusDeviceTest` also passed on the tablet using the production result screen in phone and TV layout fixtures: D-pad navigation reaches separate unresolved rows, long press opens options without starting playback, Back restores the originating row, and an appended result does not displace focus. Device fixtures do not select Play or Download and do not contact providers.

The provider is an HTML integration: live availability depends on the site's responses and network access. Fixture tests validate the integration contract, not live peer availability or the ability to satisfy interactive browser verification. The browsing tool could not reach the live search page during implementation; no bypass or mirror probing was attempted.

## Result provider filter

The source-result screens (TMDB movie/episode lookup and Advanced Search) have an **All providers** dropdown. Selecting a provider filters the already-fetched results locally, including results whose hash was found by multiple providers. Changing this filter never issues a new search.

Providers that returned no matches or failed remain selectable. Each choice shows its match count, searching state, or unavailable state. Selecting a failed provider shows its reason beside the filter, rather than requiring the user to scroll past other providers' results. HTTP 403 and 503 messages retain the actual status and do not claim to prove that a browser challenge was the cause.

For direct testing, open **Search torrent websites** from the Torrent portal's three-dot menu, submit a query, then select **1337x** in the result filter. This advanced search avoids TMDB title/year matching; selecting a TMDB movie instead performs the existing title/year and seeded-source checks. Filtering cannot resolve a blocked provider request.

The user confirmed that NikTV must remain device-only. No Jackett service, Torznab configuration, or browser-verification bypass is installed or required. Live 1337x access remains unverified/blocked on the reported device; an offline parser test is not evidence that the website accepts requests from NikTV.

Provider-filter verification: 43 targeted unit tests passed, including merged-provider matching, failed/zero-result provider choices, pending status and exact HTTP 403/503 reporting. The production Advanced Search result screen passed the tablet device regression in phone portrait, mobile landscape, tablet and TV layout fixtures. It covers D-pad entry, selecting a blocked provider, unchanged trigger bounds, returning from the popup, reopening on the selected option, restoring All providers, and navigating into results. A fresh popup entry policy fixes the initially detected reopening-focus regression.
