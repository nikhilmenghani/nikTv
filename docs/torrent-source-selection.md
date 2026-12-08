# Torrent source selection

NikTV's site/API adapters query providers directly and normalize their listings.
Stremio sources use a configured add-on's HTTP manifest/stream protocol. The
add-on server runs its own indexers; its scraper code is not copied into NikTV.
Both supply `TorrentSource` results to the same chooser and torrent engine.
HTTP/debrid results use the existing direct-video playback path instead.

The title/episode Sources action opens a compact chooser with selectable release
cards, provider completion progress and a fixed Play/Download footer. Selecting a
card does not start playback. Hold a card for its existing download/magnet actions.
Providers, Quality and Sort are available in the fixed footer. The provider picker
shows each provider's returned-result count and an All providers total. Counts are
independent of the quality filter. Refresh and diagnostics live under the three-dot
menu. Phone portrait uses one column; wider screens use two. The selected release
title wraps across the full footer width above its actions.
Providers, Quality, Sort and Play/Download retain their icons and use four equal
width action cells with matching heights. Labels fit within those cells on phones.

Recommendations prioritize playable video, direct HTTP transport, then seed-health
bands (20+, 5+, 1+, unknown, zero), individual episodes over season packs, quality,
seed count and size. Unknown peers remain eligible for Stremio torrent results.
This ranking uses listing metadata; the engine checks actual files/peers after Play.
It does not claim that a listing with seeders is already buffered or reachable.

Late results append without reordering mounted cards. A manual selection remains
selected when a better result arrives. Stop search cancels the lookup, rejects
late callbacks and keeps partial results; refresh starts a new search.
Explicit sorting supports Recommended, Most seeders, Smallest size and Largest
size, within the active provider and quality filters. Unknown sizes/peer counts
sort last in their respective modes. Sorting does not change a manual selection.

`TorrentSourceSheetDeviceTest` uses local listings and the production movie Sources
entry. It checks recommendation, selection without playback, late-result focus,
menu return and footer D-pad navigation in the isolated regression package.
