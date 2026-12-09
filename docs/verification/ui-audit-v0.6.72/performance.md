# Local rendering checks

Measured on Fire TV, Xiaomi Pad 5 and Poco X3 Pro using the isolated regression APK built through `9e81891a`. These are component probes, not a release benchmark or a before/after measurement of this audit's changes. No content-provider requests, real profile data or playback were used.

`CatalogRendererPerformanceTest#comparePhysicalWindowRenderersABBA` ran with `compareHeader=true` and `localArtwork=true`: the current recycled renderer in all four blocks, toggling its real hero/header. Generated local artwork was verified before timing. Each configuration below includes six warm trials and 48 D-pad movements; medians of frame p95 values summarize trials.

| Device | Header | Key-to-focus-highlight draw median | Key-to-highlight p95 | Median trial frame p95 |
| --- | --- | ---: | ---: | ---: |
| Fire TV | No hero/header | 15.0 ms | 21.1 ms | 16.7 ms |
| Fire TV | With hero/header | 15.6 ms | 22.3 ms | 24.4 ms |
| Xiaomi Pad 5 | No hero/header | 11.4 ms | 27.5 ms | 21.6 ms |
| Xiaomi Pad 5 | With hero/header | 12.4 ms | 35.7 ms | 19.8 ms |
| Poco X3 Pro | No hero/header | 10.4 ms | 27.6 ms | 16.6 ms |
| Poco X3 Pro | With hero/header | 11.5 ms | 33.2 ms | 17.0 ms |

These debug/instrumented timings include drawing after focus; they are not panel presentation latency. The header adds work, especially on Fire TV, but this probe did not reveal a focus stall in the current renderer. The older Compose-rail comparison failed its positive-opacity probe on tablet, so no cross-renderer improvement percentage is claimed. Current-renderer checks passed on all three devices.

`ProviderTitlePerformanceTest#visibleTitlesStayWithinFrameBudget` passed on all three devices: 30 cached visible-title conversions stayed within its 16 ms p95 budget.

## Changes supported by source and regression tests

- `c90d99c7`: My List creates one progress lookup per screen snapshot and shares it across visible cards, avoiding a full history scan per card. Matching and profile isolation are covered by `DiscoveryProgressLookupTest`.
- `81453cd3`: backup activity decoding runs on IO; the viewer observes only while open and conflates bursts. `BackupActivityLogTest` checks asynchronous delivery, decoder thread and listener cleanup.

Raw current-renderer and title probe logs are under `D:/workspace/artifacts/clean-ui/current-perf-{device}` and `perf-{device}`. Aggregate metrics are also saved beside this document.
