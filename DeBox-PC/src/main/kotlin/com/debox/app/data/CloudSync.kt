package com.debox.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.Base64

/**
 * Cloud sync through Firestore (REST), in exactly the same format as the phone app:
 *  - users/{uid}                    → settings (music source, Audius key)
 *  - users/{uid}/playlists/{docId}  → playlists with their track lists
 * Audio files are not uploaded: tracks are downloaded again on each device.
 */
@OptIn(FlowPreview::class)
class CloudSync(
    private val scope: CoroutineScope,
    private val library: Library,
    private val downloads: Downloads,
    private val settings: SettingsRepository,
    private val auth: AuthService,
    http: OkHttpClient,
) {
    private val store = FirestoreRest(http, SettingsRepository.FIREBASE_PROJECT_ID) { auth.token() }
    private var job: Job? = null
    private val known = mutableMapOf<String, Int>()

    private val _status = MutableStateFlow("Not signed in")
    val status: StateFlow<String> = _status.asStateFlow()

    fun start() {
        scope.launch {
            settings.account.map { it?.uid }.distinctUntilChanged().collect { uid ->
                job?.cancel()
                known.clear()
                if (uid == null) {
                    _status.value = "Not signed in"
                } else {
                    val email = settings.account.value?.email.orEmpty()
                    job = scope.launch { run(uid, email) }
                }
            }
        }
    }

    fun syncNow() {
        val acc = settings.account.value ?: return
        job?.cancel()
        known.clear()
        job = scope.launch { run(acc.uid, acc.email) }
    }

    private suspend fun run(uid: String, email: String) {
        val userPath = "users/$uid"
        _status.value = "Syncing…"
        try {
            pullSettings(userPath)
            pullPlaylists(userPath)
            pushPlaylists(userPath)
            _status.value = "Synced with $email"
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _status.value = "Sync paused: ${e.message ?: "no connection"}. Use “Sync now” later."
        }
        coroutineScope {
            launch {
                library.snapshot.drop(1).debounce(3000).collect {
                    try {
                        pushPlaylists(userPath)
                        _status.value = "Synced with $email"
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _status.value = "Not synced yet: ${e.message ?: "no connection"}"
                    }
                }
            }
            launch {
                combine(settings.source, settings.config) { s, c -> s to c }
                    .drop(1).debounce(2000)
                    .collect { runCatching { pushSettings(userPath) } }
            }
        }
    }

    private suspend fun pullSettings(userPath: String) {
        val doc = store.get(userPath)
        if (doc == null) {
            pushSettings(userPath)
            return
        }
        (doc.fields["source"] as? String)?.let { name ->
            runCatching { Source.valueOf(name) }.getOrNull()?.let { settings.setSource(it) }
        }
        val key = doc.fields["audiusKey"] as? String
        if (!key.isNullOrBlank()) {
            settings.saveApi(key, doc.fields["audiusBearer"] as? String ?: "", doc.fields["audiusHost"] as? String ?: "")
        }
    }

    private suspend fun pushSettings(userPath: String) {
        val cfg = settings.config.value
        store.set(
            userPath,
            mapOf(
                "source" to settings.source.value.name,
                "audiusKey" to cfg.apiKey,
                "audiusBearer" to cfg.bearer,
                "audiusHost" to cfg.host,
                "updatedAt" to System.currentTimeMillis(),
            ),
        )
    }

    // Same doc id encoding as the phone (android.util.Base64 URL_SAFE|NO_WRAP|NO_PADDING)
    private fun docId(playlistId: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(playlistId.toByteArray())

    private fun syncable(id: String) = id != Library.IMPORTED_ID

    private fun localPlaylistMaps(): Map<String, Map<String, Any?>> {
        val out = mutableMapOf<String, Map<String, Any?>>()
        val d = library.snapshot.value
        for (p in d.playlists) {
            if (!syncable(p.id)) continue
            val tracks = p.trackIds.mapNotNull { d.tracks[it] }.filter { sourceOfId(it.id).downloadable }
            if (tracks.isEmpty()) continue
            out[docId(p.id)] = mapOf(
                "id" to p.id,
                "name" to p.name,
                "owner" to p.owner,
                "art" to p.artworkUrl,
                "addedAt" to p.addedAt,
                "downloaded" to tracks.any { it.filePath != null },
                "offline" to tracks.all { it.filePath != null },
                "tracks" to tracks.map {
                    mapOf("id" to it.id, "title" to it.title, "artist" to it.artist, "art" to it.artworkUrl, "dur" to it.durationSec)
                },
            )
        }
        return out
    }

    private suspend fun pullPlaylists(userPath: String) {
        val docs = store.list("$userPath/playlists")
        val localById = library.snapshot.value.playlists.associateBy { it.id }
        for (doc in docs) {
            known[doc.id] = 0
            val id = doc.fields["id"] as? String ?: continue
            if (!syncable(id)) continue
            val local = localById[id]
            val remoteChanged = (doc.fields["addedAt"] as? Number)?.toLong() ?: 0L
            // Service playlists: only add missing ones. Your own (Liked songs, your playlists): take the newer one.
            if (local != null && !(UserMusic.isOwn(id) && remoteChanged > local.addedAt)) continue
            val tracks = (doc.fields["tracks"] as? List<*>).orEmpty().mapNotNull { raw ->
                val m = raw as? Map<*, *> ?: return@mapNotNull null
                val tid = m["id"] as? String ?: return@mapNotNull null
                Track(
                    id = tid,
                    title = m["title"] as? String ?: "Untitled",
                    artist = m["artist"] as? String ?: "",
                    artworkUrl = m["art"] as? String,
                    durationSec = (m["dur"] as? Number)?.toInt() ?: 0,
                )
            }
            if (tracks.isEmpty() && local == null) continue
            // Files from this PC (not synced) stay in your own playlists
            val keepLocal = if (local != null) library.playlistTracks(id).filter { !it.source.downloadable } else emptyList()
            library.putPlaylist(
                id,
                doc.fields["name"] as? String ?: "Playlist",
                doc.fields["owner"] as? String ?: "",
                doc.fields["art"] as? String,
                tracks + keepLocal,
                (doc.fields["addedAt"] as? Number)?.toLong(),
            )
            val offlineThere = if (UserMusic.isOwn(id)) doc.fields["offline"] == true else doc.fields["downloaded"] == true
            if (offlineThere) downloads.enqueue(id)
        }
    }

    private suspend fun pushPlaylists(userPath: String) {
        val local = localPlaylistMaps()
        for ((id, data) in local) {
            val h = data.hashCode()
            if (known[id] == h) continue
            store.set("$userPath/playlists/$id", data)
            known[id] = h
        }
        for (id in known.keys.toList()) {
            if (id !in local) {
                store.delete("$userPath/playlists/$id")
                known.remove(id)
            }
        }
    }
}
