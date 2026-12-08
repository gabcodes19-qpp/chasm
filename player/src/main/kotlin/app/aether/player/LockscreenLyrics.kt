package app.aether.player

/**
 * The line being sung, for the media player's own surface: the notification Android shows on the
 * lockscreen, and on the always-on display where the phone repeats it. Android doesn't let an app
 * draw on the lockscreen itself, so the line takes the artist's place there, and the song's name
 * stays above it.
 *
 * The app works out the line from the same words the lyrics view shows (so a kept or cached song
 * has them offline) and calls [show]; the service reads [now] whenever it builds the notification
 * and is asked to build it again when the line changes ([redraw], set by the service).
 */
object LockscreenLyrics {
    /** The song and the line being sung, as the lockscreen should read them. */
    data class Sung(val title: String, val artist: String, val line: String)

    @Volatile
    private var current: Sung? = null

    /** Set by the service: redraw the media notification now, on its own thread. */
    @Volatile
    var redraw: (() -> Unit)? = null

    val now: Sung? get() = current

    /** The line has changed (or the words have gone): show this, or nothing. */
    fun show(sung: Sung?) {
        val before = current
        if (before == sung) return
        current = sung
        redraw?.invoke()
    }

    /** The service is going: forget the line and the way back to it. */
    fun clear() {
        current = null
        redraw = null
    }
}
