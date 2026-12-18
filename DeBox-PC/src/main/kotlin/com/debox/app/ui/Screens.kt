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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.debox.app.data.Library
import com.debox.app.data.Playlist
import com.debox.app.data.Source
import com.debox.app.data.Track
import com.debox.app.data.UserMusic
import com.debox.app.data.downloadable
import com.debox.app.data.formatDuration
import com.debox.app.data.friendly
import com.debox.app.data.sourceOfId
import com.debox.app.data.title
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.util.Calendar

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    in 18..22 -> "Good evening"
    else -> "Night wave"
}

@Composable
fun Loader(height: Int = 220) {
    Box(Modifier.fillMaxWidth().height(height.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Aqua)
    }
}

/** Native Windows "open file" dialog. */
fun pickFiles(title: String, multiple: Boolean, extensions: Set<String>?): List<File> {
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
    dialog.isMultipleMode = multiple
    if (extensions != null) {
        dialog.setFilenameFilter { _, name -> name.substringAfterLast('.', "").lowercase() in extensions }
        dialog.file = extensions.joinToString(";") { "*.$it" }
    }
    dialog.isVisible = true
    return dialog.files?.toList().orEmpty()
}

// ======================= HOME =======================

@Composable
fun HomeScreen() {
    val c = LocalApp.current
    val nav = LocalNav.current
    val m = LocalModels.current.home
    val source by c.settings.source.collectAsState()
    val account by c.settings.account.collectAsState()
    val online by c.isOnline.collectAsState()
    val downloads by c.library.playlists.collectAsState()
    val downloadedIds by c.library.downloadedIds.collectAsState()
    val pstate by c.player.state.collectAsState()
    val actions = rememberTrackActions()
    val scope = rememberCoroutineScope()
    val name = account?.name?.substringBefore(' ').orEmpty()

    val forYou by c.forYou.state.collectAsState()
    val forYouLoading by c.forYou.loading.collectAsState()

    LaunchedEffect(source, online) { if (online) m.ensureLoaded(source) }
    // Rebuild "For you" when it's old or you listened to enough new songs
    LaunchedEffect(online) { if (online) c.forYou.refresh() }

    LazyColumn(
        Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xFF15103A), 0.4f to Night)),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            Column(Modifier.padding(horizontal = 32.dp, vertical = 26.dp)) {
                Text(greeting() + if (name.isNotBlank()) "," else "", color = Muted, style = MaterialTheme.typography.bodyLarge)
                Text(name.ifBlank { "Let's find your sound" }, style = MaterialTheme.typography.displaySmall)
                Spacer(Modifier.height(16.dp))
                SourceSwitch(source, onChange = { scope.launch { c.settings.setSource(it) } })
            }
        }
        if (!online) item { OfflineBanner(Modifier.padding(horizontal = 16.dp)) }

        forYouTop(
            forYou, forYouLoading, online, pstate.current?.id,
            onPlay = { list, i -> c.player.playQueue(list, i) },
            onRefresh = { c.forYou.refresh(force = true) },
        )

        val offline = downloads.filter { it.total > 0 && (!UserMusic.isOwn(it.playlist.id) || it.downloaded > 0) }
        if (offline.isNotEmpty()) {
            item { SectionHeader("Your offline", Modifier.padding(start = 12.dp)) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(offline, key = { it.playlist.id }) { p ->
                        PlaylistTile(
                            p.playlist.toPlaylist(p.total),
                            onClick = { nav.go(Screen.PlaylistPage(p.playlist.id)) },
                            width = 160.dp,
                            subtitle = playlistSubtitle(p),
                        )
                    }
                }
            }
        }

        if (!online) return@LazyColumn
        forYouArtists(forYou, onPlay = { list, i -> c.player.playQueue(list, i) })

        if (source == Source.AUDIUS) {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 20.dp),
                ) {
                    items(GENRES) { (label, value) -> NeonChip(label, m.genre == value, onClick = { m.load(value) }) }
                }
            }
            when {
                m.loading && m.trending.isEmpty() -> item { Loader() }
                m.error != null && m.trending.isEmpty() -> item {
                    CenterMessage(m.error ?: "") { NeonButton("Try again", onClick = { m.load(m.genre) }) }
                }
                else -> {
                    item {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                            m.trending.firstOrNull()?.let { hero ->
                                HeroCard(hero, Modifier.weight(1f)) { c.player.playQueue(m.trending, 0) }
                            }
                            Column(Modifier.weight(1.2f)) {
                                Text("Chart of the week", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
                                m.trending.take(8).forEachIndexed { i, t ->
                                    TrackRow(
                                        t, t.id in downloadedIds, pstate.current?.id == t.id,
                                        onClick = { c.player.playQueue(m.trending, i) },
                                        actions = actions(t, t.id in downloadedIds),
                                        isPlaying = pstate.isPlaying, rank = i + 1,
                                    )
                                }
                            }
                        }
                    }
                    if (m.playlists.isNotEmpty()) {
                        item { SectionHeader("Playlists on fire", Modifier.padding(start = 12.dp)) }
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                items(m.playlists) { p -> PlaylistTile(p, onClick = { nav.go(Screen.PlaylistPage(p.id)) }, width = 170.dp) }
                            }
                        }
                    }
                    val more = m.trending.drop(8)
                    if (more.isNotEmpty()) {
                        item { SectionHeader("More from the wave", Modifier.padding(start = 12.dp)) }
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                itemsIndexed(more, key = { i, t -> "$i:${t.id}" }) { i, t ->
                                    TrackTile(t, onClick = { c.player.playQueue(m.trending, 8 + i) }, size = 160.dp)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Text(
                    "Music from ${source.title} · right-click ⋯ → “Download for offline” to keep a track",
                    style = MaterialTheme.typography.bodySmall, color = sourceColor(source),
                    modifier = Modifier.padding(horizontal = 32.dp, vertical = 10.dp),
                )
            }
            when {
                m.moodsLoading || m.moodsSource != source -> item { Loader() }
                m.moodsError != null -> item { CenterMessage(m.moodsError ?: "") { NeonButton("Try again", onClick = { m.loadMoods(source) }) } }
                else -> m.moods.forEach { (title, tracks) ->
                    item(key = "h_$title") { SectionHeader(title, Modifier.padding(start = 12.dp)) }
                    item(key = "r_$title") {
                        LazyRow(contentPadding = PaddingValues(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            itemsIndexed(tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                                TrackTile(t, onClick = { c.player.playQueue(tracks, i) }, size = 160.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroCard(track: Track, modifier: Modifier, onPlay: () -> Unit) {
    Box(
        modifier
            .height(360.dp)
            .clip(RoundedCornerShape(28.dp))
            .border(1.dp, Aqua.copy(alpha = 0.35f), RoundedCornerShape(28.dp))
            .clickable(onClick = onPlay)
            .pointerHoverIcon(PointerIcon.Hand),
    ) {
        Artwork(track.artworkUrl, Modifier.fillMaxSize(), RoundedCornerShape(28.dp))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.25f to Color.Transparent, 1f to Night.copy(alpha = 0.96f))))
        Box(
            Modifier.align(Alignment.TopStart).padding(18.dp).clip(RoundedCornerShape(50))
                .background(Night.copy(alpha = 0.7f)).border(1.dp, Aqua, RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 5.dp),
        ) { Text("#1 THIS WEEK", style = MaterialTheme.typography.labelSmall, color = Aqua) }
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = MaterialTheme.typography.bodyLarge, color = Muted, maxLines = 1)
            }
            PlayBubble(size = 58.dp)
        }
    }
}

// ======================= SEARCH =======================

@Composable
fun SearchScreen() {
    val c = LocalApp.current
    val nav = LocalNav.current
    val m = LocalModels.current.search
    val source by c.settings.source.collectAsState()
    val online by c.isOnline.collectAsState()
    val downloadedIds by c.library.downloadedIds.collectAsState()
    val pstate by c.player.state.collectAsState()
    val actions = rememberTrackActions()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(source) { m.rerun(source) }

    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp)) {
        ScreenHeader("Search", kicker = "Find your sound")
        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .height(54.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Card)
                .border(1.dp, if (m.query.isNotEmpty()) Aqua else Stroke, RoundedCornerShape(18.dp))
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Search, null, tint = Aqua)
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) {
                if (m.query.isEmpty()) Text("Song, artist, playlist — or paste a YouTube Music / SoundCloud link", color = Muted)
                BasicTextField(
                    value = m.query,
                    onValueChange = { m.onQuery(it, source) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                    cursorBrush = SolidColor(Aqua),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            if (m.query.isNotEmpty()) IconButton(onClick = { m.onQuery("", source) }) { Icon(Icons.Outlined.Close, "Clear", tint = Muted) }
        }
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            SourceSwitch(source, onChange = { scope.launch { c.settings.setSource(it) } })
            Spacer(Modifier.width(8.dp))
            NeonChip("Tracks", m.tab == 0, onClick = { m.tab = 0 })
            NeonChip("Playlists", m.tab == 1, onClick = { m.tab = 1 })
        }
        if (!online) OfflineBanner()

        when {
            m.loading -> Loader()
            m.error != null -> CenterMessage(m.error ?: "")
            m.searchedFor.isEmpty() -> CenterMessage(
                if (online) "Searching ${source.title}. You can also paste a playlist link." else "Offline, search looks through your downloads."
            )
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                if (m.tab == 0) {
                    if (m.tracks.isEmpty()) item { CenterMessage("Nothing found") }
                    itemsIndexed(m.tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                        TrackRow(
                            t, t.id in downloadedIds, pstate.current?.id == t.id,
                            onClick = { c.player.playQueue(m.tracks, i) },
                            actions = actions(t, t.id in downloadedIds),
                            isPlaying = pstate.isPlaying,
                        )
                    }
                } else {
                    if (m.playlists.isEmpty()) item { CenterMessage("No playlists found") }
                    items(m.playlists) { p ->
                        PlaylistRow(p, "${p.owner} · ${p.trackCount} tracks", onClick = { nav.go(Screen.PlaylistPage(p.id)) })
                    }
                }
            }
        }
    }
}

