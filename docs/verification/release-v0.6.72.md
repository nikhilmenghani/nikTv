# v0.6.72 verification

Changes:
- Keep long IPTV category editors stationary during touch scrolling; preserve Save/Cancel and Back.
- Balance large season selections into compact adaptive rows with selected-season entry focus.
- Present movie details from live state above retained search, preserving query and result focus on return.
- Defer search previews during text editing and include watched/saved provider identities in local matching.
- Retain separate bounded channel and movie/series histories so channel surfing cannot evict Continue Watching.
- Place remaining programme time at the bottom right using the second title-line region, with the original card height.

Targeted verification completed before publication:
- Samsung: local 113-category editor swipes up/down, repeated top overscroll, stationary header/footer, Back closes without saving.
- Tablet: same touch regression and selected-category D-pad entry without transient Search focus (2 tests).
- Tablet and Poco: compact channel-card layout regression covering TV-width, tablet-width, phone-width, larger fonts, guide arrival, local timer updates and D-pad geometry (5 configurations per run).
- Tablet: long season grid horizontal/vertical navigation, selected entry, offscreen scrolling, Refresh reachability and direct return; nine-season selection.
- Poco: season touch-to-D-pad switching and adaptive nine-season selection.
- Tablet: production DiscoveryScreenHost search-result/details entry and return, with native tablet and simulated TV layouts (2 tests).
- Existing targeted search-editing, provider-title identity and history-retention checks were run during their implementation; full offline unit and lint validation gates publication in CI.

Device regressions used local fixtures, isolated app IDs and no provider calls. The TV layout checks above ran on tablet; the new build was not installed or tested on physical Fire TV during this release preparation. Existing unrelated search audit recommendations remain documented separately and are not claimed as fixed.

Publication uses the repository loopback-only network namespace guard for unit tests, Gradle offline execution after dependency preparation, and separate standard/Fire TV APK jobs. No provider playback/device tests run during deployment.
