package com.debox.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * SoundCloud via the unofficial api-v2 (the same one the soundcloud.com website uses).
 * The key (client_id) is taken automatically from the site's scripts and refreshed when it stops working —
 * the same way yt-dlp and scdl do it. May break if SoundCloud changes its website.
 * DRM tracks (Go+, encrypted streams) are skipped.
 */
class SoundCloudApi(
    private val http: OkHttpClient,
    private val settings: SettingsRepository,
) {
    companion object {
        const val API = "https://api-v2.soundcloud.com"
        const val SITE = "https://soundcloud.com/"
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
        private val SCRIPT_RE = Regex("<script[^>]+src=\"([^\"]+)\"")
        private val CLIENT_ID_RE = Regex("client_id\\s*:\\s*\"([0-9a-zA-Z]{32})\"")
    }

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }
    private val mutex = Mutex()
    private val transcodings = ConcurrentHashMap<Long, List<ScTranscoding>>()
    private val streamCache = ConcurrentHashMap<Long, Pair<String, Long>>()

    // ---------- client_id ----------

    /** Returns a working client_id; with [force] fetches it again from the website. */
    suspend fun clientId(force: Boolean = false): String = mutex.withLock {
        val saved = settings.scClientId.value
        if (!force && saved.isNotBlank()) return@withLock saved
        val fresh = scrapeClientId()
        settings.setScClientId(fresh)
        fresh
    }

    private suspend fun scrapeClientId(): String = withContext(Dispatchers.IO) {
        val html = text(SITE)
        val scripts = SCRIPT_RE.findAll(html).map { it.groupValues[1] }.toList().asReversed()
        for (src in scripts) {
            val js = runCatching { text(src) }.getOrNull() ?: continue
            CLIENT_ID_RE.find(js)?.let { return@withContext it.groupValues[1] }
        }
        throw IOException("Could not get a SoundCloud key from the website")
    }

    private fun request(url: String) = Request.Builder()
        .url(url)
        .header("User-Agent", UA)
        .header("Accept", "application/json, text/plain, */*")
        .header("Origin", "https://soundcloud.com")
        .header("Referer", SITE)
        .build()

    private fun text(url: String): String =
        http.newCall(request(url)).execute().use { resp ->
            if (!resp.isSuccessful) throw ApiException(resp.code, "")
            resp.body?.string().orEmpty()
        }

    // ---------- Requests ----------

    /** GET with an automatic client_id; on 401/403 the key is refreshed and the request retried once. */
    private suspend fun raw(url: HttpUrl): String {
        var attempt = 0
        while (true) {
            val id = clientId(force = attempt > 0)
            val full = url.newBuilder().setQueryParameter("client_id", id).build()
            val (code, body) = withContext(Dispatchers.IO) {
                http.newCall(request(full.toString())).execute().use { it.code to it.body?.string().orEmpty() }
            }
            if ((code == 401 || code == 403) && attempt == 0) {
                attempt++
                continue
            }
            if (code !in 200..299) throw ApiException(code, body.take(300))
            return body
        }
    }

    private suspend inline fun <reified T> get(url: HttpUrl): T = json.decodeFromString<T>(raw(url))

    private fun api(path: String, params: Map<String, String> = emptyMap()): HttpUrl {
        val b = "$API$path".toHttpUrl().newBuilder()
        params.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return b.build()
    }

    private fun remember(tracks: List<ScTrack>): List<ScTrack> {
        tracks.forEach { t -> t.media?.transcodings?.takeIf { it.isNotEmpty() }?.let { transcodings[t.id] = it } }
        return tracks
    }

    private fun usable(t: ScTrack) = t.policy != "BLOCK" && t.kind != "playlist"

    suspend fun searchTracks(query: String, limit: Int = 40): List<Track> =
        remember(
            get<ScCollection<ScTrack>>(
                api("/search/tracks", mapOf("q" to query, "limit" to "$limit", "offset" to "0", "linked_partitioning" to "1"))
            ).collection
        ).filter(::usable).map { it.toTrack() }

    suspend fun searchPlaylists(query: String): List<Playlist> =
        get<ScCollection<ScPlaylist>>(
            api("/search/playlists", mapOf("q" to query, "limit" to "30", "offset" to "0", "linked_partitioning" to "1"))
        ).collection.map { it.toPlaylist() }

    private suspend fun playlistRaw(urn: String): ScPlaylist =
        get(api("/playlists/${scNumericId(urn)}", mapOf("representation" to "full")))

    suspend fun playlist(urn: String): Playlist = playlistRaw(urn).toPlaylist()

    suspend fun playlistTracks(urn: String): List<Track> = fullTracks(playlistRaw(urn).tracks)

    /** Fetches full data for "stubs" (50 per request), keeping the order. */
    private suspend fun fullTracks(items: List<ScTrack>): List<Track> {
        val missing = items.filter { it.isStub }.map { it.id }
        val loaded = mutableMapOf<Long, ScTrack>()
        missing.chunked(50).forEach { chunk ->
            val list = get<List<ScTrack>>(api("/tracks", mapOf("ids" to chunk.joinToString(","))))
            remember(list).forEach { loaded[it.id] = it }
        }
        remember(items.filter { !it.isStub })
        return items.mapNotNull { if (it.isStub) loaded[it.id] else it }.filter(::usable).map { it.toTrack() }
    }

    /** soundcloud.com track or playlist link → list of tracks. */
    suspend fun resolveUrl(link: String): List<Track> {
        val obj = get<JsonObject>(api("/resolve", mapOf("url" to link.trim())))
        return when (obj["kind"]?.jsonPrimitive?.contentOrNull) {
            "track" -> {
                val t = json.decodeFromJsonElement<ScTrack>(obj)
                remember(listOf(t)).filter(::usable).map { it.toTrack() }
            }
            "playlist" -> fullTracks(json.decodeFromJsonElement<ScPlaylist>(obj).tracks)
            else -> emptyList()
        }
    }

    // ---------- Streams ----------

    private suspend fun transcodingsFor(id: Long): List<ScTranscoding> =
        transcodings[id] ?: remember(listOf(get<ScTrack>(api("/tracks/$id")))).first().media?.transcodings.orEmpty()

    private fun isDrm(t: ScTranscoding): Boolean {
        val p = t.format.protocol
        return p.startsWith("ctr-") || p.startsWith("cbc-") || p == "encrypted-hls" || (t.url ?: "").contains("/encrypted-hls")
    }

    private fun isHls(t: ScTranscoding) = t.format.protocol == "hls" || (t.url ?: "").contains("/hls")
    private fun codec(t: ScTranscoding): String = when {
        "mpeg" in t.format.mimeType || t.preset.startsWith("mp3") -> "mp3"
        "mp4" in t.format.mimeType || "aac" in t.format.mimeType || t.preset.startsWith("aac") -> "aac"
        "opus" in t.format.mimeType || "ogg" in t.format.mimeType || t.preset.startsWith("opus") -> "opus"
        else -> "other"
    }

    /** Usable formats: no DRM, no broken "abr", full versions first. */
    private fun candidates(list: List<ScTranscoding>) = list
        .filter { it.url != null && !isDrm(it) && !it.preset.startsWith("abr") }
        .sortedBy { if (it.snipped || (it.url ?: "").contains("/preview/")) 1 else 0 }

    private suspend fun resolveStream(t: ScTranscoding): String =
        get<ScStreamUrl>(t.url!!.toHttpUrl()).url ?: throw IOException("Stream unavailable")

    /** HLS stream URL for the player. */
    suspend fun streamUrl(urn: String): String {
        val id = scNumericId(urn)
        streamCache[id]?.let { (u, at) -> if (System.currentTimeMillis() - at < 4 * 60_000) return u }
        val list = candidates(transcodingsFor(id)).filter { isHls(it) }
        val pick = list.firstOrNull { codec(it) == "mp3" } ?: list.firstOrNull { codec(it) == "aac" } ?: list.firstOrNull()
            ?: throw IOException("The track is protected or can't be played")
        val url = resolveStream(pick)
        streamCache[id] = url to System.currentTimeMillis()
        return url
    }

    /**
     * Saves the track to [dir]/[baseName].<extension>. Returns the file.
     * Order: direct MP3/AAC → HLS MP3 (segments joined) → HLS AAC → direct Opus.
     */
    suspend fun download(urn: String, dir: File, baseName: String): File = withContext(Dispatchers.IO) {
        val list = candidates(transcodingsFor(scNumericId(urn)))
        val ordered = listOfNotNull(
            list.firstOrNull { !isHls(it) && codec(it) == "mp3" },
            list.firstOrNull { !isHls(it) && codec(it) == "aac" },
            list.firstOrNull { isHls(it) && codec(it) == "mp3" },
            list.firstOrNull { isHls(it) && codec(it) == "aac" },
            list.firstOrNull { !isHls(it) && codec(it) == "opus" },
        )
        if (ordered.isEmpty()) throw IOException("This track is DRM-protected and can't be saved")
        var lastError: Exception? = null
        for (t in ordered) {
            try {
                val url = resolveStream(t)
                return@withContext if (isHls(t)) saveHls(url, dir, baseName, codec(t)) else saveDirect(url, dir, baseName, codec(t))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("Could not save the track")
    }

    private fun ext(codec: String, fragmented: Boolean = false) = when (codec) {
        "mp3" -> "mp3"
        "aac" -> if (fragmented) "m4a" else "aac"
        "opus" -> "opus"
        else -> "audio"
    }

    private fun saveDirect(url: String, dir: File, baseName: String, codec: String): File {
        val dest = File(dir, "$baseName.${ext(codec, fragmented = true)}")
        val tmp = File(dir, dest.name + ".part")
        http.newCall(request(url)).execute().use { resp ->
            if (!resp.isSuccessful) throw ApiException(resp.code, "")
            tmp.outputStream().use { out -> resp.body!!.byteStream().copyTo(out) }
        }
        dest.delete()
        if (!tmp.renameTo(dest)) { tmp.copyTo(dest, true); tmp.delete() }
        return dest
    }

    /** Downloads an HLS playlist and joins the segments into one file. */
    private fun saveHls(url: String, dir: File, baseName: String, codec: String): File {
        var playlistUrl = url.toHttpUrl()
        var body = text(playlistUrl.toString())
        // Master playlist → take the first variant
        if (body.contains("#EXT-X-STREAM-INF")) {
            val variant = body.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                ?: throw IOException("Empty playlist")
            playlistUrl = playlistUrl.resolve(variant) ?: throw IOException("Bad link")
            body = text(playlistUrl.toString())
        }
        if (Regex("#EXT-X-KEY:.*METHOD=(?!NONE)").containsMatchIn(body)) {
            throw IOException("The stream is encrypted")
        }
        val init = Regex("#EXT-X-MAP:.*URI=\"([^\"]+)\"").find(body)?.groupValues?.get(1)
        val segments = body.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        if (segments.isEmpty()) throw IOException("No segments")

        val dest = File(dir, "$baseName.${ext(codec, fragmented = init != null)}")
        val tmp = File(dir, dest.name + ".part")
        tmp.outputStream().use { out ->
            val parts = listOfNotNull(init) + segments
            for (seg in parts) {
                val segUrl = playlistUrl.resolve(seg) ?: throw IOException("Bad segment link")
                http.newCall(request(segUrl.toString())).execute().use { resp ->
                    if (!resp.isSuccessful) throw ApiException(resp.code, "")
                    resp.body!!.byteStream().copyTo(out)
                }
            }
        }
        dest.delete()
        if (!tmp.renameTo(dest)) { tmp.copyTo(dest, true); tmp.delete() }
        return dest
    }
}
