package app.aether.ui.profile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aether.core.data.Played
import app.aether.core.designsystem.art.ArtTreatment
import app.aether.core.designsystem.art.TreatedArtwork
import app.aether.core.designsystem.component.Notice
import app.aether.core.designsystem.component.SectionHeading
import app.aether.core.designsystem.component.TrackRow
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.component.quietClick
import app.aether.core.designsystem.theme.Corners
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Space
import app.aether.core.designsystem.theme.Type
import app.aether.core.designsystem.theme.separate
import app.aether.core.model.MediaId
import app.aether.core.model.Track
import app.aether.ui.LocalActions
import app.aether.ui.common.Colophon
import app.aether.ui.common.LocalContainer
import app.aether.ui.common.rememberPageListState
import app.aether.ui.detail.BackLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

/** One month of The Arc: how much was played, and the song and artist that carried it. */
class ArcMonth(
    val month: YearMonth,
    val plays: Int,
    val minutes: Long,
    val song: Track?,
    val artist: String?,
    val artistId: MediaId?,
)

/** A year of listening, worked out on the phone: twelve months, their shape, and what led each one. */
class ListeningArc(
    val months: List<ArcMonth>,
    val plays: Int,
    val minutes: Long,
    val artists: Int,
    val songs: Int,
    val topMonth: ArcMonth?,
    val bestSong: Track?,
    val bestSongPlays: Int,
) {
    val isEmpty: Boolean get() = plays == 0
}

private val MonthLabel = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
private val MonthName = DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)

fun listeningArc(history: List<Played>, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): ListeningArc {
    val today = now.atZone(zone).toLocalDate()
    val end = YearMonth.from(today)
    val start = end.minusMonths(11)
    val months = (0..11).map { start.plusMonths(it.toLong()) }
    val byMonth = history.groupBy { p -> YearMonth.from(Instant.ofEpochMilli(p.at).atZone(zone).toLocalDate()) }
    val inside = history.filter { p ->
        val at = Instant.ofEpochMilli(p.at).atZone(zone).toLocalDate()
        !at.isBefore(start.atDay(1)) && !at.isAfter(end.atEndOfMonth())
    }
    val rows = months.map { month ->
        val plays = byMonth[month].orEmpty()
        val songs = plays.groupBy { it.track.id }
        val top = songs.values.maxByOrNull { it.size }?.last()?.track
        val artists = plays.flatMap { it.track.artists }.groupBy { it.name.lowercase() }
        val artist = artists.maxByOrNull { it.value.size }?.value?.first()
        ArcMonth(
            month = month,
            plays = plays.size,
            minutes = plays.sumOf { (it.track.durationMs ?: 0L) / 60_000 },
            song = top,
            artist = artist?.name,
            artistId = artist?.id,
        )
    }
    val allSongs = inside.groupBy { it.track.id }
    val bestGroup = allSongs.values.maxByOrNull { it.size }
    val best = bestGroup?.last()?.track
    return ListeningArc(
        months = rows,
        plays = inside.size,
        minutes = inside.sumOf { (it.track.durationMs ?: 0L) / 60_000 },
        artists = inside.flatMap { it.track.artists }.map { it.name.lowercase() }.distinct().size,
        songs = allSongs.size,
        topMonth = rows.maxByOrNull { it.plays }?.takeIf { it.plays > 0 },
        bestSong = best,
        bestSongPlays = bestGroup?.size ?: 0,
    )
}

/** The Arc: a year of listening drawn as one line around a dial, then the months that made it. */
@Composable
fun ArcScreen() {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val arc by remember {
        container.library.history(20_000)
            .map { listeningArc(mended(it, container)) }
            .flowOn(Dispatchers.Default)
    }.collectAsStateWithLifecycle(null)
    val current = arc

    LazyColumn(Modifier.fillMaxSize(), state = rememberPageListState(), contentPadding = PaddingValues(bottom = 0.dp)) {
        item { BackLine() }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.edge).padding(top = 8.dp, bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Txt("The Arc", Type.Monument, align = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                Txt("A year of listening, in one line", Type.Aside, color = Ink.Grey, align = TextAlign.Center)
            }
        }
        when {
            current == null -> Unit
            current.isEmpty -> item {
                Notice("The arc begins with one song", "Everything you play here is drawn into this year: its months, its artists, and the songs that carried them. It stays on this phone.")
            }
            else -> {
                item { ArcDial(current) }
                item { ArcFigures(current) }
                item { ArcMonths(current) }
                current.bestSong?.let { song ->
                    item {
                        Column(Modifier.separate().fillMaxWidth().padding(top = 56.dp, start = Space.edge, end = Space.edge)) {
                            SectionHeading("The song of the year", strapline = "Played most across the twelve months")
                            Spacer(Modifier.height(18.dp))
                            TrackRow(
                                song,
                                onClick = { actions.play(listOf(song)) },
                                onLongClick = { actions.openMenu(song) },
                                trailing = {
                                    Txt("${current.bestSongPlays}", Type.Meta, color = Ink.Grey, modifier = Modifier.padding(start = 12.dp))
                                },
                            )
                        }
                    }
                }
            }
        }
        item { Colophon() }
    }
}

