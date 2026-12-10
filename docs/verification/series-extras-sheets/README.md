# Series Cast and Related sheets

IPTV/TMDB series details open Cast and Related from More into the shared bounded bottom sheet. Torrent series options expose the same choices, with metadata fetched on demand through the existing cache. Watch trailer is in the options sheet rather than the series hero row. Movie details retain their existing presentation.

The episode viewport stays mounted. Sheets support touch scrolling, explicit Close/Back, D-pad entry from Close into content and Up back to Close. Closing restores More. Actor details preserve the originating cast tile before closing their child window, avoiding a delayed focus request overriding the next key. The old More menu delegates return focus to the new extras sheet.

Six device cases passed: portrait, landscape and touch-open/remote-return on Poco and tablet. Each covers Cast, Related, trailer-menu presence, complete card visibility after animation, native Back/focus return and unchanged hero control bounds. Nested actor details are tested with immediate Up after return. Metadata and credits are local fixtures; no content-provider calls are made. Debug and test APK assemblies passed. Physical Fire TV and live metadata-provider availability were not exercised.

Screenshots use local fixture data without remote artwork:

- [Mobile Cast](poco-cast.png), [mobile Related](poco-related.png).
- [Tablet Cast](tablet-cast.png), [tablet Related](tablet-related.png).
- [Device results](results.json).
