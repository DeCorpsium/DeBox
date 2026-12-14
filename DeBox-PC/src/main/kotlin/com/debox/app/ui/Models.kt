package com.debox.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.debox.app.AppContainer
import com.debox.app.data.Playlist
import com.debox.app.data.Source
import com.debox.app.data.Track
import com.debox.app.data.friendly
import com.debox.app.data.parseSongList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File

val GENRES: List<Pair<String, String?>> = listOf(
    "All" to null,
    "Electronic" to "Electronic",
    "Hip-hop" to "Hip-Hop/Rap",
    "Pop" to "Pop",
    "Rock" to "Rock",
    "Lo-Fi" to "Lo-Fi",
    "Alternative" to "Alternative",
    "R&B" to "R&B/Soul",
    "Ambient" to "Ambient",
    "House" to "House",
)

fun moodsFor(source: Source): List<Pair<String, String>> = when (source) {
    Source.YOUTUBE -> listOf(
        "Hits right now" to "top hits 2026",
        "Ukrainian" to "українські хіти",
        "Phonk" to "phonk",
        "Rock" to "rock hits",
        "Lo-fi" to "lofi hip hop",
        "Rap" to "rap hits",
    )
    Source.BANDCAMP -> listOf(
        "Synthwave" to "synthwave",
        "Lo-fi" to "lofi",
        "Indie rock" to "indie rock",
        "Ambient" to "ambient",
        "Electronic" to "electronic",
    )
    else -> listOf(
        "Lo-fi for focus" to "lofi",
        "Phonk" to "phonk",
        "Ukrainian" to "українська музика",
        "Electronic" to "electronic",
        "Chill" to "chill",
    )
}

/** UI state that survives switching between screens. */
class Models(val c: AppContainer) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)
    val home = HomeModel(c, scope)
    val search = SearchModel(c, scope)
    val import = ImportModel(c, scope)
}

val LocalModels = staticCompositionLocalOf<Models> { error("Models not provided") }

class HomeModel(private val c: AppContainer, private val scope: CoroutineScope) {
    var loading by mutableStateOf(false)
        private set
    var genre by mutableStateOf<String?>(null)
        private set
    var trending by mutableStateOf<List<Track>>(emptyList())
        private set
    var playlists by mutableStateOf<List<Playlist>>(emptyList())
        private set
    var error by mutableStateOf<String?>(null)
        private set

    var moodsSource by mutableStateOf<Source?>(null)

        private set
    var moodsLoading by mutableStateOf(false)
        private set
    var moods by mutableStateOf<List<Pair<String, List<Track>>>>(emptyList())
        private set
    var moodsError by mutableStateOf<String?>(null)
        private set

    private var job: Job? = null
    private var moodJob: Job? = null

    fun ensureLoaded(source: Source) {
        if (source == Source.AUDIUS) {
            if (trending.isEmpty() && !loading) load(genre)
        } else if (moodsSource != source || (moods.isEmpty() && !moodsLoading)) {
            loadMoods(source)
        }
    }

    fun load(g: String?) {
        job?.cancel()
        loading = true; genre = g; error = null
        job = scope.launch {
            try {
                val t = c.api.trendingTracks(g)
                val p = if (g == null) runCatching { c.api.trendingPlaylists() }.getOrDefault(playlists) else playlists
                trending = t; playlists = p
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.friendly()
            } finally {
                loading = false
            }
        }
    }

    fun loadMoods(src: Source) {
        moodJob?.cancel()
        moodsSource = src; moodsLoading = true; moodsError = null; moods = emptyList()
        moodJob = scope.launch {
            try {
                val sections = coroutineScope {
                    moodsFor(src).map { (title, q) ->
                        async { title to runCatching { c.catalog.searchTracks(src, q, limit = 14) }.getOrDefault(emptyList()) }
                    }.awaitAll()
                }.filter { it.second.isNotEmpty() }
                if (sections.isEmpty()) c.catalog.searchTracks(src, "music", limit = 1)
                moods = sections
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                moodsError = e.friendly()
            } finally {
                moodsLoading = false
            }
        }
    }
}

class SearchModel(private val c: AppContainer, private val scope: CoroutineScope) {
    var query by mutableStateOf("")
    var tab by mutableStateOf(0)
    var loading by mutableStateOf(false)
        private set
    var tracks by mutableStateOf<List<Track>>(emptyList())
        private set
    var playlists by mutableStateOf<List<Playlist>>(emptyList())
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var searchedFor by mutableStateOf("")
        private set
    private var job: Job? = null

