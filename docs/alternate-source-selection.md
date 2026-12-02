# Automatic alternate-source selection

Start as soon as a playable 1080p or higher stream is found. Otherwise select the best available quality after three distinct servers return playable results. Multiple qualities from one server count once; empty or failed checks do not count. Exhaustion or the existing safety deadline selects the best available result. Details exposes manual selection and editing; Cancel stops preparation.

## Server confidence

Each profile records successful and unsuccessful completed server checks. The smoothed score is `(successes + 1) / (successes + failures + 2)`. Untested servers start neutral; higher scores are checked first within the existing bounded concurrency. This measures lookup reliability, not guaranteed playback quality. Cancellation and unfinished checks do not penalize a server. Explicit series server preferences remain respected.

Counters use per-device components in portable profile preferences so configuration sync can merge different devices without replacing their counts. The lookup captures the originating profile before work starts. No playback URLs, credentials or media titles are stored in confidence records. Ranking uses existing lookup outcomes and makes no extra provider requests.

## Next and Previous episode

Playback stores the selected backend, including the FlixQuest server ID, rather than leaving a native result labelled as AUTO. Episode transitions try that backend first; a successful response avoids fetching the server catalogue. A miss checks remaining FlixQuest servers when applicable, then broader alternate sources. Existing quality preference is retained when available.

The shared preparation popup appears in IPTV and Torrent alternate-source players, reports selected-server and fallback stages, and exposes Cancel and Choose source. Failures and timeouts remain visible with Retry. Cancelling invalidates the playback request so late responses cannot switch episodes. The existing episode keeps playing until a replacement is ready.

## Split-view countdown

Each split/multi-view series pane with a next episode uses the shared final-30-second calculation and non-interactive countdown badge. The pane samples its existing local playback clock; seeking updates the badge within 200 ms. Live channels, movies, missing next episodes, loading states and failed panes do not show it. Replacing a player/episode resets the countdown. The badge does not request focus, select a pane or resolve any source; the central transport controls retain ownership.
