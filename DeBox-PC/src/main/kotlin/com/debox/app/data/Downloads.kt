package com.debox.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * Background downloads for offline listening. Works through playlists one by one,
 * skipping tracks that are already on disk, so re-running just fetches what's missing.
 */
class Downloads(
    private val scope: CoroutineScope,
    private val library: Library,
    private val http: OkHttpClient,
    private val audius: AudiusApi,
    private val soundCloud: SoundCloudApi,
    private val newPipe: NewPipeSource,
    private val messages: (String) -> Unit,
) {
    private val queue = Channel<String>(Channel.UNLIMITED)
    private val _active = MutableStateFlow<String?>(null)
    /** Name of the playlist being downloaded right now, or null. */
    val active: StateFlow<String?> = _active.asStateFlow()

    init {
        scope.launch {
            for (playlistId in queue) runPlaylist(playlistId)
        }
        // Resume anything unfinished from the last session
        scope.launch {
            val d = library.snapshot.value
            d.playlists.filter { p ->
                val ts = p.trackIds.mapNotNull { d.tracks[it] }
                p.id != Library.IMPORTED_ID && !UserMusic.isOwn(p.id) &&
                    (p.id == Library.SINGLES_ID || ts.any { it.filePath != null }) &&
                    ts.any { it.filePath == null && sourceOfId(it.id).downloadable }
            }.forEach { enqueue(it.id) }
        }
    }

    fun enqueue(playlistId: String) {
        queue.trySend(playlistId)
    }

    suspend fun downloadPlaylist(playlist: Playlist, tracks: List<Track>) {
        if (!playlist.source.downloadable && !playlist.id.startsWith("import:")) return
        library.putPlaylist(playlist.id, playlist.name, playlist.owner, playlist.artworkUrl, tracks)
        enqueue(playlist.id)
    }

    suspend fun downloadTrack(track: Track) {
        if (!track.source.downloadable) return
        library.addToPlaylist(Library.SINGLES_ID, Library.SINGLES_NAME, "DeBox", track)
        enqueue(Library.SINGLES_ID)
    }

    private fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(120)

    private suspend fun runPlaylist(playlistId: String) {
        val pl = library.playlist(playlistId) ?: return
        _active.value = pl.name
        var failed = 0
        for (t in library.playlistEntries(playlistId)) {
            if (t.filePath != null && File(t.filePath).exists()) continue
            val source = sourceOfId(t.id)
            if (!source.downloadable) continue
            try {
                val dir = AppPaths.music
                val audio = when (source) {
                    Source.SOUNDCLOUD -> soundCloud.download(t.id, dir, safe(t.id))
                    Source.YOUTUBE, Source.BANDCAMP -> newPipe.download(t.id, dir, safe(t.id))
                    else -> File(dir, "${safe(t.id)}.mp3").also { download(audius.streamUrl(t.id), it) }
                }
                val art = t.artworkUrl?.let { url ->
                    runCatching { File(AppPaths.art, "${safe(t.id)}.jpg").also { download(url, it) }.absolutePath }.getOrNull()
                }
                library.setTrackFile(t.id, audio.absolutePath, art, audio.length())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
            }
        }
        _active.value = null
        if (failed > 0) messages("${pl.name}: $failed tracks could not be downloaded")
    }

    private suspend fun download(url: String, dest: File) = withContext(Dispatchers.IO) {
        val tmp = File(dest.parentFile, dest.name + ".part")
        http.newCall(Request.Builder().url(url).header("User-Agent", SoundCloudApi.UA).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            tmp.outputStream().use { out -> resp.body!!.byteStream().copyTo(out) }
        }
        dest.delete()
        if (!tmp.renameTo(dest)) { tmp.copyTo(dest, true); tmp.delete() }
    }
}
