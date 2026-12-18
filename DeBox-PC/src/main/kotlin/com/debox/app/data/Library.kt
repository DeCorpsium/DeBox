package com.debox.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import java.util.UUID
import java.util.logging.Level
import java.util.logging.Logger

@Serializable
data class TrackEntry(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String? = null,
    val durationSec: Int = 0,
    val filePath: String? = null,
    val artPath: String? = null,
    val sizeBytes: Long = 0,
    val addedAt: Long = 0,
) {
    fun toTrack() = Track(
        id = id,
        title = title,
        artist = artist,
        artworkUrl = artPath?.takeIf { File(it).exists() }?.let { File(it).toURI().toString() } ?: artworkUrl,
        durationSec = durationSec,
    )
}

@Serializable
data class PlaylistEntry(
    val id: String,
    val name: String,
    val owner: String = "",
    val artworkUrl: String? = null,
    val addedAt: Long = 0,
    val trackIds: List<String> = emptyList(),
) {
    fun toPlaylist(count: Int) = Playlist(id = id, name = name, owner = owner, artworkUrl = artworkUrl, trackCount = count)
}

@Serializable
data class LibraryData(
    val playlists: List<PlaylistEntry> = emptyList(),
    val tracks: Map<String, TrackEntry> = emptyMap(),
)

data class PlaylistProgress(val playlist: PlaylistEntry, val downloaded: Int, val total: Int) {
    val isComplete get() = total > 0 && downloaded >= total
}

/** Offline library on this PC: playlists, downloaded tracks, imported files. Stored as JSON. */
class Library(private val scope: CoroutineScope) {

    companion object {
        const val SINGLES_ID = "__singles__"
        const val SINGLES_NAME = "Single tracks"
        const val IMPORTED_ID = "__imported__"
        const val IMPORTED_NAME = "Imported files"
        val AUDIO_EXT = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "wma", "webm")

