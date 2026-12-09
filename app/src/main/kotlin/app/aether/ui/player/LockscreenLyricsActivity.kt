package app.aether.ui.player

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.PowerManager
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aether.AetherApp
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.theme.Ink
import app.aether.core.model.PlaybackStatus
import app.aether.core.designsystem.theme.Type
import app.aether.player.LockscreenLyrics
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The line being sung, over the lockscreen, in CHASM's own type.
 *
 * Android's media player gives an app no say in the face it uses. This is a small translucent
 * activity with `showWhenLocked`, so it sits over the keyguard without dismissing it: the clock and
 * the notifications are still there, and the words are set in EB Garamond as everywhere else in the
 * app. It appears when the screen wakes with music playing and goes when the phone is unlocked or
 * the screen goes off; while it is up the media session keeps the artist, so the line is not printed
 * twice. Without it, the session's own metadata still carries the line (see [LockscreenLyrics]).
 */
class LockscreenLyricsActivity : ComponentActivity() {
    private var listening = false

    /**
     * The card takes itself away when the phone is unlocked or the screen goes off. It listens here,
     * in the activity, rather than being finished from the app's receiver: an activity that is
     * already over the keyguard does not need a background start to close.
     */
    private val stopper = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF || intent.action == Intent.ACTION_USER_PRESENT) finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A race with the unlock key: the card is only ever the lockscreen's.
        if (getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true) {
            finish()
            return
        }
        setShowWhenLocked(true)
        setTurnScreenOn(false)
        setFinishOnTouchOutside(true)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setGravity(Gravity.BOTTOM)
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        runCatching {
            ContextCompat.registerReceiver(
                this,
                stopper,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_USER_PRESENT)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            listening = true
        }
        showing = true

        setContent {
            val container = (application as AetherApp).container
            val sung by LockscreenLyrics.sung.collectAsStateWithLifecycle()
            val state by container.playback.state.collectAsStateWithLifecycle()
            val position by container.playback.position.collectAsStateWithLifecycle()
            val lockOn by container.settings.lockLyrics.collectAsStateWithLifecycle()
            val progress = if (state.durationMs > 0) (position.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f

            DisposableEffect(Unit) {
                LockscreenLyrics.setCard(true)
                onDispose { LockscreenLyrics.setCard(false) }
            }

            // The card is the lockscreen's while the words are wanted and a song is playing. Pausing
            // from the keyguard's own controls closes it here, without asking for a background start.
            LaunchedEffect(lockOn, state.current?.id, state.isPlaying, state.status) {
                val playing = state.isPlaying || state.status == app.aether.core.model.PlaybackStatus.BUFFERING
                if (!lockOn || state.current == null || !playing) finish()
            }

            val card = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp)
                    .padding(bottom = 10.dp)
                    .clip(card)
                    .background(Brush.verticalGradient(listOf(Color(0xF20A0A0A), Color(0xF7000000))))
                    .border(1.dp, Ink.Hairline, card)
                    // The card covers the keyguard's own "swipe up" area, so it carries the gesture
                    // itself: up unlocks, a touch puts it away until the next wake.
                    .pointerInput(Unit) {
                        var pulled = 0f
                        detectVerticalDragGestures(
                            onVerticalDrag = { change, amount ->
                                change.consume()
                                pulled = (pulled - amount).coerceAtLeast(0f)
                            },
                            onDragEnd = {
                                if (pulled > 56.dp.toPx()) unlockFromCard()
                                pulled = 0f
                            },
                            onDragCancel = { pulled = 0f },
                        )
                    }
                    .clickable { finish() }
                    .padding(horizontal = 24.dp, vertical = 20.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Txt("CHASM", Type.Label, color = Ink.Grey, upper = true)
                        Spacer(Modifier.weight(1f))
                        Txt("The line", Type.Label, color = Ink.Dim, upper = true)
                    }
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth().heightIn(min = 96.dp), contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            targetState = sung?.line?.takeIf { it.isNotBlank() },
                            transitionSpec = {
                                (fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                                    slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it / 6 })
                                    .togetherWith(
                                        fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                                            slideOutVertically(spring(stiffness = Spring.StiffnessMedium)) { -it / 6 },
                                    )
                            },
                            contentAlignment = Alignment.Center,
                            label = "lockscreen-line",
                        ) { line ->
                            if (line != null) {
                                Txt(
                                    line,
                                    Type.Title.copy(
                                        fontSize = 32.sp,
                                        lineHeight = 39.sp,
                                        fontWeight = FontWeight.W500,
                                    ),
                                    align = TextAlign.Center,
                                    maxLines = 3,
                                )
                            } else {
                                Txt("…", Type.Display, color = Ink.Dim, align = TextAlign.Center)
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(Ink.Hairline))
                    Spacer(Modifier.height(12.dp))
                    Txt(sung?.title ?: state.current?.title.orEmpty(), Type.TitleSmall, maxLines = 1, align = TextAlign.Center)
                    Spacer(Modifier.height(3.dp))
                    Txt(sung?.artist ?: state.current?.artistLine.orEmpty(), Type.Meta, color = Ink.Grey, maxLines = 1, align = TextAlign.Center)
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.White.copy(alpha = 0.1f))) {
                        Box(Modifier.fillMaxWidth(progress).height(1.dp).background(Ink.White.copy(alpha = 0.65f)))
                    }
                    Spacer(Modifier.height(12.dp))
                    Txt(
                        "Swipe up to unlock  ·  touch to put away",
                        Type.Micro,
                        color = Ink.Dim,
                        align = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
    }

    /** A swipe up on the card is the keyguard's own: ask Android to dismiss it, then go. */
    private fun unlockFromCard() {
        getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_FINISH) finish()
    }

    override fun onStop() {
        // Put away by its own touch while the keyguard is still up: it stays away until the phone
        // is unlocked or the screen goes off and wakes again, so it cannot spring back over the
        // keyguard and trap the swipe that would unlock the phone.
        if (isFinishing) {
            val keyguard = getSystemService(KeyguardManager::class.java)
            val power = getSystemService(PowerManager::class.java)
            if (keyguard?.isKeyguardLocked == true && power?.isInteractive == true) {
                LockscreenLyricsSurface.dismissedForThisWake = true
            }
        }
        super.onStop()
    }

    override fun onDestroy() {
        showing = false
        if (listening) runCatching { unregisterReceiver(stopper) }
        listening = false
        LockscreenLyrics.setCard(false)
        super.onDestroy()
    }

    companion object {
        @Volatile
        var showing = false
            private set

        const val ACTION_FINISH = "app.aether.lockscreen.FINISH"

        internal fun finish(context: Context) {
            if (!showing) return
            runCatching {
                context.startActivity(
                    Intent(context, LockscreenLyricsActivity::class.java)
                        .setAction(ACTION_FINISH)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                )
            }
        }
    }
}