/** Twelve spokes over a half dial: each month's plays, the tallest lit. */
@Composable
private fun ArcDial(arc: ListeningArc) {
    val top = max(arc.months.maxOf { it.plays }, 1)
    val now = YearMonth.now()
    Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(0.92f).aspectRatio(1.65f)) {
            Canvas(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
                val center = Offset(size.width / 2f, size.height * 0.94f)
                val inner = size.minDimension * 0.16f
                val reach = size.minDimension * 0.72f
                val line = 5.dp.toPx()
                // The quiet rail the months hang from.
                drawArc(
                    color = Ink.White.copy(alpha = 0.08f),
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(center.x - (inner + reach), center.y - (inner + reach)),
                    size = androidx.compose.ui.geometry.Size((inner + reach) * 2f, (inner + reach) * 2f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()),
                )
                arc.months.forEachIndexed { i, month ->
                    rotate(180f + i * (180f / 11f), pivot = center) {
                        val long = if (month.plays == 0) 0f else (month.plays.toFloat() / top) * reach
                        val lit = month.month == now
                        val color = when {
                            month.plays == 0 -> Ink.White.copy(alpha = 0.12f)
                            lit -> Ink.White
                            else -> Ink.White.copy(alpha = 0.48f)
                        }
                        // A short stub for a silent month keeps the ring readable.
                        val from = center.y - inner
                        val to = center.y - inner - max(long, 3.dp.toPx())
                        drawLine(color, Offset(center.x, from), Offset(center.x, to), line, StrokeCap.Round)
                    }
                }
                // The year's measure, at the centre of the dial.
                drawCircle(Ink.White.copy(alpha = 0.5f), radius = 2.dp.toPx(), center = Offset(center.x, center.y - inner - reach - 10.dp.toPx()))
            }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                arc.months.forEach { m ->
                    Txt(m.month.format(MonthLabel).take(1), Type.Label, color = if (m.month == now) Ink.White else Ink.Dim, upper = true, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Txt(
            arc.topMonth?.let { "${it.month.format(MonthName)} held the most" } ?: "",
            Type.Meta,
            color = Ink.Grey,
            align = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun ArcFigures(arc: ListeningArc) {
    Row(Modifier.separate().fillMaxWidth().padding(top = 34.dp, start = Space.edge, end = Space.edge)) {
        Figure(arcHours(arc.minutes), "listened", Modifier.weight(1f))
        Figure("${arc.plays}", if (arc.plays == 1) "play" else "plays", Modifier.weight(1f))
        Figure("${arc.artists}", if (arc.artists == 1) "artist" else "artists", Modifier.weight(1f))
        Figure("${arc.songs}", if (arc.songs == 1) "song" else "songs", Modifier.weight(1f))
    }
}

@Composable
private fun arcHours(minutes: Long): String = when {
    minutes < 60 -> "$minutes min"
    minutes < 600 -> String.format(Locale.US, "%.1f hr", minutes / 60f)
    else -> "${minutes / 60} hr"
}

@Composable
private fun Figure(value: String, label: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Txt(value, Type.Display.copy(fontFeatureSettings = "lnum"), align = TextAlign.Center, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Txt(label, Type.Label, color = Ink.Grey, upper = true, align = TextAlign.Center, maxLines = 1)
    }
}

@Composable
private fun ArcMonths(arc: ListeningArc) {
    val actions = LocalActions.current
    Column(Modifier.separate().fillMaxWidth().padding(top = 54.dp, start = Space.edge, end = Space.edge)) {
        SectionHeading("The months", strapline = "Newest last")
        Spacer(Modifier.height(18.dp))
        arc.months.asReversed().forEachIndexed { index, month ->
            if (index > 0) Box(Modifier.fillMaxWidth().height(0.5.dp).background(Ink.Hairline))
            Row(
                Modifier.fillMaxWidth().then(month.song?.let { s -> Modifier.quietClick { actions.play(listOf(s)) } } ?: Modifier).padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.width(58.dp)) {
                    Txt(month.month.format(MonthLabel), Type.TitleSmall, maxLines = 1)
                    Txt(month.month.year.toString(), Type.Micro, color = Ink.Dim, maxLines = 1)
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    if (month.plays == 0) {
                        Txt("Silent", Type.Body, color = Ink.Dim, maxLines = 1)
                    } else {
                        Txt(month.song?.title ?: "No song named", Type.TitleSmall, maxLines = 1)
                        Txt(listOfNotNull(month.song?.artistLine, month.artist).distinct().joinToString("  ·  "), Type.Meta, color = Ink.Grey, maxLines = 1)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Txt("${month.plays}", Type.TitleSmall, maxLines = 1)
                    Txt("plays", Type.Micro, color = Ink.Dim, maxLines = 1)
                }
                month.song?.let { song ->
                    Spacer(Modifier.width(12.dp))
                    TreatedArtwork(song.artwork, ArtTreatment.Cover, Modifier.size(38.dp).clip(Corners.Small), sizeHintPx = 160)
                }
            }
        }
    }
}
