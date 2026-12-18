package com.debox.app.data

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.debox.app.data.db.LibraryDao
import com.debox.app.data.db.PlaylistEntity
import com.debox.app.data.db.PlaylistTrackRef
import com.debox.app.data.db.PlaylistWithProgress
import com.debox.app.data.db.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Offline library: downloaded playlists and tracks. */
class LibraryRepository(
    private val context: Context,
    private val dao: LibraryDao,
) {
    companion object {
        /** Service "playlist" for individually downloaded tracks. */
        const val SINGLES_ID = "__singles__"
        const val SINGLES_NAME = "Single tracks"
        /** Service playlist for audio files imported from the phone. */
        const val IMPORTED_ID = "__imported__"
        const val IMPORTED_NAME = "Imported files"
    }

    val musicDir = File(context.filesDir, "music").apply { mkdirs() }
    val artDir = File(context.filesDir, "art").apply { mkdirs() }

    val playlists: Flow<List<PlaylistWithProgress>> = dao.observePlaylists()
    val downloadedTracks: Flow<List<Track>> = dao.observeDownloadedTracks().map { list -> list.map { it.toTrack() } }
    val downloadedIds: Flow<Set<String>> = dao.observeDownloadedIds().map { it.toSet() }

    fun observePlaylist(id: String) = dao.observePlaylist(id)
    fun observePlaylistTracks(id: String): Flow<List<Track>> =
        dao.observePlaylistTracks(id).map { list -> list.map { it.toTrack() } }

    /** Local file paths for a set of tracks (only files that actually exist). */
    suspend fun localFiles(ids: List<String>): Map<String, TrackEntity> =
        dao.getTracks(ids).filter { it.filePath != null && File(it.filePath).exists() }.associateBy { it.id }

    suspend fun downloadPlaylist(playlist: Playlist, tracks: List<Track>) {
        if (!playlist.source.downloadable) return
        val now = System.currentTimeMillis()
        val existing = dao.getPlaylist(playlist.id)
        dao.upsertPlaylist(
            PlaylistEntity(
                id = playlist.id,
                name = playlist.name,
                owner = playlist.owner,
                artworkUrl = playlist.artworkUrl?.takeUnless { it.startsWith("file://") } ?: existing?.artworkUrl,
                artPath = existing?.artPath,
                addedAt = existing?.addedAt ?: now,
            )
        )
        dao.insertTracksIgnore(tracks.map { it.toEntity(now) })
        dao.deleteRefs(playlist.id)
        dao.insertRefs(tracks.mapIndexed { i, t -> PlaylistTrackRef(playlist.id, t.id, i) })
        DownloadWorker.enqueue(context, playlist.id)
    }

    suspend fun downloadTrack(track: Track) {
        // Music on the phone and imported files are offline already.
        if (!track.source.downloadable) return
        val now = System.currentTimeMillis()
        if (dao.getPlaylist(SINGLES_ID) == null) {
            dao.upsertPlaylist(PlaylistEntity(SINGLES_ID, SINGLES_NAME, "DeBox", null, null, now))
        }
        dao.insertTracksIgnore(listOf(track.toEntity(now)))
        val pos = dao.maxPosition(SINGLES_ID) + 1
        dao.insertRefs(listOf(PlaylistTrackRef(SINGLES_ID, track.id, pos)))
        DownloadWorker.enqueue(context, SINGLES_ID)
    }

    /**
     * Copies the chosen audio files (MP3, M4A, FLAC, OGG, WAV…) into the DeBox library.
     * Returns how many were imported successfully.
     */
    suspend fun importFiles(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (dao.getPlaylist(IMPORTED_ID) == null) {
            dao.upsertPlaylist(PlaylistEntity(IMPORTED_ID, IMPORTED_NAME, "Your files", null, null, now))
        }
        var position = dao.maxPosition(IMPORTED_ID) + 1
        var imported = 0
        val resolver = context.contentResolver
        for (uri in uris) {
            runCatching {
                val uid = UUID.randomUUID().toString().replace("-", "").take(16)
                val displayName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "audio.mp3"
                val ext = displayName.substringAfterLast('.', "mp3").lowercase().filter { it.isLetterOrDigit() }.take(5).ifBlank { "mp3" }
                val dest = File(musicDir, "local_$uid.$ext")
                val input = resolver.openInputStream(uri) ?: throw java.io.IOException("Could not open the file")
                input.use { inp -> dest.outputStream().use { out -> inp.copyTo(out) } }

                var title = displayName.substringBeforeLast('.')
                var artist = "Unknown artist"
                var durationSec = 0
                var artPath: String? = null
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(dest.absolutePath)
                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.ifBlank { null }?.let { title = it }
                    (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))
                        ?.ifBlank { null }?.let { artist = it }
                    durationSec = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L)
                        .div(1000).toInt()
                    mmr.embeddedPicture?.let { bytes ->
                        val art = File(artDir, "local_$uid.jpg")
                        art.writeBytes(bytes)
                        artPath = art.absolutePath
                    }
                } catch (_: Exception) {
                    // Metadata is optional — the file is imported anyway.
                } finally {
                    runCatching { mmr.release() }
                }

                dao.insertTracksIgnore(
                    listOf(
                        TrackEntity(
                            id = "local:$uid", title = title, artist = artist, artworkUrl = null,
                            durationSec = durationSec, filePath = dest.absolutePath, artPath = artPath,
                            sizeBytes = dest.length(), addedAt = System.currentTimeMillis(),
                        )
                    )
                )
                dao.insertRefs(listOf(PlaylistTrackRef(IMPORTED_ID, "local:$uid", position++)))
                imported++
            }
        }
        imported
    }

    /** All music already on the phone (downloaded from the internet, copied from a computer, etc.). */
    suspend fun deviceTracks(): List<Track> = withContext(Dispatchers.IO) {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID,
        )
        val albumArt = Uri.parse("content://media/external/audio/albumart")
        val out = mutableListOf<Track>()
        context.contentResolver.query(
            collection, projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0", null,
            "${MediaStore.Audio.Media.DATE_ADDED} DESC",
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                val artistRaw = c.getString(artistCol)
                out += Track(
                    id = "device:$id",
                    title = c.getString(titleCol)?.ifBlank { null } ?: "Untitled",
                    artist = if (artistRaw.isNullOrBlank() || artistRaw == "<unknown>") "Unknown artist" else artistRaw,
                    artworkUrl = ContentUris.withAppendedId(albumArt, c.getLong(albumCol)).toString(),
                    durationSec = (c.getLong(durCol) / 1000).toInt(),
                    source = Source.DEVICE,
                    streamUri = ContentUris.withAppendedId(collection, id).toString(),
                )
            }
        }
        out
    }

    suspend fun observePlaylistOnce(id: String): Playlist? = dao.getPlaylist(id)?.toPlaylist(0)

    /** Saves an imported playlist (without downloading files). Returns its id. */
    suspend fun saveImported(name: String, tracks: List<Track>): String {
        val now = System.currentTimeMillis()
        val id = "import:" + UUID.randomUUID().toString().replace("-", "").take(12)
        dao.upsertPlaylist(
            PlaylistEntity(
                id = id, name = name.ifBlank { "Imported playlist" }, owner = "Import",
                artworkUrl = tracks.firstOrNull { it.artworkUrl != null }?.artworkUrl, artPath = null, addedAt = now,
            )
        )
        dao.insertTracksIgnore(tracks.map { it.toEntity(now) })
        dao.insertRefs(tracks.distinctBy { it.id }.mapIndexed { i, t -> PlaylistTrackRef(id, t.id, i) })
        return id
    }

    suspend fun deletePlaylist(id: String) {
        DownloadWorker.cancel(context, id)
        dao.getPlaylist(id)?.artPath?.let { File(it).delete() }
        dao.deleteRefs(id)
        dao.deletePlaylist(id)
        cleanupOrphans()
    }

    /**
     * "Remove from device": deletes the audio file. The track stays in Liked songs and in playlists
     * you made (just not offline any more); it is removed from downloaded/imported playlists.
     */
    suspend fun removeDownload(id: String) = withContext(Dispatchers.IO) {
        dao.deleteRefsExceptUser(id)
        val t = dao.getTrack(id)
        if (t != null && t.filePath != null && !id.startsWith("local:")) {
            File(t.filePath).delete()
            t.artPath?.let { File(it).delete() }
            dao.updateTrackFile(id, null, null, 0)
        }
        cleanupOrphans()
    }

    suspend fun deleteTrack(id: String) {
        dao.deleteRefsForTrack(id)
        cleanupOrphans()
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        dao.allPlaylists().forEach { DownloadWorker.cancel(context, it.id) }
        dao.clearRefs()
        dao.clearPlaylists()
        dao.clearTracks()
        musicDir.listFiles()?.forEach { it.delete() }
        artDir.listFiles()?.forEach { it.delete() }
    }

    suspend fun storageBytes(): Long = withContext(Dispatchers.IO) {
        listOf(musicDir, artDir).flatMap { dir -> dir.listFiles()?.toList().orEmpty() }.sumOf { f -> f.length() }
    }

    private suspend fun cleanupOrphans() = withContext(Dispatchers.IO) {
        val orphans = dao.orphanTracks()
        orphans.forEach { t ->
            t.filePath?.let { File(it).delete() }
            t.artPath?.let { File(it).delete() }
        }
        if (orphans.isNotEmpty()) dao.deleteTracks(orphans.map { it.id })
    }

    private fun Track.toEntity(now: Long) = TrackEntity(
        id = id,
        title = title,
        artist = artist,
        artworkUrl = artworkUrl?.takeUnless { it.startsWith("file://") },
        durationSec = durationSec,
        filePath = null,
        artPath = null,
        sizeBytes = 0,
        addedAt = now,
    )
}
