package com.debox.app.ui

import com.debox.app.data.UserMusic
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.debox.app.AppContainer
import com.debox.app.data.Source
import com.debox.app.data.formatDuration
import com.debox.app.data.title
import com.debox.app.player.REPEAT_OFF
import com.debox.app.player.REPEAT_ONE

val LocalApp = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }

/** Screens of the main area. */
sealed class Screen {
    data object Home : Screen()
    data object Search : Screen()
    data object Library : Screen()
    data object Import : Screen()
    data object Settings : Screen()
    data class PlaylistPage(val id: String) : Screen()
}

/** Simple back stack navigation. */
class Nav {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = stack.last()
    fun go(s: Screen) { if (stack.last() != s) stack.add(s) }
    fun root(s: Screen) { stack.clear(); stack.add(s) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.size - 1) }
}

val LocalNav = staticCompositionLocalOf<Nav> { error("Nav not provided") }

@Composable
fun App(c: AppContainer) {
    val account by c.settings.account.collectAsState()
    val settings by c.settings.current.collectAsState()
    CompositionLocalProvider(LocalApp provides c) {
        Box(Modifier.fillMaxSize().background(Night)) {
            if (account == null && !settings.skipLogin) AuthScreen() else MainLayout(c)
        }
    }
}

@Composable
private fun MainLayout(c: AppContainer) {
    val nav = remember { Nav() }
    val models = remember { Models(c) }
    val snackbar = remember { SnackbarHostState() }
    var queueOpen by remember { mutableStateOf(false) }
    val picker = remember { PlaylistPicker() }

    LaunchedEffect(Unit) {
        c.messages.collect { msg ->
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg)
        }
    }

    CompositionLocalProvider(LocalNav provides nav, LocalModels provides models, LocalPlaylistPicker provides picker) {
        PlaylistPickerHost(picker)
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                SideBar(nav)
                Box(Modifier.weight(1f).fillMaxHeight().background(Night)) {
                    when (val s = nav.current) {
                        Screen.Home -> HomeScreen()
                        Screen.Search -> SearchScreen()
                        Screen.Library -> LibraryScreen()
                        Screen.Import -> ImportScreen()
                        Screen.Settings -> SettingsScreen()
                        is Screen.PlaylistPage -> PlaylistScreen(s.id)
                    }
                    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp)) { data ->
                        Snackbar(snackbarData = data, containerColor = CardHigh, contentColor = Color.White, shape = RoundedCornerShape(14.dp))
                    }
                }
                AnimatedVisibility(
                    visible = queueOpen,
                    enter = slideInHorizontally { it },
                    exit = slideOutHorizontally { it },
                ) { QueuePanel(onClose = { queueOpen = false }) }
            }
            PlayerBar(queueOpen = queueOpen, onToggleQueue = { queueOpen = !queueOpen })
        }
    }
}

// ---------- Sidebar ----------

