package com.debox.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.debox.app.container
import com.debox.app.data.Playlist
import com.debox.app.data.Track
import com.debox.app.data.formatDuration
import com.debox.app.ui.theme.DeBoxRed
import com.debox.app.ui.theme.Surface2
import com.debox.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun Artwork(url: String?, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(4.dp)) {
    Box(
        modifier = modifier.clip(shape).background(Surface2),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.MusicNote, null, tint = Color(0xFF555555), modifier = Modifier.size(28.dp))
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun DeBoxLogo(size: Dp = 28.dp, textSize: Int = 22) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier.size(size).clip(CircleShape).background(DeBoxRed),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(size * 0.7f))
        }
        Spacer(Modifier.width(6.dp))
        Text(
            "DeBox",
            fontSize = textSize.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            letterSpacing = (-0.5).sp,
        )
    }
}

@Composable
fun DeBoxTopBar(onSearch: (() -> Unit)?, onSettings: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DeBoxLogo()
        Spacer(Modifier.weight(1f))
        if (onSearch != null) {
            IconButton(onClick = onSearch) { Icon(Icons.Outlined.Search, "Пошук") }
        }
        IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Налаштування") }
    }
}

@Composable
fun SectionTitle(text: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        if (subtitle != null) {
            Text(subtitle.uppercase(), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Text(text, style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
fun OfflineBanner(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Surface2)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.WifiOff, null, tint = TextSecondary)
        Spacer(Modifier.width(12.dp))
        Text(
            "Ви офлайн. Доступна лише завантажена музика.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** Дія в меню треку. */
data class TrackAction(val label: String, val onClick: () -> Unit)

/** Стандартне меню треку: грати далі, в чергу, завантажити/видалити. */
@Composable
fun rememberTrackActions(): (Track, Boolean) -> List<TrackAction> {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    return remember(c, scope) {
        { track: Track, downloaded: Boolean ->
            buildList {
                add(TrackAction("Грати наступним") { c.player.playNext(track) })
                add(TrackAction("Додати в чергу") { c.player.addToQueue(track) })
                if (downloaded) {
                    add(TrackAction("Видалити із завантажень") {
                        scope.launch { c.library.deleteTrack(track.id); c.messages.tryEmit("Видалено з пристрою") }
                    })
                } else {
                    add(TrackAction("Завантажити") {
                        if (!c.connectivity.isOnline.value) {
                            c.messages.tryEmit("Немає мережі")
                        } else {
                            scope.launch { c.library.downloadTrack(track); c.messages.tryEmit("Завантаження почалося") }
                        }
                    })
                }
            }
        }
    }
}

@Composable
fun TrackRow(
    track: Track,
    downloaded: Boolean,
    isCurrent: Boolean,
    onClick: () -> Unit,
    actions: List<TrackAction>,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
        } else {
            Artwork(track.artworkUrl, Modifier.size(48.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isCurrent) DeBoxRed else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (downloaded) {
                    Icon(
                        Icons.Filled.DownloadForOffline, "Завантажено",
                        tint = TextSecondary, modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    "${track.artist} • ${formatDuration(track.durationSec)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, "Більше", tint = TextSecondary)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                actions.forEach { a ->
                    DropdownMenuItem(text = { Text(a.label) }, onClick = { menu = false; a.onClick() })
                }
            }
        }
    }
}

@Composable
fun TrackCard(track: Track, onClick: () -> Unit, size: Dp = 150.dp) {
    Column(
        modifier = Modifier
            .width(size)
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick),
    ) {
        Artwork(track.artworkUrl, Modifier.size(size), RoundedCornerShape(6.dp))
        Spacer(Modifier.height(8.dp))
        Text(track.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            track.artist, style = MaterialTheme.typography.bodyMedium, color = TextSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun PlaylistCard(playlist: Playlist, onClick: () -> Unit, size: Dp = 160.dp, subtitle: String? = null) {
    Column(
        modifier = Modifier
            .width(size)
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick),
    ) {
        Artwork(playlist.artworkUrl, Modifier.size(size), RoundedCornerShape(6.dp))
        Spacer(Modifier.height(8.dp))
        Text(playlist.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            subtitle ?: "Плейлист • ${playlist.owner}",
            style = MaterialTheme.typography.bodyMedium, color = TextSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun PlaylistRow(playlist: Playlist, subtitle: String, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(playlist.artworkUrl, Modifier.size(56.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(playlist.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

@Composable
fun CenterMessage(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(
        modifier = modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = TextSecondary, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(12.dp))
            action()
        }
    }
}
