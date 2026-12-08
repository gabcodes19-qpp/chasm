@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.aether.ui.player

import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aether.core.designsystem.art.PullRipple
import app.aether.core.designsystem.component.Glyph
import app.aether.core.designsystem.component.Haptics
import app.aether.core.designsystem.component.Icon
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.component.quietClick
import app.aether.core.designsystem.glass.GlassWeight
import app.aether.core.designsystem.glass.liquidGlass
import app.aether.core.designsystem.theme.Corners
import app.aether.core.designsystem.theme.FluidSpring
import app.aether.core.designsystem.theme.Glide
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Type
import app.aether.output.ListeningDevice
import app.aether.output.ListeningDevices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * A pair saying it is here: drawn up out of the phone's foot as a song is sent down into it, with the
 * same mouth of light, the same give of the screen and the same wave, on a ripple of its own so it
 * never crosses a download's or a cast's. What comes up is a small plate of the tab bar's glass:
 * the pair's mark, what Android calls it, and, for AirPods, how much is left. Android doesn't expose
 * an AirPods' battery, so the card offers to read the pair's own advertisement (Nearby devices) when
 * it doesn't have it yet, and says nothing rather than guessing when it can't.
 */

private val Pop = FluidSpring(0.56f, 0.72f)
private val DrawIn = FluidSpring(0.2f, 1f)
private val LetGo = FluidSpring(0.55f, 0.62f)
private val Fades = FluidSpring(0.9f, 1f)
private val Sink = FluidSpring(0.34f, 1f)

/** How long a card waits before going back down, when there is nothing more it can say. */
private const val WaitsMs = 4_600L

/** Long enough to read the offer to show the battery, and to make it. */
private const val OffersMs = 7_000L

/** The card's own height, and the little gap under it from which it is drawn. */
private val CardHeight = 112.dp
private val Rest = 98.dp

@Stable
class EarphonesPop(
    private val context: Context,
    private val scope: CoroutineScope,
    private val haptics: Haptics,
) {
    val ripple = PullRipple()

    internal var device by mutableStateOf<ListeningDevice?>(null)
        private set
    internal var battery by mutableStateOf<Int?>(null)
        private set
    internal var caseBattery by mutableStateOf<Int?>(null)
        private set
    internal var scanning by mutableStateOf(false)
        private set

    internal val risen = Glide(0f)
    private var dismiss: Job? = null
    private var reading: Job? = null
    private var hiding = false
    private var reduce = false

    /** Whether the card can offer the permission that would let it read the pair's own battery. */
    internal val canAskBattery: Boolean
        get() = device?.isAirPods == true && battery == null && !scanning &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !ListeningDevices.canReadBattery(context)

    fun show(device: ListeningDevice, screen: Size, density: Float, reduce: Boolean) {
        if (this.device != null || screen.width <= 0f || screen.height <= 0f) return
        this.device = device
        this.battery = device.battery
        this.caseBattery = device.caseBattery
        hiding = false
        this.reduce = reduce
        val airPods = device.isAirPods
        val mouth = Offset(screen.width / 2f, screen.height)
        scope.launch {
            risen.snap(if (reduce) 1f else 0f)
            if (!reduce) {
                ripple.aim(mouth)
                launch { ripple.glow.to(0.85f, DrawIn); ripple.glow.to(0.52f, Fades) }
                launch {
                    ripple.pull.to(1f, DrawIn)
                    ripple.pull.to(0f, LetGo)
                }
                launch { ripple.wave(mouth, 30f * density, 14f, 2.9f, screen.height * 1.05f, 0.6f, 1.7f) }
                // It comes out on the mouth's beat, not before it.
                delay(90)
                haptics.strong()
                risen.to(1f, Pop)
            }
        }
        when {
            airPods && battery == null && ListeningDevices.canReadBattery(context) -> readBattery()
            airPods && battery == null -> linger(OffersMs)
            else -> linger(WaitsMs)
        }
    }

    /** The permission dialog is up: the card stays until it answers. */
    fun beforePermission() {
        dismiss?.cancel()
        dismiss = null
    }

    fun afterPermission(granted: Boolean) {
        if (granted) readBattery() else linger(2_000L)
    }

    /** Reads the pair's own advertisement, then holds the card long enough to read the answer. */
    fun readBattery() {
        val pair = device ?: return
        if (!pair.isAirPods || reading?.isActive == true) return
        dismiss?.cancel()
        dismiss = null
        scanning = true
        reading = scope.launch {
            val found = runCatching { ListeningDevices.readBattery(context, pair.name) }.getOrNull()
            if (found != null) {
                found.buds?.let { battery = it }
                found.case?.let { caseBattery = it }
            }
            scanning = false
            linger(if (battery == null && caseBattery == null) 1_800L else 3_400L)
        }
    }

    fun hide() {
        if (device == null || hiding) return
        hiding = true
        dismiss?.cancel()
        dismiss = null
        reading?.cancel()
        reading = null
        scanning = false
        scope.launch {
            if (!reduce) {
                ripple.glow.to(0f, Fades)
                risen.to(0f, Sink)
            } else {
                risen.snap(0f)
            }
            device = null
            battery = null
            caseBattery = null
            hiding = false
        }
    }

    private fun linger(milliseconds: Long) {
        dismiss?.cancel()
        dismiss = scope.launch {
            delay(milliseconds)
            hide()
        }
    }
}

