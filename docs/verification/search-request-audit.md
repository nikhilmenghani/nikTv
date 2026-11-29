# Search and authentication request audit

Reviewed 2026-11-28 against application source at `7d36297d`. This is an investigation and implementation plan; it changes no production search behaviour. No provider requests, app launches or device tests were performed for this review. GitHub repository metadata was checked only to establish documentation visibility.

Coverage and request efficiency are separate requirements. **All** must cover every enabled Movies, Series and Live TV category for the selected profile/portal. Global-wildcard results alone do not establish that coverage on Stalker. A faster implementation must retain the fallback for omitted categories and preserve unfiltered pagination progress even when local kind/parental filters reject every row on a page.

This offline audit did not reproduce a particular missing title against the live subscription. Its request-efficiency findings and the coverage checks below should be evaluated separately; a large automatic category scan is not, by itself, proof of a coverage defect.

## Confirmed findings

| Priority | Finding | Request impact and proposed change |
| --- | --- | --- |
| P0 | Reauthentication is bounded per `withAutomaticSessionRetry` invocation, not shared across an authorization-failure episode in a search generation. Both category fan-out helpers retain failures and continue with other pages/categories. | A fresh token followed by another authorization rejection does not terminate the whole search. Subsequent pages can renew again. Share one renewal for that failed-token cohort, and stop if the new session is still rejected. A later genuine expiry after successful authorized pages may start another bounded recovery; do not impose a lifetime one-renewal limit on a long search. |
| P0 | `clearRateLimitStrikes` unconditionally clears the shared `blocked_until` value. Different clients share these preferences but have separate request gates. | A successful response issued before another client receives 429 can erase that client's still-active cooldown. An offline state probe reproduced this with a one-hour deadline. Clear only an expired/appropriately owned block; preserve a newer server deadline. |
| P0 | Cached startup renewal does not use the session-refresh mutex used by search/playback recovery; metadata scan workers instantiate and authenticate their own client. | The existing search mutex already coalesces concurrent failures of the same old token. It does not unify startup renewal, manual/outer-task retries and independent workers. Introduce account/credential-scoped shared session renewal and ownership, retaining cancellation and explicit user reauthentication. Exact runtime overlap/frequency was not measured. |
| P1 | Stalker movie and series searches send the same `vod/get_ordered_list` wire parameters for an equivalent query/category/page, then filter the response locally. Both kinds also request `vod/get_categories`. | Share successful raw VOD reads before kind filtering. Keep separate UI result types and enabled-category permissions. Never share across account, actual credentials, endpoint or token, and never cache/replay authentication or `create_link` responses. |
| P1 | `fetchGlobalSearch` automatically loops while `GlobalSearchPager.hasInitialPages`; scoped All-categories search also visits every category. | One query can start a large crawl. Twenty categories per media type produced 63 page callbacks plus 3 category-list callbacks in an offline probe. Later pages/retries can also be interleaved while initial coverage remains pending. Use a coverage-aware resumable plan, shared VOD reads and bounded batches. Do not equate a three-page pager batch with a three-request total search. |
| P1 | Individual query/category pages are saved, but a new `GlobalSearchPager` does not restore those durable cursors; `savePagedSearch` keeps only 40 entries across queries/scopes. | A restart or recreated search can revisit successful pages. An example query with 63 page-1 entries can already exceed that retention budget. Persist compact query coverage/cursors separately from bounded result rows; resume unfinished work and keep explicit refresh/freshness controls. |
| P1 | Xtream's `searchProviderPage` calls `collectionCatalog(..., force = page == 1)`. `collectionCatalog(force=true)` bypasses fresh caches and invalidates the portal's full-catalogue cache. | A new provider fallback can redownload a whole media type even within the existing 30-minute client-cache window. An All miss can do this for all three types. Distinguish an ordinary query from explicit catalogue refresh and reuse a fresh complete snapshot for positive and negative local results. |
| P2 | Auto-provider fallback starts after a 220 ms local-preview debounce plus 900 ms after local search, with a two-character minimum. Completed-empty cached searches still fall through because local results are empty. | Slow typing pauses can dispatch superseded queries; cancellation cannot undo a request already received by the server. Keep local preview and offer/choose an explicit provider submission or a bounded auto-search policy. Add short-lived negative-result coverage and freshness invalidation. |
| P2 | The rolling gate is per `StalkerPortalClient` instance; the cooldown preference is shared globally, rather than being scoped to an upstream. | Foreground search and independent background clients can collectively exceed one instance's budget. Coordinate requests/backoff per upstream while keeping sessions credential/account scoped and giving playback priority. The local 48/60-per-minute ceilings are app policies, not verified provider quotas. |

