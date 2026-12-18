package com.debox.app.ui.library

import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.debox.app.container
import com.debox.app.data.UserMusic
import com.debox.app.ui.components.LikedSongsCard
import com.debox.app.ui.components.PlaylistNameDialog
import com.debox.app.ui.components.SectionHeader
import com.debox.app.ui.components.playlistSubtitle
import kotlinx.coroutines.launch

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.debox.app.AppContainer
import com.debox.app.data.LibraryRepository
import com.debox.app.data.Track
import com.debox.app.ui.LocalPlayer
import com.debox.app.ui.appViewModel
import com.debox.app.ui.components.CenterMessage
import com.debox.app.ui.components.NeonButton
import com.debox.app.ui.components.NeonChip
import com.debox.app.ui.components.OfflineBanner
import com.debox.app.ui.components.PlaylistRow
import com.debox.app.ui.components.ScreenHeader
import com.debox.app.ui.components.TrackRow
import com.debox.app.ui.components.rememberTrackActions
import com.debox.app.ui.theme.Aqua
import com.debox.app.ui.theme.Card
import com.debox.app.ui.theme.Haze
import com.debox.app.ui.theme.Muted
import com.debox.app.ui.theme.OnAqua
import com.debox.app.ui.theme.Stroke
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn

class LibraryViewModel(private val c: AppContainer) : ViewModel() {
    val playlists = c.library.playlists.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tracks = c.library.downloadedTracks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val online = c.connectivity.isOnline

    private val _device = MutableStateFlow<List<Track>?>(null)
    val device = _device.asStateFlow()
    private val _importing = MutableStateFlow(false)
    val importing = _importing.asStateFlow()

    fun loadDevice() {
        viewModelScope.launch {
            _device.value = runCatching { c.library.deviceTracks() }.getOrDefault(emptyList())
        }
    }

    fun import(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        _importing.value = true
        viewModelScope.launch {
            val n = c.library.importFiles(uris)
            _importing.value = false
            c.messages.tryEmit(
                if (n == uris.size) "Files imported: $n" else "Imported $n of ${uris.size}. Some files could not be read."
            )
        }
    }
}

private fun audioPermission() =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

