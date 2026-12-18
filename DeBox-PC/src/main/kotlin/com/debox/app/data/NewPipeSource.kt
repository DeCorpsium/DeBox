package com.debox.app.data

import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Network layer for NewPipeExtractor on top of OkHttp. */
class NewPipeDownloader(private val client: OkHttpClient) : Downloader() {
    override fun execute(request: Request): Response {
        val data = request.dataToSend()
        val method = request.httpMethod()
        val body = when {
            data != null -> data.toRequestBody()
            method == "POST" || method == "PUT" -> ByteArray(0).toRequestBody()
            else -> null
        }
        val builder = okhttp3.Request.Builder()
            .url(request.url())
            .method(method, body)
            .header("User-Agent", SoundCloudApi.UA)
        request.headers().forEach { (name, values) ->
            builder.removeHeader(name)
            values.forEach { builder.addHeader(name, it) }
        }
        client.newCall(builder.build()).execute().use { r ->
            if (r.code == 429) throw ReCaptchaException("reCaptcha Challenge requested", request.url())
            return Response(r.code, r.message, r.headers.toMultimap(), r.body?.string(), r.request.url.toString())
        }
    }
}

/**
 * YouTube Music and Bandcamp via NewPipeExtractor (the same engine as the NewPipe app).
 * Unofficial: may break temporarily when YouTube changes its site — updating the library then helps.
 *
 * Identifiers:
 *  - youtube:video:<id>, youtube:playlist:<id>
 *  - bandcamp:track:<base64 url>, bandcamp:album:<base64 url>
 */
class NewPipeSource(apiClient: OkHttpClient, private val media: OkHttpClient) {

    init {
        NewPipe.init(NewPipeDownloader(apiClient))
    }

    private val urlCache = ConcurrentHashMap<String, Pair<String, Long>>()

    companion object {
        private const val CHUNK = 4L * 1024 * 1024
        // Same encoding as android.util.Base64 URL_SAFE|NO_WRAP|NO_PADDING, so ids match the phone app
        fun b64(s: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray())
        fun unb64(s: String): String = String(Base64.getUrlDecoder().decode(s))
    }

    private val yt get() = ServiceList.YouTube
    private val bc get() = ServiceList.Bandcamp

    private fun serviceOf(id: String): StreamingService = if (id.startsWith("bandcamp:")) bc else yt

    fun pageUrl(id: String): String = when {
        id.startsWith("youtube:video:") -> "https://www.youtube.com/watch?v=" + id.removePrefix("youtube:video:")
        id.startsWith("youtube:playlist:") -> "https://www.youtube.com/playlist?list=" + id.removePrefix("youtube:playlist:")
        id.startsWith("bandcamp:") -> unb64(id.substringAfterLast(':'))
        else -> throw IllegalArgumentException("Unknown identifier: $id")
    }

    private fun bestThumb(images: List<Image>): String? = images.maxByOrNull { it.height }?.url

    private fun StreamInfoItem.toTrack(service: StreamingService): Track? {
        val id = if (service == yt) {
            runCatching { "youtube:video:" + yt.streamLHFactory.getId(url) }.getOrNull() ?: return null
        } else "bandcamp:track:" + b64(url)
        return Track(
            id = id,
            title = name,
            artist = (uploaderName ?: "").removeSuffix(" - Topic").ifBlank { service.serviceInfo.name },
            artworkUrl = bestThumb(thumbnails),
            durationSec = duration.coerceAtLeast(0).toInt(),
            source = if (service == yt) Source.YOUTUBE else Source.BANDCAMP,
            permalink = url,
        )
    }

    private fun PlaylistInfoItem.toPlaylist(service: StreamingService): Playlist? {
        val id = if (service == yt) {
            runCatching { "youtube:playlist:" + yt.playlistLHFactory.getId(url) }.getOrNull() ?: return null
        } else "bandcamp:album:" + b64(url)
        return Playlist(
            id = id,
            name = name,
            owner = (uploaderName ?: "").removeSuffix(" - Topic"),
            artworkUrl = bestThumb(thumbnails),
            trackCount = streamCount.coerceAtLeast(0).toInt(),
            source = if (service == yt) Source.YOUTUBE else Source.BANDCAMP,
            permalink = url,
        )
    }

    private suspend fun search(service: StreamingService, query: String, filter: String?): List<InfoItem> =
        withContext(Dispatchers.IO) {
            val handler = if (filter != null) {
                service.searchQHFactory.fromQuery(query, listOf(filter), "")
            } else {
                service.searchQHFactory.fromQuery(query)
            }
            SearchInfo.getInfo(service, handler).relatedItems
        }

    // ---------- Search ----------

    suspend fun youTubeTracks(query: String): List<Track> =
        search(yt, query, YoutubeSearchQueryHandlerFactory.MUSIC_SONGS)
            .filterIsInstance<StreamInfoItem>().mapNotNull { it.toTrack(yt) }