// ======================= LIBRARY =======================

@Composable
fun LibraryScreen() {
    val c = LocalApp.current
    val nav = LocalNav.current
    val playlists by c.library.playlists.collectAsState()
    val tracks by c.library.downloadedTracks.collectAsState()
    val pstate by c.player.state.collectAsState()
    val actions = rememberTrackActions()
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    var pcTracks by remember { mutableStateOf<List<Track>?>(null) }
    var importing by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }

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

    LaunchedEffect(tab) {
        if (tab == 2 && pcTracks == null) pcTracks = runCatching { c.library.pcTracks() }.getOrDefault(emptyList())
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 32.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { ScreenHeader("My music", kicker = "Library") }
        item {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ActionCard(
                    Icons.Outlined.FileUpload, if (importing) "Importing…" else "Import audio files",
                    "MP3, M4A, FLAC, OGG, WAV — copied to Music\\DeBox, always offline",
                    Modifier.weight(1f),
                ) {
                    if (importing) return@ActionCard
                    val files = pickFiles("Choose audio files", true, Library.AUDIO_EXT)
                    if (files.isNotEmpty()) {
                        importing = true
                        scope.launch {
                            val n = c.library.importFiles(files)
                            importing = false
                            c.messages.tryEmit(if (n == files.size) "Files imported: $n" else "Imported $n of ${files.size}")
                        }
                    }
                }
                ActionCard(
                    Icons.Outlined.CloudDownload, "Import a playlist",
                    "Spotify, YouTube Music, SoundCloud or a CSV/TXT list",
                    Modifier.weight(1f),
                ) { nav.root(Screen.Import) }
            }
        }
        item {
            Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NeonChip("Playlists", tab == 0, onClick = { tab = 0 })
                NeonChip("Tracks", tab == 1, onClick = { tab = 1 })
                NeonChip("On this PC", tab == 2, onClick = { tab = 2 })
            }
        }
        when (tab) {
            0 -> {
                val likedCount = playlists.firstOrNull { it.playlist.id == UserMusic.LIKED_ID }?.total ?: 0
                val own = playlists.filter { it.playlist.id.startsWith(UserMusic.USER_PREFIX) }
                val saved = playlists.filter { it.total > 0 && !UserMusic.isOwn(it.playlist.id) }
                item {
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        LikedSongsCard(likedCount, Modifier.weight(1f)) { nav.go(Screen.PlaylistPage(UserMusic.LIKED_ID)) }
                        ActionCard(Icons.Filled.Add, "New playlist", "Then add songs with ⋯ → “Add to playlist…”", Modifier.weight(1f)) { creating = true }
                    }
                }
                item { SectionHeader("Your playlists") }
                if (own.isEmpty()) item {
                    Text("No playlists yet — click “New playlist”.", color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp))
                }
                items(own, key = { it.playlist.id }) { p ->
                    PlaylistRow(p.playlist.toPlaylist(p.total), playlistSubtitle(p), onClick = { nav.go(Screen.PlaylistPage(p.playlist.id)) })
                }
                item { SectionHeader("Saved & offline") }
                if (saved.isEmpty()) item { CenterMessage("Offline playlists will appear here. Open any playlist and click the cloud button.") }
                items(saved, key = { it.playlist.id }) { p ->
                    PlaylistRow(p.playlist.toPlaylist(p.total), playlistSubtitle(p), onClick = { nav.go(Screen.PlaylistPage(p.playlist.id)) })
                }
            }
            1 -> {
                if (tracks.isEmpty()) item { CenterMessage("No downloaded tracks yet") }
                else item { PlayAllRow({ c.player.playQueue(tracks, 0) }, { c.player.playQueue(tracks, 0, shuffle = true) }) }
                itemsIndexed(tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                    TrackRow(t, true, pstate.current?.id == t.id, onClick = { c.player.playQueue(tracks, i) }, actions = actions(t, true), isPlaying = pstate.isPlaying)
                }
            }
            else -> {
                val list = pcTracks
                when {
                    list == null -> item { Loader(160) }
                    list.isEmpty() -> item { CenterMessage("No music found in your Music and Downloads folders.") }
                    else -> {
                        item {
                            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Computer, null, tint = Aqua, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("${list.size} songs in Music and Downloads", style = MaterialTheme.typography.bodySmall, color = Muted)
                            }
                        }
                        item { PlayAllRow({ c.player.playQueue(list, 0) }, { c.player.playQueue(list, 0, shuffle = true) }) }
                        itemsIndexed(list, key = { i, t -> "$i:${t.id}" }) { i, t ->
                            TrackRow(t, true, pstate.current?.id == t.id, onClick = { c.player.playQueue(list, i) }, actions = actions(t, true), isPlaying = pstate.isPlaying)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionCard(icon: ImageVector, title: String, subtitle: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Aqua.copy(alpha = 0.16f), Haze.copy(alpha = 0.2f))))
            .border(1.dp, Aqua.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(Aqua), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = OnAqua)
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}

