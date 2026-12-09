package app.aether.ui.player

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.aether.AetherApp
import app.aether.MainActivity
import app.aether.core.designsystem.art.ArtTreatment
import app.aether.core.designsystem.art.TreatedArtwork
import app.aether.core.designsystem.component.Glyph
import app.aether.core.designsystem.component.Icon
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Type
import app.aether.core.model.PlaybackState
import app.aether.player.LockscreenLyrics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Starts and stops the floating player; a no-op without Android's "Display over other apps" grant. */
object FloatingPlayer {
    fun start(context: Context) {
        if (!Settings.canDrawOverlays(context)) {
            (context.applicationContext as? AetherApp)?.container?.settings?.setFloatingPlayer(false)
            return
        }
        runCatching { context.startService(Intent(context, FloatingPlayerService::class.java)) }
    }

    fun stop(context: Context) {
        context.stopService(Intent(context, FloatingPlayerService::class.java))
    }
}

/**
 * Brings the floating player back when CHASM leaves the screen, even if the app was opened by
 * playback rather than by its own launcher. Starting it while the app is in front is allowed but
 * pointless: the service keeps its window hidden until the app is behind something else.
 */
object FloatingPlayerDriver {
    fun start(app: AetherApp) {
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                val container = app.container
                if (container.settings.floatingPlayer.value &&
                    Settings.canDrawOverlays(app) &&
                    container.playback.state.value.current != null
                ) {
                    FloatingPlayer.start(app)
                }
            }
        })
    }
}

/**
 * The floating player: a small glass cover over whatever is on screen. Touched, it opens into the
 * song, the line being sung and the three keys that matter; dragged, it goes where it's put. The
 * line is the same one the lockscreen uses ([LockscreenLyrics.sung]), so the two never disagree.
 *
 * It is a plain started service, kept alive by playback's foreground service; it is not a
 * foreground service of its own, so it never asks for a second notification. It is only visible
 * while CHASM is in the background: the process lifecycle shows it as the last page goes away and
 * hides it the moment the app comes back, so it never sits over CHASM itself.
 */
class FloatingPlayerService : Service() {
    private val app get() = application as AetherApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val owner = OverlayOwner()

    private lateinit var windowManager: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var view: ComposeView? = null
    private var expanded by mutableStateOf(false)
    private var foreground = true

    /** Whether CHASM itself is on screen: the player belongs to the room behind other apps, not over it. */
    private val process = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            foreground = true
            showIfItShould()
        }

        override fun onStop(owner: LifecycleOwner) {
            foreground = false
            showIfItShould()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        windowManager = getSystemService(WindowManager::class.java)
        owner.resume()
        app.container.playback.connect()

        val screen = screenSize()
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screen.x - dp(74)).coerceAtLeast(0)
            y = (screen.y / 3).coerceAtLeast(0)
        }

        foreground = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        ProcessLifecycleOwner.get().lifecycle.addObserver(process)

        val content = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                val state by app.container.playback.state.collectAsStateWithLifecycle()
                val sung by LockscreenLyrics.sung.collectAsStateWithLifecycle()
                FloatingPlayerContent(
                    state = state,
                    sung = sung,
                    expanded = expanded,
                    onExpand = {
                        expanded = it
                        view?.post { clamp() }
                    },
                    onMove = ::moveBy,
                    onClose = {
                        app.container.settings.setFloatingPlayer(false)
                        stopSelf()
                    },
                    onOpen = ::openApp,
                    onToggle = { app.container.playback.toggle() },
                    onNext = { app.container.playback.next() },
                    onPrevious = { app.container.playback.previous() },
                )
            }
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> clamp() }
        }
        view = content
        try {
            windowManager.addView(content, params)
        } catch (e: Exception) {
            stopSelf()
            return
        }
        showIfItShould()

        scope.launch {
            app.container.settings.floatingPlayer.collectLatest { on -> if (!on) stopSelf() }
        }
        scope.launch {
            app.container.playback.state.collect { showIfItShould() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        view?.post { clamp() }
    }

    override fun onDestroy() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(process)
        scope.cancel()
        view?.let { runCatching { windowManager.removeView(it) } }
        view = null
        owner.destroy()
        super.onDestroy()
    }

    /**
     * Visible only behind another app: never over CHASM, and only while there is a song to show. A
     * foregrounded CHASM hides the window rather than removing it, so coming back out is a frame,
     * not a service start and a fresh composition.
     */
    private fun showIfItShould() {
        val v = view ?: return
        val wanted = !foreground &&
            app.container.settings.floatingPlayer.value &&
            app.container.playback.state.value.current != null
        v.visibility = if (wanted) View.VISIBLE else View.GONE
    }

    /** The drag ended: the card is already under the finger; the window catches up in one move. */
    private fun moveBy(dx: Float, dy: Float) {
        val v = view ?: return
        val screen = screenSize()
        val maxX = (screen.x - v.width).coerceAtLeast(0)
        val maxY = (screen.y - v.height).coerceAtLeast(0)
        params.x = (params.x + dx.toInt()).coerceIn(0, maxX)
        params.y = (params.y + dy.toInt()).coerceIn(0, maxY)
        runCatching { windowManager.updateViewLayout(v, params) }
    }

    private fun clamp() {
        val v = view ?: return
        val screen = screenSize()
        val x = params.x.coerceIn(0, (screen.x - v.width).coerceAtLeast(0))
        val y = params.y.coerceIn(0, (screen.y - v.height).coerceAtLeast(0))
        if (x == params.x && y == params.y) return
        params.x = x
        params.y = y
        runCatching { windowManager.updateViewLayout(v, params) }
    }

    private fun openApp() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_NOW_PLAYING, true),
        )
    }

    private fun screenSize(): Point {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            return Point(bounds.width(), bounds.height())
        }
        val metrics = resources.displayMetrics
        return Point(metrics.widthPixels, metrics.heightPixels)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}

