package com.nikhil.niktv.torrent

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.discovery.*
import kotlinx.coroutines.CancellationException

/** Metadata is fetched on demand through the shared cache, never through torrent providers. */
@Composable
internal fun TorrentSeriesExtras(card: DiscoveryCard, kind: String, origin: FocusRequester,
    close: () -> Unit, open: (DiscoveryCard) -> Unit) {
    val context = LocalContext.current
    val repo = remember { DiscoveryRepository(context.applicationContext) }
    var people by remember(card.key) { mutableStateOf(emptyList<DiscoveryPerson>()) }
    var titles by remember(card.key) { mutableStateOf(emptyList<DiscoveryCard>()) }
    var busy by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var actor by remember { mutableStateOf<DiscoveryPerson?>(null) }
    var actorOrigin by remember { mutableStateOf<FocusRequester?>(null) }
    val entry = remember { FocusRequester() }
    LaunchedEffect(card.key, kind) {
        busy = true; failed = false
        try {
            if (kind == "Cast") people = repo.details(card).cast.filter { (it.id ?: 0) > 0 }.distinctBy { it.id }
            else titles = relevantDiscoveryRecommendations(card, repo.related(card))
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { failed = true }
        finally { busy = false }
    }
    SeriesExtrasSheet(true, kind, origin, close, enter = { runCatching { entry.requestFocus() }.getOrDefault(false) },
        fullWidth = kind == "Cast") {
        val top = LocalSeriesExtrasClose.current
        when {
            busy -> Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp)); Text("Loading ${kind.lowercase()}…")
            }
            failed -> Text("Could not load ${kind.lowercase()}. Close and try again.", Modifier.padding(16.dp))
            kind == "Cast" && people.isEmpty() || kind == "Related" && titles.isEmpty() ->
                Text("No ${kind.lowercase()} available.", Modifier.padding(16.dp))
            else -> LazyRow(Modifier.fillMaxWidth().onPreviewKeyEvent {
                if (it.key == Key.DirectionUp) { if (it.type == KeyEventType.KeyDown) top?.requestFocus(); true } else false
            }, contentPadding = PaddingValues(4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (kind == "Cast") itemsIndexed(people, key = { _, p -> p.id!! }) { index, person ->
                    val target = remember(person.id) { if (index == 0) entry else FocusRequester() }
                    DiscoveryCastTile(person, Modifier.focusRequester(target)) { actorOrigin = target; actor = person }
                } else itemsIndexed(titles, key = { _, c -> c.key }) { index, title ->
                    val target = remember(title.key) { if (index == 0) entry else FocusRequester() }
                    DiscoveryPhoneMediaCard(title.title, title.poster, title.date?.take(4).orEmpty(), 120.dp,
                        source = DiscoveryTileSource.TMDB, wide = false, modifier = Modifier.focusRequester(target),
                        onClick = { open(title) }, onLongClick = {}, onFocus = {})
                }
            }
        }
        actor?.let { person -> DiscoveryActorDialog(person, repo::actorCredits, close = { runCatching { actorOrigin?.requestFocus() }; actor = null },
            loadInfo = repo::actorInfo, open = open) }
    }
}
