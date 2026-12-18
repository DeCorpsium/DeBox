package com.debox.app.ui.playlist

import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import com.debox.app.data.DownloadWorker
import com.debox.app.data.UserMusic
import com.debox.app.ui.components.DeleteOwnPlaylistDialog
import com.debox.app.ui.components.PlaylistNameDialog
import com.debox.app.ui.components.TrackAction
import com.debox.app.ui.theme.Danger

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.debox.app.AppContainer
import com.debox.app.data.LibraryRepository
import com.debox.app.data.Playlist
import com.debox.app.data.Source
import com.debox.app.data.downloadable
import com.debox.app.data.title
import com.debox.app.data.Track
import com.debox.app.data.formatDuration
import com.debox.app.data.friendly
import com.debox.app.data.sourceOfId
import com.debox.app.ui.LocalPlayer
import com.debox.app.ui.appViewModel
import com.debox.app.ui.components.Artwork
import com.debox.app.ui.components.CenterMessage
import com.debox.app.ui.components.NeonButton
import com.debox.app.ui.components.TrackRow
import com.debox.app.ui.components.rememberTrackActions
import com.debox.app.ui.theme.Aqua
import com.debox.app.ui.theme.Card
import com.debox.app.ui.theme.CardHigh
import com.debox.app.ui.theme.Muted
import com.debox.app.ui.theme.Night
import com.debox.app.ui.theme.OnAqua
import com.debox.app.ui.theme.SoundCloudOrange
import com.debox.app.ui.theme.Stroke
import kotlinx.coroutines.Job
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

    val source: Source = sourceOfId(id)
    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    val download = c.library.observePlaylist(id)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val downloadedIds = c.library.downloadedIds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    val online = c.connectivity.isOnline

    private var localJob: Job? = null

    init { load() }

    /** Liked songs or a playlist you made. */
    val isOwn: Boolean = UserMusic.isOwn(id)
    val isLiked: Boolean = id == UserMusic.LIKED_ID

    private val isService get() = id == LibraryRepository.SINGLES_ID || id == LibraryRepository.IMPORTED_ID ||
        id.startsWith("import:") || isOwn

    /** Whether this playlist can be saved to the phone. */
    val canDownload: Boolean get() = id.startsWith("import:") || isOwn || source.downloadable && !isService

    fun rename(name: String) {
        viewModelScope.launch { c.userMusic.rename(id, name); loadLocal() }
    }

    fun deleteOwn(onDone: () -> Unit) {
        viewModelScope.launch {
            c.library.deletePlaylist(id)
            c.messages.tryEmit("Playlist deleted")
            onDone()
        }
    }

    fun removeFromPlaylist(t: Track) {
        viewModelScope.launch {
            c.userMusic.removeFromPlaylist(id, t.id)
            c.messages.tryEmit("Removed from this playlist")
        }
    }

    /** Your playlist: delete the downloaded files, keep the playlist. */
    fun removeOwnDownloads() {
        viewModelScope.launch {
            DownloadWorker.cancel(c.context, id)
            _state.value.tracks.filter { it.id in downloadedIds.value }.forEach { c.library.removeDownload(it.id) }
            c.messages.tryEmit("Downloads removed. The playlist stays.")
        }
    }

    fun load() {
        localJob?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            if (!isService && online.value) {
                try {
                    val (p, tracks) = c.catalog.playlist(id) to c.catalog.playlistTracks(id)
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
                    error = when {
                        isLiked -> "No liked songs yet. Tap ♡ on any song."
                        isService -> "Nothing here yet"
                        else -> "Playlist isn't downloaded and there's no network"
                    },
                )
            }
        }
    }

    /** Saved copy: updates live while downloading. */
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
        if (!canDownload) return
        if (!online.value) {
            c.messages.tryEmit("No network")
            return
        }
        viewModelScope.launch {
            c.library.downloadPlaylist(p, s.tracks)
            c.messages.tryEmit("Playlist is downloading for offline")
        }
    }

    fun removeDownload(onDone: () -> Unit) {
        viewModelScope.launch {
            c.library.deletePlaylist(id)
            c.messages.tryEmit("Playlist removed from device")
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
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deletingOwn by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        val playlist = state.playlist
        when {
            state.loading && playlist == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Aqua)
            }
            playlist == null -> Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp)) {
                CenterMessage(state.error ?: "Error") { NeonButton("Try again", onClick = vm::load) }
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
            ) {
                item {
                    // Header with a soft "glow" behind the artwork
                    Box(Modifier.fillMaxWidth()) {
                        Artwork(
                            playlist.artworkUrl,
                            Modifier.fillMaxWidth().height(330.dp),
                            RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp),
                        )
                        Box(
                            Modifier.fillMaxWidth().height(330.dp).background(
                                Brush.verticalGradient(0f to Night.copy(alpha = 0.35f), 0.55f to Night.copy(alpha = 0.6f), 1f to Night)
                            )
                        )
                        Column(
                            Modifier.fillMaxWidth().statusBarsPadding().padding(top = 64.dp, start = 24.dp, end = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Artwork(
                                playlist.artworkUrl,
                                Modifier.size(190.dp).border(2.dp, Aqua.copy(alpha = 0.6f), RoundedCornerShape(28.dp)),
                                RoundedCornerShape(28.dp),
                            )
                            Spacer(Modifier.height(18.dp))
                            Text(
                                playlist.name, style = MaterialTheme.typography.headlineMedium,
                                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            if (playlist.owner.isNotBlank()) {
                                Text(playlist.owner, style = MaterialTheme.typography.titleMedium, color = Aqua)
                            }
                            Spacer(Modifier.height(4.dp))
                            val totalSec = state.tracks.sumOf { it.durationSec }
                            Text(
                                "${state.tracks.size} tracks · ${formatDuration(totalSec)}" +
                                    if (vm.source != Source.AUDIUS && !vm.id.startsWith("import:") && !vm.id.startsWith("__")) " · ${vm.source.title}" else "",
                                color = Muted,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Play
                        Row(
                            Modifier
                                .weight(1f)
                                .height(54.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Aqua)
                                .clickable { player.playQueue(state.tracks, 0) },
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.PlayArrow, null, tint = OnAqua)
                            Spacer(Modifier.width(6.dp))
                            Text("Listen", style = MaterialTheme.typography.labelLarge, color = OnAqua)
                        }
                        RoundAction(Icons.Filled.Shuffle, "Shuffle") { player.playQueue(state.tracks.shuffled(), 0) }
                        if (vm.canDownload) {
                            DownloadAction(
                                downloaded = download?.downloaded ?: 0,
                                total = download?.total ?: 0,
                                saved = if (vm.isOwn) (download?.downloaded ?: 0) > 0 else download != null,
                                onDownload = vm::downloadAll,
                                onDelete = { confirmDelete = true },
                            )
                        }
                        if (vm.isOwn && !vm.isLiked) {
                            Box {
                                RoundAction(Icons.Filled.MoreVert, "More") { menu = true }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; renaming = true })
                                    DropdownMenuItem(text = { Text("Delete playlist", color = Danger) }, onClick = { menu = false; deletingOwn = true })
                                }
                            }
                        }
                        if (!vm.isOwn && (vm.source == Source.SOUNDCLOUD || vm.source == Source.YOUTUBE || vm.source == Source.BANDCAMP)) {
                            playlist.permalink?.let { link ->
                                RoundAction(Icons.AutoMirrored.Filled.OpenInNew, "Open in ${vm.source.title}") {
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
                                }
                            }
                        }
                    }
                }
                if (state.tracks.isEmpty()) item { CenterMessage("No tracks here yet") }
                itemsIndexed(state.tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                    val isDl = t.id in downloadedIds
                    TrackRow(
                        track = t,
                        downloaded = isDl,
                        isCurrent = playerState.current?.id == t.id,
                        isPlaying = playerState.isPlaying,
                        onClick = { player.playQueue(state.tracks, i) },
                        actions = if (vm.isOwn && !vm.isLiked) {
                            actions(t, isDl) + TrackAction("Remove from this playlist") { vm.removeFromPlaylist(t) }
                        } else actions(t, isDl),
                    )
                }
            }
        }

        // "Back" button above everything
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .statusBarsPadding()
                .padding(10.dp)
                .size(44.dp)
                .clip(CircleShape)
                .background(Night.copy(alpha = 0.6f)),
        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
    }

    if (renaming) {
        PlaylistNameDialog(
            title = "Rename playlist", confirm = "Save", initial = state.playlist?.name.orEmpty(),
            onDismiss = { renaming = false },
            onConfirm = { renaming = false; vm.rename(it) },
        )
    }
    if (deletingOwn) {
        DeleteOwnPlaylistDialog(
            name = state.playlist?.name.orEmpty(),
            onDismiss = { deletingOwn = false },
            onConfirm = { deletingOwn = false; vm.deleteOwn(onBack) },
        )
    }

    if (confirmDelete && vm.isOwn) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = CardHigh,
            title = { Text("Remove downloads?") },
            text = { Text("The songs' files will be removed from your phone. The playlist stays and plays online.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.removeOwnDownloads() }) { Text("Remove", color = Aqua) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = Muted) } },
        )
    } else if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = CardHigh,
            title = { Text("Remove from device?") },
            text = { Text("This playlist's files will be removed from your phone. It stays available online.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.removeDownload(onBack) }) { Text("Delete", color = Aqua) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = Muted) } },
        )
    }
}

@Composable
private fun RoundAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(54.dp)
            .clip(CircleShape)
            .background(Card)
            .border(1.dp, Stroke, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = Color.White) }
}

@Composable
private fun DownloadAction(
    downloaded: Int,
    total: Int,
    saved: Boolean,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    when {
        saved && total > 0 && downloaded >= total -> Box(
            Modifier.size(54.dp).clip(CircleShape).background(Aqua.copy(alpha = 0.16f))
                .border(1.dp, Aqua, CircleShape).clickable(onClick = onDelete),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.CloudDone, "Offline", tint = Aqua) }
        saved -> Box(
            Modifier.size(54.dp).clip(CircleShape).background(Card).clickable(onClick = onDelete),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                progress = { if (total == 0) 0f else downloaded.toFloat() / total },
                color = Aqua, trackColor = Stroke, modifier = Modifier.size(48.dp), strokeWidth = 3.dp,
            )
            Text("$downloaded", style = MaterialTheme.typography.labelMedium, color = Aqua)
        }
        else -> RoundAction(Icons.Outlined.CloudDownload, "Download", onDownload)
    }
}
