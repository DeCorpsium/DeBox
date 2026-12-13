package com.debox.app.ui.importer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.debox.app.AppContainer
import com.debox.app.data.ONLINE_SOURCES
import com.debox.app.data.Source
import com.debox.app.data.Track
import com.debox.app.data.friendly
import com.debox.app.data.parseSongList
import com.debox.app.data.title
import com.debox.app.ui.appViewModel
import com.debox.app.ui.components.Artwork
import com.debox.app.ui.components.CenterMessage
import com.debox.app.ui.components.NeonButton
import com.debox.app.ui.components.NeonChip
import com.debox.app.ui.theme.Aqua
import com.debox.app.ui.theme.Card
import com.debox.app.ui.theme.Danger
import com.debox.app.ui.theme.Muted
import com.debox.app.ui.theme.Stroke
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** One import row: what we searched for and what we found. */
data class ImportItem(val query: String, val match: Track?, val done: Boolean)

class ImportViewModel(private val c: AppContainer) : ViewModel() {
    var input by mutableStateOf("")
    var name by mutableStateOf("")
    var target by mutableStateOf(Source.YOUTUBE)
    var running by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    val items = mutableStateListOf<ImportItem>()
    private var job: Job? = null

    val found get() = items.count { it.match != null }
    val processed get() = items.count { it.done }

    fun loadFile(uri: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    c.context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                }.getOrNull()
            }
            if (text == null) {
                error = "Could not read the file"
                return@launch
            }
            input = text.removePrefix("﻿")
            if (name.isBlank()) name = "Imported from file"
            start()
        }
    }

    fun start() {
        val text = input.trim()
        if (text.isEmpty()) return
        if (!c.connectivity.isOnline.value) {
            error = "Importing needs an internet connection"
            return
        }
        job?.cancel()
        items.clear()
        error = null
        running = true
        job = viewModelScope.launch {
            try {
                when {
                    // Ready tracks — no search needed
                    (text.contains("youtube.com/") || text.contains("youtu.be/")) && text.contains("list=") -> {
                        val (title, tracks) = c.newPipe.youTubePlaylistFromUrl(text.lines().first().trim())
                        if (name.isBlank()) name = title
                        items += tracks.map { ImportItem("${it.artist} ${it.title}", it, true) }
                    }
                    text.contains("soundcloud.com/") -> {
                        val tracks = c.soundCloud.resolveUrl(text.lines().first().trim())
                        if (name.isBlank()) name = "SoundCloud"
                        items += tracks.map { ImportItem("${it.artist} ${it.title}", it, true) }
                    }
                    // List of titles — search for each song
                    else -> {
                        val queries = if (c.spotify.isSpotify(text)) {
                            val (title, songs) = c.spotify.read(text.lines().first().trim())
                            if (name.isBlank()) name = title
                            songs
                        } else {
                            if (name.isBlank()) name = "My import"
                            parseSongList(text)
                        }
                        if (queries.isEmpty()) {
                            error = "No songs found. Paste a link or a list of “Artist - Title” lines."
                            return@launch
                        }
                        items += queries.map { ImportItem(it, null, false) }
                        val gate = Semaphore(4)
                        val src = target
                        val jobs = queries.mapIndexed { i, q ->
                            launch {
                                gate.withPermit {
                                    val match = c.catalog.match(src, q)
                                    if (i < items.size) items[i] = ImportItem(q, match, true)
                                }
                            }
                        }
                        jobs.forEach { it.join() }
                    }
                }
                if (items.isEmpty()) error = "The playlist is empty or private"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.friendly()
            } finally {
                running = false
            }
        }
    }

    fun remove(index: Int) {
        if (index in items.indices && !running) items.removeAt(index)
    }

    fun save(download: Boolean, onSaved: (String) -> Unit) {
        val tracks = items.mapNotNull { it.match }
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            val id = c.library.saveImported(name, tracks)
            if (download) {
                val playlist = c.library.observePlaylistOnce(id)
                if (playlist != null) c.library.downloadPlaylist(playlist, tracks)
                c.messages.tryEmit("Playlist saved, download started")
            } else {
                c.messages.tryEmit("Playlist saved")
            }
            onSaved(id)
        }
    }
}

