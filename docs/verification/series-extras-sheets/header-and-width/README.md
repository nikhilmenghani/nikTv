# Actor header and Cast width

Actor credits use one compact header row with the actor name, loaded/filtered title count and current sort. Back, Info and Sort & filter have equal 48 dp bounds and the shared neutral secondary style. Sort/filter state is available as text and accessibility status; changing the default sort no longer paints the filter red. The shared collection filter uses the same secondary action style.

Cast uses the full available sheet width on IPTV, TMDB and Torrent series. Related retains the bounded sheet width. Existing sheet focus, scrolling and native-window return handling are unchanged.

Six offline device checks passed: portrait, landscape and touch-open/D-pad return on Poco and Xiaomi tablet. They assert Cast width, matching actor controls, filter-sheet return, nested actor Back, complete cards, and return to the unchanged episode viewport. These assertions verify geometry and final focus, not a frame-by-frame guarantee of every transition. No IPTV/provider playback calls were made by these tests. Physical Fire TV was left untouched.

Actual Dev screenshots use TMDB metadata and artwork: [mobile Cast](mobile-cast.png), [mobile Related](mobile-related.png), [tablet Cast](tablet-cast.png), [tablet actor header](tablet-actor-header.png). These are manual previews rather than the fixture images used in the offline checks. Dev was installed on Poco and tablet without clearing their setup. No release was made.
