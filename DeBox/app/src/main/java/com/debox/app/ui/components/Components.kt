package com.debox.app.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.debox.app.container
import com.debox.app.data.Playlist
import com.debox.app.data.ONLINE_SOURCES
import com.debox.app.data.Source
import com.debox.app.data.title
import com.debox.app.data.downloadable
import com.debox.app.data.Track
import com.debox.app.data.formatDuration
import com.debox.app.ui.theme.Aqua
import com.debox.app.ui.theme.AquaSoft
import com.debox.app.ui.theme.Card
import com.debox.app.ui.theme.CardHigh
import com.debox.app.ui.theme.Display
import com.debox.app.ui.theme.Muted
import com.debox.app.ui.theme.Night
import com.debox.app.ui.theme.OnAqua
import com.debox.app.ui.theme.SoundCloudOrange
import com.debox.app.ui.theme.YouTubeRed
import com.debox.app.ui.theme.BandcampBlue
import com.debox.app.ui.theme.Stroke
import kotlinx.coroutines.launch

@Composable
fun Artwork(url: String?, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(12.dp)) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(Brush.linearGradient(listOf(CardHigh, Card))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.MusicNote, null, tint = Stroke, modifier = Modifier.size(26.dp))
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

/** Wordmark: "De" in white + "Box" in neon. */
@Composable
fun DeBoxWordmark(fontSize: Int = 24) {
    Text(
        buildAnnotatedString {
            append("De")
            withStyle(SpanStyle(color = Aqua)) { append("Box") }
        },
        fontFamily = Display,
        fontWeight = FontWeight.ExtraBold,
        fontSize = fontSize.sp,
        color = Color.White,
        letterSpacing = (-0.8).sp,
    )
}

@Composable
fun Avatar(photoUrl: String?, name: String, size: Dp = 40.dp, onClick: (() -> Unit)? = null) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(AquaSoft)
            .border(1.5.dp, Aqua, CircleShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.take(1).uppercase().ifBlank { "D" },
            color = Aqua, fontFamily = Display, fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.4f).sp,
        )
        if (!photoUrl.isNullOrBlank()) {
            AsyncImage(
                model = photoUrl, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        }
    }
}

/** Screen title with a small "kicker" label above it. */
@Composable
fun ScreenHeader(
    title: String,
    kicker: String? = null,
    actions: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            if (kicker != null) {
                Text(kicker.uppercase(), style = MaterialTheme.typography.labelSmall, color = Aqua)
                Spacer(Modifier.height(2.dp))
            }
            Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 22.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 4.dp, height = 18.dp).clip(RoundedCornerShape(2.dp)).background(Aqua))
        Spacer(Modifier.width(10.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** Neon "pill" toggle. */
@Composable
fun NeonChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Aqua else Color.Transparent)
            .border(1.dp, if (selected) Aqua else Stroke, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) OnAqua else Color.White)
    }
}

fun sourceColor(s: Source): Color = when (s) {
    Source.SOUNDCLOUD -> SoundCloudOrange
    Source.YOUTUBE -> YouTubeRed
    Source.BANDCAMP -> BandcampBlue
    else -> Aqua
}

/** Music source switch (scrolls sideways). */
@Composable
fun SourceSwitch(source: Source, onChange: (Source) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .horizontalScroll(rememberScrollState())
            .clip(RoundedCornerShape(50))
            .background(Card)
            .border(1.dp, Stroke, RoundedCornerShape(50))
            .padding(4.dp),
    ) {
        ONLINE_SOURCES.forEach { s ->
            val selected = s == source
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (selected) sourceColor(s) else Color.Transparent)
                    .clickable { onChange(s) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(
                    s.title, style = MaterialTheme.typography.labelLarge,
                    color = if (selected) (if (s == Source.YOUTUBE) Color.White else OnAqua) else Muted,
                )
            }
        }
    }
}