@Composable
fun LibraryScreen(
    contentPadding: PaddingValues,
    onOpenPlaylist: (String) -> Unit,
    onSettings: () -> Unit,
    onImport: () -> Unit,
) {
    val vm = appViewModel { LibraryViewModel(it) }
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    val device by vm.device.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()
    val player = LocalPlayer.current
    val playerState by player.state.collectAsStateWithLifecycle()
    val actions = rememberTrackActions()
    val context = LocalContext.current
    val c = context.container
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var permissionDenied by rememberSaveable { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    if (creating) {
        PlaylistNameDialog(
            title = "New playlist", confirm = "Create",
            onDismiss = { creating = false },
            onConfirm = { name ->
                creating = false
                scope.launch {
                    val id = c.userMusic.createPlaylist(name)
                    onOpenPlaylist(id)
                }
            },
        )
    }

    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.import(uris)
    }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionDenied = !granted
        if (granted) vm.loadDevice()
    }

    LaunchedEffect(tab) {
        if (tab == 2 && device == null) {
            if (ContextCompat.checkSelfPermission(context, audioPermission()) == PackageManager.PERMISSION_GRANTED) {
                vm.loadDevice()
            } else {
                askPermission.launch(audioPermission())
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
    ) {
        item {
            ScreenHeader("My music", kicker = "Library") {
                IconButton(onClick = onSettings) {
                    Icon(Icons.Outlined.Settings, "Settings", tint = Muted)
                }
            }
        }
        if (!online) item { OfflineBanner() }

        // Import card
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(Aqua.copy(alpha = 0.18f), Haze.copy(alpha = 0.22f))))
                    .border(1.dp, Aqua.copy(alpha = 0.4f), RoundedCornerShape(24.dp))
                    .clickable(enabled = !importing) { pickFiles.launch(arrayOf("audio/*")) }
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(Aqua),
                    contentAlignment = Alignment.Center,
                ) {
                    if (importing) CircularProgressIndicator(Modifier.size(24.dp), color = OnAqua, strokeWidth = 2.dp)
                    else Icon(Icons.Outlined.FileUpload, null, tint = OnAqua)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (importing) "Importing…" else "Import audio files", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "MP3, M4A, FLAC, OGG, WAV from your phone — always offline",
                        style = MaterialTheme.typography.bodySmall, color = Muted,
                    )
                }
            }
        }

        // Playlist import from Spotify / YouTube Music / SoundCloud / CSV
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Card)
                    .border(1.dp, Stroke, RoundedCornerShape(24.dp))
                    .clickable(onClick = onImport)
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(Haze),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, null, tint = Color.White) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Import a playlist", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Spotify, YouTube Music, SoundCloud or a CSV/TXT list",
                        style = MaterialTheme.typography.bodySmall, color = Muted,
                    )
                }
            }
        }

        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { NeonChip("Playlists", tab == 0, onClick = { tab = 0 }) }
                item { NeonChip("Tracks", tab == 1, onClick = { tab = 1 }) }
                item { NeonChip("On phone", tab == 2, onClick = { tab = 2 }) }
            }
        }

        when (tab) {
            0 -> {
                val likedCount = playlists.firstOrNull { it.playlist.id == UserMusic.LIKED_ID }?.total ?: 0
                val own = playlists.filter { it.playlist.id.startsWith(UserMusic.USER_PREFIX) }
                val saved = playlists.filter { it.total > 0 && !UserMusic.isOwn(it.playlist.id) }
                item {
                    LikedSongsCard(
                        likedCount,
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        onClick = { onOpenPlaylist(UserMusic.LIKED_ID) },
                    )
                }
                item {
                    SectionHeader("Your playlists", trailing = {
                        TextButton(onClick = { creating = true }) {
                            Icon(Icons.Filled.Add, null, tint = Aqua, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("New", color = Aqua)
                        }
                    })
                }
                if (own.isEmpty()) item {
                    Text(
                        "Create a playlist with “New”, or add any song with ⋯ → “Add to playlist…”.",
                        color = Muted, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
                items(own, key = { it.playlist.id }) { p ->
                    PlaylistRow(
                        playlist = p.playlist.toPlaylist(p.total),
                        subtitle = playlistSubtitle(p),
                        onClick = { onOpenPlaylist(p.playlist.id) },
                    )
                }
                item { SectionHeader("Saved & offline") }
                if (saved.isEmpty()) item {
                    CenterMessage("Offline playlists will appear here. Open any playlist and tap the cloud-with-arrow button.")
                }
                items(saved, key = { it.playlist.id }) { p ->
                    PlaylistRow(
                        playlist = p.playlist.toPlaylist(p.total),
                        subtitle = playlistSubtitle(p),
                        onClick = { onOpenPlaylist(p.playlist.id) },
                    )
                }
            }
            1 -> {
                if (tracks.isEmpty()) {
                    item { CenterMessage("No downloaded tracks yet") }
                } else item {
                    PlayAllRow(
                        onPlay = { player.playQueue(tracks, 0) },
                        onShuffle = { player.playQueue(tracks.shuffled(), 0) },
                    )
                }
                itemsIndexed(tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                    TrackRow(
                        track = t, downloaded = true,
                        isCurrent = playerState.current?.id == t.id,
                        isPlaying = playerState.isPlaying,
                        onClick = { player.playQueue(tracks, i) },
                        actions = actions(t, true),
                    )
                }
            }
            else -> {
                val list = device
                when {
                    permissionDenied && list == null -> item {
                        CenterMessage("DeBox needs access to your music to show the songs on your phone.") {
                            NeonButton("Allow", onClick = { askPermission.launch(audioPermission()) })
                        }
                    }
                    list == null -> item {
                        Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Aqua)
                        }
                    }
                    list.isEmpty() -> item {
                        CenterMessage("No music found on this phone. Songs you download from the internet will show up here automatically.")
                    }
                    else -> {
                        item {
                            Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.PhoneAndroid, null, tint = Aqua, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("${list.size} songs on this device", style = MaterialTheme.typography.bodySmall, color = Muted)
                            }
                        }
                        item {
                            PlayAllRow(
                                onPlay = { player.playQueue(list, 0) },
                                onShuffle = { player.playQueue(list.shuffled(), 0) },
                            )
                        }
                        itemsIndexed(list, key = { i, t -> "$i:${t.id}" }) { i, t ->
                            TrackRow(
                                track = t, downloaded = true,
                                isCurrent = playerState.current?.id == t.id,
                                isPlaying = playerState.isPlaying,
                                onClick = { player.playQueue(list, i) },
                                actions = actions(t, true),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayAllRow(onPlay: () -> Unit, onShuffle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NeonButton("Play all", onClick = onPlay, modifier = Modifier.weight(1f))
        NeonButton(
            "Shuffle", onClick = onShuffle, modifier = Modifier.weight(1f), filled = false,
            leading = { Icon(Icons.Filled.Shuffle, null, tint = Aqua) },
        )
    }
}
