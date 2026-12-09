<h1 align="center">CHASM</h1>

<p align="center">
<b>A music player made like an instrument.</b><br>
Black glass. Three typefaces. Nothing on the screen that isn't the music.
</p>

<p align="center">
  <a href="https://github.com/gabcodes19-qpp/chasm/releases/latest"><img alt="Download the APK" src="https://img.shields.io/badge/Download-APK-ffffff?style=for-the-badge&labelColor=000000" /></a>
  <a href="https://github.com/gabcodes19-qpp/chasm/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/gabcodes19-qpp/chasm?style=for-the-badge&labelColor=000000&color=ffffff" /></a>
  <a href="LICENSE"><img alt="License: GPL-3.0" src="https://img.shields.io/badge/License-GPL--3.0-ffffff?style=for-the-badge&labelColor=000000" /></a>
  <img alt="Android 10 or later" src="https://img.shields.io/badge/Android-10%2B-ffffff?style=for-the-badge&labelColor=000000" />
</p>

<p align="center">
  <img src="docs/images/listen.jpg" width="24%" alt="The homepage, with a statue of Hera in halftone">
  <img src="docs/images/morph.jpg" width="24%" alt="The halftone dots of one statue reassembling into another">
  <img src="docs/images/now-playing.jpg" width="24%" alt="Now Playing, the album's film fading in an arc round the globe">
  <img src="docs/images/artist.jpg" width="24%" alt="An artist's page, with their own lettering">
</p>

