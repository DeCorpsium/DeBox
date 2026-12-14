package com.debox.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ApiException(val code: Int, val body: String) : IOException("HTTP $code")

/**
 * Audius REST API client (https://api.audius.co/v1).
 * The API key, Bearer token and host come from Settings, so the user can change them at any time.
 */
class AudiusApi(
    private val http: OkHttpClient,
    private val settings: SettingsRepository,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    private fun url(path: String, params: Map<String, String> = emptyMap()): HttpUrl {
        val cfg = settings.config.value
        val b = "${cfg.host}/v1$path".toHttpUrl().newBuilder()
        params.forEach { (k, v) -> b.addQueryParameter(k, v) }
        b.addQueryParameter("app_name", SettingsRepository.APP_NAME)
        if (cfg.apiKey.isNotBlank()) b.addQueryParameter("api_key", cfg.apiKey)
        return b.build()
    }

    private suspend inline fun <reified T> get(path: String, params: Map<String, String> = emptyMap()): T =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url(path, params))
                .header("Accept", "application/json")
                .build()
            http.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw ApiException(resp.code, body.take(300))
                json.decodeFromString<DataResponse<T>>(body).data
            }
        }

    suspend fun trendingTracks(genre: String? = null): List<Track> {
        val params = buildMap {
            put("time", "week")
            if (genre != null) put("genre", genre)
        }
        return get<List<ApiTrack>>("/tracks/trending", params)
            .filter { it.isStreamable != false }
            .map { it.toTrack() }
    }

    suspend fun trendingPlaylists(): List<Playlist> =
        get<List<ApiPlaylist>>("/playlists/trending", mapOf("time" to "week"))
            .map { it.toPlaylist() }

    suspend fun searchTracks(query: String): List<Track> =
        get<List<ApiTrack>>("/tracks/search", mapOf("query" to query, "limit" to "40"))
            .filter { it.isStreamable != false }
            .map { it.toTrack() }

    suspend fun searchPlaylists(query: String): List<Playlist> =
        get<List<ApiPlaylist>>("/playlists/search", mapOf("query" to query, "limit" to "30"))
            .map { it.toPlaylist() }

    suspend fun playlist(id: String): Playlist =
        get<List<ApiPlaylist>>("/playlists/$id").firstOrNull()?.toPlaylist()
            ?: throw ApiException(404, "playlist not found")

    suspend fun playlistTracks(id: String): List<Track> =
        get<List<ApiTrack>>("/playlists/$id/tracks")
            .filter { it.isStreamable != false }
            .map { it.toTrack() }

    /** Direct link to the track's MP3 stream (the server redirects to the node with the file). */
    fun streamUrl(trackId: String): String = url("/tracks/$trackId/stream").toString()
}

/** Human-friendly error message. */
fun Throwable.friendly(): String = when (this) {
    is ApiException -> when (code) {
        401, 403 -> "The service rejected the API key (code $code). Check the keys in Settings."
        404 -> "Not found"
        429 -> "Too many requests. Try again a bit later."
        else -> "Server error ($code)"
    }
    is UnknownHostException -> "No internet connection"
    is SocketTimeoutException -> "The server isn't responding"
    is SerializationException -> "Unexpected server response"
    is IllegalArgumentException -> "Invalid API address in Settings"
    else -> message ?: "Unknown error"
}
