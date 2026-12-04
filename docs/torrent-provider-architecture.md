# Torrent search and detail resolution

The Torrent portal supports these independent source contracts:

| Search result | Resolution when selected | Input to the torrent engine |
| --- | --- | --- |
| Valid hash / magnet | None | Magnet |
| Detail-page URL | Fetch detail page, extract magnet | Magnet |
| Detail-page URL | Fetch detail page, extract torrent-file link | HTTPS `.torrent` download URL |
| Direct torrent-file URL | None | HTTP(S) `.torrent` URL |

These are provider capabilities, not separate screens or player implementations. Search/filtering does not resolve each result's detail page. Playback, Download for later, and next-episode prefetch resolve only their selected source. The existing native engine validates torrent metadata before exposing its files.

## Adding a provider

1. Add its identifier/label to `TorrentSearchProvider`.
2. Implement `TorrentSearchSource.request` and `parse`. Return a validated magnet/hash, a direct torrent-file URL, or `RawTorrentListing.detailUrl` plus title, size, seeders and category.
3. Declare `supportsSeries`, `directSearchScopes` and any `requestIntervalMillis`. The repository selects adapters from these capabilities; there are no provider-specific search branches.
4. For detail pages, expose a `TorrentDetailResolver`. Use `HtmlTorrentDetailResolver` for CSS selectors, or implement the interface for a different response contract such as JSON.
5. Register the adapter in `defaultTorrentSearchSources` and add offline response fixtures. Search progress, provider filtering, result cards, playback and download handling then reuse the shared implementation.

Example HTML resolver configuration (illustrative domain only):

```kotlin
override val detailResolver = HtmlTorrentDetailResolver(
    providerName = provider.label,
    origin = "https://example.invalid/",
    detailPath = Regex("/torrent/[0-9]+/[^/]+/"),
    rules = listOf(
        TorrentDetailLinkRule("a.magnet", TorrentDetailLinkKind.MAGNET),
        TorrentDetailLinkRule(
            "a.download-torrent",
            TorrentDetailLinkKind.TORRENT_DOWNLOAD,
            allowedDownloadHosts = setOf("cdn.example.invalid")
        )
    )
)
```

Rules run in order; the example prefers a valid magnet and otherwise accepts the configured torrent download link. `attribute` defaults to `href` and can name a provider-specific data attribute. Relative links resolve against the actual detail-page URL, ignoring untrusted HTML base tags. Detail queries can be explicitly enabled when the provider's URL contract requires them.

## Identity, caching and retries

- Unresolved rows use their canonical detail URL as their stable result/focus key. Their hash stays unknown until a magnet or torrent metadata supplies it. Direct descriptor-only rows use their URL as identity until metadata is available.
- A resolved row retains its detail-page identity, so resolution does not replace its focus target.
- Validated magnets are cached in a bounded 100-entry in-memory cache. Magnets are self-contained; repeating a selection does not need another detail request.
- Torrent download URLs are not cached. They may be signed or expire. Retry retains the original detail-page input, and queued download jobs persist that stable input when resolution produces a file URL. The worker resolves it when it starts/retries. Magnets are persisted directly instead.
- Each provider has an independent request-spacing gate. Waiting for one paced source does not delay unpaced providers.

## Response boundaries

The shared HTML resolver accepts only its configured HTTPS detail origin/path and explicitly allowed download hosts. It rejects credentials, unsupported schemes, unconfigured ports/destinations and ambiguous or invalid magnets. HTTP redirects are not automatically followed for detail-capable adapters. HTML responses have the existing bounded reads and cancellation support; the native torrent-file reader retains its descriptor size limit and metadata validation.

Verification challenges and HTTP failures remain explicit provider errors. The architecture does not bypass browser verification and does not require Jackett or another running service. 1337x remains an adapter using the generic detail-to-magnet capability; its reported live access problem is separate from parser support.

## Targeted checks

`TorrentDetailResolverTest` uses intercepted offline fixtures to exercise relative/CDN links, ordered magnet/file fallback, destination and magnet validation, challenge/redirect errors, lazy detail requests, magnet cache reuse, fresh signed file links, stable keys, direct inputs and queued-download source selection. The existing provider, repository and prefetch tests guard the original adapters and episode/season search coverage. Device provider-filter tests cover the production result screen across phone portrait, mobile landscape, tablet and TV layout fixtures.

All 57 targeted unit tests passed with intercepted responses and Gradle offline mode. No live-provider success is inferred from these fixtures.

The final tablet device run passed both `TorrentProviderFilterDeviceTest` and `LeetxFocusDeviceTest` (26.327 seconds). It covers four provider-picker layouts plus phone/TV source-row navigation, source menus, result updates, stable trigger bounds and selected-provider popup entry.
