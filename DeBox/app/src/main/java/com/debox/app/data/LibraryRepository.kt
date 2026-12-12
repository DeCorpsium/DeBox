package com.debox.app.data

import android.content.Context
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

/** Офлайн-бібліотека: завантажені плейлисти і треки. */
class LibraryRepository(
    private val context: Context,
    private val dao: LibraryDao,
) {
    companion object {
        /** Службовий "плейлист" для окремо завантажених треків. */
        const val SINGLES_ID = "__singles__"
        const val SINGLES_NAME = "Окремі треки"
    }

    val musicDir = File(context.filesDir, "music").apply { mkdirs() }
    val artDir = File(context.filesDir, "art").apply { mkdirs() }

    val playlists: Flow<List<PlaylistWithProgress>> = dao.observePlaylists()
    val downloadedTracks: Flow<List<Track>> = dao.observeDownloadedTracks().map { list -> list.map { it.toTrack() } }
    val downloadedIds: Flow<Set<String>> = dao.observeDownloadedIds().map { it.toSet() }

    fun observePlaylist(id: String) = dao.observePlaylist(id)
    fun observePlaylistTracks(id: String): Flow<List<Track>> =
        dao.observePlaylistTracks(id).map { list -> list.map { it.toTrack() } }

    /** Шляхи до локальних файлів для набору треків (лише ті, що реально існують). */
    suspend fun localFiles(ids: List<String>): Map<String, TrackEntity> =
        dao.getTracks(ids).filter { it.filePath != null && File(it.filePath).exists() }.associateBy { it.id }

    suspend fun downloadPlaylist(playlist: Playlist, tracks: List<Track>) {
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
        val now = System.currentTimeMillis()
        if (dao.getPlaylist(SINGLES_ID) == null) {
            dao.upsertPlaylist(PlaylistEntity(SINGLES_ID, SINGLES_NAME, "DeBox", null, null, now))
        }
        dao.insertTracksIgnore(listOf(track.toEntity(now)))
        val pos = dao.maxPosition(SINGLES_ID) + 1
        dao.insertRefs(listOf(PlaylistTrackRef(SINGLES_ID, track.id, pos)))
        DownloadWorker.enqueue(context, SINGLES_ID)
    }

    suspend fun deletePlaylist(id: String) {
        DownloadWorker.cancel(context, id)
        dao.getPlaylist(id)?.artPath?.let { File(it).delete() }
        dao.deleteRefs(id)
        dao.deletePlaylist(id)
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
