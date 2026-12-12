package com.debox.app.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.debox.app.AppContainer
import com.debox.app.ui.LocalPlayer
import com.debox.app.ui.appViewModel
import com.debox.app.ui.components.CenterMessage
import com.debox.app.ui.components.DeBoxTopBar
import com.debox.app.ui.components.OfflineBanner
import com.debox.app.ui.components.PlaylistRow
import com.debox.app.ui.components.SectionTitle
import com.debox.app.ui.components.TrackRow
import com.debox.app.ui.components.rememberTrackActions
import com.debox.app.ui.theme.Surface2
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

class LibraryViewModel(c: AppContainer) : ViewModel() {
    val playlists = c.library.playlists.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tracks = c.library.downloadedTracks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val online = c.connectivity.isOnline
}

@Composable
fun LibraryScreen(
    contentPadding: PaddingValues,
    onOpenPlaylist: (String) -> Unit,
    onSettings: () -> Unit,
) {
    val vm = appViewModel { LibraryViewModel(it) }
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    val player = LocalPlayer.current
    val playerState by player.state.collectAsStateWithLifecycle()
    val actions = rememberTrackActions()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
    ) {
        item { DeBoxTopBar(onSearch = null, onSettings = onSettings) }
        if (!online) item { OfflineBanner() }
        item { SectionTitle("Бібліотека", subtitle = "Завантажено на пристрій") }
        item {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("Плейлисти", "Треки").forEachIndexed { i, label ->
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
        }

        if (tab == 0) {
            val visible = playlists.filter { it.total > 0 }
            if (visible.isEmpty()) {
                item {
                    CenterMessage(
                        "Тут з'являться плейлисти для офлайну. Відкрийте будь-який плейлист і натисніть «Завантажити»."
                    )
                }
            }
            items(visible, key = { it.playlist.id }) { p ->
                PlaylistRow(
                    playlist = p.playlist.toPlaylist(p.total),
                    subtitle = if (p.isComplete) "${p.total} треків • доступно офлайн"
                    else "Завантажується: ${p.downloaded} з ${p.total}",
                    onClick = { onOpenPlaylist(p.playlist.id) },
                )
            }
        } else {
            if (tracks.isEmpty()) {
                item { CenterMessage("Завантажених треків поки немає") }
            } else {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Button(onClick = { player.playQueue(tracks, 0) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.PlayArrow, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Грати все")
                        }
                        OutlinedButton(onClick = { player.playQueue(tracks.shuffled(), 0) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Shuffle, null, tint = Color.White)
                            Spacer(Modifier.width(6.dp))
                            Text("Перемішати", color = Color.White)
                        }
                    }
                }
            }
            itemsIndexed(tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                TrackRow(
                    track = t,
                    downloaded = true,
                    isCurrent = playerState.current?.id == t.id,
                    onClick = { player.playQueue(tracks, i) },
                    actions = actions(t, true),
                )
            }
        }
    }
}
