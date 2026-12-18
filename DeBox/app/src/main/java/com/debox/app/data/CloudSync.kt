package com.debox.app.data

import android.content.Context
import android.util.Base64
import com.debox.app.R
import com.debox.app.data.db.LibraryDao
import com.debox.app.data.db.PlaylistEntity
import com.debox.app.data.db.PlaylistTrackRef
import com.debox.app.data.db.TrackEntity
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Cloud sync through Firestore (REST API), tied to the Firebase account:
 *  - users/{uid}                    → settings (music source, Audius key)
 *  - users/{uid}/playlists/{docId}  → saved/downloaded/imported playlists with their track lists
 *
 * Audio files themselves are not uploaded: on a new phone DeBox downloads the tracks again.
 * Files imported from the phone (local:) and music on the phone (device:) stay on that phone.
 */
@OptIn(FlowPreview::class)
class CloudSync(
    private val scope: CoroutineScope,
    private val dao: LibraryDao,
    private val library: LibraryRepository,
    private val settings: SettingsRepository,
    private val context: Context,
    http: OkHttpClient,
) {
    private val auth = FirebaseAuth.getInstance()
    private val store = FirestoreRest(http, context.getString(R.string.project_id))
    private var job: Job? = null
    private var runningFor: String? = null

    /** Remote docs we know about (docId → content hash), so we only write what changed. */
    private val known = mutableMapOf<String, Int>()

    private val _status = MutableStateFlow("Not signed in")
    val status: StateFlow<String> = _status.asStateFlow()

    fun start() {
        auth.addAuthStateListener { a ->
            val user = a.currentUser
            if (user == null) {
                job?.cancel(); job = null; runningFor = null
                known.clear()
                _status.value = "Not signed in"
            } else if (user.uid != runningFor) {
                launchFor(user.uid, user.email.orEmpty())
            }
        }
    }

    /** Pull from the cloud again and push everything (button in Settings). */
    fun syncNow() {
        val user = auth.currentUser
        if (user == null) {
            _status.value = "Sign out and sign in again to turn on sync"
            return
        }
        launchFor(user.uid, user.email.orEmpty())
    }

    private fun launchFor(uid: String, email: String) {
        job?.cancel()
        runningFor = uid
        known.clear()
        job = scope.launch { run(uid, email) }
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
            _status.value = "Sync paused: ${e.message ?: "no connection"}. Tap “Sync now” later."
        }
        coroutineScope {
            launch {
                library.playlists.drop(1).debounce(3000).collect {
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

    // ---------- Settings ----------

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
            settings.saveApi(
                key,
                doc.fields["audiusBearer"] as? String ?: "",
                doc.fields["audiusHost"] as? String ?: "",
            )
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

    // ---------- Playlists ----------

    private fun docId(playlistId: String): String =
        Base64.encodeToString(playlistId.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun syncable(id: String) = id != LibraryRepository.IMPORTED_ID

    private fun TrackEntity.toMap(): Map<String, Any?> = mapOf(
        "id" to id, "title" to title, "artist" to artist,
        "art" to artworkUrl, "dur" to durationSec,
    )

    private suspend fun localPlaylistMaps(): Map<String, Map<String, Any?>> {
        val out = mutableMapOf<String, Map<String, Any?>>()
        for (p in dao.allPlaylists()) {
            if (!syncable(p.id)) continue
            val tracks = dao.getPlaylistTracks(p.id).filter { sourceOfId(it.id).downloadable }
            if (tracks.isEmpty()) continue
            out[docId(p.id)] = mapOf(
                "id" to p.id,
                "name" to p.name,
                "owner" to p.owner,
                "art" to p.artworkUrl,
                "addedAt" to p.addedAt,
                "downloaded" to tracks.any { it.filePath != null },
                "offline" to tracks.all { it.filePath != null },
                "tracks" to tracks.map { it.toMap() },
            )
        }
        return out
    }

    private suspend fun pullPlaylists(userPath: String) {
        val docs = store.list("$userPath/playlists")
        val localById = dao.allPlaylists().associateBy { it.id }
        for (d in docs) {
            known[d.id] = 0 // exists in the cloud
            val id = d.fields["id"] as? String ?: continue
            if (!syncable(id)) continue
            val local = localById[id]
            val remoteChanged = (d.fields["addedAt"] as? Number)?.toLong() ?: 0L
            // Saved playlists from services: only add the ones this phone doesn't have.
            // Your own (Liked songs, playlists you made): take the newer version.
            if (local != null && !(UserMusic.isOwn(id) && remoteChanged > local.addedAt)) continue
            val now = System.currentTimeMillis()
            val tracks = (d.fields["tracks"] as? List<*>).orEmpty().mapNotNull { raw ->
                val m = raw as? Map<*, *> ?: return@mapNotNull null
                val tid = m["id"] as? String ?: return@mapNotNull null
                TrackEntity(
                    id = tid,
                    title = m["title"] as? String ?: "Untitled",
                    artist = m["artist"] as? String ?: "",
                    artworkUrl = m["art"] as? String,
                    durationSec = (m["dur"] as? Number)?.toInt() ?: 0,
                    filePath = null, artPath = null, sizeBytes = 0, addedAt = now,
                )
            }
            if (tracks.isEmpty() && local == null) continue
            // Files from this phone (not synced) stay in your own playlists
            val keepLocal = if (local != null) {
                dao.getPlaylistTracks(id).filter { !sourceOfId(it.id).downloadable }
            } else emptyList()
            dao.upsertPlaylist(
                PlaylistEntity(
                    id = id,
                    name = d.fields["name"] as? String ?: "Playlist",
                    owner = d.fields["owner"] as? String ?: "",
                    artworkUrl = d.fields["art"] as? String,
                    artPath = local?.artPath,
                    addedAt = (d.fields["addedAt"] as? Number)?.toLong() ?: now,
                )
            )
            dao.insertTracksIgnore(tracks)
            dao.deleteRefs(id)
            dao.insertRefs((tracks + keepLocal).distinctBy { it.id }.mapIndexed { i, t -> PlaylistTrackRef(id, t.id, i) })
            // It was downloaded on another device → download it here too
            val offlineThere = if (UserMusic.isOwn(id)) d.fields["offline"] == true else d.fields["downloaded"] == true
            if (offlineThere) DownloadWorker.enqueue(context, id)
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
        // Deleted on this phone → delete in the cloud
        for (id in known.keys.toList()) {
            if (id !in local) {
                store.delete("$userPath/playlists/$id")
                known.remove(id)
            }
        }
    }
}