> **CHASM is a rebrand of [AETHER](https://github.com/GHOSTxASR/AETHER), created by [Ashmit Roy (GHOSTxASR)](https://github.com/GHOSTxASR).** The original app, its design and the great majority of its code are his work. CHASM continues that work under the GPL-3.0; the credit for what is good here begins upstream. If you enjoy this edition, please thank the original author.

CHASM plays YouTube Music and your own files through an audio path that reports what it measured, not what a badge claims. It keeps your library on your phone, draws the music rather than decorating it, and treats silence, black and a single sheet of glass as the materials a player should be made from.

## Download

1. Open the [latest release](https://github.com/gabcodes19-qpp/chasm/releases/latest).
2. Download the newest **CHASM APK** and open it on your phone. Android asks once to allow installs from your browser or file manager.
3. Open CHASM and press play.

Android 10 or later. Every release is signed with the same key, so a new version installs over the old one and keeps your library.

## What is inside

**A sound path that tells the truth.** Audio leaves the decoder as float wherever the output accepts it, so nothing above 16 bits is cut; the phone's own speaker receives 16-bit. Nothing is resampled. With a USB DAC on Android 14 or later, Bit-perfect sends lossless songs to it untouched, at their own sample rate and bit depth, and says so only once the phone confirms it.

**An equaliser that knows your headphones.** Choose from 39 measured models — AirPods Max and Pro, Sennheiser, Sony, Marshall, Bose and more — and CHASM applies a correction made from that model's published response. Seven house tunings are included, and profiles from AutoEq, squig.link, Equalizer APO or Wavelet import in a tap.

**Your whole library, in one place.** The YouTube Music catalogue as a guest or signed in on Google's own page; FLAC, ALAC and WAV from the phone, as albums or folders; songs and playlists kept offline as files in your Music folder; and your own sources, added by address over an open protocol.

**The best copy available.** When a YouTube Music song is playing, CHASM asks your own sources for the same recording first, lossless where they have it. If one appears while the song plays, CHASM moves to it mid-song, lines it up by sound and hands over in a crossfade you shouldn't hear.

**Songs that meet.** Crossfade from two to twelve seconds, never between tracks that run into each other on purpose. Or Automix: each song measured on the phone — tempo, beats, phrases, key, where the voice sits — then run into the next the way a DJ would, in time and on the bar, with the bass handed over.

**Playlists from anywhere, and the albums you save.** Import M3U, CSV, a Spotify data download, or a public Spotify or Apple Music link. Connect a Spotify account and the albums in its library can be matched to what CHASM plays and kept on the phone — Spotify's own audio never leaves Spotify, so each song is found as the same recording in the catalogue, the phone or your sources, and anything missing is named rather than replaced. Export as M3U8 or CSV whenever you want to leave. [Connecting Spotify](docs/spotify.md) needs a free developer app once; the page there says how, and the token stays on your phone.

**A player that is also a place.** Twelve statues rearrange themselves behind Listen, dot by dot, every nine seconds. Now Playing puts the song's progress on a half-globe rising out of the screen's edge. Album films fade in along an arc that follows the globe. Keeping a song lifts its cover off the page and lets the whole display ripple as it lands. And with the floating player on, a small glass cover waits until CHASM is behind another app; touch it to see the line being sung and the keys. Drag it where you want, and it is gone the moment CHASM comes back.

**Words, kept close.** Timed lyrics from seven libraries, word by word where available: a sung page, a night sky of constellations, or the whole song as one unbroken line. Korean, Chinese and Japanese can be read in Latin letters too, worked out on the phone. Words are kept on the phone once found, so kept songs read offline; their timing can be nudged; when the phone wakes with music playing, a card above the keyguard sets the line in CHASM's own EB Garamond, with the song, artist and progress; and the floating player carries the same line over other apps. Where the card cannot start, the line still takes the artist's place in the phone's media player, on the lockscreen and the always-on display.

**A portrait of how you listen.** Your most-played artists as a deck to throw aside, your day as a dial, your genres and habits — and The Arc, a year of listening drawn as one line, month by month, from the history already on the phone. All worked out here and shown to nobody else.

**Songs that lead on.** The Chain, from any song's menu, walks the catalogue from one song to the next and adds a thread that never repeats what is already in the queue. The First Listen keeps the albums you saved but never played in one place, each waiting to be begun from its first song.

**One glass, real physics.** Every surface you touch is the same liquid glass, bending what is behind it. Movement runs on spring physics, so an interrupted gesture keeps its speed.

## Privacy

CHASM has no ads, no tracking, no analytics and no server of ours. Your likes, playlists, history and statistics stay on your phone. Your YouTube sign-in is sealed with the Android Keystore. A card leaves the phone only when you send it. Apart from fetching music, CHASM makes six kinds of request. Each can be turned off — in Settings, by disconnecting Spotify, or, for a song's video, with the video key on Now Playing — and none says anything about you.

| For | Asks | Sends |
|---|---|---|
| Timed lyrics | lrc.red, BiniLyrics, BetterLyrics, LyricsPlus, Unison, LRCLIB and KuGou, each one switchable | A song's title, artist, album and length |
| Artist and album art | Apple's public pages | An artist's name and an album's title |
| Song video | Apple's public pages | A song's title and artist |
| Song video, the community's covers | The community's index of looping covers | Nothing: the whole list is fetched and matched on the phone |
| Updates | GitHub's list of CHASM's releases | Nothing: it reads the newest release's number |
| Spotify albums | Spotify's Web API, only after the listener connects | The albums they saved, read with their own token; never their password |

Sync with YouTube Music, switched on for a playlist, sends that playlist's changes to your own YouTube Music account, and nowhere else. Playing on a TV uses Google Cast through Google Play services; the TV opens Google's own player and fetches the cover itself, while the song travels from your phone to the TV over your Wi-Fi.

## Building

You need JDK 17 or later, the Android SDK with API 37, and a `local.properties` file pointing at the SDK.

```sh
./gradlew :app:installDebug
./gradlew :app:assembleRelease
```

The release build is signed with the key named in `keystore.properties`, which stays out of git; without one the APK is unsigned. The GitHub Actions workflow in `.github/workflows/release.yml` builds every tagged release the same way, with the signing secrets held by the repository.

AGSL shaders need Android 13. The dot morph and bit-perfect output need Android 14. Older phones fall back quietly.

## Project

| Module | What it holds |
|---|---|
| `app` | Navigation, screens and the floating player |
| `player` | The Media3 service, queue, downloads, equaliser and bit-perfect route |
| `core:model` | Plain types, the `MusicSource` interface, equaliser maths and file parsing |
| `core:data` | Room database, settings, the source manager |
| `core:designsystem` | Tokens, type, glass, physics, shaders and components |
| `core:lyrics` | Lyrics lookup and timing |
| `core:transfer` | Playlist import and export |
| `core:automix` | Song analysis and the Automix planner |
| `ytmusic` | The YouTube Music client and its fail-soft parser |
| `sources:*` | YouTube, local files, addons, Apple artwork and community covers |

What changed and when lives in [`CHANGELOG.md`](CHANGELOG.md). Design and engineering notes are in [`docs/product.md`](docs/product.md), [`docs/architecture.md`](docs/architecture.md) and [`docs/ytmusic-verification.md`](docs/ytmusic-verification.md).

## Credits

**Original work — AETHER.** CHASM is a rebrand of [AETHER](https://github.com/GHOSTxASR/AETHER), created by [Ashmit Roy (GHOSTxASR)](https://github.com/GHOSTxASR). The original design, architecture and most of the code are his. This repository is a modified version under the GPL-3.0, and the changes are recorded in the changelog. Thank you, Ashmit.

**The shoulders this edition stands on.** CHASM owes a great deal to PODIUM, LastWave-native and BitChord (all GPL-3.0), to Kyant's Backdrop, to Google's Media3 and AndroidX, to Coil, to [AutoEq](https://github.com/jaakkopasanen/AutoEq) and the people who measured the headphones, and to Phosphor Icons. The full list, with every licence and the files it covers, is in [`third_party/NOTICES.md`](third_party/NOTICES.md). The statue photographers are credited in [`third_party/STATUE_PHOTOS.md`](third_party/STATUE_PHOTOS.md), and the mood photographs in [`third_party/MOOD_PHOTOS.md`](third_party/MOOD_PHOTOS.md).

## Licence and lineage

[GPL-3.0](LICENSE). Third-party parts keep their own licences and notices. CHASM is an independent project: it is not affiliated with or endorsed by YouTube, Google, Apple, any headphone maker named in the app, or the authors of the music and artwork it plays. All music, artwork and trademarks belong to their owners.
