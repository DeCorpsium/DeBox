package com.debox.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.debox.app.data.formatDuration
import com.debox.app.player.PlayerConnection
import com.debox.app.player.PlayerState
import com.debox.app.ui.components.Artwork
import com.debox.app.ui.theme.DeBoxRed
import com.debox.app.ui.theme.Surface2
import com.debox.app.ui.theme.TextSecondary

@Composable
fun MiniPlayer(state: PlayerState, player: PlayerConnection, onExpand: () -> Unit) {
    val track = state.current ?: return
    Column(
        Modifier
            .fillMaxWidth()
            .background(Surface2)
            .clickable(onClick = onExpand),
    ) {
        val progress = if (state.durationMs > 0) state.positionMs.toFloat() / state.durationMs else 0f
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(2.dp),
            color = Color.White,
            trackColor = Color(0xFF444444),
            drawStopIndicator = {},
        )
        Row(
            Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(track.artworkUrl, Modifier.size(44.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
            PlayPauseIcon(state, player, size = 48)
            IconButton(onClick = player::next) { Icon(Icons.Filled.SkipNext, "Далі") }
        }
    }
}

@Composable
private fun PlayPauseIcon(state: PlayerState, player: PlayerConnection, size: Int) {
    IconButton(onClick = player::togglePlay, modifier = Modifier.size(size.dp)) {
        if (state.isBuffering && !state.isPlaying) {
            CircularProgressIndicator(Modifier.size((size / 2).dp), color = Color.White, strokeWidth = 2.dp)
        } else {
            Icon(if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Грати/пауза")
        }
    }
}

@Composable
fun FullPlayer(state: PlayerState, player: PlayerConnection, onCollapse: () -> Unit) {
    val track = state.current ?: return
    var showQueue by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF2B2B2B), Color.Black)))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCollapse) { Icon(Icons.Filled.KeyboardArrowDown, "Згорнути", Modifier.size(32.dp)) }
                Spacer(Modifier.weight(1f))
                Text(if (showQueue) "Черга" else "Зараз грає", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { showQueue = !showQueue }) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, "Черга", tint = if (showQueue) DeBoxRed else Color.White)
                }
            }

            if (showQueue) {
                val listState = rememberLazyListState()
                LaunchedEffect(Unit) { if (state.index > 0) listState.scrollToItem(state.index) }
                LazyColumn(Modifier.weight(1f), state = listState) {
                    itemsIndexed(state.queue) { i, t ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { player.skipTo(i) }
                                .background(if (i == state.index) Surface2 else Color.Transparent)
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Artwork(t.artworkUrl, Modifier.size(44.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    t.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = if (i == state.index) DeBoxRed else Color.White,
                                )
                                Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            } else {
                Spacer(Modifier.weight(0.5f))
                Artwork(
                    track.artworkUrl,
                    Modifier.fillMaxWidth().aspectRatio(1f),
                    RoundedCornerShape(12.dp),
                )
                Spacer(Modifier.weight(0.5f))
            }

            Spacer(Modifier.height(20.dp))
            Text(track.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, style = MaterialTheme.typography.titleMedium, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))

            // Повзунок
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
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color(0xFF555555),
                ),
            )
            Row(Modifier.fillMaxWidth()) {
                val shownMs = if (dragging != null) (position * duration).toLong() else state.positionMs
                Text(formatDuration((shownMs / 1000).toInt()), color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.weight(1f))
                Text(formatDuration((state.durationMs / 1000).toInt()), color = TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(12.dp))

            // Кнопки
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = player::toggleShuffle) {
                    Icon(Icons.Filled.Shuffle, "Перемішати", tint = if (state.shuffle) DeBoxRed else Color.White)
                }
                IconButton(onClick = player::previous, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.SkipPrevious, "Назад", Modifier.size(38.dp))
                }
                Box(
                    Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(onClick = player::togglePlay),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.isBuffering && !state.isPlaying) {
                        CircularProgressIndicator(Modifier.size(32.dp), color = Color.Black, strokeWidth = 3.dp)
                    } else {
                        Icon(
                            if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            "Грати/пауза", tint = Color.Black, modifier = Modifier.size(44.dp),
                        )
                    }
                }
                IconButton(onClick = player::next, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.SkipNext, "Далі", Modifier.size(38.dp))
                }
                IconButton(onClick = player::cycleRepeat) {
                    Icon(
                        if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        "Повтор",
                        tint = if (state.repeatMode == Player.REPEAT_MODE_OFF) Color.White else DeBoxRed,
                    )
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}
