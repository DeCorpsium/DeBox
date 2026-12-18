package com.debox.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.debox.app.container
import com.debox.app.data.Track
import com.debox.app.data.UserMusic
import com.debox.app.data.db.PlaylistWithProgress
import com.debox.app.ui.theme.Aqua
import com.debox.app.ui.theme.Card
import com.debox.app.ui.theme.CardHigh
import com.debox.app.ui.theme.Danger
import com.debox.app.ui.theme.Haze
import com.debox.app.ui.theme.Muted
import com.debox.app.ui.theme.OnAqua
import com.debox.app.ui.theme.Stroke
import kotlinx.coroutines.launch

/** Which track the "Add to playlist" dialog is open for (one dialog for the whole app). */
@Stable
class PlaylistPicker {
    var track by mutableStateOf<Track?>(null)
    fun open(t: Track) { track = t }
}

val LocalPlaylistPicker = staticCompositionLocalOf { PlaylistPicker() }

/** Text under a playlist in lists. */
fun playlistSubtitle(p: PlaylistWithProgress): String {
    val id = p.playlist.id
    return when {
        id == com.debox.app.data.LibraryRepository.IMPORTED_ID -> "${p.total} files from your phone"
        UserMusic.isOwn(id) -> buildString {
            append(if (p.total == 1) "1 track" else "${p.total} tracks")
            if (p.isComplete) append(" · offline") else if (p.downloaded > 0) append(" · ${p.downloaded} offline")
        }
        p.isComplete -> "${p.total} tracks · offline"
        else -> "Downloading: ${p.downloaded} of ${p.total}"
    }
}

/** Heart button: like / unlike. */
@Composable
fun LikeButton(track: Track, modifier: Modifier = Modifier, size: Dp = 26.dp) {
    val c = LocalContext.current.container
    val liked by c.userMusic.likedIds.collectAsState()
    val scope = rememberCoroutineScope()
    val isLiked = track.id in liked
    IconButton(
        onClick = {
            scope.launch {
                val now = c.userMusic.toggleLike(track)
                c.messages.tryEmit(if (now) "Added to Liked songs" else "Removed from Liked songs")
            }
        },
        modifier = modifier,
    ) {
        Icon(
            if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            if (isLiked) "Unlike" else "Like",
            tint = if (isLiked) Aqua else Muted,
            modifier = Modifier.size(size),
        )
    }
}

@Composable
private fun dialogFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Aqua, unfocusedBorderColor = Stroke, cursorColor = Aqua,
    focusedLabelColor = Aqua, unfocusedLabelColor = Muted,
    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
)

/** Dialog asking for a playlist name (create / rename). */
@Composable
fun PlaylistNameDialog(
    title: String,
    confirm: String,
    initial: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardHigh,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(80) },
                label = { Text("Name") }, singleLine = true,
                shape = RoundedCornerShape(14.dp), colors = dialogFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text(confirm, color = Aqua) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted) } },
    )
}

/** Confirmation before deleting your playlist. */
@Composable
fun DeleteOwnPlaylistDialog(name: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardHigh,
        title = { Text("Delete “$name”?") },
        text = { Text("The playlist will be deleted on all your devices. Songs stay in Liked songs and other playlists.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Delete", color = Danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted) } },
    )
}

/** "Add to playlist" dialog — shown once in the main screen for whatever track [LocalPlaylistPicker] holds. */
@Composable
fun PlaylistPickerHost(picker: PlaylistPicker) {
    val track = picker.track ?: return
    val c = LocalContext.current.container
    val all by c.library.playlists.collectAsState(initial = emptyList())
    val own = all.filter { it.playlist.id.startsWith(UserMusic.USER_PREFIX) }
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }

    if (creating) {
        PlaylistNameDialog(
            title = "New playlist", confirm = "Create",
            onDismiss = { creating = false; picker.track = null },
            onConfirm = { name ->
                creating = false
                picker.track = null
                scope.launch {
                    c.userMusic.createPlaylist(name, track)
                    c.messages.tryEmit("Playlist “${name.trim()}” created")
                }
            },
        )
        return
    }

    AlertDialog(
        onDismissRequest = { picker.track = null },
        containerColor = CardHigh,
        title = {
            Column {
                Text("Add to playlist")
                Text(
                    "${track.title} · ${track.artist}", style = MaterialTheme.typography.bodySmall, color = Muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    PickerRow(
                        title = "New playlist", subtitle = null, artwork = null,
                        icon = { Icon(Icons.Filled.Add, null, tint = OnAqua) },
                        onClick = { creating = true },
                    )
                }
                items(own, key = { it.playlist.id }) { p ->
                    PickerRow(
                        title = p.playlist.name,
                        subtitle = if (p.total == 1) "1 track" else "${p.total} tracks",
                        artwork = p.playlist.toPlaylist(p.total).artworkUrl,
                        icon = null,
                        onClick = {
                            picker.track = null
                            scope.launch {
                                val added = c.userMusic.addToPlaylist(p.playlist.id, track)
                                c.messages.tryEmit(if (added) "Added to “${p.playlist.name}”" else "Already in “${p.playlist.name}”")
                            }
                        },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { picker.track = null }) { Text("Close", color = Muted) } },
    )
}

@Composable
private fun PickerRow(
    title: String,
    subtitle: String?,
    artwork: String?,
    icon: (@Composable () -> Unit)?,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Card)
            .border(1.dp, Stroke, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(Aqua), contentAlignment = Alignment.Center) { icon() }
        } else {
            Artwork(artwork, Modifier.size(44.dp), RoundedCornerShape(10.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            if (subtitle != null) Text(subtitle, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Big "Liked songs" card for the Library. */
@Composable
fun LikedSongsCard(count: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Haze, Aqua.copy(alpha = 0.55f))))
            .clickable(onClick = onClick)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Favorite, null, tint = Color.White)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(UserMusic.LIKED_NAME, style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text(
                if (count == 0) "Tap ♡ on any song" else if (count == 1) "1 song" else "$count songs",
                style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f),
            )
        }
    }
}
