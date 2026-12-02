# Profile-owned Live TV subcategories

- Open IPTV category settings and choose **Choose channel subcategories** (the hierarchy icon). Existing provider category selection and ordering remain available.
- The editor includes All channels, Language, Region, Genre & theme, Service & network, Quality, and each provider category. Expand a group, choose the channel types to keep, then Save. Cancel discards the draft.
- A collection's subcategory dropdown also offers temporary channel-type/provider-category filtering and a shortcut to the saved choices.
- Types: Movies, Series & entertainment, News, Discovery & documentaries, Cartoons & kids, Devotional, Cricket, Other sports, Music, and Unclassified.
- Classification uses recognizable channel names first, then the original provider folder. It deliberately ignores the current EPG programme. This is a catalogue aid, not verification of audio language or broadcasting rights. Unclassified stays visible by default.
- Restrictions combine across matching groups and the provider category. A source tagged with multiple languages remains available if either language permits that type. A custom collection's own restriction applies within that collection.
- Preferences belong to the viewing profile and connection, in the existing portable `browse_collections` domain. Group membership hashes are excluded from preference identity so refreshing categories preserves choices. GitHub sync uses the existing preference outbox.
- The shared content gate applies saved source/group restrictions to Search, favourites, history, downloaded-item listings, and player queues. Raw catalogue metadata is retained so disabled categories can be configured again. These choices never delete files or provider caches, stop current playback, or make extra provider requests.
- Mobile titles have their own row; secondary controls are compact. Tablet, TV and mobile landscape use the shared collection controls and tile labels.

## Targeted validation

Offline unit coverage checks identity-first classification, all grouping modes, bilingual sources, stable saved keys, viewer/connection isolation, portable sync records, search/history/queue filtering, and restoring disabled choices.

The isolated device fixture covers selected popup entry, D-pad actions, returning to the trigger, saved choices, card labels and the compact category header. It uses synthetic channels and no provider calls. The channel viewport regression also covers paging, EPG changes, pins and phone rotation. The connected tablet ignores application orientation requests; portrait rotation scenarios are run on Poco instead.