@Composable
fun ImportScreen(contentPadding: PaddingValues, onBack: () -> Unit, onOpenPlaylist: (String) -> Unit) {
    val vm = appViewModel { ImportViewModel(it) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.loadFile(uri)
    }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Aqua,
        unfocusedBorderColor = Stroke,
        cursorColor = Aqua,
        focusedLabelColor = Aqua,
        unfocusedLabelColor = Muted,
    )

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
    ) {
        item {
            Row(Modifier.statusBarsPadding().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Text("Import a playlist", style = MaterialTheme.typography.titleLarge)
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Paste a Spotify, YouTube Music or SoundCloud playlist link — or a list of songs " +
                        "(one per line: “Artist - Title”). You can also pick a CSV/TXT file.",
                    color = Muted, style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = vm.input, onValueChange = { vm.input = it },
                    label = { Text("Link or list") },
                    minLines = 2, maxLines = 6,
                    shape = RoundedCornerShape(16.dp), colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Where to look for songs from Spotify and lists:", style = MaterialTheme.typography.bodySmall, color = Muted)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ONLINE_SOURCES) { s -> NeonChip(s.title, vm.target == s, onClick = { vm.target = s }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NeonButton(
                        if (vm.running) "Searching…" else "Find songs",
                        onClick = vm::start, enabled = !vm.running && vm.input.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    )
                    NeonButton(
                        "File", onClick = { pickFile.launch(arrayOf("text/*", "application/csv", "text/csv", "*/*")) },
                        filled = false, enabled = !vm.running,
                        leading = { Icon(Icons.Outlined.Description, null, tint = Aqua) },
                    )
                }
                vm.error?.let { Text(it, color = Danger, style = MaterialTheme.typography.bodyMedium) }
            }
        }

        if (vm.items.isNotEmpty()) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val total = vm.items.size
                    Text(
                        "Found ${vm.found} of $total" + if (vm.running) " · searching…" else "",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (vm.running) {
                        LinearProgressIndicator(
                            progress = { if (total == 0) 0f else vm.processed.toFloat() / total },
                            modifier = Modifier.fillMaxWidth(), color = Aqua, trackColor = Stroke,
                        )
                    }
                    OutlinedTextField(
                        value = vm.name, onValueChange = { vm.name = it },
                        label = { Text("Playlist name") }, singleLine = true,
                        shape = RoundedCornerShape(16.dp), colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NeonButton(
                            "Save & download", enabled = !vm.running && vm.found > 0,
                            onClick = { vm.save(download = true, onSaved = onOpenPlaylist) },
                            modifier = Modifier.weight(1f),
                        )
                        NeonButton(
                            "Just save", enabled = !vm.running && vm.found > 0, filled = false,
                            onClick = { vm.save(download = false, onSaved = onOpenPlaylist) },
                        )
                    }
                }
            }
            itemsIndexed(vm.items) { i, item -> ImportRow(item, onRemove = { vm.remove(i) }) }
        } else if (!vm.running && vm.error == null) {
            item { CenterMessage("Found songs will appear here.") }
        }
    }
}

@Composable
private fun ImportRow(item: ImportItem, onRemove: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Card)
            .border(1.dp, Stroke, RoundedCornerShape(16.dp))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            when {
                !item.done -> CircularProgressIndicator(Modifier.size(22.dp), color = Aqua, strokeWidth = 2.dp)
                item.match != null -> Artwork(item.match.artworkUrl, Modifier.size(44.dp))
                else -> Icon(Icons.Filled.HelpOutline, null, tint = Danger)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val m = item.match
            if (m != null) {
                Text(m.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${m.artist} · ${m.source.title}", style = MaterialTheme.typography.bodySmall,
                    color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(item.query, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (item.done) "Not found" else "Searching…",
                    style = MaterialTheme.typography.bodySmall, color = if (item.done) Danger else Muted,
                )
            }
        }
        if (item.match != null) Icon(Icons.Filled.CheckCircle, null, tint = Aqua, modifier = Modifier.size(18.dp))
        IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, "Remove", tint = Muted) }
    }
}