    /** Tracks YouTube suggests next to this one (related / "up next"). Used for recommendations. */
    suspend fun related(id: String): List<Track> = withContext(Dispatchers.IO) {
        if (!id.startsWith("youtube:video:")) return@withContext emptyList()
        StreamInfo.getInfo(yt, pageUrl(id)).relatedItems
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull { it.toTrack(yt) }
            .filter { it.durationSec == 0 || it.durationSec in 60..900 }
    }

    suspend fun youTubePlaylists(query: String): List<Playlist> = coroutineScope {
        val albums = async { runCatching { search(yt, query, YoutubeSearchQueryHandlerFactory.MUSIC_ALBUMS) }.getOrDefault(emptyList()) }
        val lists = async { runCatching { search(yt, query, YoutubeSearchQueryHandlerFactory.MUSIC_PLAYLISTS) }.getOrDefault(emptyList()) }
        (albums.await() + lists.await()).filterIsInstance<PlaylistInfoItem>().mapNotNull { it.toPlaylist(yt) }
    }

    suspend fun bandcampTracks(query: String): List<Track> =
        search(bc, query, null).filterIsInstance<StreamInfoItem>().mapNotNull { it.toTrack(bc) }

    suspend fun bandcampAlbums(query: String): List<Playlist> =
        search(bc, query, null).filterIsInstance<PlaylistInfoItem>().mapNotNull { it.toPlaylist(bc) }

    // ---------- Playlists ----------

    suspend fun playlist(id: String): Playlist = withContext(Dispatchers.IO) {
        val info = PlaylistInfo.getInfo(serviceOf(id), pageUrl(id))
        Playlist(
            id = id,
            name = info.name,
            owner = (info.uploaderName ?: "").removeSuffix(" - Topic"),
            artworkUrl = bestThumb(info.thumbnails),
            trackCount = info.streamCount.coerceAtLeast(0).toInt(),
            source = sourceOfId(id),
            permalink = info.url,
        )
    }

    suspend fun playlistTracks(id: String): List<Track> = withContext(Dispatchers.IO) {
        val service = serviceOf(id)
        val url = pageUrl(id)
        val info = PlaylistInfo.getInfo(service, url)
        val items = info.relatedItems.toMutableList()
        var page: Page? = info.nextPage
        var pages = 0
        while (page != null && Page.isValid(page) && items.size < 1000 && pages < 40) {
            val more = PlaylistInfo.getMoreItems(service, url, page)
            items += more.items
            page = more.nextPage
            pages++
        }
        items.mapNotNull { it.toTrack(service) }
    }

    /** YouTube (Music) playlist/album link → (name, tracks). */
    suspend fun youTubePlaylistFromUrl(link: String): Pair<String, List<Track>> {
        val listId = withContext(Dispatchers.IO) { yt.playlistLHFactory.getId(link) }
        val id = "youtube:playlist:$listId"
        val name = runCatching { playlist(id).name }.getOrDefault("YouTube Music")
        return name to playlistTracks(id)
    }

    // ---------- Streams ----------

    private suspend fun audioStreams(id: String): List<AudioStream> = withContext(Dispatchers.IO) {
        StreamInfo.getInfo(serviceOf(id), pageUrl(id)).audioStreams
            .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
    }

    /** Best audio stream: M4A first (seeks best), then the rest by bitrate. */
    private fun pick(streams: List<AudioStream>): AudioStream? = streams.maxByOrNull { s ->
        val formatBonus = when (s.format?.suffix) {
            "m4a" -> 100_000
            "mp3" -> 50_000
            else -> 0
        }
        formatBonus + s.averageBitrate.coerceAtLeast(s.bitrate)
    }

    suspend fun streamUrl(id: String): String {
        urlCache[id]?.let { (u, at) -> if (System.currentTimeMillis() - at < 20 * 60_000) return u }
        val s = pick(audioStreams(id)) ?: throw IOException("No audio stream available")
        urlCache[id] = s.content to System.currentTimeMillis()
        return s.content
    }

    /** Saves the track to [dir]/[baseName].<m4a|webm|mp3>, downloading in chunks (so YouTube doesn't throttle). */
    suspend fun download(id: String, dir: File, baseName: String): File = withContext(Dispatchers.IO) {
        val s = pick(audioStreams(id)) ?: throw IOException("No audio stream available")
        val ext = s.format?.suffix ?: "m4a"
        val dest = File(dir, "$baseName.$ext")
        val tmp = File(dir, dest.name + ".part")
        tmp.outputStream().use { out ->
            var start = 0L
            while (true) {
                val req = okhttp3.Request.Builder()
                    .url(s.content)
                    .header("Range", "bytes=$start-${start + CHUNK - 1}")
                    .build()
                val (code, total, read) = media.newCall(req).execute().use { r ->
                    if (r.code != 200 && r.code != 206) throw IOException("HTTP ${r.code}")
                    val n = r.body?.byteStream()?.copyTo(out) ?: 0L
                    val all = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: -1L
                    Triple(r.code, all, n)
                }
                start += read
                if (code == 200 || total < 0 || start >= total || read == 0L) break
            }
        }
        dest.delete()
        if (!tmp.renameTo(dest)) { tmp.copyTo(dest, true); tmp.delete() }
        dest
    }
}
