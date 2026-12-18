package com.debox.app.ui.home

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import com.debox.app.data.Recommender
import com.debox.app.data.UserMusic
import com.debox.app.ui.components.playlistSubtitle
import com.debox.app.ui.theme.Card
import com.debox.app.ui.theme.Haze
import com.debox.app.ui.theme.Muted
import com.debox.app.ui.theme.Stroke

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.debox.app.AppContainer
import com.debox.app.data.Playlist
import com.debox.app.data.Source
import com.debox.app.data.title
import com.debox.app.ui.components.sourceColor
import com.debox.app.data.Track
import com.debox.app.data.friendly
import com.debox.app.ui.LocalPlayer
import com.debox.app.ui.appViewModel
import com.debox.app.ui.components.Artwork
import com.debox.app.ui.components.Avatar
import com.debox.app.ui.components.CenterMessage
import com.debox.app.ui.components.DeBoxWordmark
import com.debox.app.ui.components.NeonButton
import com.debox.app.ui.components.NeonChip
import com.debox.app.ui.components.OfflineBanner
import com.debox.app.ui.components.PlayBubble
import com.debox.app.ui.components.PlaylistTile
import com.debox.app.ui.components.SectionHeader
import com.debox.app.ui.components.SourceSwitch
import com.debox.app.ui.components.TrackRow
import com.debox.app.ui.components.TrackTile
import com.debox.app.ui.components.rememberTrackActions
import com.debox.app.ui.theme.Aqua
import com.debox.app.ui.theme.Night
import com.debox.app.ui.theme.SoundCloudOrange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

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

/** Mood sections for sources without public charts. */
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

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    data class UiState(
        val loading: Boolean = true,
        val genre: String? = null,
        val trending: List<Track> = emptyList(),
        val playlists: List<Playlist> = emptyList(),
        val error: String? = null,
    )

    data class ScState(
        val source: Source? = null,
        val loading: Boolean = false,
        val sections: List<Pair<String, List<Track>>> = emptyList(),
        val error: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()
    private val _sc = MutableStateFlow(ScState())
    val sc = _sc.asStateFlow()

    val online = c.connectivity.isOnline
    val source = c.settings.source
    val user = c.auth.currentUser.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val downloads = c.library.playlists.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val downloadedIds = c.library.downloadedIds.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    /** Recommendations from your listening history and likes. */
    val forYou = c.forYou.state
    val forYouLoading = c.forYou.loading
    fun refreshForYou(force: Boolean = false) {
        if (online.value) c.forYou.refresh(force)
    }

    private var job: Job? = null
    private var scJob: Job? = null

    init {
        refreshForYou()
        load(null)
        if (source.value != Source.AUDIUS) loadMoods(source.value)
        viewModelScope.launch {
            online.drop(1).filter { it }.collect {
                refreshForYou()
                if (_state.value.trending.isEmpty()) load(_state.value.genre)
                if (source.value != Source.AUDIUS && _sc.value.sections.isEmpty()) loadMoods(source.value)
            }
        }
        viewModelScope.launch { c.settings.config.drop(1).collect { load(_state.value.genre) } }
        viewModelScope.launch { c.settings.scClientId.drop(1).filter { it.isNotBlank() }.collect { if (source.value == Source.SOUNDCLOUD && _sc.value.error != null) loadMoods(Source.SOUNDCLOUD) } }
    }

    fun setSource(s: Source) {
        viewModelScope.launch {
            c.settings.setSource(s)
            if (s != Source.AUDIUS && (_sc.value.source != s || _sc.value.sections.isEmpty())) loadMoods(s)
        }
    }

    fun load(genre: String?) {
        job?.cancel()
        _state.update { it.copy(loading = true, genre = genre, error = null) }
        job = viewModelScope.launch {
            try {
                val trending = c.api.trendingTracks(genre)
                val playlists = if (genre == null) {
                    runCatching { c.api.trendingPlaylists() }.getOrDefault(_state.value.playlists)
                } else _state.value.playlists
                _state.update { it.copy(loading = false, trending = trending, playlists = playlists) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.friendly()) }
            }
        }
    }

    fun retryMoods() = loadMoods(source.value)

    fun loadMoods(src: Source) {
        scJob?.cancel()
        _sc.value = ScState(source = src, loading = true)
        scJob = viewModelScope.launch {
            try {
                val sections = coroutineScope {
                    moodsFor(src).map { (title, q) ->
                        async { title to runCatching { c.catalog.searchTracks(src, q, limit = 12) }.getOrDefault(emptyList()) }
                    }.awaitAll()
                }.filter { it.second.isNotEmpty() }
                // If everything is empty, surface the real error
                if (sections.isEmpty()) c.catalog.searchTracks(src, "music", limit = 1)
                _sc.value = ScState(source = src, sections = sections)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _sc.value = ScState(source = src, error = e.friendly())
            }
        }
    }
}

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    in 18..22 -> "Good evening"
    else -> "Night wave"
}

