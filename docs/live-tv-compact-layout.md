# Compact Live TV collection layout

The approved 24x7 Actors mockup is implemented in the shared Standard Live TV collection, used by Stalker and Xtream on mobile portrait, mobile landscape, tablet and TV.

- The category heading separates the readable title from language and channel count. Portrait wraps the compact actions onto their own row; wide windows keep them beside the heading.
- Filters is content-sized and combines availability, content types, provider categories and quality. One-option selectors are omitted; an existing filter can still be cleared after its options change. Profile visibility configuration remains available under Manage visibility.
- All and Pinned use underline selection with an independent, rounded D-pad focus outline. Pinned ordering remains reachable beside the tabs. The existing device-specific Modern cards preference is in the header's three-dot menu.
- Channel search opens a 40dp editor and keyboard together on OK/touch. The continuously mounted search action becomes Close while expanded; Back restores that same target before removing the editor. Focus alone does not activate the keyboard.
- Toolbar arrows, tabs, first-row return and main-menu return use explicit focus destinations. Empty Pinned collections consume Down without leaking focus to another control.
- Modern cards prioritize channel identity, reserve programme and schedule space, hide the Unclassified fallback badge, and retain meaningful subcategory, quality, pin and availability indicators. Cards with/without EPG have equal heights. The actor prefix is presentation-only; provider IDs, titles used for search and playback queues remain unchanged.
- The earlier atomic collection projection is preserved, so programme updates cannot temporarily clear filter choices and resize an open popup.

Validation uses synthetic provider-free fixtures: CompactLiveCollectionDeviceTest covers portrait, short landscape, tablet and TV layouts, plus real DiscoveryLibraryScreen/menu integration, popup return and IME dismissal. It was run on tablet and Poco. LiveChannelSubcategoryDeviceTest, LiveCategoryFilterNavigationDeviceTest and CompactLiveProgrammeDeviceTest cover the existing filter, programme-update frame stability, larger text and card-style switching paths. LiveTvTilePresentationTest has nine passing pure unit cases.

Logs and screenshots are in D:/workspace/artifacts/live-category-filters. Physical Fire TV was not modified for this change; TV sizing/input is covered by the shared TV fixture. No playback or manual provider refresh is needed for these checks.

Final results: ten affected tablet scenarios passed across the final targeted runs (the three affected fixtures passed again in 24.147s after explicitly setting their Modern cards baseline); Poco's two layout/navigation scenarios passed in 18.986s; nine presentation unit cases passed. The normal Dev APK was installed on tablet with app data preserved, and English 24x7 Actors was reopened through the production Live TV category hub. compact-live-actors.png and compact-live-focused.png show the installed layout. compact-live-navigation.mp4 records real search activation, IME dismissal and return to Search then Filters. Fire TV was left untouched.

Padding refinement: modern channel progress tracks now use the same 10dp inset at the left, right and bottom. The schedule stays above the track, and compact text spacing reserves its clearance for two-line programmes. The short-landscape card has the small extra height needed for this inset.

Balanced text refinement: modern cards share a fixed 90dp height (scaled for accessibility text) across portrait, mobile landscape, tablet and TV. A 10dp minimum top/side inset surrounds the vertically centered channel/programme group; the schedule stays anchored above the 10dp-inset progress track. The height reserves room for two-line programme titles at the larger portrait type size.

Balanced spacing validation: the targeted CompactLiveProgrammeDeviceTest passed all five device/font configurations (11.245s), including the 10dp text inset, full schedule height, two-line wrapping, equal heights before/after EPG arrival, and D-pad focus geometry.

Installed the balanced-spacing Dev build on tablet with existing data preserved. Reopened English 24x7 Actors through the normal category hub and inspected balanced-live-final.png.

Top-inset correction: title/programme groups are top-aligned rather than vertically centered, with the same 10dp top/left/right content insets. This includes cards without programme data. Card heights and schedule/progress anchors remain fixed.

No-programme cards use a 15% larger channel title and 10% larger secondary text, with proportional line height. The fixed 90dp card height and 10dp inset are unchanged. Right from the expanded channel editor ends editing before transferring focus to Filters, preventing the hidden-IME observer from collapsing the editor and returning focus to Search.

Toolbar order: Search → Filters → Refresh on portrait, tablet/TV and mobile landscape. Expanded editor Right reaches its Close action, then Filters and Refresh; return paths follow the same visual order. The proposed edge-progress/shorter-card redesign remains a proposal pending review.

## Compact edge-progress cards (implemented)
Modern channel cards now share an 80dp base height (scaled for accessibility), down from 90dp. Both guide and no-guide cards use the same channel heading and secondary text: programme title when present, otherwise the channel subcategory/detail. Quality and pin indicators remain in the heading. Timing is right aligned above the bottom-edge progress strip, without repeating the category in the footer. The strip sits 3dp inside the clipped card so the thickest remote-focus outline remains unobstructed; no extra inset-track row is reserved. Legacy cards and the design toggle are unchanged. All layouts use the same component: mobile portrait, mobile landscape, tablet and TV.

Validated on tablet with provider-free fixtures: four collection layout dimensions, five programme/font configurations, equal card heights, right-aligned timing, edge-strip bounds, no timing/progress overlap and D-pad Up/Down. Screenshot inspection confirmed the final strip sits inside the focus outline. The initial 76dp version clipped timing on narrow phones; the final shared height is 80dp.

## Two-row cards
Modern cards now share a 64dp base height, scaled for accessibility. Channel and quality occupy the first row; the second row pairs one-line programme text with locally calculated remaining time, or shows the category when programme information is unavailable. The bottom-edge progress strip and focus outline stay unchanged. Start/end times and the full programme title are available in the long-press menu. Remaining time uses the existing local guide clock and makes no network calls. Legacy card style is retained.
