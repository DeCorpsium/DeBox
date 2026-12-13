package com.debox.app.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.debox.app.AppContainer
import com.debox.app.data.Playlist
import com.debox.app.data.Source
import com.debox.app.data.title
import com.debox.app.data.Track
import com.debox.app.data.friendly
import com.debox.app.ui.LocalPlayer
import com.debox.app.ui.appViewModel
import com.debox.app.ui.components.CenterMessage
import com.debox.app.ui.components.NeonButton
import com.debox.app.ui.components.NeonChip
import com.debox.app.ui.components.OfflineBanner
import com.debox.app.ui.components.PlaylistRow
import com.debox.app.ui.components.ScreenHeader
import com.debox.app.ui.components.SourceSwitch
import com.debox.app.ui.components.TrackRow
import com.debox.app.ui.components.rememberTrackActions
import com.debox.app.ui.theme.Aqua
import com.debox.app.ui.theme.Card
import com.debox.app.ui.theme.Muted
import com.debox.app.ui.theme.Stroke
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

data class SearchState(
    val query: String = "",
    val source: Source = Source.AUDIUS,
    val loading: Boolean = false,
    val tracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val error: String? = null,
)

private data class SearchKey(val q: String, val online: Boolean, val source: Source)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(private val c: AppContainer) : ViewModel() {
    val query = MutableStateFlow("")
    val online = c.connectivity.isOnline
    val source = c.settings.source
    val downloadedIds = c.library.downloadedIds.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val results = combine(
        query.debounce(400).map { it.trim() }.distinctUntilChanged(),
        online, source,
    ) { q, on, src -> SearchKey(q, on, src) }
        .distinctUntilChanged()
        .transformLatest { key ->
            if (key.q.length < 2 || !key.online) {
                emit(SearchState(query = key.q, source = key.source))
                return@transformLatest
            }
            emit(SearchState(query = key.q, source = key.source, loading = true))
            val result = try {
                coroutineScope {
                    when {
                        // A SoundCloud track or playlist link was pasted
                        key.q.contains("soundcloud.com/") ->
                            SearchState(key.q, Source.SOUNDCLOUD, tracks = c.soundCloud.resolveUrl(key.q))
                        // YouTube Music playlist/album link
                        (key.q.contains("youtube.com/") || key.q.contains("youtu.be/")) && key.q.contains("list=") ->
                            SearchState(key.q, Source.YOUTUBE, tracks = c.newPipe.youTubePlaylistFromUrl(key.q).second)
                        else -> {
                            val t = async { c.catalog.searchTracks(key.source, key.q, limit = 40) }
                            val p = async { runCatching { c.catalog.searchPlaylists(key.source, key.q) }.getOrDefault(emptyList()) }
                            SearchState(key.q, key.source, tracks = t.await(), playlists = p.await())
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SearchState(query = key.q, source = key.source, error = e.friendly())
            }
            emit(result)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchState())

    /** Search among downloaded tracks (works offline). */
    val localResults = combine(query, c.library.downloadedTracks) { q, list ->
        val s = q.trim()
        if (s.isEmpty()) emptyList()
        else list.filter { it.title.contains(s, ignoreCase = true) || it.artist.contains(s, ignoreCase = true) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setSource(s: Source) {
        viewModelScope.launch { c.settings.setSource(s) }
    }
}

@Composable
fun SearchScreen(contentPadding: PaddingValues, onOpenPlaylist: (String) -> Unit, onSettings: () -> Unit) {
    val vm = appViewModel { SearchViewModel(it) }
    val query by vm.query.collectAsStateWithLifecycle()
    val state by vm.results.collectAsStateWithLifecycle()
    val local by vm.localResults.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    val source by vm.source.collectAsStateWithLifecycle()
    val downloadedIds by vm.downloadedIds.collectAsStateWithLifecycle()
    val player = LocalPlayer.current
    val playerState by player.state.collectAsStateWithLifecycle()
    val actions = rememberTrackActions()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) { if (query.isEmpty()) runCatching { focus.requestFocus() } }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Search", kicker = "Find your sound")

        // Search field
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .height(54.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Card)
                .border(1.dp, if (query.isNotEmpty()) Aqua else Stroke, RoundedCornerShape(18.dp))
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Search, null, tint = Aqua)
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text("Song, artist, playlist…", color = Muted, style = MaterialTheme.typography.bodyLarge)
                }
                BasicTextField(
                    value = query,
                    onValueChange = { vm.query.value = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                    cursorBrush = SolidColor(Aqua),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Outlined.Close, "Clear", tint = Muted) }
            }
        }

        if (!online) {
            OfflineBanner()
            LazyColumn(contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding())) {
                if (query.isBlank()) {
                    item { CenterMessage("Offline, search looks through your downloaded music.") }
                } else if (local.isEmpty()) {
                    item { CenterMessage("Nothing found among your downloads") }
                }
                itemsIndexed(local, key = { i, t -> "$i:${t.id}" }) { i, t ->
                    TrackRow(
                        track = t, downloaded = true,
                        isCurrent = playerState.current?.id == t.id,
                        isPlaying = playerState.isPlaying,
                        onClick = { player.playQueue(local, i) },
                        actions = actions(t, true),
                    )
                }
            }
            return@Column
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SourceSwitch(source, onChange = vm::setSource)
        }
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NeonChip("Tracks", tab == 0, onClick = { tab = 0 })
            NeonChip("Playlists", tab == 1, onClick = { tab = 1 })
        }

        when {
            state.query.length < 2 -> CenterMessage(
                "Searching ${source.title}. You can also paste a YouTube Music or SoundCloud playlist link."
            )
            state.loading -> Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Aqua, modifier = Modifier.size(36.dp))
            }
            state.error != null -> CenterMessage(state.error ?: "") {
                NeonButton("Settings", onClick = onSettings, filled = false)
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(top = 4.dp, bottom = contentPadding.calculateBottomPadding() + 8.dp),
            ) {
                if (tab == 0) {
                    if (state.tracks.isEmpty()) item { CenterMessage("Nothing found") }
                    itemsIndexed(state.tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                        TrackRow(
                            track = t,
                            downloaded = t.id in downloadedIds,
                            isCurrent = playerState.current?.id == t.id,
                            isPlaying = playerState.isPlaying,
                            onClick = { keyboard?.hide(); player.playQueue(state.tracks, i) },
                            actions = actions(t, t.id in downloadedIds),
                        )
                    }
                } else {
                    if (state.playlists.isEmpty()) item { CenterMessage("No playlists found") }
                    items(state.playlists) { p ->
                        PlaylistRow(
                            playlist = p,
                            subtitle = "${p.owner} · ${p.trackCount} tracks",
                            onClick = { keyboard?.hide(); onOpenPlaylist(p.id) },
                        )
                    }
                }
            }
        }
    }
}