@Composable
fun HomeScreen(
    contentPadding: PaddingValues,
    onOpenPlaylist: (String) -> Unit,
    onSettings: () -> Unit,
) {
    val vm = appViewModel { HomeViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val sc by vm.sc.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    val source by vm.source.collectAsStateWithLifecycle()
    val user by vm.user.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val downloadedIds by vm.downloadedIds.collectAsStateWithLifecycle()
    val player = LocalPlayer.current
    val playerState by player.state.collectAsStateWithLifecycle()
    val actions = rememberTrackActions()
    val name = user?.displayName?.substringBefore(' ').orEmpty()
    val forYou by vm.forYou.collectAsStateWithLifecycle()
    val forYouLoading by vm.forYouLoading.collectAsStateWithLifecycle()

    // Coming back to the home screen: rebuild if there's enough new listening
    LaunchedEffect(Unit) { vm.refreshForYou() }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(0f to Color(0xFF15103A), 0.35f to Night)),
        contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
    ) {
        // Header
        item {
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DeBoxWordmark()
                    Spacer(Modifier.weight(1f))
                    Avatar(user?.photoUrl, user?.displayName ?: name, onClick = onSettings)
                }
                Spacer(Modifier.height(18.dp))
                Text(greeting() + if (name.isNotBlank()) "," else "", style = MaterialTheme.typography.bodyLarge, color = Muted)
                if (name.isNotBlank()) Text(name, style = MaterialTheme.typography.displaySmall)
                Spacer(Modifier.height(16.dp))
                SourceSwitch(source, onChange = vm::setSource)
            }
        }

        if (!online) item { OfflineBanner() }

        // ---------- For you ----------
        forYouTop(
            forYou = forYou,
            loading = forYouLoading,
            online = online,
            currentId = playerState.current?.id,
            onPlay = { list, i -> player.playQueue(list, i) },
            onRefresh = { vm.refreshForYou(force = true) },
        )

        // Offline picks
        val visibleDownloads = downloads.filter { it.total > 0 && (!UserMusic.isOwn(it.playlist.id) || it.downloaded > 0) }
        if (visibleDownloads.isNotEmpty()) {
            item { SectionHeader("Your offline") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(visibleDownloads, key = { it.playlist.id }) { p ->
                        PlaylistTile(
                            playlist = p.playlist.toPlaylist(p.total),
                            subtitle = playlistSubtitle(p),
                            onClick = { onOpenPlaylist(p.playlist.id) },
                            width = 130.dp,
                        )
                    }
                }
            }
        }

        if (online) forYouArtists(forYou, onPlay = { list, i -> player.playQueue(list, i) })

        if (!online) {
            if (visibleDownloads.isEmpty()) item {
                CenterMessage("No offline music yet. Download tracks or playlists, or import files in the Library tab.")
            }
        } else if (source != Source.AUDIUS) {
            soundCloudSection(
                sc = sc,
                source = source,
                currentId = playerState.current?.id,
                onPlay = { list, i -> player.playQueue(list, i) },
                onRetry = vm::retryMoods,
            )
        } else {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 18.dp),
                ) {
                    items(GENRES) { (label, value) ->
                        NeonChip(label, selected = state.genre == value, onClick = { vm.load(value) })
                    }
                }
            }
            when {
                state.loading && state.trending.isEmpty() -> item { Loader() }
                state.error != null && state.trending.isEmpty() -> item {
                    CenterMessage(state.error ?: "") {
                        NeonButton("Try again", onClick = { vm.load(state.genre) })
                    }
                }
                else -> {
                    val hero = state.trending.firstOrNull()
                    if (hero != null) item {
                        HeroCard(hero, onPlay = { player.playQueue(state.trending, 0) })
                    }
                    item { SectionHeader("Chart of the week") }
                    itemsIndexed(state.trending.take(10), key = { i, t -> "chart$i:${t.id}" }) { i, t ->
                        TrackRow(
                            track = t,
                            downloaded = t.id in downloadedIds,
                            isCurrent = playerState.current?.id == t.id,
                            isPlaying = playerState.isPlaying,
                            onClick = { player.playQueue(state.trending, i) },
                            actions = actions(t, t.id in downloadedIds),
                            rank = i + 1,
                        )
                    }
                    if (state.playlists.isNotEmpty()) {
                        item { SectionHeader("Playlists on fire") }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(state.playlists) { p -> PlaylistTile(p, onClick = { onOpenPlaylist(p.id) }) }
                            }
                        }
                    }
                    val more = state.trending.drop(10)
                    if (more.isNotEmpty()) {
                        item { SectionHeader("More from the wave") }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                itemsIndexed(more, key = { i, t -> "more$i:${t.id}" }) { i, t ->
                                    TrackTile(t, onClick = { player.playQueue(state.trending, 10 + i) })
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.soundCloudSection(
    sc: HomeViewModel.ScState,
    source: Source,
    currentId: String?,
    onPlay: (List<Track>, Int) -> Unit,
    onRetry: () -> Unit,
) {
    item {
        Text(
            "Music from ${source.title} · ⋯ → “Download” to listen offline",
            style = MaterialTheme.typography.bodySmall, color = sourceColor(source),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
    when {
        sc.loading || sc.source != source -> item { Loader() }
        sc.error != null -> item {
            CenterMessage(sc.error) { NeonButton("Try again", onClick = onRetry) }
        }
        else -> sc.sections.forEach { (title, tracks) ->
            item(key = "sc_h_$title") { SectionHeader(title) }
            item(key = "sc_r_$title") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                        Box {
                            TrackTile(t, onClick = { onPlay(tracks, i) })
                            if (t.id == currentId) {
                                Box(
                                    Modifier.padding(8.dp).clip(RoundedCornerShape(8.dp)).background(Aqua)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) { Text("PLAYING", style = MaterialTheme.typography.labelSmall, color = Night) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Loader() {
    Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Aqua)
    }
}

/** Big card for the #1 track. */
@Composable
private fun HeroCard(track: Track, onPlay: () -> Unit) {
    Box(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 18.dp)
            .fillMaxWidth()
            .aspectRatio(1.45f)
            .clip(RoundedCornerShape(28.dp))
            .border(1.dp, Aqua.copy(alpha = 0.35f), RoundedCornerShape(28.dp))
            .clickable(onClick = onPlay),
    ) {
        Artwork(track.artworkUrl, Modifier.fillMaxSize(), RoundedCornerShape(28.dp))
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.2f to Color.Transparent, 1f to Night.copy(alpha = 0.96f))
            )
        )
        Box(
            Modifier
                .align(Alignment.TopStart)
                .padding(16.dp)
                .clip(RoundedCornerShape(50))
                .background(Night.copy(alpha = 0.7f))
                .border(1.dp, Aqua, RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 5.dp),
        ) {
            Text("#1 THIS WEEK", style = MaterialTheme.typography.labelSmall, color = Aqua)
        }
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = MaterialTheme.typography.bodyLarge, color = Muted, maxLines = 1)
            }
            PlayBubble(size = 54.dp)
        }
    }
}

// ---------- "For you" sections ----------

private fun androidx.compose.foundation.lazy.LazyListScope.forYouTop(
    forYou: Recommender.ForYou,
    loading: Boolean,
    online: Boolean,
    currentId: String?,
    onPlay: (List<Track>, Int) -> Unit,
    onRefresh: () -> Unit,
) {
    if (online && forYou.mix.isNotEmpty()) {
        item(key = "fy_mix") {
            MixCard(forYou.mix, loading, onPlay = { onPlay(forYou.mix, 0) }, onRefresh = onRefresh)
        }
        item(key = "fy_mix_row") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(top = 12.dp),
            ) {
                itemsIndexed(forYou.mix, key = { i, t -> "mix$i:${t.id}" }) { i, t ->
                    PlayingTile(t, t.id == currentId) { onPlay(forYou.mix, i) }
                }
            }
        }
    } else if (online && loading) {
        item(key = "fy_loading") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Aqua, strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text("Building your mix…", color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    } else if (forYou.notEnoughData) {
        item(key = "fy_hint") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Card)
                    .border(1.dp, Stroke, RoundedCornerShape(22.dp))
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.AutoAwesome, null, tint = Aqua)
                Spacer(Modifier.width(12.dp))
                Text(
                    "Listen to a few songs and tap ♡ on the ones you love — DeBox will make a mix just for you.",
                    style = MaterialTheme.typography.bodyMedium, color = Muted,
                )
            }
        }
    }
    if (forYou.recent.isNotEmpty()) {
        item(key = "fy_recent_h") { SectionHeader("Jump back in") }
        item(key = "fy_recent") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(forYou.recent, key = { i, t -> "rec$i:${t.id}" }) { i, t ->
                    PlayingTile(t, t.id == currentId) { onPlay(forYou.recent, i) }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.forYouArtists(
    forYou: Recommender.ForYou,
    onPlay: (List<Track>, Int) -> Unit,
) {
    forYou.artists.take(3).forEach { row ->
        item(key = "fy_a_h_${row.artist}") { SectionHeader("Because you like ${row.artist}") }
        item(key = "fy_a_${row.artist}") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(row.tracks, key = { i, t -> "a$i:${t.id}" }) { i, t ->
                    TrackTile(t, onClick = { onPlay(row.tracks, i) })
                }
            }
        }
    }
    if (forYou.discover.isNotEmpty()) {
        item(key = "fy_d_h") { SectionHeader("Discover something new") }
        item(key = "fy_d") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(forYou.discover, key = { i, t -> "d$i:${t.id}" }) { i, t ->
                    TrackTile(t, onClick = { onPlay(forYou.discover, i) })
                }
            }
        }
    }
}

