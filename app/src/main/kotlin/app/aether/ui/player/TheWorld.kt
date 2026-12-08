package app.aether.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.aether.core.designsystem.component.GlassCircle
import app.aether.core.designsystem.component.Glyph
import app.aether.core.designsystem.component.Icon
import app.aether.core.designsystem.component.LocalHaptics
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.component.clock
import app.aether.core.designsystem.component.quietClick
import app.aether.core.designsystem.theme.FluidSpring
import app.aether.core.designsystem.theme.FluidValue
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Type
import app.aether.core.model.PlaybackState
import app.aether.core.model.PlaybackStatus
import app.aether.core.model.RepeatMode
import app.aether.ui.LocalActions
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/** How far outside the globe the ticks stand, and how far the minute labels sit. */
private val TickReach = 14.dp
private val LabelReach = 25.dp

/** How far outside the globe the controls float, and how large they are. */
private val Orbit = 54.dp
private val PlayOrbit = 60.dp
private val PlaySize = 44.dp
private val SkipSize = 44.dp
private val KeySize = 44.dp

/** A little air between the globe's rim and the screen's edges, where the arc is widest. */
private val GlobeInset = 22.dp

/**
 * The World: the song's progress drawn as the lit face of a half-globe standing on the foot of the
 * screen. The elapsed side, from the left rim clockwise to the playhead, is silver and glowing; the
 * side still to come is charcoal. Continents, a faint graticule and the lights of cities turn under
 * the light. Ticks outside the rim mark the minutes (and smaller steps between them), bright behind
 * the playhead and dim ahead, with their times set along the arc. A needle rises from within the
 * globe to a bead on the tick ring, with the current time beside it. The elapsed and remaining times
 * stand with the transport keys over the globe's lower face, and the other controls float, bare, on
 * an outer arc.
 *
 * Its box is the instrument's: the globe's pivot is the bottom edge's midpoint, and everything else is
 * measured from it. Scrubbing is the same instrument: drag around the upper half and the light follows
 * the finger; the song moves when the finger lifts.
 */
