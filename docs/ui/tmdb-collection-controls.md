# TMDB collection sorting and filtering

The same Sort & filter sheet is used by TMDB category pages in IPTV, genre/provider collections, Torrent collections and TMDB search results, cast credits and full TMDB related/collection lists. IPTV channel categories and torrent-source/download lists retain their own controls.

## Controls

- TMDB order, newest/oldest, highest/lowest rating and original-title A–Z.
- Release period, minimum rating and original language. Mixed lists also offer Movies/Series.
- A Bollywood/Hollywood collection keeps its language and market; it cannot silently turn into another collection.
- Apply commits all choices together. Selecting draft values sends no requests. Reset edits the draft; Close/Back discards it.
- The compact trigger stays mounted beside existing toolbar actions. Sheets use the shared rounded surfaces, nested selected-value pickers, fixed actions and an explicit Close control.

## Paging contract

| List | Scope of sorting/filtering | Load more |
| --- | --- | --- |
| Discover-backed genres, providers and TMDB categories | Entire matching collection, handled by TMDB | Reuses the same sort, year/rating/language and original genre/provider/region constraints |
| Trending | Loaded members of the actual Trending feed; explicitly described in the sheet/status | Adds more Trending members, then reapplies the same local presentation; never switches to Discover |
| Cast credits and film collections | Entire list returned by the existing metadata request | No extra per-title requests; the old 60-credit and 30-part truncations are removed |
| TMDB search/related snapshots | Returned titles in that list | Does not claim to search or rank unseen results globally |

TMDB Discover supports filters and ordering, while Trending exposes a different request contract: [Movie Discover](https://developer.themoviedb.org/reference/discover-movie), [TV Discover](https://developer.themoviedb.org/reference/discover-tv), [Trending movies](https://developer.themoviedb.org/reference/trending-movies). Alphabetical sorting follows original titles, avoiding misleading ordering of translated display names. Original names and languages are retained in parsed metadata; older cached cards remain readable.

One query owns one page request at a time. Applying options invalidates/cancels previous work and restarts page 1. Generation checks reject late responses even if cancellation is ignored. Cache keys include the applied query, and default queries reuse the existing public metadata cache. Provider preview rows are separate from full-page collection queries.

Retries repeat the failed page, including a failure after displaying stale cache, rather than skipping a page. Stable tile keys preserve identity during appends. Explicit Torrent pagination reuses the existing collection handoff/viewport helper. An empty terminal page retains the focused footer as No more titles until focus moves away. Filter application retains the toolbar target and suppresses initial-entry focus requests.

IPTV collection loading now fetches only the requested TMDB page instead of downloading earlier pages again. Public TMDB browsing can open with a saved portal before an IPTV session is authenticated; this does not bypass authentication for provider playback. No provider authentication/search/stream calls are added by these controls.

## Validation

Unit fixtures cover page-query equivalence, regional and release constraints, language/rating filters, original-title ordering, complete cast credits, stale/cancelled query rejection, request deduplication, empty pages and failed-page retry. Tests run with the loopback-only network guard and Gradle offline mode.

Device fixtures run the actual provider collection, IPTV category component and Torrent screen/ViewModel with injected local pages. They check nested D-pad pickers, no requests before Apply, direct return to the trigger, long labels, portrait/short landscape/TV presentation, delayed entry-focus rejection and terminal empty-page focus. Screenshots are captured for geometry inspection. Device tests do not contact content providers.

Validated on Xiaomi Pad 5 and Poco X3 Pro: 12 final device scenarios passed (9 tablet, 3 Poco), including real IPTV category and Torrent ViewModel entry components, TV presentation, short landscape, nested Back and empty terminal pages. The targeted query/pager/metadata unit checks and Debug lint passed. Screenshots confirmed action visibility and matching focus geometry.

The normal Dev APK was installed on both devices preserving setup. An offline Poco smoke opened the real Torrent Home → View all → Sort & filter route and confirmed the Application-only ViewModel factory. Tablet restored its saved IPTV profile but had no cached collection offline; data/application behavior was validated with the actual collection components and local fixtures. Device network states were restored afterwards.
## Automatic continuation and Home tile sizing (v0.6.64)

Full-screen provider, IPTV TMDB and Torrent collection grids prefetch the next page approximately one viewport before the loaded end. One batch triggers one automatic request. Errors stop prefetch and expose Retry; duplicate or empty pages do not create a request loop. The applied sort/filter scope remains part of the paging identity.

Background appends leave focus and the visible anchor alone. An explicit touch Load more/Retry restores the same visible title and pixel offset without requesting tile focus. Remote activation can hand off from the still-focused footer to the first genuinely new title with only the reveal needed to reach it. Navigating elsewhere while a request is pending prevents that handoff. The shared helper follows deliberate scrolling during a request, rather than treating a footer measurement change as user scrolling. Identity restoration is opt-in for unique, unsectioned TMDB grids, so pinned-channel duplicates and section headers retain their existing index semantics.

Torrent page progress and retry-message space stay reserved so loading/error removal cannot resize the viewport. New query/filter scopes cancel the previous footer handoff. Full-screen cards use the same native poster geometry as Home, fixed-width centered columns and the shared poster card; phone collection cards no longer reserve the old extra caption height. IPTV D-pad columns use actual inset content width. Taking focus on Sort & filter cancels any separately launched initial tile focus/scroll job, so delayed entry cannot override toolbar interaction. Delayed collection entry reads current selection/restore callbacks instead of the values captured before a user moved focus.

The final local-fixture regression covers automatic provider/IPTV/Torrent appends, touch retries, D-pad automatic appends and explicit retry handoff, and terminal empty pages on Xiaomi Pad 5 and Poco X3 Pro. All eight collection scenarios have passing results on both devices; the one tablet retry failure was corrected and retested, followed by targeted checks of the changed Torrent phone geometry and final D-pad paths. The 23 targeted unit checks and Debug lint passed. Existing filter-sheet and player-sheet fixtures also passed on both devices. These fixtures use injected pages and do not authenticate, search or play through content providers. Fire TV no-wake validation and its native-window limits are recorded in `quiet-firetv-ui-validation.md`.
