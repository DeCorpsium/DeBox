# DeBox for Windows

Desktop version of DeBox (Compose for Desktop + VLC audio engine).
Same features as the phone app: YouTube Music / SoundCloud / Audius / Bandcamp search and playback,
offline downloads (saved to `Music\DeBox`), import of audio files and playlists (Spotify, YouTube Music,
SoundCloud, CSV/TXT), email or Google account with playlist sync to the phone (Firebase project `debox-410a5`).

## Build
GitHub → Actions → **DeBox for Windows** → Run workflow. When it finishes, download:
- `DeBox-Windows-portable` — unzip and run `DeBox\DeBox.exe` (no install needed);
- `DeBox-Windows-installer` — `.msi` installer (if that step succeeded).

## Google sign-in on PC
The Desktop OAuth client is built in (`SettingsRepository.kt`), so users just click "Continue with Google".
To use a different client:
1. https://console.cloud.google.com → project **debox-410a5** → *Google Auth Platform* → *Clients* → *Create client*.
2. Type: **Desktop app**, any name → *Create*. Copy the **Client ID** and **Client secret**.
3. If the app is in *Testing*, add your Gmail under *Audience → Test users*.
4. In DeBox click "Continue with Google" — it asks for the ID and secret once, then opens your browser.

Email/password sign-in works without this.
If sign-in says the API key is refused, paste the Firebase **Web API key**
(Firebase console → Project settings → General) in DeBox Settings.

Data: `%APPDATA%\DeBox` (settings, library), music: `%USERPROFILE%\Music\DeBox`.