@Composable
fun OfflineBanner(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(AquaSoft)
            .border(1.dp, Aqua.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.WifiOff, null, tint = Aqua)
        Spacer(Modifier.width(12.dp))
        Text("You're offline. Only music on this device will play.", style = MaterialTheme.typography.bodyLarge)
    }
}

/** Animated equalizer bars for the track that's playing. */
@Composable
fun EqualizerBars(playing: Boolean, modifier: Modifier = Modifier, color: Color = Aqua) {
    val t = rememberInfiniteTransition(label = "eq")
    val durations = listOf(420, 560, 380, 500)
    Row(modifier.height(16.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        durations.forEachIndexed { i, d ->
            val h by t.animateFloat(
                initialValue = 0.25f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(d), RepeatMode.Reverse), label = "bar$i",
            )
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight(if (playing) h else 0.3f)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        }
    }
}

@Composable
fun SourceBadge(source: Source) {
    val (label, color) = when (source) {
        Source.SOUNDCLOUD -> "SC" to SoundCloudOrange
        Source.YOUTUBE -> "YT" to YouTubeRed
        Source.BANDCAMP -> "BC" to BandcampBlue
        Source.LOCAL -> "FILE" to Muted
        Source.DEVICE -> "PHONE" to Muted
        Source.AUDIUS -> return
    }
    Text(
        label,
        color = color,
        fontSize = 9.sp,
        fontWeight = FontWeight.ExtraBold,
        modifier = Modifier
            .border(1.dp, color, RoundedCornerShape(4.dp))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

/** An action in the track menu. */
data class TrackAction(val label: String, val onClick: () -> Unit)

/** Track menu: play next, queue, download/remove, open in the source app. */
@Composable
fun rememberTrackActions(): (Track, Boolean) -> List<TrackAction> {
    val context = LocalContext.current
    val c = context.container
    val scope = rememberCoroutineScope()
    val picker = LocalPlaylistPicker.current
    val liked by c.userMusic.likedIds.collectAsState()
    return remember(c, scope, picker, liked) {
        { track: Track, downloaded: Boolean ->
            buildList {
                add(TrackAction("Play next") { c.player.playNext(track) })
                add(TrackAction("Add to queue") { c.player.addToQueue(track) })
                add(TrackAction(if (track.id in liked) "Remove from Liked songs" else "Like") {
                    scope.launch {
                        val now = c.userMusic.toggleLike(track)
                        c.messages.tryEmit(if (now) "Added to Liked songs" else "Removed from Liked songs")
                    }
                })
                add(TrackAction("Add to playlist…") { picker.open(track) })
                when (track.source) {
                    Source.AUDIUS, Source.SOUNDCLOUD, Source.YOUTUBE, Source.BANDCAMP -> if (downloaded) {
                        add(TrackAction("Remove from device") {
                            scope.launch { c.library.removeDownload(track.id); c.messages.tryEmit("Removed from device") }
                        })
                    } else {
                        add(TrackAction("Download for offline") {
                            if (!c.connectivity.isOnline.value) {
                                c.messages.tryEmit("No network")
                            } else {
                                scope.launch { c.library.downloadTrack(track); c.messages.tryEmit("Download started") }
                            }
                        })
                    }
                    Source.LOCAL -> add(TrackAction("Remove from library") {
                        scope.launch { c.library.deleteTrack(track.id); c.messages.tryEmit("File removed from DeBox") }
                    })
                    Source.DEVICE -> Unit
                }
                if (track.source == Source.SOUNDCLOUD || track.source == Source.YOUTUBE || track.source == Source.BANDCAMP) {
                    track.permalink?.let { link ->
                        add(TrackAction("Open in ${track.source.title}") {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        })
                    }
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
    isPlaying: Boolean = true,
    rank: Int? = null,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (isCurrent) AquaSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(start = 8.dp, top = 7.dp, bottom = 7.dp, end = 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (rank != null) {
            Text(
                "%02d".format(rank),
                fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp,
                color = if (rank <= 3) Aqua else Stroke,
                modifier = Modifier.width(36.dp),
            )
        }
        Box(contentAlignment = Alignment.Center) {
            Artwork(track.artworkUrl, Modifier.size(50.dp), RoundedCornerShape(12.dp))
            if (isCurrent) {
                Box(
                    Modifier.size(50.dp).clip(RoundedCornerShape(12.dp)).background(Night.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center,
                ) { EqualizerBars(isPlaying) }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isCurrent) Aqua else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (downloaded && track.source.downloadable) {
                    Icon(Icons.Filled.OfflinePin, "Offline", tint = Aqua, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                }
                if (track.source != Source.AUDIUS) {
                    SourceBadge(track.source)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    "${track.artist} · ${formatDuration(track.durationSec)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreHoriz, "More", tint = Muted)
            }
            DropdownMenu(
                expanded = menu,
                onDismissRequest = { menu = false },
                containerColor = CardHigh,
                shape = RoundedCornerShape(16.dp),
            ) {
                actions.forEach { a ->
                    DropdownMenuItem(text = { Text(a.label) }, onClick = { menu = false; a.onClick() })
                }
            }
        }
    }
}

/** Tall playlist card with the caption over the artwork. */
@Composable
fun PlaylistTile(
    playlist: Playlist,
    onClick: () -> Unit,
    width: Dp = 150.dp,
    subtitle: String? = null,
) {
    Box(
        modifier = Modifier
            .width(width)
            .height(width * 1.3f)
            .clip(RoundedCornerShape(22.dp))
            .border(1.dp, Stroke, RoundedCornerShape(22.dp))
            .clickable(onClick = onClick),
    ) {
        Artwork(playlist.artworkUrl, Modifier.fillMaxSize(), RoundedCornerShape(22.dp))
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.35f to Color.Transparent, 1f to Night.copy(alpha = 0.95f))
            )
        )
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
            Text(
                playlist.name, style = MaterialTheme.typography.titleSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle ?: playlist.owner,
                style = MaterialTheme.typography.bodySmall, color = Aqua,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Square track card with a "play" button. */
@Composable
fun TrackTile(track: Track, onClick: () -> Unit, size: Dp = 140.dp) {
    Column(Modifier.width(size).clickable(onClick = onClick)) {
        Box {
            Artwork(track.artworkUrl, Modifier.size(size), RoundedCornerShape(20.dp))
            PlayBubble(Modifier.align(Alignment.BottomEnd).padding(8.dp), size = 34.dp)
        }
        Spacer(Modifier.height(8.dp))
        Text(track.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(track.artist, style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun PlayBubble(modifier: Modifier = Modifier, size: Dp = 44.dp) {
    Box(
        modifier.size(size).clip(CircleShape).background(Aqua),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Filled.PlayArrow, null, tint = OnAqua, modifier = Modifier.size(size * 0.6f)) }
}

@Composable
fun PlaylistRow(playlist: Playlist, subtitle: String, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(playlist.artworkUrl, Modifier.size(58.dp), RoundedCornerShape(14.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (playlist.source == Source.SOUNDCLOUD) {
                    SourceBadge(Source.SOUNDCLOUD)
                    Spacer(Modifier.width(6.dp))
                }
                Text(playlist.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        Text(text, style = MaterialTheme.typography.bodyLarge, color = Muted, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(14.dp))
            action()
        }
    }
}

/** Neon pill button. */
@Composable
fun NeonButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = true,
    leading: (@Composable BoxScope.() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(50))
            .background(if (filled) (if (enabled) Aqua else Aqua.copy(alpha = 0.4f)) else Color.Transparent)
            .border(1.5.dp, if (filled) Color.Transparent else Aqua, RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leading != null) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center, content = leading)
            Spacer(Modifier.width(10.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (filled) OnAqua else Aqua)
    }
}
