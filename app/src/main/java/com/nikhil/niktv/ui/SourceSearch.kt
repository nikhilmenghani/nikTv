package com.nikhil.niktv.ui

import com.nikhil.niktv.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class ServerCheck { WAITING, CHECKING, FOUND, FAILED }
data class SourceServerStatus(val id: String, val name: String, val state: ServerCheck = ServerCheck.WAITING,
    val streams: List<AlternateStream> = emptyList())

/** Bounded fan-out; preferred servers finish before fallback servers start. */
internal suspend fun scanSourceServers(
    servers: List<SourceServerStatus>, preferred: List<String>, stopAfterPreferred: Boolean,
    lookup: suspend (String) -> List<AlternateStream>,
    update: (String, ServerCheck, List<AlternateStream>) -> Unit
): List<AlternateStream> = coroutineScope {
    val slots = Semaphore(3)
    suspend fun scan(rows: List<SourceServerStatus>) = rows.map { server -> async {
        slots.withPermit {
            update(server.id, ServerCheck.CHECKING, emptyList())
            val links = try { lookup(server.id) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { emptyList() }
            update(server.id, if (links.isEmpty()) ServerCheck.FAILED else ServerCheck.FOUND, links)
            links
        }
    } }.awaitAll().flatten()
    val first = scan(servers.filter { it.id in preferred }.sortedBy { preferred.indexOf(it.id) })
    if (stopAfterPreferred && first.isNotEmpty()) first
    else if (!stopAfterPreferred) first + scan(servers.filter { it.id !in preferred })
    else {
        var found = emptyList<AlternateStream>()
        for (batch in servers.filter { it.id !in preferred }.chunked(3)) {
            found = scan(batch)
            if (found.isNotEmpty()) break
        }
        found
    }
}

internal fun seriesSourceKey(profile: String, target: AlternateSourceTarget): String =
    alternateProgressKey(profile, target.copy(season = null, episode = null))


/** Independent pipelines: one backend failing cannot discard the other's links. */
internal suspend fun automaticSourceResults(native: suspend () -> List<AlternateStream>,
    flixQuest: suspend () -> List<AlternateStream>): List<AlternateStream> = coroutineScope {
    suspend fun safe(block: suspend () -> List<AlternateStream>) = try { block() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { emptyList() }
    val first = async { safe(native) }
    val second = async { safe(flixQuest) }
    (first.await() + second.await()).distinctBy { it.id }
}

/** Attach only currently selectable links; cached/reopened sessions get equivalent tiles. */
internal fun sourceServerTiles(checks: List<SourceServerStatus>, streams: List<AlternateStream>,
    catalog: List<FlixQuestProvider> = emptyList()): List<SourceServerStatus> {
    val available = streams.associateBy { it.id }
    val rows = if (catalog.isEmpty()) checks else catalog.map { provider ->
        checks.firstOrNull { it.id == provider.id } ?: SourceServerStatus(provider.id, provider.name)
    }
    val seen = mutableSetOf<String>()
    val tiles = rows.map { row ->
        val backend = row.id.removePrefix("flixquest:")
        val choices = (row.streams.mapNotNull { available[it.id] } +
            streams.filter { it.id.startsWith("flixquest:$backend:") }).distinctBy { it.id }
        seen.addAll(choices.map { it.id })
        row.copy(state = if (choices.isNotEmpty()) ServerCheck.FOUND else row.state, streams = choices)
    }
    return tiles + alternateServerRows(streams.filterNot { it.id in seen }).map { row ->
        SourceServerStatus("resolved:${row.title}", row.title, ServerCheck.FOUND, row.streams)
    }
}

private val SOURCE_HEIGHT_LABEL = Regex("^\\s*(\\d{3,4})p\\b", RegexOption.IGNORE_CASE)

internal fun sourceStreamHeight(stream: AlternateStream): Int = stream.height?.takeIf { it > 0 }
    ?: SOURCE_HEIGHT_LABEL.find(stream.label)?.groupValues?.get(1)?.toIntOrNull() ?: -1

internal fun sourceServerDisplayName(server: SourceServerStatus): String = server.name.removePrefix("FlixQuest · ")
    .split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) }

internal data class SourceServerSections(val available: List<SourceServerStatus>,
    val unavailable: List<SourceServerStatus>, val pending: List<SourceServerStatus>)

/** Keep live card order stable; settle into best-quality order only when scanning finishes. */
internal fun sourceServerSections(tiles: List<SourceServerStatus>, loading: Boolean): SourceServerSections {
    val available = tiles.filter { it.streams.isNotEmpty() }.map {
        it.copy(streams = it.streams.sortedByDescending(::sourceStreamHeight))
    }
    val ordered = if (loading) available else available.sortedWith(
        compareByDescending<SourceServerStatus> { it.streams.maxOfOrNull(::sourceStreamHeight) ?: -1 }
            .thenBy { sourceServerDisplayName(it).lowercase(java.util.Locale.ROOT) }.thenBy { it.id })
    return SourceServerSections(ordered,
        tiles.filter { it.streams.isEmpty() && it.state in listOf(ServerCheck.FAILED, ServerCheck.FOUND) },
        tiles.filter { it.streams.isEmpty() && it.state in listOf(ServerCheck.WAITING, ServerCheck.CHECKING) })
}
