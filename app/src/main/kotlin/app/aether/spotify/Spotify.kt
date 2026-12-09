package app.aether.spotify

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import app.aether.BuildConfig
import app.aether.Container
import app.aether.core.model.Artwork
import app.aether.core.model.ArtworkSize
import app.aether.core.transfer.ImportItem
import app.aether.transfer.Finder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.security.MessageDigest
import java.security.SecureRandom

/** An album in the listener's Spotify library, as Spotify describes it. */
data class SpotifyAlbum(
    val id: String,
    val title: String,
    val artists: String,
    val year: Int?,
    val trackCount: Int,
    val artwork: Artwork,
)

/** A track of a Spotify album, as far as matching needs it. */
private data class SpotifyTrack(
    val title: String,
    val artists: List<String>,
    val durationMs: Long,
    val explicit: Boolean,
)

/** Where the connection is: what the Spotify page and Settings say. */
sealed interface SpotifyState {
    data object Disconnected : SpotifyState
    data object Connecting : SpotifyState
    data class Connected(val name: String?) : SpotifyState
    data class Failed(val message: String) : SpotifyState
}

/** How keeping one Spotify album is going. */
sealed interface KeepState {
    data object Idle : KeepState
    data class Working(val found: Int, val total: Int) : KeepState
    data class Done(val found: Int, val total: Int) : KeepState
    data class Failed(val message: String) : KeepState
}

/**
 * The listener's Spotify library, read through Spotify's Web API with PKCE: no client secret lives
 * in the app. Spotify's audio is DRM-protected and cannot be downloaded or played here, so an
 * album's songs are matched against what CHASM can play (the catalogue, the phone, the listener's
 * own sources) and those copies are kept. The token is the listener's own, stored on the phone.
 *
 * OAuth needs a Spotify developer app whose redirect URI is exactly [REDIRECT_URI]. The client id
 * can come from the build (`-Pchasm.spotifyClientId=…`, or `CHASM_SPOTIFY_CLIENT_ID`) or be pasted
 * in Settings. The redirect is a loopback address, which Spotify accepts and which needs no
 * intent filter: a tiny server on the phone receives the one callback and closes.
 */
class Spotify(private val container: Container) {
    private val app = container.app
    private val scope: CoroutineScope = container.scope
    private val http: OkHttpClient = container.http
    private val prefs = app.getSharedPreferences("spotify", Context.MODE_PRIVATE)

    private val _clientId = MutableStateFlow(
        prefs.getString(CLIENT_ID, null)?.takeIf { it.isNotBlank() }
            ?: BuildConfig.SPOTIFY_CLIENT_ID.takeIf { it.isNotBlank() },
    )
    val clientId: StateFlow<String?> = _clientId.asStateFlow()

    private val _state = MutableStateFlow<SpotifyState>(
        if (prefs.getString(REFRESH, null) != null) {
            SpotifyState.Connected(prefs.getString(NAME, null))
        } else {
            SpotifyState.Disconnected
        },
    )
    val state: StateFlow<SpotifyState> = _state.asStateFlow()

    private val _albums = MutableStateFlow<List<SpotifyAlbum>>(emptyList())
    val albums: StateFlow<List<SpotifyAlbum>> = _albums.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _keep = MutableStateFlow<Map<String, KeepState>>(emptyMap())
    val keep: StateFlow<Map<String, KeepState>> = _keep.asStateFlow()

    @Volatile
    private var accessToken: String? = prefs.getString(ACCESS, null)

    @Volatile
    private var expiresAt: Long = prefs.getLong(EXPIRES, 0L)

    @Volatile
    private var connecting = false

    init {
        // A stored refresh token is enough to try again; a stale one simply says so on the page.
        if (prefs.getString(REFRESH, null) != null) {
            scope.launch {
                runCatching { refreshAlbumsNow() }.onFailure { e ->
                    _state.value = SpotifyState.Failed(e.message ?: "Spotify didn't answer.")
                }
            }
        }
    }

    fun setClientId(id: String?) {
        val clean = id?.trim()?.takeIf { it.isNotBlank() }
        prefs.edit().putString(CLIENT_ID, clean).apply()
        _clientId.value = clean ?: BuildConfig.SPOTIFY_CLIENT_ID.takeIf { it.isNotBlank() }
    }

