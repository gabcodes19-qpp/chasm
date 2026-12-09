package app.aether.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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

    /**
     * CHASM's own card is over the lockscreen, with the line set in its own type. While it is, the
     * system player keeps the artist it knows: two copies of the same line, one in each typeface,
     * would be one too many. [redraw] is told either way.
     */
    @Volatile
    private var card = false

    private val _sung = MutableStateFlow<Sung?>(null)

    /**
     * The line as the floating player reads it, whether or not it is also on the lockscreen: it is
     * worked out once and shared by both surfaces.
     */
    val sung: StateFlow<Sung?> = _sung.asStateFlow()

    /** Set by the service: redraw the media notification now, on its own thread. */
    @Volatile
    var redraw: (() -> Unit)? = null

    val now: Sung? get() = current

    /** The line as the system player should carry it: nothing while CHASM's own card has it. */
    val mediaLine: String? get() = if (card) null else current?.line

    /** Whether CHASM's own card is over the lockscreen now. */
    val cardVisible: Boolean get() = card

    /** CHASM's card came over the lockscreen, or went: the media session's artist follows. */
    fun setCard(up: Boolean) {
        if (card == up) return
        card = up
        redraw?.invoke()
    }

    /** The line changed for the floating player; the lockscreen follows [show] only. */
    fun line(sung: Sung?) {
        if (_sung.value == sung) return
        _sung.value = sung
    }

    /**
     * The line has changed (or the words have gone): show this, or nothing, on the lockscreen. The
     * floating player follows [line] whether or not the lockscreen wants the words, so it is not
     * touched here.
     */
    fun show(sung: Sung?) {
        val before = current
        if (before == sung) return
        current = sung
        redraw?.invoke()
    }

    /** The service is going: forget the line and the way back to it. */
    fun clear() {
        current = null
        card = false
        _sung.value = null
        redraw = null
    }
}
