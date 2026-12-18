package com.debox.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** One listened track in the history (same format as the phone app). */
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
 * Liked songs and your playlists live in the library (so they can be downloaded and are synced
 * with your account); history stays on this PC and feeds the recommendations.
 */
class UserMusic(private val library: Library, private val scope: CoroutineScope) {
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

    val likedIds: StateFlow<Set<String>> = library.snapshot
        .map { d -> d.playlists.firstOrNull { it.id == LIKED_ID }?.trackIds?.toSet().orEmpty() }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    /** Likes or unlikes the track. Returns true if it's liked now. */
    suspend fun toggleLike(track: Track): Boolean = mutex.withLock {
        val now = System.currentTimeMillis()
        val wasLiked = track.id in likedIds.value
        library.editPlaylist(LIKED_ID, if (wasLiked) emptyList() else listOf(track)) { old ->
            val p = old ?: PlaylistEntry(LIKED_ID, LIKED_NAME, OWNER, null, now)
            if (wasLiked) p.copy(trackIds = p.trackIds - track.id, addedAt = now)
            else p.copy(
                trackIds = (listOf(track.id) + p.trackIds).distinct(), addedAt = now,
                artworkUrl = p.artworkUrl ?: track.artworkUrl?.takeUnless { it.startsWith("file:") },
            )
        }
        !wasLiked
    }

    // ---------- Your playlists ----------

    suspend fun createPlaylist(name: String, first: Track? = null): String = mutex.withLock {
        val id = USER_PREFIX + UUID.randomUUID().toString().replace("-", "").take(12)
        library.editPlaylist(id, listOfNotNull(first)) {
            PlaylistEntry(
                id = id, name = name.trim().ifBlank { "My playlist" }, owner = OWNER,
                artworkUrl = first?.artworkUrl?.takeUnless { it.startsWith("file:") },
                addedAt = System.currentTimeMillis(),
                trackIds = listOfNotNull(first?.id),
            )
        }
        id
    }

    /** Adds the track to the end. Returns false if it was already there. */
    suspend fun addToPlaylist(playlistId: String, track: Track): Boolean = mutex.withLock {
        val p = library.playlist(playlistId) ?: return@withLock false
        if (track.id in p.trackIds) return@withLock false
        library.editPlaylist(playlistId, listOf(track)) { old ->
            old?.copy(
                trackIds = old.trackIds + track.id, addedAt = System.currentTimeMillis(),
                artworkUrl = old.artworkUrl ?: track.artworkUrl?.takeUnless { it.startsWith("file:") },
            )
        }
        true
    }

    suspend fun removeFromPlaylist(playlistId: String, trackId: String) = mutex.withLock {
        library.editPlaylist(playlistId) { old -> old?.copy(trackIds = old.trackIds - trackId, addedAt = System.currentTimeMillis()) }
    }

    suspend fun rename(playlistId: String, name: String) = mutex.withLock {
        library.editPlaylist(playlistId) { old -> old?.copy(name = name.trim().ifBlank { old.name }, addedAt = System.currentTimeMillis()) }
    }

    /** Liked songs and the songs of your playlists (for recommendations). */
    fun ownTracks(): Pair<List<Track>, List<Track>> {
        val liked = library.playlistTracks(LIKED_ID)
        val own = library.snapshot.value.playlists.filter { it.id.startsWith(USER_PREFIX) }.flatMap { library.playlistTracks(it.id) }
        return liked to own
    }

    // ---------- History ----------

    private val historyFile = File(AppPaths.base, "history.json")
    private val serializer = ListSerializer(HistoryEntry.serializer())
    private val _history = MutableStateFlow(
        runCatching { json.decodeFromString(serializer, historyFile.readText()) }.getOrDefault(emptyList())
    )

    /** Most recent first. */
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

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
                    art = track.artworkUrl?.takeUnless { it.startsWith("file:") } ?: prev?.art,
                    dur = track.durationSec, source = track.source.name,
                    link = track.permalink ?: prev?.link,
                    plays = (prev?.plays ?: 0) + 1, last = now,
                )
                val updated = (listOf(entry) + old.filter { it.id != track.id }).take(MAX_HISTORY)
                _history.value = updated
                runCatching { historyFile.writeText(json.encodeToString(serializer, updated)) }
            }
        }
    }

    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        _history.value = emptyList()
        historyFile.delete()
    }
}
