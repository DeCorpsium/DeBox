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
 * Клієнт Audius REST API (https://api.audius.co/v1).
 * Ключ API, Bearer-токен і хост беруться з налаштувань, тож користувач може змінити їх у будь-який момент.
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

    /** Пряме посилання на MP3-потік треку (сервер робить редирект на вузол із файлом). */
    fun streamUrl(trackId: String): String = url("/tracks/$trackId/stream").toString()
}

/** Зрозуміле українською повідомлення про помилку. */
fun Throwable.friendly(): String = when (this) {
    is ApiException -> when (code) {
        401, 403 -> "Audius відхилив ключ API (код $code). Перевірте ключ у налаштуваннях."
        404 -> "Не знайдено"
        429 -> "Забагато запитів. Спробуйте трохи пізніше."
        else -> "Помилка сервера Audius ($code)"
    }
    is UnknownHostException -> "Немає з'єднання з інтернетом"
    is SocketTimeoutException -> "Сервер не відповідає"
    is SerializationException -> "Неочікувана відповідь сервера"
    is IllegalArgumentException -> "Некоректна адреса API у налаштуваннях"
    else -> message ?: "Невідома помилка"
}