    /** Called on every keystroke; searches after a short pause. */
    fun onQuery(q: String, source: Source) {
        query = q
        job?.cancel()
        val text = q.trim()
        if (text.length < 2) {
            tracks = emptyList(); playlists = emptyList(); error = null; searchedFor = ""; loading = false
            return
        }
        job = scope.launch {
            delay(400)
            run(text, source)
        }
    }

    fun rerun(source: Source) {
        val text = query.trim()
        if (text.length >= 2) {
            job?.cancel()
            job = scope.launch { run(text, source) }
        }
    }

    private suspend fun run(text: String, source: Source) {
        loading = true; error = null
        try {
            if (!c.online()) {
                val local = c.library.downloadedTracks.value
                tracks = local.filter { it.title.contains(text, true) || it.artist.contains(text, true) }
                playlists = emptyList()
            } else when {
                text.contains("soundcloud.com/") -> {
                    tracks = c.soundCloud.resolveUrl(text); playlists = emptyList()
                }
                (text.contains("youtube.com/") || text.contains("youtu.be/")) && text.contains("list=") -> {
                    tracks = c.newPipe.youTubePlaylistFromUrl(text).second; playlists = emptyList()
                }
                else -> coroutineScope {
                    val t = async { c.catalog.searchTracks(source, text, limit = 50) }
                    val p = async { runCatching { c.catalog.searchPlaylists(source, text) }.getOrDefault(emptyList()) }
                    tracks = t.await(); playlists = p.await()
                }
            }
            searchedFor = text
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.friendly()
        } finally {
            loading = false
        }
    }
}

data class ImportItem(val query: String, val match: Track?, val done: Boolean)

class ImportModel(private val c: AppContainer, private val scope: CoroutineScope) {
    var input by mutableStateOf("")
    var name by mutableStateOf("")
    var target by mutableStateOf(Source.YOUTUBE)
    var running by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    val items = mutableStateListOf<ImportItem>()
    private var job: Job? = null

    val found get() = items.count { it.match != null }
    val processed get() = items.count { it.done }

    fun loadFile(f: File) {
        val text = runCatching { f.readText().removePrefix("﻿") }.getOrNull()
        if (text == null) { error = "Could not read the file"; return }
        input = text
        if (name.isBlank()) name = f.nameWithoutExtension
        start()
    }

    fun start() {
        val text = input.trim()
        if (text.isEmpty()) return
        if (!c.online()) { error = "Importing needs an internet connection"; return }
        job?.cancel()
        items.clear(); error = null; running = true
        job = scope.launch {
            try {
                when {
                    (text.contains("youtube.com/") || text.contains("youtu.be/")) && text.contains("list=") -> {
                        val (title, tracks) = c.newPipe.youTubePlaylistFromUrl(text.lines().first().trim())
                        if (name.isBlank()) name = title
                        items += tracks.map { ImportItem("${it.artist} ${it.title}", it, true) }
                    }
                    text.contains("soundcloud.com/") -> {
                        val tracks = c.soundCloud.resolveUrl(text.lines().first().trim())
                        if (name.isBlank()) name = "SoundCloud"
                        items += tracks.map { ImportItem("${it.artist} ${it.title}", it, true) }
                    }
                    else -> {
                        val queries = if (c.spotify.isSpotify(text)) {
                            val (title, songs) = c.spotify.read(text.lines().first().trim())
                            if (name.isBlank()) name = title
                            songs
                        } else {
                            if (name.isBlank()) name = "My import"
                            parseSongList(text)
                        }
                        if (queries.isEmpty()) {
                            error = "No songs found. Paste a link or a list of “Artist - Title” lines."
                            return@launch
                        }
                        items += queries.map { ImportItem(it, null, false) }
                        val gate = Semaphore(4)
                        val src = target
                        queries.mapIndexed { i, q ->
                            launch {
                                gate.withPermit {
                                    val m = c.catalog.match(src, q)
                                    if (i < items.size) items[i] = ImportItem(q, m, true)
                                }
                            }
                        }.forEach { it.join() }
                    }
                }
                if (items.isEmpty()) error = "The playlist is empty or private"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.friendly()
            } finally {
                running = false
            }
        }
    }

    fun remove(i: Int) { if (i in items.indices && !running) items.removeAt(i) }

    fun save(download: Boolean, onSaved: (String) -> Unit) {
        val tracks = items.mapNotNull { it.match }
        if (tracks.isEmpty()) return
        scope.launch {
            val id = c.library.saveImported(name, tracks)
            if (download) {
                c.downloads.enqueue(id)
                c.messages.tryEmit("Playlist saved, download started")
            } else c.messages.tryEmit("Playlist saved")
            items.clear(); input = ""; name = ""
            onSaved(id)
        }
    }
}
