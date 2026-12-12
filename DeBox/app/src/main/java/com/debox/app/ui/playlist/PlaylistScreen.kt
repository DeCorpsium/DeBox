package com.debox.app.ui.playlist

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.debox.app.AppContainer
import com.debox.app.data.LibraryRepository
import com.debox.app.data.Playlist
import com.debox.app.data.Track
import com.debox.app.data.formatDuration
import com.debox.app.data.friendly
import com.debox.app.ui.LocalPlayer
import com.debox.app.ui.appViewModel
import com.debox.app.ui.components.Artwork
import com.debox.app.ui.components.CenterMessage
import com.debox.app.ui.components.TrackRow
import com.debox.app.ui.components.rememberTrackActions
import com.debox.app.ui.theme.Surface2
import com.debox.app.ui.theme.TextSecondary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PlaylistViewModel(private val c: AppContainer, val id: String) : ViewModel() {
    data class UiState(
        val loading: Boolean = true,
        val playlist: Playlist? = null,
        val tracks: List<Track> = emptyList(),
        val error: String? = null,
        val fromCache: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    val download = c.library.observePlaylist(id)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val downloadedIds = c.library.downloadedIds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    val online = c.connectivity.isOnline

    private var localJob: kotlinx.coroutines.Job? = null

    init { load() }

    fun load() {
        localJob?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val isSingles = id == LibraryRepository.SINGLES_ID
            if (!isSingles && online.value) {
                try {
                    val p = c.api.playlist(id)
                    val tracks = c.api.playlistTracks(id)
                    _state.value = UiState(loading = false, playlist = p.copy(trackCount = tracks.size), tracks = tracks)
                    return@launch
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    if (loadLocal()) return@launch
                    _state.value = UiState(loading = false, error = e.friendly())
                    return@launch
                }
            }
            if (!loadLocal()) {
                _state.value = UiState(
                    loading = false,
                    error = if (isSingles) "Тут поки порожньо" else "Плейлист не завантажено, а мережі немає",
                )
            }
        }
    }

    /** Показуємо збережену копію: оновлюється наживо під час завантаження. */
    private suspend fun loadLocal(): Boolean {
        val saved = c.library.observePlaylist(id).first() ?: return false
        localJob?.cancel()
        localJob = viewModelScope.launch {
            c.library.observePlaylistTracks(id).collect { tracks ->
                _state.value = UiState(
                    loading = false,
                    playlist = saved.playlist.toPlaylist(tracks.size),
                    tracks = tracks,
                    fromCache = true,
                )
            }
        }
        return true
    }

    fun downloadAll() {
        val s = _state.value
        val p = s.playlist ?: return
        if (!online.value) {
            c.messages.tryEmit("Немає мережі")
            return
        }
        viewModelScope.launch {
            c.library.downloadPlaylist(p, s.tracks)
            c.messages.tryEmit("Плейлист завантажується для офлайн-прослуховування")
        }
    }

    fun removeDownload(onDone: () -> Unit) {
        viewModelScope.launch {
            c.library.deletePlaylist(id)
            c.messages.tryEmit("Плейлист видалено з пристрою")
            if (_state.value.fromCache) onDone()
        }
    }
}

@Composable
fun PlaylistScreen(id: String, contentPadding: PaddingValues, onBack: () -> Unit) {
    val vm = appViewModel(key = "playlist_$id") { PlaylistViewModel(it, id) }
    val state by vm.state.collectAsStateWithLifecycle()
    val download by vm.download.collectAsStateWithLifecycle()
    val downloadedIds by vm.downloadedIds.collectAsStateWithLifecycle()
    val player = LocalPlayer.current
    val playerState by player.state.collectAsStateWithLifecycle()
    val actions = rememberTrackActions()
    var confirmDelete by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
        }

        val playlist = state.playlist
        when {
            state.loading && playlist == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
            playlist == null -> CenterMessage(state.error ?: "Помилка") {
                Button(onClick = vm::load) { Text("Спробувати знову") }
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
            ) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Artwork(playlist.artworkUrl, Modifier.size(230.dp), RoundedCornerShape(8.dp))
                        Spacer(Modifier.height(18.dp))
                        Text(
                            playlist.name, style = MaterialTheme.typography.headlineMedium,
                            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        if (playlist.owner.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(playlist.owner, style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.height(4.dp))
                        val totalSec = state.tracks.sumOf { it.durationSec }
                        Text(
                            "Плейлист • ${state.tracks.size} треків • ${formatDuration(totalSec)}",
                            color = TextSecondary, style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(18.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            DownloadButton(
                                downloaded = download?.downloaded ?: 0,
                                total = download?.total ?: 0,
                                saved = download != null,
                                onDownload = vm::downloadAll,
                                onDelete = { confirmDelete = true },
                            )
                            FilledIconButton(
                                onClick = { player.playQueue(state.tracks, 0) },
                                modifier = Modifier.size(64.dp),
                                shape = CircleShape,
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = Color.White, contentColor = Color.Black,
                                ),
                            ) { Icon(Icons.Filled.PlayArrow, "Грати", Modifier.size(36.dp)) }
                            FilledIconButton(
                                onClick = { player.playQueue(state.tracks.shuffled(), 0) },
                                modifier = Modifier.size(48.dp),
                                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Surface2),
                            ) { Icon(Icons.Filled.Shuffle, "Перемішати", tint = Color.White) }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
                if (state.tracks.isEmpty()) item { CenterMessage("У плейлисті немає треків") }
                itemsIndexed(state.tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                    val isDl = t.id in downloadedIds
                    TrackRow(
                        track = t,
                        downloaded = isDl,
                        isCurrent = playerState.current?.id == t.id,
                        onClick = { player.playQueue(state.tracks, i) },
                        actions = actions(t, isDl),
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Видалити із завантажень?") },
            text = { Text("Треки цього плейлиста буде видалено з пристрою. Онлайн вони й надалі доступні.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.removeDownload(onBack) }) { Text("Видалити") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Скасувати") } },
        )
    }
}

@Composable
private fun DownloadButton(
    downloaded: Int,
    total: Int,
    saved: Boolean,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp)) {
        when {
            saved && total > 0 && downloaded >= total -> {
                FilledIconButton(
                    onClick = onDelete, modifier = Modifier.size(48.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Surface2),
                ) { Icon(Icons.Filled.DownloadDone, "Завантажено", tint = Color.White) }
                Text("Офлайн", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            saved -> {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                    CircularProgressIndicator(
                        progress = { if (total == 0) 0f else downloaded.toFloat() / total },
                        color = Color.White,
                        trackColor = Surface2,
                        modifier = Modifier.size(44.dp),
                    )
                    IconButton(onClick = onDelete) {
                        Text("$downloaded", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text("$downloaded/$total", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            else -> {
                FilledIconButton(
                    onClick = onDownload, modifier = Modifier.size(48.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Surface2),
                ) { Icon(Icons.Outlined.Download, "Завантажити", tint = Color.White) }
                Text("Завантажити", style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1)
            }
        }
    }
}