    /**
     * Opens Spotify's consent page and waits on the loopback redirect. The listener signs in on
     * Spotify's own page; CHASM never sees the password, and the token returned is kept on the phone.
     */
    fun connect() {
        if (connecting) return
        val id = _clientId.value
        if (id.isNullOrBlank()) {
            _state.value = SpotifyState.Failed("Add a Spotify Client ID first, or build CHASM with one.")
            return
        }
        connecting = true
        _state.value = SpotifyState.Connecting
        scope.launch(Dispatchers.IO) {
            val verifier = verifier()
            val challenge = Base64.encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
            )
            val state = verifier().take(24)
            val socket = runCatching { ServerSocket(PORT).apply { soTimeout = 180_000 } }.getOrElse {
                connecting = false
                _state.value = SpotifyState.Failed("Port $PORT is busy. Close the other Spotify sign-in and try again.")
                return@launch
            }
            try {
                val url = Uri.parse(AUTHORIZE).buildUpon()
                    .appendQueryParameter("client_id", id)
                    .appendQueryParameter("response_type", "code")
                    .appendQueryParameter("redirect_uri", REDIRECT_URI)
                    .appendQueryParameter("scope", SCOPES)
                    .appendQueryParameter("code_challenge_method", "S256")
                    .appendQueryParameter("code_challenge", challenge)
                    .appendQueryParameter("state", state)
                    .build()
                withContext(Dispatchers.Main) {
                    runCatching {
                        app.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }.onFailure {
                        _state.value = SpotifyState.Failed("There's no browser to open Spotify's page.")
                        connecting = false
                    }
                }
                if (!connecting || _state.value is SpotifyState.Failed) return@launch
                val answer = socket.accept().use { client ->
                    val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                    val line = reader.readLine().orEmpty()
                    val target = line.split(' ').getOrNull(1).orEmpty()
                    val query = Uri.parse("http://127.0.0.1$target")
                    val code = query.getQueryParameter("code")
                    val returned = query.getQueryParameter("state")
                    val error = query.getQueryParameter("error")
                    val body = if (error != null) {
                        "<h1>Spotify didn't connect</h1><p>${error.replace("<", "&lt;")}</p>"
                    } else if (code == null || returned != state) {
                        "<h1>The sign-in didn't come back</h1><p>Close this page and try again from CHASM.</p>"
                    } else {
                        "<h1>CHASM and Spotify are connected</h1><p>You can put the phone down. Your albums are waiting in CHASM.</p>"
                    }
                    val bytes = page(body).toByteArray()
                    val out = client.getOutputStream()
                    out.write(
                        ("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(),
                    )
                    out.write(bytes)
                    out.flush()
                    if (error != null || code == null || returned != state) null else code
                }
                if (answer == null) {
                    _state.value = SpotifyState.Failed("Spotify didn't send an authorization code. Nothing changed.")
                    return@launch
                }
                runCatching { exchange(answer, id, verifier) }
                    .onFailure { e ->
                        _state.value = SpotifyState.Failed(e.message ?: "Spotify didn't accept the sign-in.")
                    }
                    .onSuccess {
                        _state.value = SpotifyState.Connected(prefs.getString(NAME, null))
                        refreshAlbumsNow()
                    }
            } catch (e: Exception) {
                _state.value = SpotifyState.Failed(e.message ?: "The Spotify sign-in timed out. Try again.")
            } finally {
                runCatching { socket.close() }
                connecting = false
            }
        }
    }

    fun disconnect() {
        prefs.edit().clear().apply()
        accessToken = null
        expiresAt = 0L
        _albums.value = emptyList()
        _keep.value = emptyMap()
        _state.value = SpotifyState.Disconnected
    }

    /** Asks Spotify for the saved albums again. Keeps what was there while it waits. */
    fun refresh() {
        if (_state.value !is SpotifyState.Connected || _loading.value) return
        scope.launch { runCatching { refreshAlbumsNow() }.onFailure { e -> _state.value = SpotifyState.Failed(e.message ?: "Spotify didn't answer.") } }
    }

