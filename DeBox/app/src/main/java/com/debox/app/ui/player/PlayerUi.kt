package com.debox.app.ui.player

import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import com.debox.app.ui.components.LikeButton
import com.debox.app.ui.components.LocalPlaylistPicker

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.debox.app.data.Source
import com.debox.app.data.title
import com.debox.app.data.formatDuration
import com.debox.app.player.PlayerConnection
import com.debox.app.player.PlayerState
import com.debox.app.ui.components.Artwork
import com.debox.app.ui.components.EqualizerBars
import com.debox.app.ui.components.SourceBadge
import com.debox.app.ui.theme.Aqua
import com.debox.app.ui.theme.AquaSoft
import com.debox.app.ui.theme.CardHigh
import com.debox.app.ui.theme.Haze
import com.debox.app.ui.theme.Muted
import com.debox.app.ui.theme.Night
import com.debox.app.ui.theme.OnAqua
import com.debox.app.ui.theme.Stroke

/** "Vinyl" artwork that spins while playing. */
@Composable
private fun SpinningDisc(url: String?, playing: Boolean, size: Dp, periodMs: Int = 18000) {
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(playing) {
        if (playing) {
            while (true) {
                rotation.animateTo(rotation.value + 360f, tween(periodMs, easing = LinearEasing))
                rotation.snapTo(rotation.value % 360f)
            }
        }
    }
    Box(
        Modifier
            .size(size)
            .graphicsLayer { rotationZ = rotation.value },
        contentAlignment = Alignment.Center,
    ) {
        Artwork(url, Modifier.size(size), CircleShape)
        // Vinyl centre
        Box(
            Modifier
                .size(size * 0.16f)
                .clip(CircleShape)
                .background(Night)
                .border(2.dp, Aqua, CircleShape)
        )
    }
}

@Composable
fun MiniPlayer(state: PlayerState, player: PlayerConnection, onExpand: () -> Unit) {
    val track = state.current ?: return
    val progress = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.horizontalGradient(listOf(CardHigh, Color(0xFF181236))))
            .border(1.dp, Aqua.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
            .clickable(onClick = onExpand)
            .padding(start = 8.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Round artwork with a progress ring
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { progress },
                modifier = Modifier.size(50.dp),
                color = Aqua,
                trackColor = Stroke,
                strokeWidth = 2.5.dp,
            )
            SpinningDisc(track.artworkUrl, state.isPlaying, 42.dp, periodMs = 12000)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (track.source != Source.AUDIUS) {
                    SourceBadge(track.source)
                    Spacer(Modifier.width(6.dp))
                }
                Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        IconButton(onClick = player::previous) { Icon(Icons.Filled.SkipPrevious, "Back", tint = Color.White) }
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Aqua).clickable(onClick = player::togglePlay),
            contentAlignment = Alignment.Center,
        ) {
            if (state.isBuffering && !state.isPlaying) {
                CircularProgressIndicator(Modifier.size(20.dp), color = OnAqua, strokeWidth = 2.dp)
            } else {
                Icon(if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play/pause", tint = OnAqua)
            }
        }
        IconButton(onClick = player::next) { Icon(Icons.Filled.SkipNext, "Next", tint = Color.White) }
    }
}