@Composable
fun PlayAllRow(onPlay: () -> Unit, onShuffle: () -> Unit) {
    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NeonButton("Play all", onClick = onPlay)
        NeonButton("Shuffle", onClick = onShuffle, filled = false, leading = { Icon(Icons.Filled.Shuffle, null, tint = Aqua) })
    }
}

// ======================= PLAYLIST =======================

@Composable
fun PlaylistScreen(id: String) {
    val c = LocalApp.current
    val nav = LocalNav.current
    val libraryData by c.library.snapshot.collectAsState()
    val progress by c.library.playlists.collectAsState()
    val downloadedIds by c.library.downloadedIds.collectAsState()
    val pstate by c.player.state.collectAsState()
    val actions = rememberTrackActions()
    val scope = rememberCoroutineScope()
    val source = sourceOfId(id)
    val isOwn = UserMusic.isOwn(id)
    val isLiked = id == UserMusic.LIKED_ID
    val isLocalOnly = id.startsWith("__") || id.startsWith("import:") || isOwn
    var remote by remember(id) { mutableStateOf<Pair<Playlist, List<Track>>?>(null) }
    var loading by remember(id) { mutableStateOf(false) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deletingOwn by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    val saved = libraryData.playlists.firstOrNull { it.id == id }
    LaunchedEffect(id) {
        if (!isLocalOnly && c.online()) {
            loading = true
            try {
                val p = c.catalog.playlist(id)
                val t = c.catalog.playlistTracks(id)
                remote = p.copy(trackCount = t.size) to t
            } catch (e: Exception) {
                if (saved == null) error = e.friendly()
            } finally {
                loading = false
            }
        }
    }

    val localTracks = remember(libraryData, id) { c.library.playlistTracks(id) }
    val playlist: Playlist? = remote?.first ?: saved?.toPlaylist(localTracks.size)
    val tracks: List<Track> = remote?.second ?: localTracks
    val dl = progress.firstOrNull { it.playlist.id == id }
    val canDownload = id.startsWith("import:") || isOwn || (source.downloadable && !id.startsWith("__"))
    // Your own playlists always exist in the library: they count as "downloaded" only once a file is on this PC
    val dlShown = if (isOwn) dl?.takeIf { it.downloaded > 0 } else dl

    Box(Modifier.fillMaxSize()) {
        when {
            playlist == null && !isLocalOnly && (loading || (saved == null && error == null)) -> Loader()
            playlist == null -> CenterMessage(if (isLiked) "No liked songs yet. Click ♡ on any song." else error ?: "Playlist not found")
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Row(
                        Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFF1A1240), Night))).padding(32.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Artwork(playlist.artworkUrl, Modifier.size(220.dp).border(2.dp, Aqua.copy(alpha = 0.6f), RoundedCornerShape(28.dp)), RoundedCornerShape(28.dp))
                        Spacer(Modifier.width(28.dp))
                        Column(Modifier.weight(1f)) {
                            Text("PLAYLIST", style = MaterialTheme.typography.labelSmall, color = Aqua)
                            Text(playlist.name, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (playlist.owner.isNotBlank()) Text(playlist.owner, style = MaterialTheme.typography.titleMedium, color = Aqua)
                            Text(
                                "${tracks.size} tracks · ${formatDuration(tracks.sumOf { it.durationSec })}" +
                                    if (!isLocalOnly && source != Source.AUDIUS) " · ${source.title}" else "",
                                color = Muted, style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(18.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                NeonButton("Listen", onClick = { c.player.playQueue(tracks, 0) }, leading = { Icon(Icons.Filled.PlayArrow, null, tint = OnAqua) })
                                RoundAction(Icons.Filled.Shuffle, "Shuffle") { c.player.playQueue(tracks, 0, shuffle = true) }
                                if (canDownload) {
                                    val dl = dlShown
                                    when {
                                        dl != null && dl.isComplete -> RoundAction(Icons.Filled.CloudDone, "Remove from this PC", Aqua) { confirmDelete = true }
                                        dl != null -> Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(
                                                progress = { if (dl.total == 0) 0f else dl.downloaded.toFloat() / dl.total },
                                                color = Aqua, trackColor = Stroke, modifier = Modifier.size(46.dp), strokeWidth = 3.dp,
                                            )
                                            Text("${dl.downloaded}", style = MaterialTheme.typography.labelMedium, color = Aqua)
                                        }
                                        else -> RoundAction(Icons.Outlined.CloudDownload, "Download") {
                                            if (!c.online()) c.messages.tryEmit("No network")
                                            else scope.launch {
                                                c.downloads.downloadPlaylist(playlist, tracks)
                                                c.messages.tryEmit("Playlist is downloading for offline")
                                            }
                                        }
                                    }
                                }
                                if (dlShown != null && canDownload && !dlShown.isComplete) {
                                    TextButton(onClick = { confirmDelete = true }) { Text("Remove", color = Muted) }
                                }
                                if (isOwn && !isLiked) {
                                    Box {
                                        RoundAction(Icons.Filled.MoreVert, "More") { menu = true }
                                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                            DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; renaming = true })
                                            DropdownMenuItem(text = { Text("Delete playlist", color = Danger) }, onClick = { menu = false; deletingOwn = true })
                                        }
                                    }
                                }
                                if (!isOwn && (source == Source.SOUNDCLOUD || source == Source.YOUTUBE || source == Source.BANDCAMP)) {
                                    playlist.permalink?.let { link -> RoundAction(Icons.AutoMirrored.Filled.OpenInNew, "Open in ${source.title}") { openLink(link) } }
                                }
                            }
                        }
                    }
                }
                if (tracks.isEmpty()) item { CenterMessage("No tracks here yet") }
                itemsIndexed(tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                    TrackRow(
                        t, t.id in downloadedIds, pstate.current?.id == t.id,
                        onClick = { c.player.playQueue(tracks, i) },
                        actions = if (isOwn && !isLiked) {
                            actions(t, t.id in downloadedIds) + TrackAction("Remove from this playlist") {
                                scope.launch { c.userMusic.removeFromPlaylist(id, t.id); c.messages.tryEmit("Removed from this playlist") }
                            }
                        } else actions(t, t.id in downloadedIds),
                        isPlaying = pstate.isPlaying,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
            }
        }
        IconButton(
            onClick = { nav.back() },
            modifier = Modifier.padding(12.dp).size(42.dp).clip(CircleShape).background(Night.copy(alpha = 0.6f)),
        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
    }

    if (renaming) {
        PlaylistNameDialog(
            title = "Rename playlist", confirm = "Save", initial = playlist?.name.orEmpty(),
            onDismiss = { renaming = false },
            onConfirm = { name -> renaming = false; scope.launch { c.userMusic.rename(id, name) } },
        )
    }
    if (deletingOwn) {
        DeleteOwnPlaylistDialog(
            name = playlist?.name.orEmpty(),
            onDismiss = { deletingOwn = false },
            onConfirm = {
                deletingOwn = false
                scope.launch { c.library.deletePlaylist(id); c.messages.tryEmit("Playlist deleted"); nav.back() }
            },
        )
    }

    if (confirmDelete && isOwn) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = CardHigh,
            title = { Text("Remove downloads?") },
            text = { Text("The songs' files will be deleted from this PC. The playlist stays and plays online.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        tracks.filter { it.id in downloadedIds }.forEach { c.library.removeDownload(it.id) }
                        c.messages.tryEmit("Downloads removed. The playlist stays.")
                    }
                }) { Text("Remove", color = Aqua) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = Muted) } },
        )
    } else if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = CardHigh,
            title = { Text("Remove from this PC?") },
            text = { Text("This playlist's downloaded files will be deleted from your PC.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        c.library.deletePlaylist(id)
                        c.messages.tryEmit("Playlist removed from this PC")
                        if (isLocalOnly) nav.back()
                    }
                }) { Text("Delete", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = Muted) } },
        )
    }
}

@Composable
fun RoundAction(icon: ImageVector, label: String, tint: Color = Color.White, onClick: () -> Unit) {
    Box(
        Modifier
            .size(50.dp)
            .clip(CircleShape)
            .background(Card)
            .border(1.dp, if (tint == Aqua) Aqua else Stroke, CircleShape)
            .clickable(onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = tint) }
}