    /**
     * Finds each of an album's songs in what CHASM can play and keeps those copies on the phone.
     * Spotify's own audio cannot leave Spotify; this is the same road a Spotify playlist takes in.
     */
    fun keep(album: SpotifyAlbum) {
        if (_state.value !is SpotifyState.Connected) return
        if (_keep.value[album.id] is KeepState.Working) return
        _keep.update { it + (album.id to KeepState.Working(0, album.trackCount)) }
        scope.launch {
            runCatching {
                val tracks = albumTracks(album)
                if (tracks.isEmpty()) throw SpotifyProblem("Spotify sent no songs for ${album.title}.")
                val finder = Finder(
                    catalogue = container.sources.primary,
                    phone = container.local,
                    onPhone = { id -> container.downloads.entries.value[id]?.track },
                    sourceHere = { id -> container.sources.all.any { it.id == id } },
                    online = { container.online.now.value },
                )
                val gate = Semaphore(3)
                val found = coroutineScope {
                    tracks.map { t ->
                        async {
                            gate.withPermit {
                                finder.find(
                                    ImportItem(
                                        title = t.title,
                                        artists = t.artists,
                                        album = album.title,
                                        durationMs = t.durationMs,
                                        explicit = t.explicit,
                                    ),
                                )
                            }
                        }
                    }.awaitAll()
                }.filterNotNull().distinctBy { it.id }
                if (found.isEmpty()) throw SpotifyProblem("None of ${album.title} is in the catalogue.")
                container.downloads.keep(found)
                _keep.update { it + (album.id to KeepState.Done(found.size, tracks.size)) }
            }.onFailure { e ->
                _keep.update {
                    it + (album.id to KeepState.Failed(e.message ?: "Couldn't keep ${album.title}."))
                }
            }
        }
    }

    // --- Spotify's Web API ---

    private suspend fun refreshAlbumsNow() {
        _loading.value = true
        try {
            val all = ArrayList<SpotifyAlbum>()
            var offset = 0
            while (offset < 1_000) {
                val page = api("/v1/me/albums?limit=50&offset=$offset")
                val items = page.optJSONArray("items") ?: break
                for (i in 0 until items.length()) {
                    val album = items.optJSONObject(i)?.optJSONObject("album") ?: continue
                    all += readAlbum(album)
                }
                offset += items.length()
                if (page.opt("next") == null || items.length() == 0) break
            }
            _albums.value = all.distinctBy { it.id }
            _state.value = SpotifyState.Connected(prefs.getString(NAME, null))
        } finally {
            _loading.value = false
        }
    }

