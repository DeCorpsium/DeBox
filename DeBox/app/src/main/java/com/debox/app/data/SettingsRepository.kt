package com.debox.app.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking

private val Context.dataStore by preferencesDataStore(name = "debox_settings")

data class ApiConfig(
    val apiKey: String,
    val bearer: String,
    val host: String,
)

class SettingsRepository(context: Context, scope: CoroutineScope) {

    companion object {
        const val DEFAULT_API_KEY = "0xd4ff0d6a74dc0cc323c986ac5c4fbaf08eaa9353"
        const val DEFAULT_HOST = "https://api.audius.co"
        const val APP_NAME = "DeBox"
    }

    private object Keys {
        val apiKey = stringPreferencesKey("api_key")
        val bearer = stringPreferencesKey("bearer_token")
        val host = stringPreferencesKey("api_host")
        val session = stringPreferencesKey("session_email")
        val source = stringPreferencesKey("music_source")
        val googleClientId = stringPreferencesKey("google_web_client_id")
        /** Public client_id of the SoundCloud website (fetched automatically or entered manually). */
        val scWebClientId = stringPreferencesKey("sc_web_client_id")
    }

    private val ds = context.dataStore

    private fun Preferences.toConfig() = ApiConfig(
        apiKey = this[Keys.apiKey]?.takeIf { it.isNotBlank() } ?: DEFAULT_API_KEY,
        bearer = this[Keys.bearer].orEmpty(),
        host = this[Keys.host]?.takeIf { it.isNotBlank() } ?: DEFAULT_HOST,
    )

    private fun Preferences.toSource() = when (this[Keys.source]) {
        "soundcloud" -> Source.SOUNDCLOUD
        "audius" -> Source.AUDIUS
        "bandcamp" -> Source.BANDCAMP
        else -> Source.YOUTUBE // largest library — default
    }

    // Read the first value synchronously (the file is tiny) so the sign-in screen doesn't "flash".
    private val initial: Preferences = runBlocking { ds.data.first() }

    val config: StateFlow<ApiConfig> = ds.data.map { it.toConfig() }
        .stateIn(scope, SharingStarted.Eagerly, initial.toConfig())

    /** Email of the signed-in user, or null. */
    val session: StateFlow<String?> = ds.data.map { it[Keys.session] }
        .stateIn(scope, SharingStarted.Eagerly, initial[Keys.session])

    /** Selected music source. */
    val source: StateFlow<Source> = ds.data.map { it.toSource() }
        .stateIn(scope, SharingStarted.Eagerly, initial.toSource())

    val googleClientId: StateFlow<String> = ds.data.map { it[Keys.googleClientId].orEmpty() }
        .stateIn(scope, SharingStarted.Eagerly, initial[Keys.googleClientId].orEmpty())

    val scClientId: StateFlow<String> = ds.data.map { it[Keys.scWebClientId].orEmpty() }
        .stateIn(scope, SharingStarted.Eagerly, initial[Keys.scWebClientId].orEmpty())

    suspend fun saveApi(apiKey: String, bearer: String, host: String) {
        val cleanHost = host.trim().trimEnd('/').removeSuffix("/v1").trimEnd('/')
        ds.edit {
            it[Keys.apiKey] = apiKey.trim()
            it[Keys.bearer] = bearer.trim()
            it[Keys.host] = cleanHost
        }
    }

    suspend fun resetApi() {
        ds.edit {
            it.remove(Keys.apiKey)
            it.remove(Keys.bearer)
            it.remove(Keys.host)
        }
    }

    suspend fun setSession(email: String?) {
        ds.edit { if (email == null) it.remove(Keys.session) else it[Keys.session] = email }
    }

    suspend fun setSource(source: Source) {
        ds.edit {
            it[Keys.source] = when (source) {
                Source.SOUNDCLOUD -> "soundcloud"
                Source.AUDIUS -> "audius"
                Source.BANDCAMP -> "bandcamp"
                else -> "youtube"
            }
        }
    }

    suspend fun setGoogleClientId(id: String) {
        ds.edit { it[Keys.googleClientId] = id.trim() }
    }

    suspend fun setScClientId(id: String?) {
        ds.edit { if (id.isNullOrBlank()) it.remove(Keys.scWebClientId) else it[Keys.scWebClientId] = id.trim() }
    }
}
