# Release v0.6.77

This release unifies series details across IPTV, TMDB and Torrent; improves episode text contrast and viewport/focus behavior; groups tile actions into compact categories; and compacts mobile Sports cards. It also refines the artwork header and hidden-admin hold presentation.

Cast uses uniform portrait cards and a compact full-width glass sheet. Related matches its outer card size and sheet geometry while retaining its previous full-bleed poster, bottom gradient, overlaid title/year/rating and TMDB badge. Cast and Related retain D-pad Close/Back navigation and return Down to the last focused card after scrolling. Portrait phones use a two-column scrolling collection; wide windows use a horizontal rail.

## Validation

- Three production series-route comparison tests passed on tablet and Poco using local metadata/artwork, covering portrait, landscape/TV configuration, poster/List geometry, watched entry and toolbar return. Episode refresh and offscreen focus regressions passed in the targeted follow-up.
- Cast/Related presentation checks passed on tablet (wide and TV configuration; phone-only case skipped) and Poco (portrait, landscape and TV configuration). These cover equal card/sheet geometry, source accessibility metadata, offscreen focus, Close reentry, touch mode and swiping without sheet collapse. The production cast-to-actor-to-series route also passed on tablet.
- Final corrected-poster fixtures: `D:/workspace/artifacts/related-poster-release-check-20261210`. Shared-series evidence: `D:/workspace/artifacts/unified-series-final-input-20261210`. Earlier geometry and production cast navigation evidence is linked in the popup audit.
- Source credential scanning and release network-isolation checks passed. Publication remains gated by full unit tests in the loopback-only network namespace, debug/release lint, signed standard/Fire TV builds, package/version checks and the complete four-APK set. Deployment does not invoke device playback tests or content providers.

Physical Fire TV was left undisturbed for these UI changes. TV configuration on tablet/Poco is coverage of layout/navigation policy, not proof of every Fire OS behavior. A separately requested series-screen mockup is a proposal and is excluded from this release.
