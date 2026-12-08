package app.aether

import app.aether.player.LockscreenLyrics
import app.aether.ui.lyrics.Words
import app.aether.ui.lyrics.lyricMoment
import app.aether.ui.lyrics.wordsFor
import app.aether.ui.player.isVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The line being sung, worked out on the phone and handed to the media player's own surface, which
 * is what Android shows on the lockscreen (and on the always-on display where the phone repeats it).
 * The words come from the same place the lyrics view gets them, so a kept or cached song has them
 * offline. Nothing is drawn over another app.
 */
class LyricsOnLock(private val app: Container) {
    fun start() {
        app.scope.launch {
            app.settings.lockLyrics.collectLatest { on ->
                if (!on) {
                    LockscreenLyrics.show(null)
                    return@collectLatest
                }
                app.playback.state
                    .map { it.current }
                    .distinctUntilChanged { a, b -> a?.id == b?.id }
                    .collectLatest { track ->
                        if (track == null || track.isVideo) {
                            LockscreenLyrics.show(null)
                            return@collectLatest
                        }
                        // Words may be on the phone already, or come from a library: never on the
                        // thread that draws the player.
                        val words = try {
                            withContext(Dispatchers.IO) { wordsFor(app, track, own = null, ownPending = false) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            null
                        }
                        val lines = (words as? Words.Timed)?.lines.orEmpty()
                        if (lines.isEmpty()) {
                            LockscreenLyrics.show(null)
                            return@collectLatest
                        }
                        // The words follow the song's clock; the listener can nudge a library whose
                        // timings run a beat early or late (Settings, Now Playing).
                        while (currentCoroutineContext().isActive) {
                            val at = app.playback.positionNow() + app.settings.lyricsOffset.value
                            val line = lyricMoment(lines, at)?.text.orEmpty()
                            LockscreenLyrics.show(
                                line.takeIf { it.isNotBlank() }?.let {
                                    LockscreenLyrics.Sung(track.title, track.artistLine, it)
                                },
                            )
                            delay(400)
                        }
                    }
            }
        }
    }
}