@Composable
fun TheWorld(
    state: PlaybackState,
    position: State<Long>,
    liked: Boolean,
    hasLyrics: Boolean,
    onScrubbing: (Boolean) -> Unit,
    onLike: () -> Unit,
    onLyrics: () -> Unit,
    onQueue: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    running: Boolean = true,
    window: () -> Pair<Float, Float>? = { null },
) {
    val actions = LocalActions.current
    val haptics = LocalHaptics.current
    val durationMs = state.durationMs
    val positionMs = position.value
    val seek by rememberUpdatedState<(Long) -> Unit>({ actions.playback.seekTo(it) })
    val scrubbingNow by rememberUpdatedState(onScrubbing)

    // The song's place, carried on between the player's reports; a jump is travelled on a spring.
    val head = remember { WorldHead() }
    var scrub by remember { mutableStateOf<Float?>(null) }
    val scrubbing = scrub != null
    // Where the finger has the light. It glides after the touch on a stiff spring with no overshoot,
    // so a screen's jitter never shows as a jump.
    val glide = remember { FluidValue(0f, FluidSpring(0.11f, 1f), unit = 1f / 900f) }
    var glided by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(scrubbing) {
        if (!scrubbing) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            scrub?.let { glide.retarget(it) }
            glided = glide.step(((now - last) / 1e9f).coerceIn(0f, 0.05f))
            last = now
        }
    }

    // The hand, every frame the music or the finger moves it. The reports come four times a second;
    // the frames between carry the song on at the speed of time. One state read by the drawing only,
    // so the page is never composed again for a frame.
    LaunchedEffect(positionMs, durationMs, state.isPlaying, running, scrubbing) {
        head.report(positionMs, durationMs, state.isPlaying && running, System.nanoTime())
        if (!running) return@LaunchedEffect
        while (head.traveling || (state.isPlaying && durationMs > 0)) {
            withFrameNanos { now -> head.step(now) }
        }
    }

    // The words change once a second; only the drawing follows every frame.
    val second by remember(durationMs) {
        derivedStateOf {
            val shown = if (scrub != null) glided else head.shown.floatValue
            ((shown * durationMs).toLong() / 1000)
        }
    }
    val shownMs = second * 1000

    val measurer = rememberTextMeasurer()
    val stampStyle = remember { Type.Micro.copy(fontSize = 8.sp, letterSpacing = 0.04.em) }
    val nowStyle = remember { Type.Micro.copy(fontSize = 9.sp, letterSpacing = 0.03.em) }
    val minuteLabels = remember(durationMs, measurer, stampStyle) {
        labelsFor(durationMs, measurer, stampStyle)
    }
    val ticks = remember(durationMs) { ticksFor(durationMs) }
    // The finger's own clicks fall on the same seconds as the ticks it crosses.
    val hapticStep = remember(durationMs) { niceStep(durationMs / 1000.0 / 64.0) }
    val currentLabel = remember(second, measurer, nowStyle) {
        measurer.measure(AnnotatedString(clock(shownMs)), nowStyle)
    }
    val current by rememberUpdatedState(currentLabel)

    BoxWithConstraints(
        modifier
            .semantics {
                contentDescription = "Position"
                stateDescription = if (durationMs > 0) "${clock(positionMs)} of ${clock(durationMs)}" else "Not started"
                progressBarRangeInfo = ProgressBarRangeInfo(if (durationMs > 0) positionMs.toFloat() / durationMs else 0f, 0f..1f)
                setProgress { target ->
                    if (durationMs > 0) {
                        seek((target.coerceIn(0f, 1f) * durationMs).toLong())
                        true
                    } else false
                }
            },
    ) {
        val width = maxWidth
        val height = maxHeight
        val density = LocalDensity.current
        val widthPx = with(density) { width.toPx() }
        val heightPx = with(density) { height.toPx() }
        val pivot = Offset(widthPx / 2f, heightPx)
        val globe = minOf(width / 2 - GlobeInset, height - PlayOrbit - PlaySize / 2 - 4.dp).coerceAtLeast(1.dp)
        val globePx = with(density) { globe.toPx() }
        val orbit = globe + Orbit

        // The land, the grid and the dome, made once at this size: the resting face and the lit face
        // share them, so every frame of the light draws the same paths, not new ones.
        val landPath = remember(pivot, globePx) { pathOf(WorldMap.land, pivot.x, pivot.y, globePx, close = true) }
        val gridPath = remember(pivot, globePx) { pathOf(WorldMap.grid, pivot.x, pivot.y, globePx, close = false) }
        val dome = remember(pivot, globePx) {
            Path().apply {
                moveTo(pivot.x - globePx, pivot.y)
                arcTo(Rect(pivot.x - globePx, pivot.y - globePx, pivot.x + globePx, pivot.y + globePx), 180f, 180f, false)
                close()
            }
        }

        // The touch instrument, behind the drawing and the keys: a drag has to start on the globe or
        // its tick ring and go round the upper half. A pull down, or a tap, leaves the song alone.
        Spacer(
            Modifier
                .fillMaxSize()
                .pointerInput(durationMs, width, height) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (durationMs <= 0) return@awaitEachGesture
                        val from = down.position - pivot
                        if (from.y > 0.5f) return@awaitEachGesture
                        val reach = globe.toPx() + TickReach.toPx() + 6.dp.toPx()
                        if (from.getDistance() > reach) return@awaitEachGesture

                        var active = false
                        var mark = -1
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            if (!active) {
                                if ((change.position - down.position).getDistance() < viewConfiguration.touchSlop) continue
                                active = true
                                glide.snap(head.shown.floatValue)
                                glided = head.shown.floatValue
                                scrubbingNow(true)
                                haptics.light()
                            }
                            change.consume()
                            val p = change.position - pivot
                            var a = atan2(-p.y, p.x)
                            // Below the pivot it holds at the nearer end.
                            if (a < 0f) a = if (p.x < 0f) PI.toFloat() else 0f
                            val t = (1f - a / PI.toFloat()).coerceIn(0f, 1f)
                            scrub = t
                            val m = (t * durationMs / hapticStep).toInt()
                            if (m != mark) {
                                if (mark >= 0) haptics.tick()
                                mark = m
                            }
                        }
                        val target = scrub
                        if (active && target != null) {
                            head.landing(glided, target)
                            seek((target * durationMs).toLong())
                        }
                        scrub = null
                        if (active) scrubbingNow(false)
                    }
                },
        )

        // The globe as it rests: the dark sphere, its land, its graticule and the lights of towns.
        // Nothing in it follows the song, so it's drawn once, not every frame.
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val cx = pivot.x
                    val cy = pivot.y
                    val r = globePx
                    val coast = Stroke(0.65.dp.toPx(), cap = StrokeCap.Round)
                    val gridStroke = Stroke(0.55.dp.toPx(), cap = StrokeCap.Round)

                    onDrawBehind {
                        // The atmosphere outside the rim, a breath of light on black.
                        drawArc(Ink.White.copy(alpha = 0.030f), 180f, 180f, false, Offset(cx - r, cy - r), Size(r * 2, r * 2), style = Stroke(22.dp.toPx()))
                        drawArc(Ink.White.copy(alpha = 0.050f), 180f, 180f, false, Offset(cx - r, cy - r), Size(r * 2, r * 2), style = Stroke(11.dp.toPx()))
                        drawArc(Ink.White.copy(alpha = 0.085f), 180f, 180f, false, Offset(cx - r, cy - r), Size(r * 2, r * 2), style = Stroke(4.5.dp.toPx()))
                        drawArc(Ink.White.copy(alpha = 0.18f), 180f, 180f, false, Offset(cx - r, cy - r), Size(r * 2, r * 2), style = Stroke(1.2.dp.toPx()))

                        clipPath(dome) {
                            // The sphere: charcoal sea, a little lighter at the top where the air is thin.
                            drawRect(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF2C2C2C), Color(0xFF141414), Color(0xFF090909)),
                                    startY = cy - r,
                                    endY = cy,
                                ),
                                topLeft = Offset(cx - r, cy - r),
                                size = Size(r * 2, r),
                            )
                            // A soft lift from the upper left, so it reads as a ball, not a disc.
                            drawCircle(
                                Brush.radialGradient(
                                    listOf(Ink.White.copy(alpha = 0.065f), Color.Transparent),
                                    center = Offset(cx - r * 0.34f, cy - r * 0.66f),
                                    radius = r * 0.95f,
                                ),
                                radius = r * 0.95f,
                                center = Offset(cx - r * 0.34f, cy - r * 0.66f),
                            )
                            drawPath(landPath, Color(0xFF191919))
                            drawPath(landPath, Ink.White.copy(alpha = 0.17f), style = coast)
                            drawPath(gridPath, Ink.White.copy(alpha = 0.080f), style = gridStroke)
                            // The lights: towns thinly, cities more firmly.
                            drawLights(WorldMap.towns, cx, cy, r, bright = false)
                            drawLights(WorldMap.cities, cx, cy, r, bright = false)
                            // The limb darkens; the sphere turns away under its own edge.
                            drawCircle(
                                Brush.radialGradient(
                                    listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.58f)),
                                    center = Offset(cx, cy - r * 0.08f),
                                    radius = r * 1.02f,
                                ),
                                radius = r * 1.02f,
                                center = Offset(cx, cy - r * 0.08f),
                            )
                        }
                        // A hairline at the horizon, the last of the light on the rim.
                        drawArc(Ink.White.copy(alpha = 0.24f), 180f, 180f, false, Offset(cx - r, cy - r), Size(r * 2, r * 2), style = Stroke(0.9.dp.toPx()))
                    }
                },
        )

        // The instrument's lit side and everything that moves: the wedge, the tick ring, the needle,
        // the bead and the hours. This is the one thing drawn each frame.
        Canvas(Modifier.fillMaxSize()) {
            val cx = pivot.x
            val cy = pivot.y
            val r = globePx
            val shown = (if (scrub != null) glided else head.shown.floatValue).coerceIn(0f, 1f)
            val theta = PI.toFloat() + PI.toFloat() * shown
            val dir = Offset(cos(theta), sin(theta))
            val tickOut = r + TickReach.toPx()
            val labelRadius = r + LabelReach.toPx()
            val lit = shown > 0.0005f
            val span = Path()

            // The elapsed face: a silver wash under a brighter rim, cut at the playhead.
            if (lit) {
                span.reset()
                span.moveTo(cx, cy)
                span.arcTo(Rect(cx - r, cy - r, cx + r, cy + r), 180f, 180f * shown, false)
                span.close()
                drawPath(
                    span,
                    Brush.radialGradient(
                        0.00f to Ink.White.copy(alpha = 0.00f),
                        0.58f to Ink.White.copy(alpha = 0.03f),
                        0.86f to Ink.White.copy(alpha = 0.11f),
                        1.00f to Ink.White.copy(alpha = 0.34f),
                        center = Offset(cx, cy),
                        radius = r,
                    ),
                )
                clipPath(span) {
                    // The land keeps its own tone under the light: darker than the silver sea, with a
                    // bright coast, so the face still reads as the Earth and not a disc.
                    drawPath(landPath, Color.Black.copy(alpha = 0.22f))
                    drawPath(landPath, Ink.White.copy(alpha = 0.48f), style = Stroke(0.75.dp.toPx(), cap = StrokeCap.Round))
                    drawPath(gridPath, Ink.White.copy(alpha = 0.13f), style = Stroke(0.55.dp.toPx(), cap = StrokeCap.Round))
                    // The cities the light has reached come up out of the dark.
                    drawLights(WorldMap.cities, cx, cy, r, bright = true)
                    // The atmosphere gathers along the lit limb, a band of silver on the black.
                    drawArc(Ink.White.copy(alpha = 0.13f), 180f, 180f * shown, false, Offset(cx - r, cy - r), Size(r * 2, r * 2), style = Stroke(16.dp.toPx()))
                    drawArc(Ink.White.copy(alpha = 0.08f), 180f, 180f * shown, false, Offset(cx - r, cy - r), Size(r * 2, r * 2), style = Stroke(5.dp.toPx()))
                }
                // The rim itself: the day line.
                drawArc(Ink.White.copy(alpha = 0.82f), 180f, 180f * shown, false, Offset(cx - r, cy - r), Size(r * 2, r * 2), style = Stroke(1.3.dp.toPx()))
            }

            // Automix's window, just inside the rim: where this song will run into the next.
            window()?.let { (from, to) ->
                val a = from.coerceIn(0f, 1f)
                val b = to.coerceIn(a, 1f)
                if (b - a > 0.002f) {
                    drawArc(
                        Ink.White.copy(alpha = 0.14f),
                        180f + 180f * a,
                        180f * (b - a),
                        false,
                        Offset(cx - r + 5.dp.toPx(), cy - r + 5.dp.toPx()),
                        Size((r - 5.dp.toPx()) * 2, (r - 5.dp.toPx()) * 2),
                        style = Stroke(4.dp.toPx(), cap = StrokeCap.Round),
                    )
                    drawArc(
                        Ink.White.copy(alpha = 0.62f),
                        180f + 180f * a,
                        180f * (b - a),
                        false,
                        Offset(cx - r + 5.dp.toPx(), cy - r + 5.dp.toPx()),
                        Size((r - 5.dp.toPx()) * 2, (r - 5.dp.toPx()) * 2),
                        style = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            }

            // The ticks: each few seconds, the minutes longer. Passed ones are bright.
            ticks.forEach { tick ->
                val a = PI.toFloat() + PI.toFloat() * tick.at
                val unit = Offset(cos(a), sin(a))
                val passed = tick.at <= shown + 0.0008f
                val len = if (tick.major) 10.dp.toPx() else 5.dp.toPx()
                val alpha = if (passed) {
                    if (tick.major) 0.95f else 0.60f
                } else {
                    if (tick.major) 0.42f else 0.20f
                }
                drawLine(
                    Ink.White.copy(alpha = alpha),
                    Offset(cx + unit.x * (tickOut - len), cy + unit.y * (tickOut - len)),
                    Offset(cx + unit.x * tickOut, cy + unit.y * tickOut),
                    strokeWidth = if (tick.major) 1.15.dp.toPx() else 0.75.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // The current time, set at the playhead's own place on the label ring, above the bead.
            // The minute labels near it give way.
            val nowLayout = current
            val nowHalfW = nowLayout.size.width / 2f
            val nowHalfH = nowLayout.size.height / 2f
            val nowCenter = Offset(
                (cx + cos(theta) * labelRadius).coerceIn(nowHalfW + 2.dp.toPx(), size.width - nowHalfW - 2.dp.toPx()),
                (cy + sin(theta) * labelRadius).coerceIn(nowHalfH + 2.dp.toPx(), size.height - nowHalfH - 2.dp.toPx()),
            )

            // The minute labels, riding just outside the ticks and turning with the arc.
            minuteLabels.forEach { (at, layout) ->
                val a = PI.toFloat() + PI.toFloat() * at
                var center = Offset(cx + cos(a) * labelRadius, cy + sin(a) * labelRadius)
                val rotation = a * 180f / PI.toFloat() - 270f
                val rad = rotation * PI.toFloat() / 180f
                val cosR = abs(cos(rad))
                val sinR = abs(sin(rad))
                val halfW = (layout.size.width * cosR + layout.size.height * sinR) / 2f
                val halfH = (layout.size.width * sinR + layout.size.height * cosR) / 2f
                // The two ends stand at the very corners of the box: keep them whole, turned with
                // the arc, as the reference's 0:00 and total are.
                if (at <= 0f || at >= 1f) {
                    center = Offset(
                        center.x.coerceIn(halfW + 1.5.dp.toPx(), size.width - halfW - 1.5.dp.toPx()),
                        center.y.coerceIn(halfH + 1.5.dp.toPx(), size.height - halfH - 1.5.dp.toPx()),
                    )
                }
                // Leave the screen's edge, the crown to the play key, and the playhead's own time.
                if (center.x - halfW < 1.dp.toPx() || center.x + halfW > size.width - 1.dp.toPx()) return@forEach
                if (center.y - halfH < 1.dp.toPx() || center.y + halfH > size.height - 1.dp.toPx()) return@forEach
                if ((center - Offset(cx, cy - (globe + PlayOrbit).toPx())).getDistance() < PlaySize.toPx() / 2f + 8.dp.toPx()) return@forEach
                if ((center - nowCenter).getDistance() < halfW + nowHalfW + 5.dp.toPx()) return@forEach
                val passed = at <= shown + 0.0008f
                rotate(rotation, center) {
                    drawText(
                        layout,
                        topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f),
                        color = Ink.White.copy(alpha = if (passed) 0.85f else 0.32f),
                        shadow = Shadow(Color.Black.copy(alpha = 0.75f), blurRadius = 4.dp.toPx()),
                    )
                }
            }

            if (durationMs > 0) {
                // The needle, from within the face out to a bead on the tick ring. It starts above
                // the times at the foot, so it never cuts through them.
                val fromR = r * 0.58f
                val from = Offset(cx + dir.x * fromR, cy + dir.y * fromR)
                val to = Offset(cx + dir.x * (tickOut - 2.dp.toPx()), cy + dir.y * (tickOut - 2.dp.toPx()))
                drawLine(Ink.White.copy(alpha = 0.05f), from, to, 14.dp.toPx(), StrokeCap.Round)
                drawLine(Ink.White.copy(alpha = 0.12f), from, to, 6.dp.toPx(), StrokeCap.Round)
                drawLine(
                    Brush.linearGradient(
                        listOf(Ink.White.copy(alpha = 0.10f), Ink.White.copy(alpha = 0.95f)),
                        start = from,
                        end = to,
                    ),
                    from,
                    to,
                    1.25.dp.toPx(),
                    StrokeCap.Round,
                )
                val bead = Offset(cx + dir.x * tickOut, cy + dir.y * tickOut)
                drawCircle(Ink.White.copy(alpha = 0.10f), 11.dp.toPx(), bead)
                drawCircle(Ink.White.copy(alpha = 0.24f), 6.5.dp.toPx(), bead)
                drawCircle(Ink.White, 3.dp.toPx(), bead)
                drawCircle(Ink.White.copy(alpha = 0.50f), 5.5.dp.toPx(), bead, style = Stroke(0.7.dp.toPx()))
                // The sun coming over the limb at the playhead.
                val rim = Offset(cx + dir.x * r, cy + dir.y * r)
                drawCircle(
                    Brush.radialGradient(
                        listOf(Ink.White.copy(alpha = 0.24f), Ink.White.copy(alpha = 0.06f), Color.Transparent),
                        center = rim,
                        radius = 26.dp.toPx(),
                    ),
                    radius = 26.dp.toPx(),
                    center = rim,
                )
            }

            // The current time last, so the bead's light never lies over it.
            drawText(
                nowLayout,
                topLeft = Offset(nowCenter.x - nowHalfW, nowCenter.y - nowHalfH),
                color = Ink.White,
                shadow = Shadow(Color.Black.copy(alpha = 0.9f), blurRadius = 6.dp.toPx()),
            )
        }

        // The two times, at the heart of the globe.
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 54.dp)
                .width(120.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Txt(clock(shownMs), Type.Title.copy(fontSize = 23.sp, lineHeight = 27.sp), color = if (scrubbing) Ink.White else Ink.White.copy(alpha = 0.95f))
            if (durationMs > 0) {
                Txt("−" + clock((durationMs - shownMs).coerceAtLeast(0)), Type.Meta, color = Ink.Grey)
            }
        }

        // The transport, over the lower face.
        val skipX = globe * 0.47f
        GlassCircle(
            Glyph.Previous,
            "Previous",
            { haptics.strong(); actions.playback.previous() },
            Modifier.offset(
                x = width / 2 - skipX - SkipSize / 2,
                y = height - 50.dp - SkipSize,
            ),
            size = SkipSize,
            iconSize = 18.dp,
            backdrop = null,
        )
        GlassCircle(
            Glyph.Next,
            "Next",
            { haptics.strong(); actions.playback.next() },
            Modifier.offset(
                x = width / 2 + skipX - SkipSize / 2,
                y = height - 50.dp - SkipSize,
            ),
            size = SkipSize,
            iconSize = 18.dp,
            backdrop = null,
        )

        // The crown and the five (and the overflow) on the outer arc, floating over the black.
        val lift = state.isPlaying || state.status == PlaybackStatus.BUFFERING || state.status == PlaybackStatus.LOADING
        OuterKey(
            Glyph.Shuffle,
            if (state.shuffle) "Shuffle on" else "Shuffle off",
            at = angleOf(230f),
            orbit = orbit,
            width = width,
            height = height,
            color = if (state.shuffle) Ink.White else Ink.White.copy(alpha = 0.58f),
        ) { actions.playback.setShuffle(!state.shuffle) }
        OuterKey(
            if (liked) Glyph.HeartFilled else Glyph.Heart,
            if (liked) "Liked" else "Like",
            at = angleOf(244f),
            orbit = orbit,
            width = width,
            height = height,
            color = if (liked) Ink.White else Ink.White.copy(alpha = 0.72f),
            onClick = onLike,
        )
        OuterKey(
            Glyph.Lyrics,
            "Lyrics",
            at = angleOf(258f),
            orbit = orbit,
            width = width,
            height = height,
            color = if (hasLyrics) Ink.White.copy(alpha = 0.86f) else Ink.White.copy(alpha = 0.26f),
            onClick = onLyrics,
        )
        GlassCircle(
            if (lift) Glyph.Pause else Glyph.Play,
            if (lift) "Pause" else "Play",
            { actions.playback.toggle() },
            Modifier.offset(
                x = width / 2 - PlaySize / 2,
                y = height - globe - PlayOrbit - PlaySize / 2,
            ),
            size = PlaySize,
            iconSize = 20.dp,
            backdrop = null,
        )
        OuterKey(
            Glyph.Queue,
            "Up next",
            at = angleOf(282f),
            orbit = orbit,
            width = width,
            height = height,
            color = Ink.White.copy(alpha = 0.72f),
            onClick = onQueue,
        )
        OuterKey(
            if (state.repeat == RepeatMode.ONE) Glyph.RepeatOne else Glyph.Repeat,
            when (state.repeat) {
                RepeatMode.OFF -> "Repeat off"
                RepeatMode.ALL -> "Repeat all"
                RepeatMode.ONE -> "Repeat one"
            },
            at = angleOf(296f),
            orbit = orbit,
            width = width,
            height = height,
            color = if (state.repeat != RepeatMode.OFF) Ink.White else Ink.White.copy(alpha = 0.58f),
        ) { actions.playback.cycleRepeat() }
        OuterKey(
            Glyph.More,
            "More",
            at = angleOf(310f),
            orbit = orbit,
            width = width,
            height = height,
            color = Ink.White.copy(alpha = 0.72f),
            onClick = onMore,
        )
    }
}