        init {
            // jaudiotagger is very chatty
            Logger.getLogger("org.jaudiotagger").level = Level.OFF
        }
    }

    private val file = File(AppPaths.base, "library.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()

    private val data = MutableStateFlow(
        runCatching { json.decodeFromString<LibraryData>(file.readText()) }.getOrDefault(LibraryData())
    )
    val snapshot: StateFlow<LibraryData> = data

    val playlists: StateFlow<List<PlaylistProgress>> = data.map { d ->
        d.playlists.sortedByDescending { it.addedAt }.map { p ->
            val ts = p.trackIds.mapNotNull { d.tracks[it] }
            PlaylistProgress(p, ts.count { it.filePath != null && File(it.filePath).exists() }, ts.size)
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val downloadedTracks: StateFlow<List<Track>> = data.map { d ->
        d.tracks.values.filter { it.filePath != null }.sortedByDescending { it.addedAt }.map { it.toTrack() }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val downloadedIds: StateFlow<Set<String>> = data.map { d ->
        d.tracks.values.filter { it.filePath != null }.map { it.id }.toSet()
    }.stateIn(scope, SharingStarted.Eagerly, emptySet())

    private suspend fun edit(block: (LibraryData) -> LibraryData) = mutex.withLock {
        data.update(block)
        val text = json.encodeToString(LibraryData.serializer(), data.value)
        withContext(Dispatchers.IO) {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) { file.writeText(text); tmp.delete() }
        }
    }

    fun playlist(id: String): PlaylistEntry? = data.value.playlists.firstOrNull { it.id == id }

    fun playlistTracks(id: String): List<Track> {
        val d = data.value
        return playlist(id)?.trackIds?.mapNotNull { d.tracks[it]?.toTrack() }.orEmpty()
    }

    fun playlistEntries(id: String): List<TrackEntry> {
        val d = data.value
        return playlist(id)?.trackIds?.mapNotNull { d.tracks[it] }.orEmpty()
    }

    fun track(id: String): TrackEntry? = data.value.tracks[id]

    /** Local file for a track, if it exists. */
    fun localFile(id: String): File? = track(id)?.filePath?.let { File(it) }?.takeIf { it.exists() }

    private fun Track.toEntry(now: Long, old: TrackEntry?) = TrackEntry(
        id = id, title = title, artist = artist,
        artworkUrl = artworkUrl?.takeUnless { it.startsWith("file:") } ?: old?.artworkUrl,
        durationSec = durationSec,
        filePath = old?.filePath, artPath = old?.artPath, sizeBytes = old?.sizeBytes ?: 0,
        addedAt = old?.addedAt ?: now,
    )

    /** Adds/replaces a playlist with these tracks (files are downloaded separately). */
    suspend fun putPlaylist(id: String, name: String, owner: String, artworkUrl: String?, tracks: List<Track>, addedAt: Long? = null) {
        val now = System.currentTimeMillis()
        edit { d ->
            val newTracks = d.tracks.toMutableMap()
            tracks.forEach { t -> newTracks[t.id] = t.toEntry(now, d.tracks[t.id]) }
            val old = d.playlists.firstOrNull { it.id == id }
            val entry = PlaylistEntry(
                id = id, name = name, owner = owner,
                artworkUrl = artworkUrl?.takeUnless { it.startsWith("file:") } ?: old?.artworkUrl,
                addedAt = addedAt ?: old?.addedAt ?: now,
                trackIds = tracks.map { it.id }.distinct(),
            )
            d.copy(playlists = d.playlists.filter { it.id != id } + entry, tracks = newTracks)
        }
    }

    suspend fun addToPlaylist(id: String, name: String, owner: String, track: Track) {
        val now = System.currentTimeMillis()
        edit { d ->
            val newTracks = d.tracks + (track.id to track.toEntry(now, d.tracks[track.id]))
            val old = d.playlists.firstOrNull { it.id == id } ?: PlaylistEntry(id, name, owner, null, now)
            val entry = old.copy(trackIds = (old.trackIds + track.id).distinct())
            d.copy(playlists = d.playlists.filter { it.id != id } + entry, tracks = newTracks)
        }
    }

    /**
     * Changes one playlist in place (your own playlists, Liked songs).
     * [transform] gets the current entry (or null) and returns the new one (or null to leave it).
     */
    suspend fun editPlaylist(id: String, newTracks: List<Track> = emptyList(), transform: (PlaylistEntry?) -> PlaylistEntry?) {
        val now = System.currentTimeMillis()
        edit { d ->
            val updated = transform(d.playlists.firstOrNull { it.id == id }) ?: return@edit d
            val tracks = d.tracks.toMutableMap()
            newTracks.forEach { t -> tracks[t.id] = t.toEntry(now, d.tracks[t.id]) }
            d.copy(playlists = d.playlists.filter { it.id != id } + updated, tracks = tracks)
        }
        cleanupOrphans()
    }

    /**
     * "Remove from this PC": deletes the audio file. The track stays in Liked songs and your own
     * playlists (playing online); it's removed from downloaded/imported playlists.
     */
    suspend fun removeDownload(id: String) {
        val file = track(id)?.filePath
        edit { d ->
            val playlists = d.playlists.map { p -> if (UserMusic.isOwn(p.id)) p else p.copy(trackIds = p.trackIds - id) }
            val t = d.tracks[id]
            val tracks = if (t != null && !id.startsWith("local:")) d.tracks + (id to t.copy(filePath = null, sizeBytes = 0)) else d.tracks
            d.copy(playlists = playlists, tracks = tracks)
        }
        if (file != null && !id.startsWith("local:")) withContext(Dispatchers.IO) { File(file).delete() }
        cleanupOrphans()
    }

    suspend fun setTrackFile(id: String, path: String?, artPath: String?, size: Long) = edit { d ->
        val t = d.tracks[id] ?: return@edit d
        d.copy(tracks = d.tracks + (id to t.copy(filePath = path, artPath = artPath ?: t.artPath, sizeBytes = size)))
    }

    suspend fun deletePlaylist(id: String) {
        edit { d -> d.copy(playlists = d.playlists.filter { it.id != id }) }
        cleanupOrphans()
    }

    suspend fun deleteTrack(id: String) {
        edit { d -> d.copy(playlists = d.playlists.map { p -> p.copy(trackIds = p.trackIds - id) }) }
        cleanupOrphans()
    }

    suspend fun clearAll() {
        val files = data.value.tracks.values.flatMap { listOfNotNull(it.filePath, it.artPath) }
        edit { LibraryData() }
        withContext(Dispatchers.IO) { files.forEach { File(it).delete() } }
    }

    private suspend fun cleanupOrphans() {
        var removed: List<TrackEntry> = emptyList()
        edit { d ->
            val used = d.playlists.flatMap { it.trackIds }.toSet()
            removed = d.tracks.values.filter { it.id !in used }
            d.copy(tracks = d.tracks.filterKeys { it in used })
        }
        withContext(Dispatchers.IO) {
            removed.forEach { t ->
                t.filePath?.let { File(it).delete() }
                t.artPath?.let { File(it).delete() }
            }
        }
    }

    suspend fun storageBytes(): Long = withContext(Dispatchers.IO) {
        data.value.tracks.values.sumOf { t -> t.filePath?.let { File(it).length() } ?: 0L } +
            (AppPaths.art.listFiles()?.sumOf { it.length() } ?: 0L)
    }

    /** Saves an imported playlist (without downloading files). Returns its id. */
    suspend fun saveImported(name: String, tracks: List<Track>): String {
        val id = "import:" + UUID.randomUUID().toString().replace("-", "").take(12)
        putPlaylist(id, name.ifBlank { "Imported playlist" }, "Import", tracks.firstOrNull { it.artworkUrl != null }?.artworkUrl, tracks)
        return id
    }

    // ---------- Local audio files ----------

    private data class Meta(val title: String, val artist: String, val durationSec: Int, val art: ByteArray?)

    private fun readMeta(f: File, withArt: Boolean): Meta {
        var title = f.nameWithoutExtension
        var artist = "Unknown artist"
        var dur = 0
        var art: ByteArray? = null
        runCatching {
            val af = AudioFileIO.read(f)
            dur = af.audioHeader?.trackLength ?: 0
            val tag = af.tag
            if (tag != null) {
                tag.getFirst(FieldKey.TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
                (tag.getFirst(FieldKey.ARTIST)?.takeIf { it.isNotBlank() } ?: tag.getFirst(FieldKey.ALBUM_ARTIST)?.takeIf { it.isNotBlank() })
                    ?.let { artist = it }
                if (withArt) art = tag.firstArtwork?.binaryData
            }
        }
        return Meta(title, artist, dur, art)
    }

    /** Copies chosen audio files into the DeBox library. Returns how many were imported. */
    suspend fun importFiles(files: List<File>): Int = withContext(Dispatchers.IO) {
        var imported = 0
        val now = System.currentTimeMillis()
        for (src in files) {
            runCatching {
                val uid = UUID.randomUUID().toString().replace("-", "").take(16)
                val ext = src.extension.lowercase().ifBlank { "mp3" }
                val dest = File(AppPaths.music, "local_$uid.$ext")
                src.copyTo(dest, overwrite = true)
                val meta = readMeta(dest, withArt = true)
                val artPath = meta.art?.let { bytes -> File(AppPaths.art, "local_$uid.jpg").also { it.writeBytes(bytes) }.absolutePath }
                val id = "local:$uid"
                edit { d ->
                    val entry = TrackEntry(id, meta.title, meta.artist, null, meta.durationSec, dest.absolutePath, artPath, dest.length(), now)
                    val pl = d.playlists.firstOrNull { it.id == IMPORTED_ID } ?: PlaylistEntry(IMPORTED_ID, IMPORTED_NAME, "Your files", null, now)
                    d.copy(
                        playlists = d.playlists.filter { it.id != IMPORTED_ID } + pl.copy(trackIds = pl.trackIds + id),
                        tracks = d.tracks + (id to entry),
                    )
                }
                imported++
            }
        }
        imported
    }

    /** Music already on this PC (Music folder, Downloads). Not copied — played from where it is. */
    suspend fun pcTracks(limit: Int = 3000): List<Track> = withContext(Dispatchers.IO) {
        val home = System.getProperty("user.home")
        val roots = listOf(File(home, "Music"), File(home, "Downloads"))
        val files = roots.filter { it.isDirectory }.flatMap { root ->
            root.walkTopDown().maxDepth(6)
                .filter { it.isFile && it.extension.lowercase() in AUDIO_EXT && !it.absolutePath.startsWith(AppPaths.music.absolutePath) }
                .take(limit)
                .toList()
        }.distinct().sortedByDescending { it.lastModified() }.take(limit)
        files.map { f ->
            val meta = readMeta(f, withArt = false)
            Track(
                id = "device:" + f.absolutePath,
                title = meta.title,
                artist = meta.artist,
                artworkUrl = null,
                durationSec = meta.durationSec,
                source = Source.DEVICE,
                streamUri = f.absolutePath,
            )
        }
    }
}
