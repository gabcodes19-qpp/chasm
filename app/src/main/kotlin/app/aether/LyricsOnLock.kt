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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The line being sung, worked out on the phone and handed to the surfaces that show it: the media
 * player Android shows on the lockscreen and the always-on display, and the floating player over
 * other apps. The words come from the same place the lyrics view gets them, so a kept or cached song
 * has them offline. Nothing is drawn over another app except the floating player the listener asked
 * for.
 */
class LyricsOnLock(private val app: Container) {
    fun start() {
        app.scope.launch {
            // Nothing is fetched while neither surface wants the words, or while timed words are off.
            combine(app.settings.lockLyrics, app.settings.floatingPlayer, app.settings.timedLyrics) { lock, floating, timed ->
                timed && (lock || floating)
            }
                .distinctUntilChanged()
                .collectLatest { wanted ->
                    if (!wanted) {
                        LockscreenLyrics.line(null)
                        LockscreenLyrics.show(null)
                        return@collectLatest
                    }
                    app.playback.state
                        .map { it.current }
                        .distinctUntilChanged { a, b -> a?.id == b?.id }
                        .collectLatest { track ->
                            if (track == null || track.isVideo) {
                                LockscreenLyrics.line(null)
                                LockscreenLyrics.show(null)
                                return@collectLatest
                            }
                            // A new song starts with no line: the old one must not stand over it while
                            // its words are found.
                            LockscreenLyrics.line(null)
                            LockscreenLyrics.show(null)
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
                                LockscreenLyrics.line(null)
                                LockscreenLyrics.show(null)
                                return@collectLatest
                            }
                            // The words follow the song's clock; the listener can nudge a library whose
                            // timings run a beat early or late (Settings, Now Playing).
                            while (currentCoroutineContext().isActive) {
                                val at = app.playback.positionNow() + app.settings.lyricsOffset.value
                                val sung = lyricMoment(lines, at)?.text.orEmpty()
                                    .takeIf { it.isNotBlank() }
                                    ?.let { LockscreenLyrics.Sung(track.title, track.artistLine, it) }
                                // The floating player reads every line; the lockscreen only when the
                                // listener has asked for words there.
                                LockscreenLyrics.line(sung)
                                LockscreenLyrics.show(if (app.settings.lockLyrics.value) sung else null)
                                delay(400)
                            }
                        }
                }
        }
    }
}
