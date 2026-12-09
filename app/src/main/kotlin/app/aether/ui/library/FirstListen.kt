package app.aether.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aether.core.designsystem.art.ArtTreatment
import app.aether.core.designsystem.art.TreatedArtwork
import app.aether.core.designsystem.component.GlassPill
import app.aether.core.designsystem.component.Glyph
import app.aether.core.designsystem.component.Notice
import app.aether.core.designsystem.component.SectionHeading
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.component.quietClick
import app.aether.core.designsystem.theme.Corners
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Space
import app.aether.core.designsystem.theme.Type
import app.aether.core.designsystem.theme.separate
import app.aether.core.model.Album
import app.aether.core.model.Outcome
import app.aether.core.model.Track
import app.aether.ui.LocalActions
import app.aether.ui.Route
import app.aether.ui.common.LocalContainer
import app.aether.ui.common.rememberPageListState
import app.aether.ui.detail.BackLine
import kotlinx.coroutines.launch

private const val ListenWindow = 20_000

/** Albums saved but never heard: the shelf's list, newest saved first. */
private fun unheard(albums: List<Album>, history: List<app.aether.core.data.Played>): List<Album> {
    val heard = history.mapNotNullTo(HashSet()) { it.track.album?.id }
    return albums.filter { it.id !in heard }
}

/**
 * The First Listen: the albums the listener saved and has not played yet. A shelf on Listen, and a
 * page of its own where each is begun from the top. The page is not a to-do list; it's an invitation.
 */
@Composable
fun FirstListenScreen() {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val albums by container.library.albums.collectAsStateWithLifecycle(emptyList())
    val historyFlow = remember(container) { container.library.history(ListenWindow) }
    val history by historyFlow.collectAsStateWithLifecycle(emptyList())
    val fresh = remember(albums, history) { unheard(albums, history) }
    var opening by remember { mutableStateOf<String?>(null) }

    fun begin(album: Album) {
        if (opening != null) return
        opening = album.id.value
        scope.launch {
            val page = (container.sources.of(album.id)?.album(album.id) as? Outcome.Ok)?.value
            opening = null
            if (page == null || page.tracks.isEmpty()) {
                actions.keep.note("Couldn't open ${album.title} just now")
            } else {
                actions.play(page.tracks)
                actions.keep.note("The first listen: ${album.title}")
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), state = rememberPageListState(), contentPadding = PaddingValues(bottom = 0.dp)) {
        item { BackLine() }
        item {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = Space.edge).padding(top = 8.dp, bottom = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Txt("The First Listen", Type.name("The First Listen", Type.Headline), align = TextAlign.Center, maxLines = 2)
                Spacer(Modifier.height(10.dp))
                Txt("Saved, and not heard yet", Type.Aside, color = Ink.Grey, align = TextAlign.Center)
                Spacer(Modifier.height(14.dp))
                Txt(
                    "An album you saved is waiting. Begin it from its first song; once it has been heard it leaves this page, and the next one steps forward.",
                    Type.Body,
                    color = Ink.Grey,
                    align = TextAlign.Center,
                )
            }
        }
        when {
            fresh.isEmpty() -> item {
                Notice(
                    "Nothing waiting",
                    if (albums.isEmpty()) "Save an album with the heart on its page, and it will wait here until you hear it."
                    else "Every album you've saved has been heard. Save another and it will wait here.",
                )
            }
            else -> items(fresh, key = { it.id.value }) { album ->
                FirstListenRow(album, opening == album.id.value) { begin(album) }
            }
        }
    }
}

@Composable
private fun FirstListenRow(album: Album, opening: Boolean, onBegin: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.edge).padding(vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TreatedArtwork(
                album.artwork,
                ArtTreatment.Cover,
                Modifier.size(96.dp).clip(Corners.Small),
                sizeHintPx = 400,
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Txt(album.title, Type.Title, maxLines = 2)
                Spacer(Modifier.height(3.dp))
                Txt(album.artists.joinToString { it.name }, Type.Body, color = Ink.Grey, maxLines = 1)
                Spacer(Modifier.height(5.dp))
                Txt(
                    listOfNotNull(album.year?.toString(), album.type ?: "Album").joinToString("  ·  "),
                    Type.Meta,
                    color = Ink.Dim,
                    maxLines = 1,
                )
                Spacer(Modifier.height(10.dp))
                GlassPill(
                    if (opening) "Opening…" else "Begin",
                    small = true,
                    lit = true,
                    onClick = onBegin,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Ink.Hairline))
    }
}

/** Listen's invitation to the page: only there when something is actually waiting. */
@Composable
fun FirstListenShelf() {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val albums by container.library.albums.collectAsStateWithLifecycle(emptyList())
    val historyFlow = remember(container) { container.library.history(ListenWindow) }
    val history by historyFlow.collectAsStateWithLifecycle(emptyList())
    val fresh = remember(albums, history) { unheard(albums, history) }
    val first = fresh.firstOrNull() ?: return

    Column(Modifier.fillMaxWidth().padding(top = 54.dp).separate()) {
        SectionHeading("The First Listen", strapline = "${fresh.size} saved, not heard yet")
        Spacer(Modifier.height(20.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.edge)
                .quietClick { actions.go(Route.FirstListen) }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TreatedArtwork(first.artwork, ArtTreatment.Cover, Modifier.size(78.dp).clip(Corners.Small), sizeHintPx = 320)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Txt(first.title, Type.Title, maxLines = 2)
                Spacer(Modifier.height(3.dp))
                Txt(first.artists.joinToString { it.name }, Type.Meta, color = Ink.Grey, maxLines = 1)
            }
            Spacer(Modifier.width(10.dp))
            GlassPill("Open", small = true, trailingIcon = Glyph.Forward, onClick = { actions.go(Route.FirstListen) })
        }
        Spacer(Modifier.height(10.dp))
    }
}
