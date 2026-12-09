# Post-v0.6.73 split-view, sheet and mobile follow-up

These changes follow published release v0.6.73 (`0959b343`); they are not part of that release. Tests use isolated regression packages, silent local clips and loopback fixtures, without content-provider calls. See [results](results.json) for individual outcomes and local evidence paths.

## Fixes

- Canceled split-view preparation can no longer clear a newer request or create a decoder after its pane/session closes.
- Foreground return prepares paused panes for a still frame while retaining pause intent.
- Leaving split view reports progress for every on-demand pane, including a secondary pane playing a different episode.
- Temporary memory protection restores capacity and pause intent when memory recovers. Devices with at most 2 GB RAM conservatively allow two panes.
- All bottom sheets share one native host. It disables dragging/minimizing/swipe dismissal for every input mode; body scrolling and edge overscroll stay inside the list. Back, Close and explicitly permitted outside taps remain available.
- The mobile search field paints its reserved Clear-button space, removing the hidden gap before Submit while retaining stable editor/submit bounds.
- Mobile provider-series details retain Back and options without the redundant profile avatar.

## Validation

- 19 split-view device cases each on tablet, Poco and Fire TV: 57 passed. Live/movie/series ordered pairs exercise both split layouts. Coverage also includes real hardware decoding, ten caption fixtures, seeking, countdown focus, pane settings, saved combinations, media-list entry, Next, replacement/removal, cancellation, VLC return, progress and memory recovery.
- 13 targeted split policy/provider-request unit tests passed; provider requests are intercepted on loopback.
- All six sheet families tested on Poco and tablet in portrait and landscape: 24 passed. Forty actions per case, both swipe directions, overscroll at both ends, last-item visibility, no accidental action activation, Back, reopen and explicit Close.
- Mobile search fill and series-header regressions passed on Poco. Search editor/Submit geometry and focus are checked across typing, loading and clearing; Fire TV also covers modern/legacy header search and sheet D-pad scrolling.
- Early sheet fixture failures came from oversized test Close controls and a swipe starting on the fixed footer; corrected tests keep the original scrolling/dismissal assertions. Fire OS focus checks read the active Compose owner because virtual accessibility focus can be stale after redraw.

## Limits

This is targeted regression coverage, not a guarantee for every device, codec or provider outage. The mobile screenshots render production controls with local metadata, not a populated remote catalogue. Older before fixtures omit page-level system insets; compare the reported controls rather than whole-page geometry. PIN protection for saved sensitive split combinations remains the previously requested follow-up.

## Screenshots

| Control | Before | After |
| --- | --- | --- |
| Mobile search | ![Before](search-before.png) | ![After](search-after.png) |
| Mobile series header | ![Before](series-before.png) | ![After](series-after.png) |

Sheet scrolling: [first actions](sheet-top.png), [last actions](sheet-bottom.png).