/**
 * The plate of glass itself, over everything: it comes up from under the screen's foot, holds for a
 * moment, and goes back down; touched, it goes sooner.
 */
@Composable
fun EarphonesPopOverlay(pop: EarphonesPop) {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { pop.afterPermission(it) }
    val pair = pop.device ?: return
    val insets = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues()
    val bottom = insets.calculateBottomPadding() + Rest
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = bottom),
        ) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .widthIn(max = 336.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        val p = pop.risen.value
                        translationY = (1f - p) * (CardHeight + bottom + 8.dp).toPx()
                        alpha = (p * 1.7f).coerceIn(0f, 1f)
                        scaleX = 0.9f + 0.1f * p
                        scaleY = 0.9f + 0.1f * p
                        rotationZ = (1f - p) * -2.2f
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    }
                    .clip(Corners.Large)
                    .liquidGlass(Corners.Large, GlassWeight.Pane)
                    .semantics { role = Role.Button }
                    .quietClick { pop.hide() }
                    .padding(horizontal = 18.dp, vertical = 15.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = CardHeight - 30.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (pair.isAirPods) Glyph.AirPods else if (pair.kind == ListeningDevice.Kind.Wired) Glyph.Earphones else Glyph.Listen,
                        size = 44.dp,
                        weight = 1.15f,
                    )
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Txt(pair.name, Type.TitleSmall, maxLines = 1)
                        Spacer(Modifier.height(2.dp))
                        Txt(
                            if (pair.kind == ListeningDevice.Kind.Wired) "Wired" else "Connected",
                            Type.Label,
                            color = Ink.Grey,
                            upper = true,
                            maxLines = 1,
                        )
                        if (pair.isAirPods && pop.battery == null && pop.scanning) {
                            Spacer(Modifier.height(7.dp))
                            Txt("Reading battery", Type.Label, color = Ink.Grey, upper = true, maxLines = 1)
                        } else if (pair.isAirPods && pop.battery == null && pop.canAskBattery) {
                            Spacer(Modifier.height(3.dp))
                            Txt(
                                "Show battery",
                                Type.LabelLarge,
                                modifier = Modifier.quietClick {
                                    pop.beforePermission()
                                    ask.launch(android.Manifest.permission.BLUETOOTH_SCAN)
                                }.padding(vertical = 4.dp),
                                color = Ink.White,
                                upper = true,
                                maxLines = 1,
                            )
                        }
                    }
                    if (pair.isAirPods && (pop.battery != null || pop.caseBattery != null)) {
                        BatteryReading(pop.battery, pop.caseBattery, Modifier.width(76.dp))
                    }
                }
            }
        }
    }
}

/** A battery's outline with what's left filled in, and the pair's percentage beside it. */
@Composable
private fun BatteryReading(buds: Int?, case: Int?, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.CenterEnd) {
        when {
            buds != null -> Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BatteryMark(buds / 100f)
                    Spacer(Modifier.width(6.dp))
                    Txt("$buds%", Type.TitleSmall, maxLines = 1)
                }
                if (case != null) {
                    Spacer(Modifier.height(2.dp))
                    Txt("Case $case%", Type.Label, color = Ink.Grey, upper = true, maxLines = 1)
                }
            }
            case != null -> Column(horizontalAlignment = Alignment.End) {
                Txt("Case", Type.Label, color = Ink.Grey, upper = true, maxLines = 1)
                Txt("$case%", Type.TitleSmall, maxLines = 1)
            }
        }
    }
}

@Composable
private fun BatteryMark(level: Float) {
    Canvas(Modifier.width(19.dp).height(10.dp)) {
        val nub = 2.dp.toPx()
        val body = size.width - nub - 1.dp.toPx()
        val line = 1.dp.toPx()
        val outline = Ink.White.copy(alpha = 0.5f)
        drawRoundRect(outline, size = Size(body, size.height), cornerRadius = CornerRadius(2.dp.toPx()), style = Stroke(line))
        drawRoundRect(
            outline,
            topLeft = Offset(body + 1.dp.toPx(), size.height * 0.31f),
            size = Size(nub, size.height * 0.38f),
            cornerRadius = CornerRadius(1.dp.toPx()),
        )
        val inset = 1.9.dp.toPx()
        val fill = (body - inset * 2f) * level.coerceIn(0f, 1f)
        if (fill > 0f) {
            drawRoundRect(
                Ink.White,
                topLeft = Offset(inset, inset),
                size = Size(fill, size.height - inset * 2f),
                cornerRadius = CornerRadius(1.2.dp.toPx()),
            )
        }
    }
}