`isAuthenticationFailure` also classifies any diagnostic HTTP 403 as authentication failure. A gateway/Cloudflare denial can therefore cause token renewal even when a different token will not solve the block. Preserve typed provider-auth versus gateway/WAF/rate-limit errors. The existing 429 branch is not itself classified as token expiry.

## What already works

- Healthy search pages use the active Stalker token. Ten injected healthy pages caused **zero** authentication callbacks in the offline probe.
- Concurrent failures of the same captured token are partly coalesced by `sessionRefreshMutex` and its current-token recheck. This should be retained and extended across the other entry points.
- Local previews, query cancellation, result publication per page, type-qualified global result identities, independent page cursors, repeated-page detection and failed-page retention already exist.
- Retry-After parsing, readable countdowns and persisted cooldowns exist. The unexpired-deadline race is a lifecycle defect, not absence of a backoff mechanism.
- The Room catalogue has search rows and completion/bucket metadata. Existing local-data infrastructure can support a more efficient All plan; a mandatory full-provider download on app launch is unnecessary.

## A better All search, preserving enabled-category coverage

1. Search existing local/indexed data immediately. Establish freshness and completeness **per enabled category**, independently of whether this query already returned a hit. Keep account, portal and parental/category filters in scope.
2. Reuse fresh complete local category snapshots, including a valid no-match result. A completed query is not evidence that the entire underlying catalogue has been indexed; keep query-page coverage separate from full-catalogue coverage.
3. For unknown/stale coverage, perform one shared VOD query/page and one Live TV query/page. Split raw VOD rows into Movies/Series locally, preserving each kind's permissions and raw row IDs/page metadata. A page containing only movies must not terminate the series search while more provider pages exist.
4. Search every remaining required category/page, sharing identical VOD reads and retaining completed cursors. Show partial results as they arrive with checked/remaining/failed counts. Prioritise uncovered work; later pages and failed retries must not silently expand an initial batch without a budget.
5. Resume a paused/reopened query from durable pending cursors within a freshness window. Explicit provider refresh can invalidate the relevant coverage. Do not re-decode or refetch completed data for each activation.
6. Permit one shared token renewal for an authorization-failure episode in the search generation. If the renewed session is immediately rejected, stop that generation. Successful authorized search pages establish recovery; a genuinely later expiry can receive another bounded renewal. Use provider expiry information where available rather than inventing a token lifetime. A 429 preserves pending work and its server cooldown; an unrelated late success must not reopen the blocked window.
7. Mark the search complete only when enabled scope coverage is complete and there are no pending pages/failures. Preserve cached partial results and honest status while access is unavailable.

On a fresh complete local index this can require **zero provider search requests**. On a cold/partial index, global results still require category fallback where the provider omits categories. The savings come from reusing known coverage and eliminating duplicate work, rather than silently narrowing the meaning of All. Search indexing remains incremental/controlled; this plan does not authorise an automatic full-provider crawl.

Preserve the current title-keyword semantics when using the database index. Its existing `LIKE '%query%'` helper has a fixed result limit and is not automatically equivalent to the multi-keyword matcher. Database paging/token matching must be verified before replacing that matcher.

## Cast4k comparison: current Fire TV 3.0.3 (69)

APK SHA-256: `576c4af53886c1d7e47d8c2c17ec68ad87beaef210f09f5646c542c516342dd1`.

| Behaviour | NikTV | Cast4k evidence in the inspected path |
| --- | --- | --- |
| Typing | Local preview, then delayed automatic provider fallback | `B5.o`/`UpdateQueryText` updates state; a distinct `B5.l` submission dispatches search. |
| Initial scope | All types plus automatic enabled-category fallback | One selected route/category/page via `D5.f` → `P3.b` → `O5.C` → `getMoviesListingOfVideoClub`. |
| VOD types | Separate Movies/Series passes can have identical wire requests | One general VOD listing path; navigation modes describe general/season/episode/detail depth. |
| Paging | Independent cursors, with initial category work auto-drained | `D5.e.emit` appends/deduplicates a returned page and updates `canLoadMore`; a distinct load-more event requests the next page. No category enumeration in this chain. |
| Search auth errors | Automatic token renewal per operation; category processing can continue after rejection | Request wrapper maps 401 unauthorized, 403 forbidden/Cloudflare, and 429 rate-limited. This wrapper and its collector do not handshake or replay the search. |
| Cache/coalescing | Existing local caches/debounce/cancellation, with the gaps above | Current VM retains its accumulated list. No sophisticated shared query cache, debounce, prior-job cancellation or custom concurrency cap was established in this bounded chain. Repeated submissions can launch independent jobs. |

The supported explanation for fewer requests in this Cast4k path is narrower, explicitly submitted, category-scoped paging and terminal error handling. It is not evidence of a hidden globally complete search index or immunity to 429. Copying that scope verbatim would change NikTV's All-search contract.