@Composable
fun FullPlayer(state: PlayerState, player: PlayerConnection, onCollapse: () -> Unit) {
    val track = state.current ?: return
    var showQueue by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Night)
            .background(
                Brush.radialGradient(
                    listOf(Aqua.copy(alpha = 0.20f), Haze.copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(540f, 620f),
                    radius = 1100f,
                )
            )
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCollapse) {
                    Icon(Icons.Filled.KeyboardArrowDown, "Collapse", Modifier.size(32.dp), tint = Color.White)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (showQueue) "QUEUE" else "NOW PLAYING",
                        style = MaterialTheme.typography.labelSmall, color = Aqua,
                    )
                    Text(
                        track.source.title,
                        style = MaterialTheme.typography.bodySmall, color = Muted,
                    )
                }
                IconButton(onClick = { showQueue = !showQueue }) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, "Queue", tint = if (showQueue) Aqua else Color.White)
                }
            }

            if (showQueue) {
                val listState = rememberLazyListState()
                LaunchedEffect(Unit) { if (state.index > 0) listState.scrollToItem(state.index) }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
                    itemsIndexed(state.queue) { i, t ->
                        val current = i == state.index
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (current) AquaSoft else Color.Transparent)
                                .clickable { player.skipTo(i) }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Artwork(t.artworkUrl, Modifier.size(46.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    t.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = if (current) Aqua else Color.White,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (current) EqualizerBars(state.isPlaying)
                        }
                    }
                }
            } else {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val disc = minOf(maxWidth, maxHeight) * 0.86f
                    // Neon glow behind the vinyl
                    Box(
                        Modifier
                            .size(disc)
                            .drawBehind {
                                drawCircle(
                                    Brush.radialGradient(listOf(Aqua.copy(alpha = 0.45f), Color.Transparent)),
                                    radius = size.minDimension * 0.62f,
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(disc).clip(CircleShape).border(3.dp, Aqua.copy(alpha = 0.8f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            SpinningDisc(track.artworkUrl, state.isPlaying, disc)
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            val picker = LocalPlaylistPicker.current
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { picker.open(track) }) {
                    Icon(Icons.AutoMirrored.Filled.PlaylistAdd, "Add to playlist", tint = Muted)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        track.title, style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    )
                    Text(
                        track.artist, style = MaterialTheme.typography.titleMedium, color = Aqua,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                LikeButton(track)
            }
            Spacer(Modifier.height(14.dp))

            // Seek bar
            var dragging by remember { mutableStateOf<Float?>(null) }
            val duration = state.durationMs.coerceAtLeast(1)
            val position = dragging ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
            Slider(
                value = position,
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    dragging?.let { player.seekTo((it * duration).toLong()) }
                    dragging = null
                },
                colors = SliderDefaults.colors(
                    thumbColor = Aqua,
                    activeTrackColor = Aqua,
                    inactiveTrackColor = Stroke,
                ),
            )
            Row(Modifier.fillMaxWidth()) {
                val shownMs = if (dragging != null) (position * duration).toLong() else state.positionMs
                Text(formatDuration((shownMs / 1000).toInt()), color = Muted, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.weight(1f))
                Text(formatDuration((state.durationMs / 1000).toInt()), color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(10.dp))

            // Buttons
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = player::toggleShuffle) {
                    Icon(Icons.Filled.Shuffle, "Shuffle", tint = if (state.shuffle) Aqua else Muted)
                }
                IconButton(onClick = player::previous, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.SkipPrevious, "Back", Modifier.size(36.dp), tint = Color.White)
                }
                Box(
                    Modifier
                        .size(82.dp)
                        .drawBehind {
                            drawCircle(Brush.radialGradient(listOf(Aqua.copy(alpha = 0.5f), Color.Transparent)), radius = size.minDimension * 0.75f)
                        }
                        .clip(CircleShape)
                        .background(Aqua)
                        .clickable(onClick = player::togglePlay),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.isBuffering && !state.isPlaying) {
                        CircularProgressIndicator(Modifier.size(32.dp), color = OnAqua, strokeWidth = 3.dp)
                    } else {
                        Icon(
                            if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            "Play/pause", tint = OnAqua, modifier = Modifier.size(46.dp),
                        )
                    }
                }
                IconButton(onClick = player::next, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.SkipNext, "Next", Modifier.size(36.dp), tint = Color.White)
                }
                IconButton(onClick = player::cycleRepeat) {
                    Icon(
                        if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        "Repeat",
                        tint = if (state.repeatMode == Player.REPEAT_MODE_OFF) Muted else Aqua,
                    )
                }
            }
            Spacer(Modifier.height(26.dp))
        }
    }
}
