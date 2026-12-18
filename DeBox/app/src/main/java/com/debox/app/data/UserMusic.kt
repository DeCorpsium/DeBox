package com.debox.app.data

import android.content.Context
import com.debox.app.data.db.LibraryDao
import com.debox.app.data.db.PlaylistEntity
import com.debox.app.data.db.PlaylistTrackRef
import com.debox.app.data.db.PlaylistWithProgress
import com.debox.app.data.db.TrackEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** One listened track in the history. */
@Serializable
data class HistoryEntry(
    val id: String,
    val title: String,
    val artist: String,
    val art: String? = null,
    val dur: Int = 0,
    val source: String = "",
    val link: String? = null,
    val plays: Int = 1,
    val last: Long = 0,
) {
    fun toTrack() = Track(
        id = id, title = title, artist = artist, artworkUrl = art, durationSec = dur,
        source = runCatching { Source.valueOf(source) }.getOrNull() ?: sourceOfId(id),
        permalink = link,
    )
}

/**
 * Your own music: Liked songs, playlists you create and listening history.
 *
 * Liked songs and your playlists are stored like the other playlists (Room), so they show up in the
 * Library, can be downloaded for offline and are synced to the cloud with your account.
 * History is kept on this device only and is used for recommendations.
 */
class UserMusic(
    context: Context,
    private val dao: LibraryDao,
    private val scope: CoroutineScope,
) {
    companion object {
        const val LIKED_ID = "__liked__"
        const val LIKED_NAME = "Liked songs"
        const val USER_PREFIX = "user:"
        const val OWNER = "You"
        private const val MAX_HISTORY = 400

        fun isOwn(id: String) = id == LIKED_ID || id.startsWith(USER_PREFIX)
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()

    // ---------- Likes ----------

    val likedIds: StateFlow<Set<String>> = dao.observePlaylistTrackIds(LIKED_ID)
        .map { it.toSet() }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    fun isLiked(id: String) = id in likedIds.value

    /** Likes or unlikes the track. Returns true if it's liked now. */
    suspend fun toggleLike(track: Track): Boolean = mutex.withLock {
        if (dao.refCount(LIKED_ID, track.id) > 0) {
            dao.deleteRef(LIKED_ID, track.id)
            touch(LIKED_ID)
            false
        } else {
            ensureLiked()
            // Newest likes first: shift positions by putting the new one before the rest
            dao.insertTracksIgnore(listOf(track.toEntity()))
            val existing = dao.getPlaylistTracks(LIKED_ID).map { it.id }
            dao.deleteRefs(LIKED_ID)
            dao.insertRefs((listOf(track.id) + existing).distinct().mapIndexed { i, id -> PlaylistTrackRef(LIKED_ID, id, i) })
            touch(LIKED_ID, artwork = track.artworkUrl)
            true
        }
    }

    private suspend fun ensureLiked() {
        if (dao.getPlaylist(LIKED_ID) == null) {
            dao.upsertPlaylist(PlaylistEntity(LIKED_ID, LIKED_NAME, OWNER, null, null, System.currentTimeMillis()))
        }
    }

    // ---------- Your playlists ----------

    /** Playlists you made (without Liked songs), newest change first. */
    fun ownPlaylists(all: Flow<List<PlaylistWithProgress>>): Flow<List<PlaylistWithProgress>> =
        all.map { list -> list.filter { it.playlist.id.startsWith(USER_PREFIX) } }

    suspend fun createPlaylist(name: String, first: Track? = null): String = mutex.withLock {
        val id = USER_PREFIX + UUID.randomUUID().toString().replace("-", "").take(12)
        dao.upsertPlaylist(
            PlaylistEntity(
                id = id, name = name.trim().ifBlank { "My playlist" }, owner = OWNER,
                artworkUrl = first?.artworkUrl?.takeUnless { it.startsWith("file://") },
                artPath = null, addedAt = System.currentTimeMillis(),
            )
        )
        if (first != null) {
            dao.insertTracksIgnore(listOf(first.toEntity()))
            dao.insertRefs(listOf(PlaylistTrackRef(id, first.id, 0)))
        }
        id
    }

    /** Adds the track to the end of the playlist. Returns false if it was already there. */
    suspend fun addToPlaylist(playlistId: String, track: Track): Boolean = mutex.withLock {
        if (dao.refCount(playlistId, track.id) > 0) return@withLock false
        dao.insertTracksIgnore(listOf(track.toEntity()))
        dao.insertRefs(listOf(PlaylistTrackRef(playlistId, track.id, dao.maxPosition(playlistId) + 1)))
        touch(playlistId, artwork = track.artworkUrl)
        true
    }

    suspend fun removeFromPlaylist(playlistId: String, trackId: String) = mutex.withLock {
        dao.deleteRef(playlistId, trackId)
        touch(playlistId)
    }

    suspend fun rename(playlistId: String, name: String) = mutex.withLock {
        val p = dao.getPlaylist(playlistId) ?: return@withLock
        dao.upsertPlaylist(p.copy(name = name.trim().ifBlank { p.name }, addedAt = System.currentTimeMillis()))
    }

    /** Marks the playlist as changed (cloud sync uses this time) and fills in a cover if missing. */
    private suspend fun touch(id: String, artwork: String? = null) {
        val p = dao.getPlaylist(id) ?: return
        val art = p.artworkUrl ?: artwork?.takeUnless { it.startsWith("file://") }
        dao.upsertPlaylist(p.copy(artworkUrl = art, addedAt = System.currentTimeMillis()))
    }

    private fun Track.toEntity() = TrackEntity(
        id = id, title = title, artist = artist,
        artworkUrl = artworkUrl?.takeUnless { it.startsWith("file://") },
        durationSec = durationSec, filePath = null, artPath = null, sizeBytes = 0,
        addedAt = System.currentTimeMillis(),
    )

    // ---------- History ----------

    private val historyFile = File(context.filesDir, "history.json")
    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())

    /** Most recent first. */
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            _history.value = runCatching {
                json.decodeFromString<List<HistoryEntry>>(historyFile.readText())
            }.getOrDefault(emptyList())
        }
    }

    /** Called by the player when a track starts. */
    fun recordPlay(track: Track) {
        if (track.id.isBlank() || track.title.isBlank()) return
        scope.launch(Dispatchers.IO) {
            mutex.withLock {
                val now = System.currentTimeMillis()
                val old = _history.value
                val prev = old.firstOrNull { it.id == track.id }
                val entry = HistoryEntry(
                    id = track.id, title = track.title, artist = track.artist,
                    art = track.artworkUrl?.takeUnless { it.startsWith("file://") } ?: prev?.art,
                    dur = track.durationSec, source = track.source.name,
                    link = track.permalink ?: prev?.link,
                    plays = (prev?.plays ?: 0) + 1, last = now,
                )
                val updated = (listOf(entry) + old.filter { it.id != track.id }).take(MAX_HISTORY)
                _history.value = updated
                runCatching { historyFile.writeText(json.encodeToString(updated)) }
            }
        }
    }

    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        _history.value = emptyList()
        historyFile.delete()
    }
}