REA evidence references: identity `ev_26d37b9628d427d2d1b0e419a5e61e063acc11faac40b933bfba94ed539a6c2d`; dispatcher `ev_1df8610f821288d45c9b7405d14754b33664444364b0124110208e0b8062bbe1`; request `ev_69798a0235cfe4361ffab33249439f314b723ad54ae80bec55d39ab281c87724`; collector `ev_6f1fb30a37c09306269bcc1f8c89ca284793d47e781482141a975420163f4120`; error wrapper `ev_4f2671e91568a127a8e766e624c84e136bd5c310b0d146919f947dadcad7f3d2`.

The complete evidence bundle is retained in local verification artifacts (`cast4k-search-audit-20261128/evidence.json`), outside the public repository. The older saved search APK is 2.6.5 and was not used to assert current 3.0.3 behaviour. The saved wire trace records startup/live-TV, not VOD searches. Current tablet-build equivalence, runtime submission timing, provider quotas and behaviour outside the inspected chain remain unverified.

## Pre-implementation verification

Three temporary offline probes passed, using injected auth/page callbacks and local preferences only:

- 10 healthy pages → 0 authentication callbacks; 5 persistently rejected pages → 5 authentication callbacks.
- 20 categories for each of three types → 63 page callbacks and 3 category-list callbacks, with successful single-page fixtures.
- A success-clear operation from a second client erased an unexpired 3,600-second shared cooldown.

These measure production helper behaviour with controlled inputs. They are not live request counts, a benchmark against the subscription, or proof that a particular prior 429 was caused by this path. The probe source, XML results and run log are retained in local `search-auth-audit-20261128` artifacts. They are not committed as regressions that would require retaining the defective behaviour.

The implementation below addresses the immediate request and coverage problems. A broader Room-based catalogue planner remains separate: a completed query is not proof of a fully indexed catalogue, and partial local matches must never replace searching unfinished categories.

## Implemented optimizations (2026-11-28)

- Stalker Movies/Series share identical raw VOD search/category reads before local media-type filtering. Keys include actual credentials, endpoint, token, metrics and the complete request parameters. Errors are not cached; raw paging metadata is retained. The five-minute cache holds at most 128 responses and two million serialized JSON characters. Explicit catalogue/search invalidation discards matching reads, including obsolete in-flight cache ownership.
- Cached portal opening reuses the saved session instead of starting a competing background authentication. Request-level renewal remains mutex-coalesced. A renewed-token rejection or failed renewal ends that search activation with unfinished work retained, rather than authenticating once per remaining category. Successful recovery does not prevent a later genuine expiry from being recovered. Outer task handling cannot repeat an already exhausted renewal or replay portal-opening authentication.
- Generic gateway/Cloudflare 403 and 429 responses do not trigger authentication. HTTP 401 and explicit structured token-rejection responses retain recovery. A late successful response cannot clear or shorten another client's active cooldown.
- Clients share the upstream request-start budget and spacing. Only actual starts reserve traffic; budget waits do not hold a client's network permit, and slow background I/O does not hold the shared budget lock. Per-client I/O remains serialized, with foreground capacity retained.
- All still enumerates every enabled Stalker category even when the wildcard returns matches. Every media type/category has its own page cursor; filtered raw pages continue using raw IDs. Failures remain pending. The same ID in different media types remains distinct.
- All stores one compact cursor/coverage checkpoint alongside its cumulative typed result rows, instead of depending on retaining more than 40 individual category-query caches. It can resume after closing/reopening or process recreation. The live pager also retains results if the bounded query cache evicts individual rows. Successful wildcard results and later-page cursors survive cancellation/failure during category discovery.
- Coverage and negative results expire after five minutes and are invalidated by account/viewer, actual credentials, category selection and content-policy changes. Token renewal alone does not discard search progress. Partial/local hits cannot claim complete All coverage. Explicit repeats and expired scoped-page work can fetch again.
- Xtream query page 1 reuses a fresh complete catalogue instead of forcing a full download. Catalogue TTL and explicit refresh remain in effect; the existing title-keyword matcher is preserved. All still searches Movies, Series and Live TV.

Offline regressions use injected authentication/HTTP interceptors and loopback HTTP fixtures only. Coverage fixtures include 23 categories per media type, a match on page 3 of the last category, a failed late category, checkpoint recreation after every batch, repeated raw pages, and cancellation during category discovery. No provider or device playback requests are used for these checks.

Validation: 88 targeted tests across 12 suites passed with Gradle offline, with zero failures/errors. This verifies the request/coverage logic against controlled responses; it is not a live subscription search or a measurement of the provider's quota.

For connection values and link generation, see [Stalker connection comparison](stalker-connection-comparison.md).
