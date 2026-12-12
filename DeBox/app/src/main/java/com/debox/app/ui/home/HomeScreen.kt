package com.debox.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.debox.app.AppContainer
import com.debox.app.data.LibraryRepository
import com.debox.app.data.Playlist
import com.debox.app.data.Track
import com.debox.app.data.friendly
import com.debox.app.ui.appViewModel
import com.debox.app.ui.components.CenterMessage
import com.debox.app.ui.components.DeBoxTopBar
import com.debox.app.ui.components.OfflineBanner
import com.debox.app.ui.components.PlaylistCard
import com.debox.app.ui.components.SectionTitle
import com.debox.app.ui.components.TrackCard
import com.debox.app.ui.components.TrackRow
import com.debox.app.ui.components.rememberTrackActions
import com.debox.app.ui.theme.Surface2
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

val GENRES: List<Pair<String, String?>> = listOf(
    "Усе" to null,
    "Електроніка" to "Electronic",
    "Хіп-хоп" to "Hip-Hop/Rap",
    "Поп" to "Pop",
    "Рок" to "Rock",
    "Lo-Fi" to "Lo-Fi",
    "Альтернатива" to "Alternative",
    "R&B" to "R&B/Soul",
    "Ембієнт" to "Ambient",
    "Хаус" to "House",
)

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    data class UiState(
        val loading: Boolean = true,
        val genre: String? = null,
        val trending: List<Track> = emptyList(),
        val playlists: List<Playlist> = emptyList(),
        val error: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()
    val online = c.connectivity.isOnline
    val downloads = c.library.playlists.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val downloadedIds = c.library.downloadedIds.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private var job: Job? = null

    init {
        load(null)
        // Коли з'явилась мережа — підвантажуємо, якщо порожньо.
        viewModelScope.launch {
            online.drop(1).filter { it }.collect { if (_state.value.trending.isEmpty()) load(_state.value.genre) }
        }
        // Після зміни ключа API — перезавантажуємо.
        viewModelScope.launch {
            c.settings.config.drop(1).collect { load(_state.value.genre) }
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
}

@Composable
fun HomeScreen(
    contentPadding: PaddingValues,
    onOpenPlaylist: (String) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
) {
    val vm = appViewModel { HomeViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val downloadedIds by vm.downloadedIds.collectAsStateWithLifecycle()
    val player = com.debox.app.ui.LocalPlayer.current
    val playerState by player.state.collectAsStateWithLifecycle()
    val actions = rememberTrackActions()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
    ) {
        item { DeBoxTopBar(onSearch = onSearch, onSettings = onSettings) }

        if (!online) item { OfflineBanner() }

        if (online) item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 4.dp),
            ) {
                items(GENRES) { (label, value) ->
                    FilterChip(
                        selected = state.genre == value,
                        onClick = { vm.load(value) },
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
        }

        // Завантажене
        val visibleDownloads = downloads.filter { it.total > 0 }
        if (visibleDownloads.isNotEmpty()) {
            item { SectionTitle("Слухати офлайн", subtitle = "Ваші завантаження") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(visibleDownloads, key = { it.playlist.id }) { p ->
                        PlaylistCard(
                            playlist = p.playlist.toPlaylist(p.total),
                            subtitle = if (p.isComplete) "${p.total} треків • офлайн" else "Завантажено ${p.downloaded}/${p.total}",
                            onClick = { onOpenPlaylist(p.playlist.id) },
                            size = 140.dp,
                        )
                    }
                }
            }
        }

        if (online) {
            when {
                state.loading && state.trending.isEmpty() -> item {
                    Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color.White)
                    }
                }
                state.error != null && state.trending.isEmpty() -> item {
                    CenterMessage(state.error ?: "") {
                        Button(onClick = { vm.load(state.genre) }) { Text("Спробувати знову") }
                    }
                }
                else -> {
                    val quick = state.trending.take(20)
                    val more = state.trending.drop(20)
                    item { SectionTitle("Швидкий вибір", subtitle = "Тренди тижня") }
                    item {
                        LazyHorizontalGrid(
                            rows = GridCells.Fixed(4),
                            modifier = Modifier.fillMaxWidth().height(4 * 62.dp),
                        ) {
                            itemsIndexed(quick, key = { i, t -> "$i:${t.id}" }) { i, t ->
                                TrackRow(
                                    track = t,
                                    downloaded = t.id in downloadedIds,
                                    isCurrent = playerState.current?.id == t.id,
                                    onClick = { player.playQueue(state.trending, i) },
                                    actions = actions(t, t.id in downloadedIds),
                                    modifier = Modifier.width(320.dp).height(62.dp),
                                )
                            }
                        }
                    }
                    if (state.playlists.isNotEmpty()) {
                        item { SectionTitle("Популярні плейлисти") }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(state.playlists) { p ->
                                    PlaylistCard(p, onClick = { onOpenPlaylist(p.id) })
                                }
                            }
                        }
                    }
                    if (more.isNotEmpty()) {
                        item { SectionTitle("Більше хітів") }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                itemsIndexed(more, key = { i, t -> "$i:${t.id}" }) { i, t ->
                                    TrackCard(t, onClick = { player.playQueue(state.trending, 20 + i) })
                                }
                            }
                        }
                    }
                }
            }
        } else if (visibleDownloads.isEmpty()) {
            item {
                CenterMessage("Завантажених плейлистів ще немає. Під'єднайтеся до інтернету та завантажте музику.")
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}
