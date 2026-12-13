package com.debox.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** Single entry point to all online sources. */
class Catalog(
    private val audius: AudiusApi,
    private val soundCloud: SoundCloudApi,
    private val newPipe: NewPipeSource,
) {
    suspend fun searchTracks(source: Source, query: String, limit: Int = 30): List<Track> = when (source) {
        Source.AUDIUS -> audius.searchTracks(query)
        Source.SOUNDCLOUD -> soundCloud.searchTracks(query, limit)
        Source.YOUTUBE -> newPipe.youTubeTracks(query)
        Source.BANDCAMP -> newPipe.bandcampTracks(query)
        Source.LOCAL, Source.DEVICE -> emptyList()
    }.take(limit.coerceAtLeast(1))

    suspend fun searchPlaylists(source: Source, query: String): List<Playlist> = when (source) {
        Source.AUDIUS -> audius.searchPlaylists(query)
        Source.SOUNDCLOUD -> soundCloud.searchPlaylists(query)
        Source.YOUTUBE -> newPipe.youTubePlaylists(query)
        Source.BANDCAMP -> newPipe.bandcampAlbums(query)
        Source.LOCAL, Source.DEVICE -> emptyList()
    }

    suspend fun playlist(id: String): Playlist = when (sourceOfId(id)) {
        Source.SOUNDCLOUD -> soundCloud.playlist(id)
        Source.YOUTUBE, Source.BANDCAMP -> newPipe.playlist(id)
        else -> audius.playlist(id)
    }

    suspend fun playlistTracks(id: String): List<Track> = when (sourceOfId(id)) {
        Source.SOUNDCLOUD -> soundCloud.playlistTracks(id)
        Source.YOUTUBE, Source.BANDCAMP -> newPipe.playlistTracks(id)
        else -> audius.playlistTracks(id)
    }

    /** Finds the best match for an "artist title" string. */
    suspend fun match(source: Source, query: String): Track? =
        runCatching { searchTracks(source, query, limit = 5).firstOrNull() }.getOrNull()
}

/**
 * Reads the song list of a public Spotify playlist/album through the widget page
 * open.spotify.com/embed/… (no keys, unofficial). Returns (name, ["artist title", …]).
 */
class SpotifyImporter(private val http: OkHttpClient) {
    private val linkRe = Regex("open\\.spotify\\.com/(?:intl-[a-z]+/)?(?:embed/)?(playlist|album|track)/([A-Za-z0-9]+)")
    private val dataRe = Regex("<script id=\"__NEXT_DATA__\" type=\"application/json\">(.+?)</script>", RegexOption.DOT_MATCHES_ALL)

    fun isSpotify(link: String) = linkRe.containsMatchIn(link)

    suspend fun read(link: String): Pair<String, List<String>> = withContext(Dispatchers.IO) {
        val m = linkRe.find(link) ?: throw IOException("This doesn't look like a Spotify link")
        val (type, id) = m.destructured
        val html = http.newCall(
            Request.Builder()
                .url("https://open.spotify.com/embed/$type/$id")
                .header("User-Agent", SoundCloudApi.UA)
                .header("Accept-Language", "en")
                .build()
        ).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Spotify answered with code ${r.code}. The playlist must be public.")
            r.body?.string().orEmpty()
        }
        val raw = dataRe.find(html)?.groupValues?.get(1)
            ?: throw IOException("Could not read the Spotify page. Try importing a file instead.")
        val root = Json.parseToJsonElement(raw)
        val entity = findObjectWith(root, "trackList")
        val name = entity?.str("name") ?: entity?.str("title") ?: "Spotify"
        val songs = (entity?.get("trackList") as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val title = o.str("title") ?: return@mapNotNull null
            val artist = o.str("subtitle").orEmpty()
            clean("$artist $title")
        }.ifEmpty {
            // Single track
            val single = findObjectWith(root, "title")
            listOfNotNull(single?.let { clean("${it.str("subtitle").orEmpty()} ${it.str("title").orEmpty()}") }?.takeIf { it.isNotBlank() })
        }
        if (songs.isEmpty()) throw IOException("No songs found in the Spotify playlist")
        name to songs
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun findObjectWith(el: JsonElement, key: String): JsonObject? = when (el) {
        is JsonObject -> if (el.containsKey(key)) el else el.values.firstNotNullOfOrNull { findObjectWith(it, key) }
        is JsonArray -> el.firstNotNullOfOrNull { findObjectWith(it, key) }
        else -> null
    }
}

/** Cleans up a search string. */
fun clean(s: String): String = s
    .replace(' ', ' ')
    .replace(Regex("\\s+"), " ")
    .trim()

/**
 * Parses text or CSV with a list of songs:
 *  - CSV with a header (Exportify, TuneMyMusic, Soundiiz…): finds the title and artist columns;
 *  - plain text: each line is "Artist - Title" or just a title.
 */
fun parseSongList(text: String): List<String> {
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.isEmpty()) return emptyList()
    val header = lines.first().lowercase()
    // Ukrainian header names are kept on purpose so Ukrainian CSV exports work too.
    val looksCsv = (header.contains(',') || header.contains(';')) &&
        (header.contains("title") || header.contains("track") || header.contains("name") ||
            header.contains("artist") || header.contains("назва") || header.contains("виконавець"))
    if (looksCsv) {
        val sep = if (header.count { it == ';' } > header.count { it == ',' }) ';' else ','
        val cols = splitCsv(lines.first(), sep).map { it.lowercase().trim() }
        fun idx(vararg names: String) = cols.indexOfFirst { c -> names.any { c == it } }
            .takeIf { it >= 0 } ?: cols.indexOfFirst { c -> names.any { c.contains(it) } }
        val titleIdx = idx("track name", "title", "song", "назва", "name", "track")
        val artistIdx = idx("artist name(s)", "artist", "artists", "виконавець")
        return lines.drop(1).mapNotNull { line ->
            val f = splitCsv(line, sep)
            val title = f.getOrNull(titleIdx).orEmpty()
            val artist = f.getOrNull(artistIdx).orEmpty().substringBefore(';')
            clean("$artist $title").takeIf { it.isNotBlank() }
        }
    }
    return lines
        .filterNot { it.startsWith("http") || it.startsWith("#") }
        .map { line ->
            clean(
                line.replace(Regex("^\\d+[.)]\\s*"), "")
                    .replace(" – ", " ").replace(" — ", " ").replace(" - ", " ")
            )
        }
        .filter { it.isNotBlank() }
}

private fun splitCsv(line: String, sep: Char): List<String> {
    val out = mutableListOf<String>()
    val cur = StringBuilder()
    var quoted = false
    var i = 0
    while (i < line.length) {
        val ch = line[i]
        when {
            ch == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> { cur.append('"'); i++ }
            ch == '"' -> quoted = !quoted
            ch == sep && !quoted -> { out += cur.toString(); cur.clear() }
            else -> cur.append(ch)
        }
        i++
    }
    out += cur.toString()
    return out
}
