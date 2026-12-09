# Spotify

CHASM can read the albums in a listener's Spotify library and keep those songs on the phone.
It does not play or download Spotify's own audio: Spotify's files are protected and cannot leave
Spotify. Instead, each song of an album is matched to the same recording in what CHASM can play —
the catalogue, the phone's own music, or one of the listener's added sources — and that copy is
kept. A song that cannot be found is left out; it is never replaced with a different recording.

The integration uses Spotify's Web API with OAuth PKCE. There is no client secret in the app, and
the token belongs to the listener and stays on their phone.

## One-time setup: a Spotify developer app

Spotify requires every client to have its own app registration, even for PKCE. A listener can
create one for free:

1. Open <https://developer.spotify.com/dashboard> and create an app.
2. In the app's settings, add this exact redirect URI:

   ```
   http://127.0.0.1:43827/spotify/callback
   ```

3. Copy the app's **Client ID**.

The redirect is a loopback address. CHASM opens a tiny `ServerSocket` on port 43827, sends the
listener to Spotify's own consent page, and receives the one callback on the phone. Nothing is
sent to a third-party server. The port must be free during sign-in; if another app is using it,
CHASM says so and changes nothing.

The Client ID can be entered on CHASM's Spotify page (Library › Spotify albums, or Settings ›
Account › Spotify), or supplied at build time:

```sh
./gradlew :app:assembleRelease -Pchasm.spotifyClientId=YOUR_CLIENT_ID
```

or with the `CHASM_SPOTIFY_CLIENT_ID` environment variable. A Client ID is public; it is not a
secret, and it is safe to ship in the APK. A listener who pastes their own Client ID in the app
does not need a custom build.

## What CHASM asks for

The only scope requested is `user-library-read`. CHASM reads:

- `GET /v1/me/albums` — the albums saved in the listener's Spotify library, 50 at a time.
- `GET /v1/albums/{id}/tracks` — the songs of an album, 50 at a time.

It asks for the account's `display_name` only to label the connection. It never changes the
listener's Spotify library, follows artists, or reads playlists.

## Keeping an album

On the Spotify page, **Keep** on an album:

1. Reads the album's songs from Spotify.
2. Asks `Finder` to match each song, exactly as a Spotify playlist import does.
3. Queues the matched recordings with `Downloads.keep`, which writes them to the phone as CHASM
   keeps any other song, with their words and cover in their tags where available.

The page reports how many of the album's songs were found and kept. Signing out removes the
stored token and the album list; songs already kept stay on the phone.

## Privacy and revocation

The access token, refresh token, Client ID and display name live in CHASM's private
`SharedPreferences` (`spotify`) on the phone. They are not uploaded anywhere. **Sign out** on the
Spotify page clears them. The listener can also revoke CHASM's access from
<https://www.spotify.com/account/apps/>.

## Troubleshooting

- **"Add a Spotify Client ID first"** — no Client ID came with the build and none has been pasted
  in. Create a developer app as above, or use one supplied by the person who built the APK.
- **"Port 43827 is busy"** — another sign-in is still open, or another app holds the port. Close
  the browser page and try again.
- **"Spotify needs you to connect again"** — the refresh token was revoked or expired. Connect
  again; kept songs are unaffected.
- **"None of <album> is in the catalogue"** — the matching found no recordings for that album.
  Add a source that has them, or adjust nothing: CHASM will not substitute a different song.
