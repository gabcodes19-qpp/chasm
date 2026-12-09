package app.aether.ui.player

import app.aether.Container
import app.aether.core.model.MediaKind
import app.aether.core.model.Outcome
import app.aether.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Chain: a thread of songs grown from the one playing, each chosen from the one before it. It
 * asks the source what follows, takes the first song not already here, and asks again from that
 * song, so the queue becomes a walk through the catalogue rather than a single radio list. Nothing
 * is repeated and the song playing now is never one of them.
 */
object Chain {
    /** A dozen songs, each chosen from the one before: a thread long enough to carry a stretch. */
    const val LENGTH = 12

    suspend fun grow(container: Container, seed: Track): List<Track> = withContext(Dispatchers.IO) {
        val known = container.playback.state.value.queue.mapTo(HashSet()) { it.id }
        val chain = LinkedHashMap<app.aether.core.model.MediaId, Track>()
        var cursor = seed
        while (chain.size < LENGTH) {
            val source = container.sources.of(cursor.id) ?: break
            val next = (source.upNext(cursor.copy(context = null)) as? Outcome.Ok)?.value ?: break
            val pick = next.tracks.firstOrNull {
                it.available &&
                    it.kind != MediaKind.EPISODE &&
                    it.id != cursor.id &&
                    it.id !in known
            } ?: break
            chain[pick.id] = pick
            known += pick.id
            cursor = pick
        }
        chain.values.toList()
    }
}
