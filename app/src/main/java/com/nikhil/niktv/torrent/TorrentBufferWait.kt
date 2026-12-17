package com.nikhil.niktv.torrent

internal const val TORRENT_RANGE_WAIT_MS = 90_000L

/** Active time excludes background pauses. Bytes elsewhere in the file buy time,
 * but cannot keep a missing first piece waiting forever. */
internal class TorrentBufferWait(private val start: Long, private var highWater: Long) {
    enum class Action { WAIT, REPRIORITIZE, STALL }
    private var progressedAt = start
    private var prioritizedAt = start
    private var currentPiece: Int? = null

    fun check(now: Long, downloaded: Long, piece: Int): Action {
        if (piece != currentPiece) {
            currentPiece = piece
            prioritizedAt = now
            progressedAt = now
        }
        if (downloaded > highWater) {
            progressedAt = now
            highWater = downloaded
        }
        if (now - progressedAt >= 90_000L || now - start >= 600_000L) return Action.STALL
        if (now - prioritizedAt >= 30_000L) {
            prioritizedAt = now
            return Action.REPRIORITIZE
        }
        return Action.WAIT
    }
}
