package com.debox.app.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.debox.app.data.Recommender
import com.debox.app.data.Track

private val rowPadding = PaddingValues(horizontal = 32.dp)

fun LazyListScope.forYouTop(
    forYou: Recommender.ForYou,
    loading: Boolean,
    online: Boolean,
    currentId: String?,
    onPlay: (List<Track>, Int) -> Unit,
    onRefresh: () -> Unit,
) {
    if (online && forYou.mix.isNotEmpty()) {
        item(key = "fy_mix") { MixCard(forYou.mix, loading, onPlay = { onPlay(forYou.mix, 0) }, onRefresh = onRefresh) }
        item(key = "fy_mix_row") {
            LazyRow(contentPadding = rowPadding, horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 14.dp)) {
                itemsIndexed(forYou.mix, key = { i, t -> "mix$i:${t.id}" }) { i, t -> PlayingTile(t, t.id == currentId) { onPlay(forYou.mix, i) } }
            }
        }
    } else if (online && loading) {
        item(key = "fy_loading") {
            Row(Modifier.padding(horizontal = 32.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Aqua, strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text("Building your mix…", color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    } else if (forYou.notEnoughData) {
        item(key = "fy_hint") {
            Row(
                Modifier.padding(horizontal = 32.dp, vertical = 10.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp)).background(Card)
                    .border(1.dp, Stroke, RoundedCornerShape(22.dp)).padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.AutoAwesome, null, tint = Aqua)
                Spacer(Modifier.width(12.dp))
                Text(
                    "Listen to a few songs and click ♡ on the ones you love — DeBox will make a mix just for you.",
                    style = MaterialTheme.typography.bodyMedium, color = Muted,
                )
            }
        }
    }
    if (forYou.recent.isNotEmpty()) {
        item(key = "fy_recent_h") { SectionHeader("Jump back in", Modifier.padding(start = 12.dp)) }
        item(key = "fy_recent") {
            LazyRow(contentPadding = rowPadding, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                itemsIndexed(forYou.recent, key = { i, t -> "rec$i:${t.id}" }) { i, t -> PlayingTile(t, t.id == currentId) { onPlay(forYou.recent, i) } }
            }
        }
    }
}

fun LazyListScope.forYouArtists(forYou: Recommender.ForYou, onPlay: (List<Track>, Int) -> Unit) {
    forYou.artists.take(4).forEach { row ->
        item(key = "fy_a_h_${row.artist}") { SectionHeader("Because you like ${row.artist}", Modifier.padding(start = 12.dp)) }
        item(key = "fy_a_${row.artist}") {
            LazyRow(contentPadding = rowPadding, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                itemsIndexed(row.tracks, key = { i, t -> "a$i:${t.id}" }) { i, t -> TrackTile(t, onClick = { onPlay(row.tracks, i) }, size = 160.dp) }
            }
        }
    }
    if (forYou.discover.isNotEmpty()) {
        item(key = "fy_d_h") { SectionHeader("Discover something new", Modifier.padding(start = 12.dp)) }
        item(key = "fy_d") {
            LazyRow(contentPadding = rowPadding, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                itemsIndexed(forYou.discover, key = { i, t -> "d$i:${t.id}" }) { i, t -> TrackTile(t, onClick = { onPlay(forYou.discover, i) }, size = 160.dp) }
            }
        }
    }
}

@Composable
private fun PlayingTile(t: Track, playing: Boolean, onClick: () -> Unit) {
    Box {
        TrackTile(t, onClick = onClick, size = 160.dp)
        if (playing) {
            Box(
                Modifier.padding(8.dp).clip(RoundedCornerShape(8.dp)).background(Aqua)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) { Text("PLAYING", style = MaterialTheme.typography.labelSmall, color = Night) }
        }
    }
}

@Composable
private fun MixCard(mix: List<Track>, refreshing: Boolean, onPlay: () -> Unit, onRefresh: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 32.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(Haze.copy(alpha = 0.55f), Aqua.copy(alpha = 0.25f), Card)))
            .border(1.dp, Aqua.copy(alpha = 0.35f), RoundedCornerShape(28.dp))
            .clickable(onClick = onPlay)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val covers = mix.mapNotNull { it.artworkUrl }.distinct().take(4)
        Column(Modifier.size(140.dp).clip(RoundedCornerShape(20.dp))) {
            for (r in 0 until 2) Row(Modifier.weight(1f)) {
                for (col in 0 until 2) {
                    Artwork(covers.getOrNull(r * 2 + col) ?: covers.firstOrNull(), Modifier.weight(1f).fillMaxSize(), RoundedCornerShape(0.dp))
                }
            }
        }
        Spacer(Modifier.width(24.dp))
        Column(Modifier.weight(1f)) {
            Text("MADE FOR YOU", style = MaterialTheme.typography.labelSmall, color = Aqua)
            Text("Your daily mix", style = MaterialTheme.typography.headlineMedium)
            Text(
                mix.map { it.artist }.distinct().take(4).joinToString(", ") + " and more · ${mix.size} songs",
                style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onRefresh, enabled = !refreshing) {
            if (refreshing) CircularProgressIndicator(Modifier.size(18.dp), color = Aqua, strokeWidth = 2.dp)
            else Icon(Icons.Filled.Refresh, "New mix", tint = Muted)
        }
        Spacer(Modifier.width(8.dp))
        PlayBubble(size = 58.dp)
    }
}