@Composable
private fun SideBar(nav: Nav) {
    val c = LocalApp.current
    val playlists by c.library.playlists.collectAsState()
    val account by c.settings.account.collectAsState()
    val activeDownload by c.downloads.active.collectAsState()
    val online by c.isOnline.collectAsState()
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    if (creating) {
        PlaylistNameDialog(
            title = "New playlist", confirm = "Create",
            onDismiss = { creating = false },
            onConfirm = { name ->
                creating = false
                scope.launch { nav.go(Screen.PlaylistPage(c.userMusic.createPlaylist(name))) }
            },
        )
    }

    Column(
        Modifier
            .width(250.dp)
            .fillMaxHeight()
            .background(Sidebar)
            .padding(vertical = 20.dp),
    ) {
        Box(Modifier.padding(horizontal = 22.dp)) { DeBoxWordmark(26) }
        Spacer(Modifier.height(24.dp))
        NavItem("Wave", Icons.Outlined.GraphicEq, nav.current == Screen.Home) { nav.root(Screen.Home) }
        NavItem("Search", Icons.Outlined.TravelExplore, nav.current == Screen.Search) { nav.root(Screen.Search) }
        NavItem("Library", Icons.Outlined.Explore, nav.current == Screen.Library) { nav.root(Screen.Library) }
        NavItem("Import a playlist", Icons.AutoMirrored.Outlined.PlaylistAdd, nav.current == Screen.Import) { nav.root(Screen.Import) }
        NavItem("Liked songs", Icons.Outlined.FavoriteBorder, (nav.current as? Screen.PlaylistPage)?.id == UserMusic.LIKED_ID) {
            nav.go(Screen.PlaylistPage(UserMusic.LIKED_ID))
        }

        Spacer(Modifier.height(18.dp))
        HorizontalDivider(Modifier.padding(horizontal = 22.dp), color = Stroke)
        Row(
            Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("YOUR PLAYLISTS", style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.weight(1f))
            IconButton(onClick = { creating = true }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Filled.Add, "New playlist", tint = Aqua, modifier = Modifier.size(20.dp))
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            val visible = playlists.filter { it.playlist.id.startsWith(UserMusic.USER_PREFIX) } +
                playlists.filter { it.total > 0 && !UserMusic.isOwn(it.playlist.id) }
            if (visible.isEmpty()) item {
                Text(
                    "Click + to create a playlist. Downloaded and imported playlists appear here too.",
                    style = MaterialTheme.typography.bodySmall, color = Muted,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                )
            }
            items(visible, key = { it.playlist.id }) { p ->
                val selected = (nav.current as? Screen.PlaylistPage)?.id == p.playlist.id
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 1.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) AquaSoft else Color.Transparent)
                        .clickable { nav.go(Screen.PlaylistPage(p.playlist.id)) }
                        .pointerHoverIcon(PointerIcon.Hand)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(p.playlist.artworkUrl, Modifier.size(34.dp), RoundedCornerShape(8.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.playlist.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            playlistSubtitle(p),
                            style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1,
                        )
                    }
                }
            }
        }

        if (activeDownload != null) {
            Row(Modifier.padding(horizontal = 22.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), color = Aqua, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    "Downloading: $activeDownload", style = MaterialTheme.typography.bodySmall, color = Muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!online) {
            Text(
                "Offline — only downloaded music plays",
                style = MaterialTheme.typography.bodySmall, color = Aqua,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
            )
        }

        // Account
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (nav.current == Screen.Settings) AquaSoft else Color.Transparent)
                .clickable { nav.root(Screen.Settings) }
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(account?.photoUrl, account?.name ?: "D", size = 36.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(account?.name ?: "Guest", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(account?.email ?: "Not signed in", style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Outlined.Settings, "Settings", tint = Muted)
        }
    }
}

@Composable
private fun NavItem(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg by animateColorAsState(
        when {
            selected -> Aqua
            hovered -> CardHigh
            else -> Color.Transparent
        },
        label = "nav",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (selected) OnAqua else Muted, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) OnAqua else Color.White)
    }
}

// ---------- Player bar ----------

