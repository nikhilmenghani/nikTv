# Stremio stream add-ons

The Torrent portal can request movie and episode streams from Stremio HTTP add-ons.
Torrentio is the supported Stremio source, with its public manifest enabled by default. Configure it under Settings →
Library & backup → Search & refresh → Torrent sources → Stremio add-ons.

Use the Torrentio switch to include or exclude it from source searches. Its
configured installation URL remains editable and encrypted. Saved configurations
from the retired additional-addon setup are filtered on load, while the existing
Torrentio URL and enabled/disabled choice are retained.

Save the complete configured `manifest.json` installation URL. Configuration path
segments and query parameters are retained when constructing resource requests.
URLs are encrypted with an Android Keystore key in device-local preferences; they
are not profile-sync data. Removing/reinstalling the app or restoring preferences
without the key requires reconfiguration. Configured URLs must not be logged.

Supported behavior:

- TMDB movie/series identity is mapped to IMDb using TMDB external IDs.
- Movies request `/stream/movie/{imdbId}.json`; episodes request
  `/stream/series/{imdbId}:{season}:{episode}.json` under each configured base.
- Manifest stream resources, types and ID-prefix restrictions are respected.
- Torrent streams retain trackers and the explicit file index. Without an index,
  a supplied media filename is matched exactly or by unique basename. Otherwise
  episodes require one matching episode file, and movies use the largest supported
  media file. An unavailable explicit index or filename fails rather than
  substituting another episode.
- Direct HTTP video streams retain request headers and supplied sidecar subtitles.
- Unknown size/seeder fields remain unknown and do not reject add-on streams.
- Source identity includes add-on and selected file/HTTP transport identity.
- Requests are cancellable, time limited, size limited, and fail independently of
  other providers. Source errors never include configured URLs or credentials.

This is stream-add-on support within existing TMDB browsing, not a Stremio account
sync or catalog replacement. External-app URLs, YouTube IDs, archive/Usenet
transports, DRM license acquisition and custom/Kitsu catalog IDs are not supported.
Torrent prefetch remains torrent-only; direct HTTP sources use normal HTTP playback.

## Verification

Build/install does not request live provider streams. Use local/intercepted fixtures
for regression checks under the repository network guard. Useful cases include
movie and episode URL construction, configured bases, optional metadata, multiple
files sharing a hash, exact-index mismatch, tracker preservation, direct URL/header
handling, malformed responses, unsupported transports, cancellation and timeouts.

Protocol references:

- https://github.com/Stremio/stremio-addon-sdk/blob/master/docs/protocol.md
- https://stremio.github.io/stremio-addon-sdk/api/responses/stream.html
- https://torrentio.strem.fun/manifest.json