    private suspend fun albumTracks(album: SpotifyAlbum): List<SpotifyTrack> {
        val all = ArrayList<SpotifyTrack>()
        var offset = 0
        while (offset < 500) {
            val page = api("/v1/albums/${album.id}/tracks?limit=50&offset=$offset")
            val items = page.optJSONArray("items") ?: break
            for (i in 0 until items.length()) {
                val t = items.optJSONObject(i) ?: continue
                val artists = t.optJSONArray("artists")?.let { a ->
                    (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name")?.takeIf(String::isNotBlank) }
                }.orEmpty()
                all += SpotifyTrack(
                    title = t.optString("name").ifBlank { "Untitled" },
                    artists = artists,
                    durationMs = t.optLong("duration_ms", 0L),
                    explicit = t.optBoolean("explicit", false),
                )
            }
            offset += items.length()
            if (page.opt("next") == null || items.length() == 0) break
        }
        return all
    }

    private fun readAlbum(album: JSONObject): SpotifyAlbum {
        val artists = album.optJSONArray("artists")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name")?.takeIf(String::isNotBlank) }
        }.orEmpty()
        val images = album.optJSONArray("images")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                a.optJSONObject(i)?.let { image ->
                    val url = image.optString("url").takeIf(String::isNotBlank) ?: return@let null
                    ArtworkSize(url, image.optInt("width", 0), image.optInt("height", 0))
                }
            }
        }.orEmpty()
        val date = album.optString("release_date").take(4).toIntOrNull()
        return SpotifyAlbum(
            id = album.optString("id"),
            title = album.optString("name").ifBlank { "Untitled album" },
            artists = artists.joinToString(", ").ifBlank { "Unknown artist" },
            year = date,
            trackCount = album.optInt("total_tracks", 0),
            artwork = Artwork(images),
        )
    }

    private suspend fun api(path: String): JSONObject = withContext(Dispatchers.IO) {
        var token = token()
        var response = request(path, token)
        if (response.first == 401) {
            token = refreshAccess(force = true)
            response = request(path, token)
        }
        val (code, body) = response
        if (code !in 200..299) {
            val message = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }.getOrNull()
            throw SpotifyProblem(message?.takeIf { it.isNotBlank() } ?: "Spotify answered $code.")
        }
        JSONObject(body)
    }

    private fun request(path: String, token: String): Pair<Int, String> {
        val request = Request.Builder()
            .url("$API$path")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .build()
        return http.newCall(request).execute().use { r -> r.code to (r.body?.string().orEmpty()) }
    }

    private suspend fun exchange(code: String, clientId: String, verifier: String) {
        withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("client_id", clientId)
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("redirect_uri", REDIRECT_URI)
                .add("code_verifier", verifier)
                .build()
            val request = Request.Builder().url(TOKEN).post(form).build()
            http.newCall(request).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (!r.isSuccessful) {
                    val message = runCatching { JSONObject(body).optString("error_description") }.getOrNull()
                    throw SpotifyProblem(message?.takeIf { it.isNotBlank() } ?: "Spotify refused the sign-in.")
                }
                saveToken(JSONObject(body))
            }
            // The account's name, for the page. A failure here never stops the connection.
            runCatching {
                val me = Request.Builder().url("$API/v1/me").header("Authorization", "Bearer ${token()}").build()
                http.newCall(me).execute().use { r ->
                    if (r.isSuccessful) {
                        val name = JSONObject(r.body?.string().orEmpty()).optString("display_name")
                        if (name.isNotBlank()) prefs.edit().putString(NAME, name).apply()
                    }
                }
            }
        }
    }

    private suspend fun refreshAccess(force: Boolean = false): String = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        accessToken?.let { if (!force && now < expiresAt) return@withContext it }
        val refresh = prefs.getString(REFRESH, null) ?: throw SpotifyProblem("Connect Spotify again.")
        val client = _clientId.value ?: throw SpotifyProblem("Add a Spotify Client ID first.")
        val form = FormBody.Builder()
            .add("client_id", client)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refresh)
            .build()
        val request = Request.Builder().url(TOKEN).post(form).build()
        http.newCall(request).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                prefs.edit().remove(ACCESS).remove(EXPIRES).apply()
                accessToken = null
                expiresAt = 0L
                throw SpotifyProblem("Spotify needs you to connect again.")
            }
            saveToken(JSONObject(body))
        }
        accessToken ?: throw SpotifyProblem("Spotify didn't send a token.")
    }

    private suspend fun token(): String {
        val now = System.currentTimeMillis()
        val current = accessToken
        if (current != null && now < expiresAt) return current
        return refreshAccess()
    }

    private fun saveToken(json: JSONObject) {
        val access = json.optString("access_token")
        val refresh = json.optString("refresh_token").takeIf { it.isNotBlank() }
            ?: prefs.getString(REFRESH, null)
        val seconds = json.optLong("expires_in", 3_600L)
        if (access.isBlank()) throw SpotifyProblem("Spotify didn't send a token.")
        accessToken = access
        expiresAt = System.currentTimeMillis() + (seconds - 30).coerceAtLeast(30) * 1_000
        prefs.edit()
            .putString(ACCESS, access)
            .putLong(EXPIRES, expiresAt)
            .apply()
        if (refresh != null) prefs.edit().putString(REFRESH, refresh).apply()
    }

    private fun verifier(): String {
        val bytes = ByteArray(64).also { SecureRandom().nextBytes(it) }
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun page(body: String): String = """<!doctype html>
<html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>body{background:#000;color:#fff;font-family:Georgia,serif;margin:0;display:grid;place-items:center;min-height:100vh;text-align:center;padding:24px}h1{font-weight:500;font-size:28px;line-height:1.3}p{color:#9a9a9a;line-height:1.6}</style>
</head><body><main>$body</main></body></html>"""

    private class SpotifyProblem(message: String) : Exception(message)

    companion object {
        const val REDIRECT_URI = "http://127.0.0.1:43827/spotify/callback"
        private const val PORT = 43827
        private const val AUTHORIZE = "https://accounts.spotify.com/authorize"
        private const val TOKEN = "https://accounts.spotify.com/api/token"
        private const val API = "https://api.spotify.com"
        private const val SCOPES = "user-library-read"
        private const val CLIENT_ID = "client_id"
        private const val ACCESS = "access_token"
        private const val REFRESH = "refresh_token"
        private const val EXPIRES = "expires_at"
        private const val NAME = "display_name"
    }
}
