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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.debox.app.data.AppPaths
import com.debox.app.data.ONLINE_SOURCES
import com.debox.app.data.SettingsRepository
import com.debox.app.data.friendly
import com.debox.app.data.title
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Aqua,
    unfocusedBorderColor = Stroke,
    cursorColor = Aqua,
    focusedLabelColor = Aqua,
    unfocusedLabelColor = Muted,
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
)

// ======================= IMPORT =======================

@Composable
fun ImportScreen() {
    val nav = LocalNav.current
    val m = LocalModels.current.import

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 32.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { ScreenHeader("Import a playlist", kicker = "Bring your music") }
        item {
            Column(Modifier.widthIn(max = 900.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Paste a Spotify, YouTube Music or SoundCloud playlist link — or a list of songs " +
                        "(one per line: “Artist - Title”). You can also pick a CSV/TXT file (Exportify, TuneMyMusic, Soundiiz).",
                    color = Muted, style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = m.input, onValueChange = { m.input = it },
                    label = { Text("Link or list") }, minLines = 2, maxLines = 8,
                    shape = RoundedCornerShape(16.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Search Spotify songs and lists in:", color = Muted, style = MaterialTheme.typography.bodySmall)
                    ONLINE_SOURCES.forEach { s -> NeonChip(s.title, m.target == s, onClick = { m.target = s }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NeonButton(if (m.running) "Searching…" else "Find songs", onClick = m::start, enabled = !m.running && m.input.isNotBlank())
                    NeonButton(
                        "Choose file", filled = false, enabled = !m.running,
                        onClick = { pickFiles("Choose a CSV or TXT file", false, setOf("csv", "txt")).firstOrNull()?.let { m.loadFile(it) } },
                        leading = { Icon(Icons.Outlined.Description, null, tint = Aqua) },
                    )
                }
                m.error?.let { Text(it, color = Danger, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        if (m.items.isNotEmpty()) {
            item {
                Column(Modifier.widthIn(max = 900.dp).padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val total = m.items.size
                    Text("Found ${m.found} of $total" + if (m.running) " · searching…" else "", style = MaterialTheme.typography.titleMedium)
                    if (m.running) {
                        LinearProgressIndicator(
                            progress = { if (total == 0) 0f else m.processed.toFloat() / total },
                            modifier = Modifier.fillMaxWidth(), color = Aqua, trackColor = Stroke,
                        )
                    }
                    OutlinedTextField(
                        value = m.name, onValueChange = { m.name = it }, label = { Text("Playlist name") }, singleLine = true,
                        shape = RoundedCornerShape(16.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NeonButton("Save & download", enabled = !m.running && m.found > 0, onClick = {
                            m.save(download = true) { id -> nav.root(Screen.Library); nav.go(Screen.PlaylistPage(id)) }
                        })
                        NeonButton("Just save", enabled = !m.running && m.found > 0, filled = false, onClick = {
                            m.save(download = false) { id -> nav.root(Screen.Library); nav.go(Screen.PlaylistPage(id)) }
                        })
                    }
                }
            }
            itemsIndexed(m.items) { i, item ->
                Row(
                    Modifier
                        .widthIn(max = 900.dp)
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Card)
                        .border(1.dp, Stroke, RoundedCornerShape(14.dp))
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                        when {
                            !item.done -> CircularProgressIndicator(Modifier.size(20.dp), color = Aqua, strokeWidth = 2.dp)
                            item.match != null -> Artwork(item.match.artworkUrl, Modifier.size(42.dp))
                            else -> Icon(Icons.AutoMirrored.Filled.HelpOutline, null, tint = Danger)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        val mt = item.match
                        if (mt != null) {
                            Text(mt.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${mt.artist} · ${mt.source.title}   (searched: ${item.query})", color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else {
                            Text(item.query, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (item.done) "Not found" else "Searching…", color = if (item.done) Danger else Muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (item.match != null) Icon(Icons.Filled.CheckCircle, null, tint = Aqua, modifier = Modifier.size(18.dp))
                    IconButton(onClick = { m.remove(i) }) { Icon(Icons.Filled.Close, "Remove", tint = Muted) }
                }
            }
        } else if (!m.running && m.error == null) {
            item { CenterMessage("Found songs will appear here.") }
        }
    }
}

// ======================= SETTINGS =======================

private fun formatBytes(b: Long): String = when {
    b >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", b / (1L shl 20).toDouble())
    else -> String.format(Locale.US, "%.0f KB", b / 1024.0)
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Column(
        Modifier
            .widthIn(max = 820.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Card)
            .border(1.dp, Stroke, RoundedCornerShape(22.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

@Composable
fun SettingsScreen() {
    val c = LocalApp.current
    val scope = rememberCoroutineScope()
    val account by c.settings.account.collectAsState()
    val source by c.settings.source.collectAsState()
    val syncStatus by c.cloudSync.status.collectAsState()
    val cfg = c.settings.config.value
    var apiKey by remember { mutableStateOf(cfg.apiKey) }
    var bearer by remember { mutableStateOf(cfg.bearer) }
    var host by remember { mutableStateOf(cfg.host) }
    var scId by remember { mutableStateOf(c.settings.scClientId.value) }
    var gId by remember { mutableStateOf(c.settings.googleClientId) }
    var gSecret by remember { mutableStateOf(c.settings.googleClientSecret) }
    var fbKey by remember { mutableStateOf(c.settings.current.value.firebaseApiKey) }
    var showSecrets by remember { mutableStateOf(false) }
    var storage by remember { mutableStateOf(0L) }
    var testing by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { storage = c.library.storageBytes() }
    val secret = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp).padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenHeader("Settings")

        Panel {
            Text("Account", style = MaterialTheme.typography.titleMedium)
            if (account != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(account?.photoUrl, account?.name ?: "", size = 50.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(account?.name.orEmpty(), style = MaterialTheme.typography.titleMedium)
                        Text(account?.email.orEmpty(), color = Muted)
                        Text(if (account?.provider == "google") "Google sign-in" else "Email sign-in", color = Aqua, style = MaterialTheme.typography.bodySmall)
                    }
                    NeonButton("Sign out", filled = false, onClick = { scope.launch { c.auth.logout(); c.settings.setSkipLogin(false) } },
                        leading = { Icon(Icons.AutoMirrored.Filled.Logout, null, tint = Aqua) })
                }
                Text(syncStatus, color = Aqua, style = MaterialTheme.typography.bodyMedium)
                NeonButton("Sync now", filled = false, onClick = { c.cloudSync.syncNow(); c.messages.tryEmit("Sync started") })
            } else {
                Text("You're using DeBox without an account. Sign in to sync playlists with your phone.", color = Muted)
                NeonButton("Sign in", onClick = { scope.launch { c.settings.setSkipLogin(false) } })
            }
        }

        Panel {
            Text("Music source", style = MaterialTheme.typography.titleMedium)
            SourceSwitch(source, onChange = { scope.launch { c.settings.setSource(it) } })
            Text("YouTube Music has the largest catalog. Search and the Wave page use the source you pick.", color = Muted, style = MaterialTheme.typography.bodySmall)
        }

        Panel {
            Text("Google sign-in on PC", style = MaterialTheme.typography.titleMedium)
            Text(
                "Needs a “Desktop app” OAuth client from Google Cloud (project debox-410a5 → Google Auth Platform → Clients → Create client → Desktop app). See README.",
                color = Muted, style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(gId, { gId = it }, label = { Text("Desktop client ID") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                gSecret, { gSecret = it }, label = { Text("Desktop client secret") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                visualTransformation = secret,
                trailingIcon = { IconButton(onClick = { showSecrets = !showSecrets }) { Icon(if (showSecrets) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null, tint = Muted) } },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(fbKey, { fbKey = it }, label = { Text("Firebase Web API key (only if sign-in says the key is refused)") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
            NeonButton("Save", filled = false, onClick = {
                scope.launch {
                    c.settings.setGoogleClient(gId, gSecret)
                    c.settings.setFirebaseApiKey(fbKey)
                    c.messages.tryEmit("Saved")
                }
            })
        }

        Panel {
            Text("Audius API", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(apiKey, { apiKey = it }, label = { Text("API key") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(bearer, { bearer = it }, label = { Text("Bearer token (optional)") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors(), visualTransformation = secret, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(host, { host = it }, label = { Text("API address") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                NeonButton(if (testing == "audius") "Checking…" else "Save & check", enabled = testing == null, onClick = {
                    testing = "audius"; result = null
                    scope.launch {
                        c.settings.saveApi(apiKey, bearer, host)
                        result = try { "✓ Audius works: ${c.api.trendingTracks().size} tracks" } catch (e: Exception) { "✗ " + e.friendly() }
                        testing = null
                    }
                })
                TextButton(onClick = {
                    scope.launch {
                        c.settings.resetApi()
                        apiKey = SettingsRepository.DEFAULT_API_KEY; bearer = ""; host = SettingsRepository.DEFAULT_HOST
                    }
                }) { Text("Restore default key", color = Muted) }
            }
        }

        Panel {
            Text("SoundCloud", style = MaterialTheme.typography.titleMedium, color = SoundCloudOrange)
            Text("The key is taken automatically from the SoundCloud website (unofficial). If SoundCloud stops working, refresh it.", color = Muted, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(scId, { scId = it }, label = { Text("client_id (filled in automatically)") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
            NeonButton(if (testing == "sc") "Checking…" else "Refresh key & check", enabled = testing == null, filled = false, onClick = {
                testing = "sc"; result = null
                scope.launch {
                    result = try {
                        scId = c.soundCloud.clientId(force = true)
                        "✓ SoundCloud works: ${c.soundCloud.searchTracks("music", limit = 5).size} tracks"
                    } catch (e: Exception) { "✗ " + e.friendly() }
                    testing = null
                }
            })
        }

        result?.let { Text(it, color = if (it.startsWith("✓")) Aqua else Danger) }

        Panel {
            Text("Storage", style = MaterialTheme.typography.titleMedium)
            Text("Music is saved to: ${AppPaths.music.absolutePath}", color = Muted)
            Text("DeBox uses: ${formatBytes(storage)}", color = Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NeonButton("Open folder", filled = false, onClick = { runCatching { java.awt.Desktop.getDesktop().open(AppPaths.music) } })
                NeonButton("Delete all downloads", filled = false, onClick = { confirmClear = true })
            }
        }
        c.player.loadError?.let { Text(it, color = Danger) }
        Text("DeBox 2.4 for Windows · YouTube Music, SoundCloud, Audius, Bandcamp", color = Muted, style = MaterialTheme.typography.bodySmall)
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = CardHigh,
            title = { Text("Delete all downloads?") },
            text = { Text("All offline music and imported files will be removed from DeBox.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch { c.library.clearAll(); storage = c.library.storageBytes(); c.messages.tryEmit("All downloads deleted") }
                }) { Text("Delete", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel", color = Muted) } },
        )
    }
}

// ======================= SIGN IN =======================

@Composable
fun AuthScreen() {
    val c = LocalApp.current
    val scope = rememberCoroutineScope()
    var isRegister by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var askGoogle by remember { mutableStateOf(false) }
    var gId by remember { mutableStateOf(c.settings.googleClientId) }
    var gSecret by remember { mutableStateOf(c.settings.googleClientSecret) }

    fun google() {
        error = null; loading = true
        scope.launch {
            val r = c.auth.signInWithGoogle()
            loading = false
            val e = r.exceptionOrNull()
            if (e?.message == "GOOGLE_NOT_CONFIGURED") askGoogle = true
            else if (e != null) error = e.message ?: "Google error"
        }
    }

    Row(Modifier.fillMaxSize()) {
        // Left: brand
        Box(
            Modifier.weight(1f).fillMaxSize()
                .background(Brush.radialGradient(listOf(Aqua.copy(alpha = 0.25f), Haze.copy(alpha = 0.15f), Night), radius = 1200f)),
            contentAlignment = Alignment.CenterStart,
        ) {
            Column(Modifier.padding(64.dp)) {
                DeBoxWordmark(64)
                Spacer(Modifier.height(12.dp))
                Text("Your music.\nYour wave.", style = MaterialTheme.typography.displaySmall)
                Spacer(Modifier.height(12.dp))
                Text("YouTube Music, SoundCloud, Audius and Bandcamp in one player — synced with your phone.", color = Muted, fontSize = 16.sp)
            }
        }
        // Right: form
        Box(Modifier.width(480.dp).fillMaxSize().background(Sidebar), contentAlignment = Alignment.Center) {
            Column(Modifier.padding(40.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (isRegister) "Create account" else "Sign in", style = MaterialTheme.typography.headlineMedium)
                Text("Use the same account as on your phone to sync playlists.", color = Muted, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(50)).background(Color.White)
                        .clickable(enabled = !loading) { google() }.pointerHoverIcon(PointerIcon.Hand),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("G", color = Color(0xFF4285F4), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                    Spacer(Modifier.width(10.dp))
                    Text("Continue with Google", color = Night, style = MaterialTheme.typography.labelLarge)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HorizontalDivider(Modifier.weight(1f), color = Stroke)
                    Text("  or with email  ", color = Muted, style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider(Modifier.weight(1f), color = Stroke)
                }
                if (isRegister) OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(16.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                if (isRegister) OutlinedTextField(repeat, { repeat = it }, label = { Text("Repeat password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(16.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = Danger, style = MaterialTheme.typography.bodyMedium) }
                NeonButton(
                    if (loading) "Please wait…" else if (isRegister) "Create account" else "Sign in",
                    enabled = !loading, modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        error = null; loading = true
                        scope.launch {
                            val r = if (isRegister) c.auth.register(name, email, password, repeat) else c.auth.login(email, password)
                            loading = false
                            r.exceptionOrNull()?.let { error = it.message ?: "Error" }
                        }
                    },
                )
                TextButton(onClick = { isRegister = !isRegister; error = null }) {
                    Text(if (isRegister) "Already have an account? Sign in" else "No account? Sign up", color = Aqua)
                }
                TextButton(onClick = { scope.launch { c.settings.setSkipLogin(true) } }) {
                    Text("Continue without account", color = Muted)
                }
            }
        }
    }

    if (askGoogle) {
        AlertDialog(
            onDismissRequest = { askGoogle = false },
            containerColor = CardHigh,
            title = { Text("Google sign-in setup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "On a PC, Google sign-in needs a “Desktop app” OAuth client from Google Cloud " +
                            "(project debox-410a5 → Google Auth Platform → Clients → Create client → Desktop app). " +
                            "Paste its ID and secret here — this is needed only once.",
                        color = Muted, style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(gId, { gId = it }, label = { Text("Client ID") }, singleLine = true, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(gSecret, { gSecret = it }, label = { Text("Client secret") }, singleLine = true, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    askGoogle = false
                    scope.launch {
                        c.settings.setGoogleClient(gId, gSecret)
                        if (gId.isNotBlank()) google()
                    }
                }) { Text("Save & continue", color = Aqua) }
            },
            dismissButton = { TextButton(onClick = { askGoogle = false }) { Text("Cancel", color = Muted) } },
        )
    }
}

