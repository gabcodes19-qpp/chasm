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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aether.core.designsystem.art.ArtTreatment
import app.aether.core.designsystem.art.TreatedArtwork
import app.aether.core.designsystem.component.GlassPill
import app.aether.core.designsystem.component.Loading
import app.aether.core.designsystem.component.Notice
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.theme.Corners
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Space
import app.aether.core.designsystem.theme.Type
import app.aether.core.designsystem.theme.separate
import app.aether.spotify.KeepState
import app.aether.spotify.SpotifyAlbum
import app.aether.spotify.SpotifyState
import app.aether.ui.LocalActions
import app.aether.ui.Route
import app.aether.ui.common.LocalContainer
import app.aether.ui.common.rememberPageListState
import app.aether.ui.detail.BackLine
import kotlinx.coroutines.launch

/**
 * Spotify's saved albums, kept on this phone. Spotify's files cannot be downloaded, so CHASM reads
 * the album's songs and matches them to what it can play, as it does for a Spotify playlist link.
 */
@Composable
fun SpotifyScreen() {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val spotify = container.spotify
    val state by spotify.state.collectAsStateWithLifecycle()
    val clientId by spotify.clientId.collectAsStateWithLifecycle()
    val albums by spotify.albums.collectAsStateWithLifecycle()
    val loading by spotify.loading.collectAsStateWithLifecycle()
    val keep by spotify.keep.collectAsStateWithLifecycle()

    LazyColumn(Modifier.fillMaxSize(), state = rememberPageListState(), contentPadding = PaddingValues(bottom = 0.dp)) {
        item { BackLine() }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.edge).padding(top = 8.dp, bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Txt("Spotify", Type.Monument, align = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                Txt("The albums you save, kept here", Type.Aside, color = Ink.Grey, align = TextAlign.Center)
            }
        }
        when (val s = state) {
            SpotifyState.Disconnected, is SpotifyState.Failed -> {
                item { SpotifyWelcome(clientId, (s as? SpotifyState.Failed)?.message) { id -> spotify.setClientId(id) } }
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = Space.edge, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        GlassPill("Connect Spotify", lit = true, onClick = { spotify.connect() })
                        Spacer(Modifier.height(16.dp))
                        Txt(
                            "A Spotify developer app is needed once: at developer.spotify.com, create an app, add the redirect URI ${app.aether.spotify.Spotify.REDIRECT_URI} exactly, and paste its Client ID above. CHASM asks only for your saved albums; nothing is played from Spotify.",
                            Type.Meta,
                            color = Ink.Grey,
                            align = TextAlign.Center,
                        )
                    }
                }
            }
            SpotifyState.Connecting -> item {
                Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Loading()
                    Spacer(Modifier.height(16.dp))
                    Txt("Waiting for Spotify's page…", Type.Body, color = Ink.Grey)
                }
            }
            is SpotifyState.Connected -> {
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = Space.edge)) {
                        Row(Modifier.separate().fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Txt(s.name ?: "Spotify", Type.Title)
                                Txt("Connected. Your saved albums are listed below.", Type.Meta, color = Ink.Grey)
                            }
                            GlassPill("Refresh", small = true, onClick = { spotify.refresh() })
                            Spacer(Modifier.width(8.dp))
                            GlassPill("Sign out", small = true, onClick = { spotify.disconnect() })
                        }
                    }
                }
                when {
                    albums.isEmpty() && loading -> item { Loading(Modifier.padding(top = 30.dp).fillMaxWidth()) }
                    albums.isEmpty() -> item {
                        Notice(
                            "No saved albums yet",
                            "Save an album in Spotify, then refresh. Album songs are matched to CHASM's catalogue and kept on this phone.",
                            action = "Refresh",
                            onAction = { spotify.refresh() },
                        )
                    }
                    else -> {
                        item {
                            Column(Modifier.fillMaxWidth().padding(horizontal = Space.edge).padding(top = 8.dp, bottom = 12.dp)) {
                                Txt("${albums.size} saved ${if (albums.size == 1) "album" else "albums"}", Type.Label, color = Ink.Grey, upper = true)
                            }
                        }
                        items(albums, key = { it.id }) { album ->
                            SpotifyAlbumRow(album, keep[album.id] ?: KeepState.Idle) { spotify.keep(album) }
                        }
                        item {
                            Column(Modifier.fillMaxWidth().padding(horizontal = Space.edge).padding(top = 24.dp)) {
                                Txt(
                                    "Spotify's audio is protected and stays in Spotify. CHASM finds each song in what it can play — the catalogue, this phone, your own sources — and keeps those copies. A song it cannot find is left out, never replaced with something else.",
                                    Type.Meta,
                                    color = Ink.Grey,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotifyWelcome(clientId: String?, failure: String?, onSave: (String?) -> Unit) {
    val container = LocalContainer.current
    var id by remember { mutableStateOf(clientId.orEmpty()) }
    LaunchedEffect(clientId) { id = clientId.orEmpty() }
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.edge)) {
        if (failure != null) {
            Txt(failure, Type.Meta, color = Ink.Grey, modifier = Modifier.padding(bottom = 12.dp))
        }
        Txt("Your Spotify library", Type.Title)
        Spacer(Modifier.height(6.dp))
        Txt(
            "CHASM can read the albums you save on Spotify and keep their songs here. Signing in happens on Spotify's own page; the token stays on this phone.",
            Type.Body,
            color = Ink.Grey,
        )
        Spacer(Modifier.height(22.dp))
        if (clientId.isNullOrBlank()) {
            Txt("Client ID", Type.Label, color = Ink.Grey, upper = true)
            Spacer(Modifier.height(4.dp))
            BasicTextField(
                value = id,
                onValueChange = { id = it },
                singleLine = true,
                textStyle = Type.TitleSmall.copy(color = Ink.White),
                cursorBrush = SolidColor(Ink.White),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(id) }),
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            )
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(Ink.White.copy(alpha = 0.6f)))
            Spacer(Modifier.height(12.dp))
            GlassPill("Save Client ID", small = true, onClick = { onSave(id) })
        } else {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt("Client ID saved", Type.Meta, color = Ink.Grey, modifier = Modifier.weight(1f))
                GlassPill("Change", small = true, onClick = { onSave(null) })
            }
            Txt("Redirect URI", Type.Label, color = Ink.Grey, upper = true, modifier = Modifier.padding(top = 16.dp))
            Txt(app.aether.spotify.Spotify.REDIRECT_URI, Type.Meta, color = Ink.Dim)
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun SpotifyAlbumRow(album: SpotifyAlbum, state: KeepState, onKeep: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.edge).padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TreatedArtwork(album.artwork, ArtTreatment.Cover, Modifier.size(64.dp).clip(Corners.Small), sizeHintPx = 300)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Txt(album.title, Type.Title, maxLines = 2)
                Spacer(Modifier.height(2.dp))
                Txt(album.artists, Type.Meta, color = Ink.Grey, maxLines = 1)
                Spacer(Modifier.height(3.dp))
                Txt(
                    listOfNotNull(album.year?.toString(), "${album.trackCount} songs").joinToString("  ·  "),
                    Type.Micro,
                    color = Ink.Dim,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when (state) {
                    KeepState.Idle -> GlassPill("Keep", small = true, onClick = onKeep)
                    is KeepState.Working -> GlassPill("Finding…", small = true, onClick = {})
                    is KeepState.Done -> {
                        GlassPill(
                            if (state.found < state.total) "${state.found} of ${state.total} matched" else "Matched",
                            small = true,
                            lit = true,
                            icon = app.aether.core.designsystem.component.Glyph.Check,
                            onClick = {},
                        )
                    }
                    is KeepState.Failed -> GlassPill("Try again", small = true, onClick = onKeep)
                }
                if (state is KeepState.Failed) {
                    Txt(state.message, Type.Micro, color = Ink.Dim, maxLines = 2, align = TextAlign.End)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Ink.Hairline))
    }
}
