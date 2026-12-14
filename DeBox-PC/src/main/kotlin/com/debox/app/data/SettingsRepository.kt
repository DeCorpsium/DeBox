package com.debox.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Where DeBox keeps its data on this PC. */
object AppPaths {
    val base: File = File(
        System.getenv("APPDATA")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + File.separator + ".config"),
        "DeBox",
    ).apply { mkdirs() }

    /** Downloaded and imported music — in the user's Music folder so it's easy to find. */
    val music: File = File(System.getProperty("user.home"), "Music" + File.separator + "DeBox").apply { mkdirs() }
    val art: File = File(base, "art").apply { mkdirs() }
    val cache: File = File(base, "cache").apply { mkdirs() }
}

data class ApiConfig(
    val apiKey: String,
    val bearer: String,
    val host: String,
)

/** Signed-in Firebase account (kept so you stay signed in between launches). */
@Serializable
data class SavedAccount(
    val uid: String,
    val email: String,
    val name: String,
    val photoUrl: String? = null,
    val provider: String = "email",
    val refreshToken: String,
)

@Serializable
data class SettingsData(
    val apiKey: String = "",
    val bearer: String = "",
    val host: String = "",
    val source: String = "youtube",
    val scClientId: String = "",
    val account: SavedAccount? = null,
    val firebaseApiKey: String = "",
    val googleDesktopClientId: String = "",
    val googleDesktopClientSecret: String = "",
    val volume: Int = 80,
    /** "Continue without account" was chosen on the sign-in screen. */
    val skipLogin: Boolean = false,
)

class SettingsRepository(scope: CoroutineScope) {

    companion object {
        const val DEFAULT_API_KEY = "0xd4ff0d6a74dc0cc323c986ac5c4fbaf08eaa9353"
        const val DEFAULT_HOST = "https://api.audius.co"
        const val APP_NAME = "DeBox"

        /** Firebase project shared with the phone app. */
        const val FIREBASE_PROJECT_ID = "debox-410a5"
        const val DEFAULT_FIREBASE_API_KEY = "AIzaSyDvxX7SpJU9WRs8G6pZwLFLEmGQkDDdMig"

        /**
         * Google sign-in on a PC needs a "Desktop app" OAuth client from Google Cloud
         * (project debox-410a5 → Google Auth Platform → Clients). Paste it here or in Settings.
         */
        const val DEFAULT_GOOGLE_DESKTOP_CLIENT_ID = "482348898468-k6g020lb87d93ci8nps9vephajq6c750.apps.googleusercontent.com"
        const val DEFAULT_GOOGLE_DESKTOP_CLIENT_SECRET = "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"
    }

    private val file = File(AppPaths.base, "settings.json")
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    private val data = MutableStateFlow(
        runCatching { json.decodeFromString<SettingsData>(file.readText()) }.getOrDefault(SettingsData())
    )

    val current: StateFlow<SettingsData> = data

    private fun SettingsData.toConfig() = ApiConfig(
        apiKey = apiKey.ifBlank { DEFAULT_API_KEY },
        bearer = bearer,
        host = host.ifBlank { DEFAULT_HOST },
    )

    private fun SettingsData.toSource() = when (source) {
        "soundcloud" -> Source.SOUNDCLOUD
        "audius" -> Source.AUDIUS
        "bandcamp" -> Source.BANDCAMP
        else -> Source.YOUTUBE
    }

    val config: StateFlow<ApiConfig> = data.map { it.toConfig() }.stateIn(scope, SharingStarted.Eagerly, data.value.toConfig())
    val source: StateFlow<Source> = data.map { it.toSource() }.stateIn(scope, SharingStarted.Eagerly, data.value.toSource())
    val scClientId: StateFlow<String> = data.map { it.scClientId }.stateIn(scope, SharingStarted.Eagerly, data.value.scClientId)
    val account: StateFlow<SavedAccount?> = data.map { it.account }.stateIn(scope, SharingStarted.Eagerly, data.value.account)

    val firebaseApiKey: String get() = data.value.firebaseApiKey.ifBlank { DEFAULT_FIREBASE_API_KEY }
    val googleClientId: String get() = data.value.googleDesktopClientId.ifBlank { DEFAULT_GOOGLE_DESKTOP_CLIENT_ID }
    val googleClientSecret: String get() = data.value.googleDesktopClientSecret.ifBlank { DEFAULT_GOOGLE_DESKTOP_CLIENT_SECRET }

    private suspend fun edit(block: (SettingsData) -> SettingsData) {
        data.update(block)
        val text = json.encodeToString(SettingsData.serializer(), data.value)
        withContext(Dispatchers.IO) {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) { file.writeText(text); tmp.delete() }
        }
    }

    suspend fun saveApi(apiKey: String, bearer: String, host: String) = edit {
        it.copy(apiKey = apiKey.trim(), bearer = bearer.trim(), host = host.trim().trimEnd('/').removeSuffix("/v1").trimEnd('/'))
    }

    suspend fun resetApi() = edit { it.copy(apiKey = "", bearer = "", host = "") }

    suspend fun setSource(source: Source) = edit {
        it.copy(
            source = when (source) {
                Source.SOUNDCLOUD -> "soundcloud"
                Source.AUDIUS -> "audius"
                Source.BANDCAMP -> "bandcamp"
                else -> "youtube"
            }
        )
    }

    suspend fun setScClientId(id: String?) = edit { it.copy(scClientId = id?.trim().orEmpty()) }

    suspend fun setAccount(account: SavedAccount?) = edit { it.copy(account = account) }

    suspend fun setVolume(v: Int) = edit { it.copy(volume = v.coerceIn(0, 100)) }

    suspend fun setGoogleClient(id: String, secret: String) = edit {
        it.copy(googleDesktopClientId = id.trim(), googleDesktopClientSecret = secret.trim())
    }

    suspend fun setSkipLogin(skip: Boolean) = edit { it.copy(skipLogin = skip) }

    suspend fun setFirebaseApiKey(key: String) = edit { it.copy(firebaseApiKey = key.trim()) }
}
