# Search quality and efficiency audit

Reviewed `2602abb2` plus the pending history-retention and search-editing changes.
This review adds no production search changes. Fire TV and other devices were not
accessed. All probes used synthetic data, Gradle offline mode and the loopback-only
network guard; no content provider was contacted.

## Findings in recommended order

### 1. Apply enabled-category eligibility to every result source

The intended scope is every enabled category in the selected profile/portal.
`NikTvViewModel.filterCategories` restricts category discovery, and the pending
known-history/My List candidate path checks enabled category IDs. However, local
catalogue/prior-query rows and wildcard results are not uniformly subject to that
same check. `XtreamContentProjection` applies sensitive/language/subcategory policy
but not the generic `categoryFilters` selection.

An offline probe supplied enabled category A, a cached result from disabled B and
the normal final state projection. B remained visible. The local-search and
wildcard publication paths also lack a common generic-category predicate.

Use one result-eligibility policy for memory, Room, prior queries, history,
favorites and provider responses. Include profile, portal, type, parental policy
and category selection. Specify how unknown category IDs are resolved/presented
before claiming a result has passed a category filter. Verify A/B cache changes,
wildcard rows and unknown-category cases without discarding legitimate sources.

Evidence: `NikTvViewModel.kt` `filterCategories`, `localSearch`, `fetchGlobalSearch`;
`XtreamContentProjection.kt` `project` and `XtreamContentGate.allows`.

### 2. Use independent category cursors for Movies/Series searches too

Global All search has independent per-type/category cursors and durable
checkpoints. Movies/Series with All categories still call
`searchAllCategoryPage`, requesting the same page number for every category.
When one category has more pages, already exhausted categories are revisited.
The per-page completed map saves retries within that page; it does not carry
terminal-category knowledge across pages.

Controlled production-helper probe:

- 20 categories end on page 1, one category has five pages, wildcard ends on page 1.
- Current scoped helper: 110 page callbacks.
- Required work with independent cursors: 26 callbacks.
- All five pages of the long category remain required. Reducing scope would be incorrect.

These are synthetic callback counts, not live HTTP traffic, a measured provider
quota or a percentage claim for the complete app. Share the cursor planner with
scoped searches and retain failed-page retry, raw-ID repeat detection and late matches.

Evidence: `AllCategorySearch.kt:14–47`; `NikTvViewModel.fetchSearchPage`;
`GlobalSearchPager.kt`.

### 3. Fix TMDB title-search pagination in the Torrent portal

`TorrentSearchRepository.titles` requests `/search/movie` or `/search/tv` without
a page cursor, returns only a list and discards page/total-pages metadata.
`TorrentPortalViewModel.search` replaces `titles` with those lists; its collection
pagination is a separate path. There is no continuation route for later title-search pages.

Return paged title results, retain separate Movies/Series cursors for Home search,
and append through the existing stable-key/focus pagination behavior. Test a
page-2-only match, uneven movie/series pages, filtered unreleased titles, retry and
return from details. A filtered page must not imply that later pages are absent.

Evidence: `TorrentSearchRepository.kt:59–86`; `TorrentPortalViewModel.kt:901–935`;
the collection-only load-more branch in `TorrentPortalScreen.kt`.

### 4. Finish the edit-session request policy

The pending typing safeguard defers query-preview work while the editor is active.
It does not own `loadSearchCategories`, which is launched separately by opening
Search/changing type. With automatic mode enabled and empty category caches, that
path can still request provider categories while editing.

This is an uncovered request-policy path, not a reproduced cause of the Fire TV
typing/focus problem. Existing typing tests preload categories and do not exercise
the cold-category branch. Add a cold-cache/automatic-mode loopback regression,
and give query execution and category discovery the same cancellation/submission
owner. Preserve the manual default and explicit advanced automatic setting.

Evidence: `NikTvViewModel.kt` `openSearch`, `setSearchType`, `loadSearchCategories`,
`setSearchInputEditing`; `ManualProviderSearchDeviceTest` fixture setup.

### 5. Use verified catalogue coverage before making provider requests

`SearchCatalogCache.completedCategoryIds` exists, but the explicit search decision
uses completed query-cache coverage instead. A newly submitted query may therefore
search Stalker remotely despite having a complete local category catalogue.

Plan requests per enabled category. Reuse only fresh, verified-complete category
snapshots, and search every uncovered category. Expose per-category freshness:
the maximum timestamp of all cached buckets cannot certify every bucket. Keep
query-specific negative-result TTL/checkpoints separate from catalogue coverage.