@Composable
private fun FloatingPlayerContent(
    state: PlaybackState,
    sung: LockscreenLyrics.Sung?,
    expanded: Boolean,
    onExpand: (Boolean) -> Unit,
    onMove: (Float, Float) -> Unit,
    onClose: () -> Unit,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
) {
    val track = state.current ?: return
    val shape = if (expanded) RoundedCornerShape(22.dp) else CircleShape
    // The card follows the finger in its own layer; the window is moved once, when it's let go.
    var drag by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier
            .padding(4.dp)
            .graphicsLayer {
                translationX = drag.x
                translationY = drag.y
            }
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xF20D0D0D), Color(0xF2000000))))
            .border(1.dp, Ink.Hairline, shape)
            .pointerInput(expanded) {
                detectDragGestures(
                    onDrag = { change, amount ->
                        change.consume()
                        drag += amount
                    },
                    onDragEnd = {
                        val moved = drag
                        drag = Offset.Zero
                        if (moved != Offset.Zero) onMove(moved.x, moved.y)
                    },
                    onDragCancel = { drag = Offset.Zero },
                )
            },
    ) {
        if (!expanded) {
            Box(
                Modifier.size(58.dp).clickable { onExpand(true) },
                contentAlignment = Alignment.Center,
            ) {
                TreatedArtwork(track.artwork, ArtTreatment.Cover, Modifier.fillMaxSize(), sizeHintPx = 240)
                if (track.artwork.url(240) == null) Icon(Glyph.Lyrics, size = 22.dp, color = Ink.Grey)
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Brush.horizontalGradient(listOf(Color.Transparent, Ink.Edge, Color.Transparent))),
                )
            }
        } else {
            Column(Modifier.width(304.dp).padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).clickable { onOpen() }) {
                        TreatedArtwork(track.artwork, ArtTreatment.Cover, Modifier.fillMaxSize(), sizeHintPx = 240)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f).clickable { onOpen() }) {
                        Txt(track.title, Type.Title, maxLines = 1)
                        Txt(track.artistLine, Type.Meta, color = Ink.Grey, maxLines = 1)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).clickable { onExpand(false) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Glyph.Down, size = 14.dp, color = Ink.Grey)
                        }
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).clickable { onClose() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Glyph.Close, size = 14.dp, color = Ink.Grey)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                // A fixed window for the words: a long line shortening or growing never changes the
                // card's height, so the screen behind it is never re-laid out mid-song.
                Box(Modifier.fillMaxWidth().height(72.dp), contentAlignment = Alignment.Center) {
                    AnimatedContent(
                        targetState = sung?.line?.takeIf { it.isNotBlank() },
                        transitionSpec = {
                            (fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                                slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it / 5 })
                                .togetherWith(
                                    fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                                        slideOutVertically(spring(stiffness = Spring.StiffnessMedium)) { -it / 5 },
                                )
                        },
                        contentAlignment = Alignment.Center,
                        label = "line",
                    ) { line ->
                        if (line != null) {
                            Txt(
                                line,
                                Type.Title.copy(fontSize = 18.sp, lineHeight = 24.sp),
                                maxLines = 3,
                                align = TextAlign.Center,
                            )
                        } else {
                            Txt("No words for this song", Type.Meta, color = Ink.Dim, maxLines = 2)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerKey(Glyph.Previous, onPrevious)
                    Spacer(Modifier.width(18.dp))
                    PlayerKey(if (state.isPlaying) Glyph.Pause else Glyph.Play, onToggle, size = 26.dp)
                    Spacer(Modifier.width(18.dp))
                    PlayerKey(Glyph.Next, onNext)
                }
            }
        }
    }
}

@Composable
private fun PlayerKey(glyph: Glyph, onClick: () -> Unit, size: Dp = 22.dp) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(glyph, size = size)
    }
}

/** Compose in a service needs an owner: this one only lives as long as the overlay. */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    fun resume() {
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}