/** One of the bare keys on the outer arc: a mark on the black, lit when it's on. */
@Composable
private fun OuterKey(
    glyph: Glyph,
    label: String,
    at: Float,
    orbit: Dp,
    width: Dp,
    height: Dp,
    color: Color,
    onClick: () -> Unit,
) {
    // Angles are measured from the right, upward, as on a dial.
    val x = width / 2 + orbit * cos(at) - KeySize / 2
    val y = height + orbit * sin(at) - KeySize / 2
    Box(
        Modifier
            .offset(x = x, y = y)
            .size(KeySize)
            .semantics {
                role = Role.Button
                contentDescription = label
            }
            .quietClick(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(glyph, size = 18.dp, color = color)
    }
}

/** The angle of a point on the upper semicircle, in radians from the right, upward. */
private fun angleOf(degrees: Float): Float = Math.toRadians(degrees.toDouble()).toFloat()

/** The song's ticks: a few seconds apart, longer and brighter at each minute. */
private class WorldTick(val at: Float, val major: Boolean)

private fun ticksFor(durationMs: Long): List<WorldTick> {
    if (durationMs <= 0) return emptyList()
    // About sixty ticks round the semicircle, in steps that read as time rather than as a ruler.
    val step = niceStep(durationMs / 1000.0 / 64.0)
    val ticks = ArrayList<WorldTick>()
    var ms = 0L
    while (ms <= durationMs && ticks.size < 260) {
        ticks += WorldTick((ms.toDouble() / durationMs).toFloat().coerceIn(0f, 1f), ms % 60_000L == 0L)
        ms += step
    }
    if (ticks.lastOrNull()?.at?.let { it < 0.999f } == true) {
        ticks += WorldTick(1f, true)
    }
    return ticks
}

/** A round step in seconds, near [seconds]. */
private fun niceStep(seconds: Double): Long {
    val steps = longArrayOf(1, 2, 5, 10, 15, 20, 30, 60, 120, 300, 600)
    return (steps.firstOrNull { it >= seconds } ?: 600L) * 1000L
}

/** The labels of the arc, made once for a song: its two ends, and the minutes between. */
private fun labelsFor(
    durationMs: Long,
    measurer: TextMeasurer,
    style: TextStyle,
): List<Pair<Float, TextLayoutResult>> {
    if (durationMs <= 0) return emptyList()
    val minutes = (durationMs / 60_000L).toInt()
    // No more than about a dozen numbers round the arc: at a long song, every other minute or so.
    val every = ceil(minutes / 12.0).toInt().coerceAtLeast(1)
    val labels = ArrayList<Pair<Float, TextLayoutResult>>()
    labels += 0f to measurer.measure(AnnotatedString(clock(0)), style)
    var minute = every
    while (minute < minutes) {
        val at = (minute * 60_000f / durationMs).coerceIn(0f, 1f)
        val text = clock(minute * 60_000L)
        labels += at to measurer.measure(AnnotatedString(text), style)
        minute += every
    }
    labels += 1f to measurer.measure(AnnotatedString(clock(durationMs)), style)
    return labels
}

/** A path through [rings], each a flat list of x, y in the unit disc. */
private fun pathOf(rings: Array<FloatArray>, cx: Float, cy: Float, r: Float, close: Boolean): Path =
    Path().apply {
        if (close) fillType = PathFillType.EvenOdd
        rings.forEach { ring ->
            if (ring.size < 4) return@forEach
            moveTo(cx + ring[0] * r, cy + ring[1] * r)
            var i = 2
            while (i + 1 < ring.size) {
                lineTo(cx + ring[i] * r, cy + ring[i + 1] * r)
                i += 2
            }
            if (close) close()
        }
    }

/** The lights of the world: x, y, brightness, in the unit disc. */
private fun DrawScope.drawLights(lights: FloatArray, cx: Float, cy: Float, r: Float, bright: Boolean) {
    var i = 0
    while (i + 2 < lights.size) {
        val x = cx + lights[i] * r
        val y = cy + lights[i + 1] * r
        val w = lights[i + 2].coerceIn(0f, 1f)
        if (y <= cy) {
            if (bright) {
                drawCircle(Ink.White.copy(alpha = 0.22f), (1.2f + w * 1.8f).dp.toPx(), Offset(x, y))
                drawCircle(Ink.White.copy(alpha = 0.72f + 0.26f * w), (0.5f + w * 0.7f).dp.toPx(), Offset(x, y))
            } else {
                drawCircle(Ink.White.copy(alpha = 0.10f + 0.22f * w), (0.35f + w * 0.5f).dp.toPx(), Offset(x, y))
            }
        }
        i += 3
    }
}

/**
 * Where the song is, as a fraction ([shown]), moving every frame while it plays. The player reports
 * four times a second; the frames between carry the song on at the speed of time. A jump (another
 * song, a skip, a line of the lyrics) is travelled on a spring, so the light doesn't leap.
 */
@Stable
private class WorldHead {
    val shown = mutableFloatStateOf(0f)
    private var reportMs = 0L
    private var reportAt = 0L
    private var durationMs = 0L
    private var playing = false
    private var placed = false

    /** A seek just made by the finger: where the song will be, until the player says so. */
    private var expected = -1f
    private var expectedAt = 0L
    private var seekGoal = -1f
    val travel = FluidValue(0f, FluidSpring(0.55f, 1f), unit = 1f / 900f)
    var traveling = false
        private set
    private var lastFrame = 0L

    private fun truthAt(now: Long): Float {
        if (durationMs <= 0) return 0f
        val ms = reportMs + if (playing) ((now - reportAt) / 1_000_000L).coerceAtLeast(0L) else 0L
        return (ms.toFloat() / durationMs).coerceIn(0f, 1f)
    }

    fun report(positionMs: Long, duration: Long, isPlaying: Boolean, now: Long) {
        val sameSong = duration > 0 && duration == durationMs
        val incoming = if (duration > 0) positionMs.toFloat() / duration else 0f
        var stale = false
        if (expected >= 0f) {
            val near = sameSong && abs(incoming - expected) < 0.004f
            val waited = now - expectedAt
            if (!sameSong || waited > ExpectNanos || (waited > SettleNanos && near)) {
                expected = -1f
            } else {
                stale = true
            }
        }
        durationMs = duration
        playing = isPlaying
        reportAt = now
        reportMs = if (stale) {
            (expected * duration).toLong() + if (isPlaying) (now - expectedAt) / 1_000_000L else 0L
        } else {
            positionMs
        }
        val target = truthAt(now)
        when {
            !placed -> {
                placed = true
                shown.floatValue = target
            }
            traveling -> Unit
            abs(target - shown.floatValue) > JumpFraction -> {
                travel.snap(shown.floatValue)
                travel.retarget(target)
                seekGoal = -1f
                traveling = true
                lastFrame = 0L
            }
            else -> shown.floatValue = target
        }
    }

    fun step(now: Long) {
        if (!traveling) {
            if (playing) shown.floatValue = truthAt(now)
            return
        }
        val dt = if (lastFrame == 0L) 1f / 90f else ((now - lastFrame) / 1e9f).coerceIn(0f, 0.05f)
        lastFrame = now
        // A finger's landing goes to where it was let go; a jump keeps chasing the song as it plays.
        val target = if (seekGoal >= 0f) seekGoal else truthAt(now)
        travel.retarget(target)
        shown.floatValue = travel.step(dt)
        if (travel.resting) {
            traveling = false
            seekGoal = -1f
        }
    }

    fun landing(at: Float, target: Float) {
        shown.floatValue = at
        expected = target
        expectedAt = System.nanoTime()
        reportMs = (target * durationMs).toLong()
        reportAt = expectedAt
        if (abs(at - target) > 1e-4f) {
            travel.snap(at)
            travel.retarget(target)
            seekGoal = target
            traveling = true
            lastFrame = 0L
        } else {
            traveling = false
            seekGoal = -1f
        }
    }

    private companion object {
        const val JumpFraction = 0.006f
        const val SettleNanos = 250_000_000L
        const val ExpectNanos = 1_500_000_000L
    }
}
