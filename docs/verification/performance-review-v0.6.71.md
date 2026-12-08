# Performance review after v0.6.71

Reviewed source at `bec0d8e2`, after committing the balanced bottom-sheet layout.
This is an audit and a current performance sample, not a claimed optimization
speedup. No production performance changes were made during this review.

## Physical tablet sample

Xiaomi Pad 5, landscape, local generated artwork and synthetic catalog data.
Used the existing `CatalogRendererPerformanceTest.comparePhysicalWindowRenderersABBA`
with `localArtwork=true` and `compareHeader=true` in the isolated regression app.
Both treatments use the production native recycled row/card renderer; the second
also includes the hero. Four blocks alternate bare/hero/hero/bare, four trials per
block. Traversal uses Down, Right, Left and Up through the local catalog.

| Metric | Native feed | Native feed with hero |
| --- | ---: | ---: |
| Trials | 8 | 8 |
| Frame samples | 2,034 | 2,017 |
| Median of trial frame P95 | 20.47 ms | 20.37 ms |
| Range of trial frame P95 | 19.38–21.31 ms | 17.38–20.75 ms |
| Median of trial UI-phase P95 | 1.37 ms | 2.02 ms |
| Median input-to-focus | 5.62 ms | 5.48 ms |
| Median input-to-highlight-draw | 11.49 ms | 12.39 ms |
| Frames over 50 ms | 3 | 13 |

The test passed its navigation/artwork checks. Thermal status was 0 before and
after; display inspection after the sample reported 120 Hz. This was a Debug
instrumented fixture, not a minified release, startup test, real-account history,
network-artwork test, sustained fling or playback benchmark. FrameMetrics total
duration is not the same as actual panel presentation latency or a jank percentage.
The overlapping ranges do not establish a hero-related P95 regression or speedup;
the hero treatment had more long-frame outliers in this sample. Main-thread UI
phase time is substantially below total frame duration, so this sample does not
justify rebuilding Home's layout. Further tracing should separate rendering,
image work and scheduling before attributing remaining outliers.

Local evidence: `D:/workspace/artifacts/perf-review-tablet-header.log` and `.json`;
thermal, memory and CPU snapshots use the same `perf-review-tablet-` prefix.
The one memory snapshot includes instrumentation and four renderer blocks; it is
not a production memory baseline or a leak diagnosis. Temporary tablet test apps
were removed. Fire TV was not accessed. No provider calls or playback were used.

## Recommended optimization order

### 1. Share My List's progress lookup (high confidence, small scope)

`DiscoveryFavoritesContent.kt:261` calls `rememberDiscoveryProgressLookup` inside
each eligible visible saved card. Each instance asynchronously sorts the complete
progress history and builds recent-item/provider maps
(`DiscoveryProgressLookup.kt:28–50,82–86`). Mounting new cards or replacing synced
progress repeats that whole-history computation per card. Home and collection
screens already hoist it once per screen.

Hoist one lookup per My List profile/history snapshot and pass the lookup or
fraction into cards. Measure cold/warm My List scroll with large local history;
count builds, allocations and frame outliers. Preserve profile isolation, latest
history cancellation and watched/progress behavior.

### 2. Stop unrelated sync writes rebuilding portal lists (high confidence)

`ProfileStore.kt:126–139` observes all account records, projects portal records
without distinctness, then filters each portal by calling
`UserSyncStore.hasPortalAssociation` (`UserSyncStore.kt:518–520`). Each of those
calls loads the entire account record list. Progress/history writes can therefore
cause portal-list work even when portal assignments did not change.

Deduplicate the portal projection and derive associations from that snapshot once.
Use query/emission counts to validate unrelated progress writes versus real portal
assignment/removal. Keep selected-account/profile transitions correct.

### 3. Remove repeated Settings activity-log decoding (high confidence, small scope)

`SettingsScreen.kt:536–537` evaluates `BackupActivityLog.read(context)` as the
collector's initial argument during recomposition. `BackupActivityLog.kt:32–34`
decodes JSON each time (up to 100 entries). Its SharedPreferences listener also
decodes before `trySend` (`:43–49`); `flowOn(IO)` does not move the listener's own
callback work off main.

Remember or eliminate the eager initial decode. Have the listener enqueue an
invalidation, then conflate/map/decode on IO, as the library observer already does.
Validate callback thread, first/subsequent emissions, cancellation and menu return.

### 4. Bound sync work as history grows (high confidence, higher correctness risk)

`UserSyncStore.mutate` (`:465–473`) loads every account record for every mutation to
find the maximum revision and previous record. Batch operations can scale with
changed records × account records. `withEditLock` (`:108–116`) also refreshes all
registered preference snapshots after every call, including read-only operations
(`UserProfilePreferences.kt:38–52,79–99`).

First measure Room query counts and allocations with 1k/10k synthetic records and
multiple owners. Candidate fixes are indexed record/MAX-revision queries,
transaction-local batch state and dirty-owner refresh. Preserve revision order,
tombstone generations, atomic outbox changes, committed preference visibility and
stale-invalidation protection. Do not simply make durable preference writes async.

### 5. Smaller rendering/allocation candidates

- `DiscoveryProgressLookup.kt:37` scans the full progress list for every alternate
  recent despite having a key index. Use a first-entry-preserving index: directly
  using `associateBy` would change first-versus-last duplicate behavior.
- `PlayerScreen.kt:1585–1647` updates root-level position and display information
  every second, even with hidden controls. Profile recomposition/allocation first;
  isolate display-only state without slowing recovery, seek or countdown logic.
- `TorrentPortalScreen.kt:276–285` repeatedly maps displayed collection titles to
  focus keys; its root also observes periodic download-info updates. Remember keys
  by the displayed list and check collection scrolling with fake download progress.

## Measurement gaps

There is no app-specific Baseline Profile or Macrobenchmark module in the checked
source. Existing device instrumentation and third-party library profiles are not
equivalent to an app-generated startup/navigation profile. Add a minified,
profileable, token-free benchmark target for startup, long-list scroll, My List
with large history, source-sheet arrival and background-sync overlap before
claiming production performance improvements or a percentage gain.

Keep IPTV/Torrent Home's shared recycled renderer, bounded artwork requests,
asynchronous row diffs and off-main playback-resource cleanup as the baseline.
