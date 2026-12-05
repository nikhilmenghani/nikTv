# Saved IPTV artwork recovery

Samsung Dev reproduced blank Celebrity MasterChef and MasterChef India favourites. Their saved records retained IPTV IDs 321395 and 95329, respectively, but both `logo` and `externalTmdbId` were absent.

## Causes

- Favourite series enrichment copied matched TMDB titles/descriptions but omitted the poster and TMDB ID. Sync could not transfer metadata that was never saved.
- The older Home artwork lookup did not consistently use the provider-title cleaner. Network-qualified bare language labels also survived cleaning: `Sony Set Hindi : Celebrity MasterChef Hindi` searched for `Celebrity MasterChef Hindi`, which returned no results.
- A restored favourite did not consult the downloaded catalogue by portal/type/IPTV ID. Playback-oriented catalogue lookup required a command, which is legitimately absent for series containers.
- The saved hero retained the previous selection's artwork when the current title had none.

## Repair

Persist matched public artwork and TMDB identity while retaining the original provider ID, title and playback command. Reuse cached metadata and a read-only catalogue presentation lookup scoped to portal, content type and IPTV ID. Cache title resolution instead of repeating requests each time My List opens. Known Indian network/language qualifiers prefer a Hindi-language regional match; ambiguous identities can still be selected manually.

Long-press includes Refresh poster. The TMDB lookup sheet shows poster thumbnails, title and year, and opens without summoning the keyboard or moving focus after results load. The hero no longer borrows artwork from another saved title.

Private provider image URLs remain device-local. Public TMDB posters and the corresponding ID enter the existing profile sync records alongside the portal-scoped IPTV ID. Playback links/credentials are not made portable.

## Validation

20 offline unit checks passed with the loopback-only network guard, including two portals sharing the same IPTV ID, commandless series catalogue rows and sparse sync records preserving a saved poster/identity. Samsung Dev automatically recovered both posters without a manual per-title edit. Local sync records contained the expected IPTV IDs, TMDB IDs 283216/33982 and public poster URLs. The thumbnail picker and Close → Search → result → Back D-pad route were checked on the device. Production cloud upload was not forced from Dev.