Evidence: `Models.kt` `SearchCatalogCache`; `CatalogDatabase.search`;
`NikTvViewModel.search` and `cacheFirstSearch`.

### 6. Reduce ranking and index rebuilding

`rankSearchResults` normalizes query/title and calls `titleKeywordScore` inside the
sort comparator. Scoring itself repeats tokenization/matching. A local prototype
computed those exact existing scores once per distinct result and then sorted
lightweight score records. It preserved the complete ordered output for the fixture.

| Synthetic broad-query matches | Current median | Precomputed-score median |
| --- | ---: | ---: |
| 500 | 16.22 ms | 1.55 ms |
| 2,000 | 56.21 ms | 3.98 ms |

Four alternating-order timed samples per treatment after warmup, shuffled generated
titles, desktop JVM. This isolates ranking; it is not an Android frame-time,
allocation, network or whole-search benchmark. More varied language/tie/duplicate
fixtures are needed before replacing production scoring.

Separately, `catalogueTitleIndex` has one slot. All scans Series, Movies and Live TV,
replacing that slot each time; subsequent All queries rebuild all three normalized
title lists. Keep bounded per-portal/type indexes tied to source-list identity.
The current index avoids repeated normalization but still scans O(N) titles;
consider token/FTS indexes only with equivalent partial-word semantics and measured
memory benefits. Do not replace it blindly with a limited SQL LIKE query.

Evidence: `GlobalSearch.kt:42–48`; `Models.kt` `titleKeywordScore`;
`CatalogueTitleIndex.kt`; `NikTvViewModel.localSearch`.

### 7. Normalize query identity and reuse typed All results

- Matching/recent searches collapse whitespace, but query-cache keys and exact
  lookups only trim/lowercase. An offline probe confirmed `age of ultron` and
  `age  of ultron` match equivalently but have different coverage-cache keys.
  Use one canonical query identity throughout cache lookup, persistence and ownership.
- `cachedSearchItems` requires exact cache type, so Movies cannot reuse typed movie
  rows retained in an All document after individual caches are evicted. Reuse
  eligible typed rows as candidates without borrowing All's cursor or declaring
  Movies coverage complete.

Evidence: `Models.kt` `RecentSearch.key`, `SearchResultCache.key`;
`GlobalSearch.kt` `cachedSearchItems`; VM paged-query lookups.

### 8. Harden control focus and clarify completion status

`SearchControl` still conditionally reads `LocalRemoteFocusColor.current` inside
`Surface(border=...)`, contrary to the existing focus-lifecycle rule. Read it
unconditionally and verify focus-event histories/geometry for submit, clear and
filter controls. This source risk has not been reproduced as the reported Fire TV bug.

The UI should distinguish: searching saved data; provider search not submitted;
searching N of M enabled categories; incomplete due to failures/rate limit; and
fully complete. A local hit or a wildcard hit cannot establish complete coverage.
Language/quality facets over fetched results are a useful later enhancement;
retain distinct Hindi/English provider IDs and show unknown metadata honestly.

## Architectural recommendation

Introduce one shared search session/plan with:

1. Canonical query and immutable profile/portal/type/category/policy scope.
2. One editing/submission owner for query and category work.
3. One eligibility and ranking pipeline for every local/remote result source.
4. Fresh per-category catalogue coverage plus independent durable query cursors.
5. Bounded provider scheduling, shared VOD reads and existing auth/cooldown recovery.
6. Incremental stable-key publications with truthful coverage/progress state.

Migrate the existing paths in small steps rather than replacing tested recovery,
matching, playback-reference handling or focus behavior wholesale. Start with
eligibility and cursor correctness, then catalogue reuse and ranking; add TMDB
title pagination as its own focused change.

## Validation and limits

43 offline tests passed: 39 existing coverage/cache/pager/ranking regressions and
four temporary audit probes. Probes reproduce current gaps deliberately; they are
kept outside repository test sources so production fixes do not require retaining
the defective behavior. Evidence and probe sources:
`D:/workspace/artifacts/search-audit-offline.log`,
`D:/workspace/artifacts/search-audit-probe/`, and the local Gradle test XML reports.

The review preserves existing protections: complete enabled-category coverage in
GlobalSearchPager, type-qualified IDs, five-minute query coverage/negative TTL,
raw-row pagination, durable cursor checkpoints, scoped cancellation, shared VOD
reads, bounded authentication renewal and persisted provider cooldowns. The older
audit's implemented optimizations remain valid; this document covers remaining gaps.
