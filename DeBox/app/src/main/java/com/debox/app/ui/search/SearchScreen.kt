package com.debox.app.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.debox.app.AppContainer
import com.debox.app.data.Playlist
import com.debox.app.data.Track
import com.debox.app.data.friendly
import com.debox.app.ui.LocalPlayer
import com.debox.app.ui.appViewModel
import com.debox.app.ui.components.CenterMessage
import com.debox.app.ui.components.OfflineBanner
import com.debox.app.ui.components.PlaylistRow
import com.debox.app.ui.components.TrackRow
import com.debox.app.ui.components.rememberTrackActions
import com.debox.app.ui.theme.Surface2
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

data class SearchState(
    val query: String = "",
    val loading: Boolean = false,
    val tracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val error: String? = null,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(private val c: AppContainer) : ViewModel() {
    val query = MutableStateFlow("")
    val online = c.connectivity.isOnline
    val downloadedIds = c.library.downloadedIds.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val results = combine(query.debounce(400).map { it.trim() }.distinctUntilChanged(), online) { q, on -> q to on }
        .distinctUntilChanged()
        .transformLatest { (q, on) ->
            if (q.length < 2 || !on) {
                emit(SearchState(query = q))
                return@transformLatest
            }
            emit(SearchState(query = q, loading = true))
            val result = try {
                coroutineScope {
                    val t = async { c.api.searchTracks(q) }
                    val p = async { runCatching { c.api.searchPlaylists(q) }.getOrDefault(emptyList()) }
                    SearchState(query = q, tracks = t.await(), playlists = p.await())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SearchState(query = q, error = e.friendly())
            }
            emit(result)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchState())

    /** Пошук серед завантажених треків (працює офлайн). */
    val localResults = combine(query, c.library.downloadedTracks) { q, list ->
        val s = q.trim()
        if (s.isEmpty()) emptyList()
        else list.filter { it.title.contains(s, ignoreCase = true) || it.artist.contains(s, ignoreCase = true) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}

@Composable
fun SearchScreen(contentPadding: PaddingValues, onOpenPlaylist: (String) -> Unit) {
    val vm = appViewModel { SearchViewModel(it) }
    val query by vm.query.collectAsStateWithLifecycle()
    val state by vm.results.collectAsStateWithLifecycle()
    val local by vm.localResults.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    val downloadedIds by vm.downloadedIds.collectAsStateWithLifecycle()
    val player = LocalPlayer.current
    val playerState by player.state.collectAsStateWithLifecycle()
    val actions = rememberTrackActions()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) { if (query.isEmpty()) runCatching { focus.requestFocus() } }

    Column(Modifier.fillMaxSize()) {
        TextField(
            value = query,
            onValueChange = { vm.query.value = it },
            placeholder = { Text("Пошук пісень, виконавців, плейлистів") },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Outlined.Close, "Очистити") }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Surface2,
                unfocusedContainerColor = Surface2,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                cursorColor = Color.White,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .focusRequester(focus),
        )

        if (!online) {
            OfflineBanner()
            LazyColumn(contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding())) {
                if (query.isBlank()) {
                    item { CenterMessage("Офлайн пошук працює серед завантажених треків.") }
                } else if (local.isEmpty()) {
                    item { CenterMessage("Серед завантажених нічого не знайдено") }
                }
                itemsIndexed(local, key = { i, t -> "$i:${t.id}" }) { i, t ->
                    TrackRow(
                        track = t, downloaded = true,
                        isCurrent = playerState.current?.id == t.id,
                        onClick = { player.playQueue(local, i) },
                        actions = actions(t, true),
                    )
                }
            }
            return@Column
        }

        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("Пісні", "Плейлисти").forEachIndexed { i, label ->
                FilterChip(
                    selected = tab == i,
                    onClick = { tab = i },
                    label = { Text(label) },
                    shape = RoundedCornerShape(8.dp),
                    border = null,
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Surface2,
                        labelColor = Color.White,
                        selectedContainerColor = Color.White,
                        selectedLabelColor = Color.Black,
                    ),
                )
            }
        }

        when {
            state.query.length < 2 -> CenterMessage("Почніть вводити назву пісні або виконавця. Музика — з каталогу Audius.")
            state.loading -> Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
            state.error != null -> CenterMessage(state.error ?: "")
            else -> LazyColumn(
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 8.dp),
            ) {
                if (tab == 0) {
                    if (state.tracks.isEmpty()) item { CenterMessage("Нічого не знайдено") }
                    itemsIndexed(state.tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                        TrackRow(
                            track = t,
                            downloaded = t.id in downloadedIds,
                            isCurrent = playerState.current?.id == t.id,
                            onClick = { keyboard?.hide(); player.playQueue(state.tracks, i) },
                            actions = actions(t, t.id in downloadedIds),
                        )
                    }
                } else {
                    if (state.playlists.isEmpty()) item { CenterMessage("Плейлистів не знайдено") }
                    items(state.playlists) { p ->
                        PlaylistRow(
                            playlist = p,
                            subtitle = "Плейлист • ${p.owner} • ${p.trackCount} треків",
                            onClick = { keyboard?.hide(); onOpenPlaylist(p.id) },
                        )
                    }
                }
            }
        }
    }
}