@Composable
private fun PlayerBar(queueOpen: Boolean, onToggleQueue: () -> Unit) {
    val c = LocalApp.current
    val player = c.player
    val state by player.state.collectAsState()
    val track = state.current

    Row(
        Modifier
            .fillMaxWidth()
            .height(92.dp)
            .background(Card)
            .border(1.dp, Stroke)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Now playing
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            if (track != null) {
                Box(contentAlignment = Alignment.Center) {
                    Artwork(track.artworkUrl, Modifier.size(58.dp), RoundedCornerShape(12.dp))
                    if (state.isPlaying) {
                        Box(
                            Modifier.size(58.dp).clip(RoundedCornerShape(12.dp)).background(Night.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center,
                        ) { EqualizerBars(true) }
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f, fill = false)) {
                    Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (track.source != Source.AUDIUS) {
                            SourceBadge(track.source)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(track.artist, style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.width(6.dp))
                LikeButton(track, size = 22.dp)
                val picker = LocalPlaylistPicker.current
                IconButton(onClick = { picker.open(track) }) {
                    Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, "Add to playlist", tint = Muted, modifier = Modifier.size(22.dp))
                }
            } else {
                Text("Pick something to play", color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }

        // Controls + seek bar
        Column(Modifier.weight(1.3f), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = player::toggleShuffle) {
                    Icon(Icons.Filled.Shuffle, "Shuffle", tint = if (state.shuffle) Aqua else Muted)
                }
                IconButton(onClick = player::previous) { Icon(Icons.Filled.SkipPrevious, "Previous", Modifier.size(28.dp)) }
                Box(
                    Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Aqua)
                        .clickable(onClick = player::togglePlay)
                        .pointerHoverIcon(PointerIcon.Hand),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.isBuffering && !state.isPlaying && track != null) {
                        CircularProgressIndicator(Modifier.size(20.dp), color = OnAqua, strokeWidth = 2.dp)
                    } else {
                        Icon(if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play/pause", tint = OnAqua, modifier = Modifier.size(28.dp))
                    }
                }
                IconButton(onClick = player::next) { Icon(Icons.Filled.SkipNext, "Next", Modifier.size(28.dp)) }
                IconButton(onClick = player::cycleRepeat) {
                    Icon(
                        if (state.repeatMode == REPEAT_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        "Repeat", tint = if (state.repeatMode == REPEAT_OFF) Muted else Aqua,
                    )
                }
            }
            var dragging by remember { mutableStateOf<Float?>(null) }
            val duration = state.durationMs.coerceAtLeast(1)
            val position = dragging ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val shown = if (dragging != null) (position * duration).toLong() else state.positionMs
                Text(formatDuration((shown / 1000).toInt()), style = MaterialTheme.typography.bodySmall, color = Muted)
                Slider(
                    value = position,
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        dragging?.let { player.seekTo((it * duration).toLong()) }
                        dragging = null
                    },
                    enabled = track != null,
                    colors = SliderDefaults.colors(thumbColor = Aqua, activeTrackColor = Aqua, inactiveTrackColor = Stroke),
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp).height(20.dp),
                )
                Text(formatDuration((state.durationMs / 1000).toInt()), style = MaterialTheme.typography.bodySmall, color = Muted)
            }
        }

        // Volume + queue
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onToggleQueue) {
                Icon(Icons.AutoMirrored.Filled.QueueMusic, "Queue", tint = if (queueOpen) Aqua else Muted)
            }
            IconButton(onClick = { player.setVolume(if (state.volume > 0) 0 else 80) }) {
                Icon(
                    if (state.volume == 0) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    "Volume", tint = Muted,
                )
            }
            Slider(
                value = state.volume / 100f,
                onValueChange = { player.setVolume((it * 100).toInt()) },
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Stroke),
                modifier = Modifier.width(130.dp).height(20.dp),
            )
        }
    }
}

// ---------- Queue ----------

@Composable
private fun QueuePanel(onClose: () -> Unit) {
    val c = LocalApp.current
    val state by c.player.state.collectAsState()
    val listState = rememberLazyListState()
    LaunchedEffect(state.index) { if (state.index > 0) listState.animateScrollToItem(state.index) }

    Column(
        Modifier
            .width(330.dp)
            .fillMaxHeight()
            .background(Sidebar)
            .padding(vertical = 18.dp),
    ) {
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Queue", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            Text(
                "Close", color = Aqua, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clickable(onClick = onClose).pointerHoverIcon(PointerIcon.Hand),
            )
        }
        state.current?.let { Text(it.source.title, color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 18.dp)) }
        Spacer(Modifier.height(10.dp))
        if (state.queue.isEmpty()) {
            Text("The queue is empty.", color = Muted, modifier = Modifier.padding(18.dp))
        }
        LazyColumn(state = listState) {
            itemsIndexed(state.queue) { i, t ->
                val current = i == state.index
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (current) AquaSoft else Color.Transparent)
                        .clickable { c.player.skipTo(i) }
                        .pointerHoverIcon(PointerIcon.Hand)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(t.artworkUrl, Modifier.size(40.dp), RoundedCornerShape(8.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (current) Aqua else Color.White, style = MaterialTheme.typography.bodyMedium)
                        Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    if (current) EqualizerBars(state.isPlaying)
                }
            }
        }
    }
}
