# Unified Sports portal

Sports is the sole visible portal for Cricfy, Playfy, Cricbuzz highlights and FlixQuest Live. Existing Playfy/FlixQuest destinations still open Sports; their legacy Activity components remain for saved shortcuts. IPTV and Torrent routing are unchanged.

- **Events:** live/upcoming rail followed by sports rails. Provider badges distinguish matching events; cross-provider deduplication is deliberately deferred. Clock-driven ordering remains active.
- **Channels:** pinned channels first, followed by channel category rails. A category loads only its owning backend. FlixQuest native feed groups retain their original routing and cached metadata.
- **Highlights:** the existing Cricbuzz implementation, using the same Home poster frame and fade as the other Sports cards.
- **Menu → Sources:** all enabled sources or a single catalogue. The filter is portable per-profile configuration (`sports_hub_v1`), distinct from profile access permissions.
- **Manage profile → Sports:** one portal entry with independent Cricfy, Playfy, Cricbuzz highlights and FlixQuest Live permissions. FlixQuest stays opt-in. Older Cricfy permissions also govern highlights until highlights is explicitly configured. Source-specific favourite and availability stores are retained.

The browse adapter combines source results but leaves HTTP protocols, endpoint caches, stream headers/DRM and native stream resolvers independent. A source failure retains its last good rows and cannot remove other sources. Deriving event filters from the already-fetched events avoids duplicate provider requests. Refreshing a FlixQuest channel group does not refresh Cricfy or Playfy.

Cards reuse `DiscoveryPosterTile` for the Home frame, bottom fade, overlaid title and rounded focus border. Events/channels use landscape proportions, logos, compact source/live/favourite badges and bounded text. Live/loading/error status updates occupy a fixed-height area so the catalogue viewport does not jump.

## Validation

Targeted offline fixtures cover routing for all three catalogue sources, cache retention/recovery, disabled sources, cancellation, FlixQuest lazy groups and playback headers/DRM, legacy profile destinations, independent source visibility, and configuration sync for unloaded profiles.

The isolated `SportsHubDeviceTest#unifiedSportsRailsSourceFilterAndChannelNavigation` exercises real D-pad events, a source chooser round-trip, pinned-to-category navigation and channel-grid entry. Device fixtures make no provider requests. Screenshot evidence is stored under `D:/workspace/artifacts/unified-sports`.

Validated on 3 December 2026: 37 targeted unit fixtures passed. Unified source-filter/rail navigation and live refresh geometry tests passed on Xiaomi Pad 5 and Poco X3 Pro landscape; the unified navigation path also passed in Poco portrait. Screenshots were inspected for title bounds and rounded focus outlines. Production portal entry was checked on both installed Dev apps: the tablet loaded all three enabled catalogue sources and Poco loaded its two enabled sources; Channels loaded the combined category directory. These checks validate the browse layer and metadata routing, not the availability of every upstream playback server. No release was published and Fire TV was not contacted.
