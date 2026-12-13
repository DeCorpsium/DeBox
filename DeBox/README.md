# DeBox 2.3

An Android music player with its own neon look (#0B0719 + #00F5D4).

## Features

- **Sign-in** with Google or with email and password (accounts are stored on the device).
- **Four music sources**, switchable on Home, in Search and in Settings:
  - **YouTube Music** (default, largest catalog): songs, albums, playlists, **save to phone**.
  - **SoundCloud**: tracks, playlists, paste soundcloud.com links into Search, **save to phone**.
  - **Audius**: weekly chart, genres, playlists, **save to phone**.
  - **Bandcamp**: independent artists and albums, **save to phone**.
- **Playlist import** (Library → "Import a playlist"):
  - **YouTube Music / YouTube** playlist or album link: tracks are copied as they are.
  - **SoundCloud** playlist or track link.
  - **Spotify** public playlist or album link: song titles are read from Spotify's embed page, then each song is
    searched in the source you pick (YouTube Music by default).
  - **CSV/TXT file** or a pasted list: "Artist - Title" lines, or exports from Exportify, TuneMyMusic, Soundiiz.
  - Review the matches, remove the wrong ones, name the playlist and tap "Save & download".
- **Library**: offline playlists and tracks, **audio file import** (MP3, M4A, FLAC, OGG, WAV) and an
  **"On phone"** tab with all music already stored on the device.
- **Player**: spinning vinyl artwork, queue, shuffle, repeat, controls in the notification shade and on the lock screen.

## ⚠️ Before installing 2.x

Version 2.x is signed with a new permanent key. **Uninstall DeBox 1.0 first** if you have it, otherwise Android
refuses the update. 2.2 installs over 2.0/2.1 normally.

## Building the APK on GitHub

1. Upload the contents of this folder to your repository, replacing existing files (Add file → Upload files).
2. Open the **Actions** tab — the build starts automatically.
3. Open the run with the green check mark → **Artifacts** → **DeBox-apk**.

## Accounts and cloud sync (Firebase)

Sign-in (Google or email + password) goes through Firebase project **debox-410a5**, configured by
`app/google-services.json`. Everything is tied to your account and synced through Firestore:

- saved, downloaded and imported playlists (track lists), via the Firestore REST API;
- the music source and Audius key settings.

On a new phone, sign in with the same account: playlists come back and downloaded ones are downloaded again.
Audio files imported from the phone and music stored on the phone are not uploaded.

Accounts from older DeBox versions (stored only on the phone) move to the cloud automatically the first time
you sign in with them while online. You can still sign in offline with an account that was used on this phone before.

Firebase setup that must exist (already done for debox-410a5):
1. Android app `com.debox.app` with SHA-1 `57:89:12:81:02:55:27:6D:CD:65:12:E8:F5:3A:3D:2D:CB:34:AC:52`.
2. Authentication → Sign-in method: **Google** and **Email/Password** enabled.
3. Firestore database with these rules:

```
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /users/{uid}/{document=**} {
      allow read, write: if request.auth != null && request.auth.uid == uid;
    }
  }
}
```

The SHA-1 belongs to `app/debox-release.jks`, which is part of the project — don't delete it.

## YouTube Music and Bandcamp (unofficial)

Powered by [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor), the library behind the NewPipe app.
No keys needed. When YouTube changes its site, things can break for a while; usually it's enough to bump the
version in `app/build.gradle.kts` (`NewPipeExtractor:v0.27.1`) to the latest from
<https://github.com/TeamNewPipe/NewPipeExtractor/releases> and rebuild.

NewPipeExtractor is GPLv3: if you ever publish DeBox, its source code must be open too.

## SoundCloud (unofficial)

DeBox uses the same internal API as the soundcloud.com website (like yt-dlp and scdl): the `client_id` key is taken
from the site's scripts automatically and refreshed when it stops working.

- Nothing to configure. If SoundCloud stops working: Settings → "Refresh key from website".
- DRM-protected tracks (some Go+ tracks) can't be played or saved and are skipped.
- Some tracks are only available as 30-second previews.
- This breaks SoundCloud's terms of use — use it only for personal, non-commercial listening.

## About Spotify downloads

Tracks downloaded inside Spotify are encrypted and can't be opened by any other app. That's why DeBox imports
playlists by song titles instead and can import regular audio files from the phone.

## Project structure

```
app/src/main/java/com/debox/app/
├── data/
│   ├── AudiusApi.kt          Audius: trending, search, playlists, stream
│   ├── SoundCloudApi.kt      SoundCloud (api-v2): client_id, search, playlists, streams, saving
│   ├── NewPipeSource.kt      YouTube Music and Bandcamp via NewPipeExtractor
│   ├── Catalog.kt            single entry point to all sources + Spotify / CSV import
│   ├── AuthRepository.kt     Firebase accounts: email/password + Google
│   ├── CloudSync.kt          Firestore sync of playlists and settings
│   ├── LibraryRepository.kt  offline library, file import, music on the phone
│   ├── DownloadWorker.kt     background downloads (WorkManager)
│   └── SettingsRepository.kt keys, source, session
├── player/                   Media3 ExoPlayer (+HLS)
└── ui/                       Jetpack Compose (Unbounded + Manrope fonts)
```

Unbounded and Manrope fonts are licensed under the SIL Open Font License.