/**
 * Decides when CHASM's card has the lockscreen: when the screen wakes with music playing and the
 * keyguard still up, and only while the listener wants words there. It also takes the card away
 * when the phone is unlocked, the screen goes off, or playback stops. Android may refuse a
 * background activity start; the media session's own line remains as the fallback.
 */
class LockscreenLyricsSurface(private val app: AetherApp) {
    private val context: Context get() = app
    private var started = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                // The player's state and the line are read on the next tick; the screen's own
                // wake-up is the trigger, so a song already playing is not left without words.
                Intent.ACTION_SCREEN_ON -> showIfItShould()
                // A new wake, or an unlock, is a new invitation: a card put away last time may
                // come back. It is never restarted while the same keyguard is still up.
                Intent.ACTION_SCREEN_OFF, Intent.ACTION_USER_PRESENT -> dismissedForThisWake = false
            }
        }
    }

    fun start() {
        if (started) return
        started = true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        app.container.scope.launch {
            combine(app.container.playback.state, LockscreenLyrics.sung) { state, _ -> state }
                .collect { showIfItShould() }
        }
    }

    private fun showIfItShould() {
        val container = app.container
        if (!container.settings.lockLyrics.value || dismissedForThisWake) {
            LockscreenLyricsActivity.finish(app)
            return
        }
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        val state = container.playback.state.value
        val ready = keyguard?.isKeyguardLocked == true &&
            power?.isInteractive == true &&
            state.current != null &&
            (state.isPlaying || state.status == PlaybackStatus.BUFFERING) &&
            LockscreenLyrics.now != null
        if (!ready) {
            LockscreenLyricsActivity.finish(app)
            return
        }
        if (LockscreenLyricsActivity.showing) return
        runCatching {
            context.startActivity(
                Intent(context, LockscreenLyricsActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        }
    }

    companion object {
        /**
         * The listener put the card away while the keyguard was still up. It is not started again
         * for this wake; the screen going off, or the phone being unlocked, invites it back.
         */
        @Volatile
        var dismissedForThisWake = false
    }
}
