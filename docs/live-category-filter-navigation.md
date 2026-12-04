# Live TV category filter navigation

Updated 2026-12-04. Browse by and Live TV subcategory filters share CollectionGridDialog: two columns on tablet/TV/mobile landscape and one column in narrow portrait windows. The compact header and footer stay outside the scrollable choices. Content, provider categories and quality retain separate headings. The same existing profile preference/sync format remains in use.

Each arrow has an explicit destination. Entry reveals and focuses the selected choice. Visible destinations receive focus immediately; offscreen destinations scroll into view while an authoritative pending cursor preserves rapid repeated arrows. The footer returns to the exact previous choice. Stable requesters survive category arrivals, and retained footer callbacks read the current catalogue. The visibility editor now uses separately keyed lazy items for subcategories, rather than one oversized item per expanded category.

Production tablet checks found that touching Browse by, switching to D-pad, then pressing Back returned to the previously focused Live TV tab. The opener now acquires focus before opening its dialog and explicitly receives focus before dismissal, on both touch and D-pad activation. The shared library body now respects explicit descendant focus requests (FocusDirection.Enter), while retaining registered media entry for directional movement from the menu; its previous unconditional onEnter redirect could override the popup origin. The channel filter follows the same rule.

Six targeted isolated tablet tests passed (24.674 seconds). They cover Browse by in every direction, first/last boundaries, selected-item reopening, injected touch/D-pad return through the real DiscoveryLibraryScreen wrapper and lazy category grid and ordinary menu Down, 43 provider choices including late arrivals and rapid repeats, footer return, compact header actions, filter selection/Back, and saving profile subcategory choices. The fixtures use synthetic metadata and make no provider requests. Focused screenshots were inspected for matching rounded borders. No frame-by-frame flash-free claim or Fire TV device validation is made. The final normal tablet Dev build was installed with data preserved. The production touch → D-pad → Back sequence returned to Browse by (previously Live TV), and English → All subcategories was reopened and left visible for manual testing; no playback or manual provider refresh was used.

Before/after evidence is under D:/workspace/artifacts/live-category-filters (filter-before.png, filter-final.png, browse-after.png). No release was requested for these changes.

## Loading and programme-update movement

The 24x7 Actors report exposed a separate transition bug: `channelSubcategories` was remembered with `state.items`, so each guide/metadata update synchronously cleared it while the asynchronous projection rebuilt. An already-open filter lost its Content choices, shrank around its centered anchor, and expanded again. This was not a repeated provider refresh or a new dialog opening.

The collection now publishes occurrences and their classifications as one completed projection and retains the prior projection during updates. Category/portal changes still have independent state. The filter keeps its existing options and mounted focus targets during EPG updates; no focus timers or larger fixed dialog were added.

A new provider-free tablet test mounts the real ModernIptvCollection with 400 actor channels, opens All subcategories, focuses Unclassified and injects 20 programme updates over 72 sampled display frames. Before the change the dialog changed height 697 → 514 → 697 pixels; the regression failed. With the fix every sampled dialog height stayed equal and Unclassified retained focus (6.263 seconds, one test). The live Actors recording after cached loading was steady; the controlled update test supplies the reproducible loading transition and before/after evidence. Logs: motion-before-test.log and motion-after-test.log in the evidence folder.

Final affected tablet suite: OK (7 tests), 29.811 seconds; both filter test classes passed with the new projection. Normal Dev build succeeded and was installed with existing data preserved.

Installed Dev visual check: reopened English 24x7 Actors → All subcategories, navigated Up/Down and inspected actors-fixed.mp4 frames. Programme labels updated behind the popup while its position/size remained steady. Left this popup open for manual testing; no playback started.