@Composable
private fun PlayingTile(t: Track, playing: Boolean, onClick: () -> Unit) {
    Box {
        TrackTile(t, onClick = onClick)
        if (playing) {
            Box(
                Modifier.padding(8.dp).clip(RoundedCornerShape(8.dp)).background(Aqua)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) { Text("PLAYING", style = MaterialTheme.typography.labelSmall, color = Night) }
        }
    }
}

/** "Made for you" card: collage of 4 covers + play button. */
@Composable
private fun MixCard(mix: List<Track>, refreshing: Boolean, onPlay: () -> Unit, onRefresh: () -> Unit) {
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 18.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(Haze.copy(alpha = 0.55f), Aqua.copy(alpha = 0.25f), Card)))
            .border(1.dp, Aqua.copy(alpha = 0.35f), RoundedCornerShape(28.dp))
            .clickable(onClick = onPlay)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val covers = mix.mapNotNull { it.artworkUrl }.distinct().take(4)
        Column(Modifier.size(104.dp).clip(RoundedCornerShape(18.dp))) {
            for (r in 0 until 2) Row(Modifier.weight(1f)) {
                for (col in 0 until 2) {
                    Artwork(covers.getOrNull(r * 2 + col) ?: covers.firstOrNull(), Modifier.weight(1f).fillMaxSize(), RoundedCornerShape(0.dp))
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text("MADE FOR YOU", style = MaterialTheme.typography.labelSmall, color = Aqua)
            Text("Your daily mix", style = MaterialTheme.typography.headlineSmall)
            val artists = mix.map { it.artist }.distinct().take(3).joinToString(", ")
            Text(
                "$artists and more · ${mix.size} songs",
                style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            PlayBubble(size = 50.dp)
            IconButton(onClick = onRefresh, enabled = !refreshing) {
                if (refreshing) CircularProgressIndicator(Modifier.size(18.dp), color = Aqua, strokeWidth = 2.dp)
                else Icon(Icons.Filled.Refresh, "New mix", tint = Muted)
            }
        }
    }
}
