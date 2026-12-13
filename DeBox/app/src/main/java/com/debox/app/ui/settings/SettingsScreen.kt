package com.debox.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.debox.app.AppContainer
import com.debox.app.data.SettingsRepository
import com.debox.app.data.Source
import com.debox.app.data.friendly
import com.debox.app.ui.appViewModel
import com.debox.app.ui.components.Avatar
import com.debox.app.ui.components.NeonButton
import com.debox.app.ui.components.SourceSwitch
import com.debox.app.ui.theme.Aqua
import com.debox.app.ui.theme.Card
import com.debox.app.ui.theme.CardHigh
import com.debox.app.ui.theme.Danger
import com.debox.app.ui.theme.Muted
import com.debox.app.ui.theme.SoundCloudOrange
import com.debox.app.ui.theme.Stroke
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    private val cfg = c.settings.config.value
    var apiKey by mutableStateOf(cfg.apiKey)
    var bearer by mutableStateOf(cfg.bearer)
    var host by mutableStateOf(cfg.host)
    var scClientId by mutableStateOf(c.settings.scClientId.value)
    var googleClientId by mutableStateOf(c.settings.googleClientId.value)

    val user = c.auth.currentUser.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val source = c.settings.source

    var storage by mutableStateOf(0L)
        private set
    var testing by mutableStateOf<String?>(null)
        private set
    var audiusResult by mutableStateOf<String?>(null)
        private set
    var scResult by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch { storage = c.library.storageBytes() }
    }

    fun setSource(s: Source) = viewModelScope.launch { c.settings.setSource(s) }

    fun testAudius() {
        testing = "audius"
        audiusResult = null
        viewModelScope.launch {
            c.settings.saveApi(apiKey, bearer, host)
            audiusResult = try {
                "✓ Working: got ${c.api.trendingTracks().size} tracks"
            } catch (e: Exception) {
                "✗ " + e.friendly()
            }
            testing = null
        }
    }

    fun resetAudius() {
        viewModelScope.launch {
            c.settings.resetApi()
            apiKey = SettingsRepository.DEFAULT_API_KEY
            bearer = ""
            host = SettingsRepository.DEFAULT_HOST
            c.messages.tryEmit("Default Audius key restored")
        }
    }

    /** Checks SoundCloud. If the field is empty, the key is fetched from the website automatically. */
    fun testSoundCloud(refresh: Boolean) {
        testing = "sc"
        scResult = null
        viewModelScope.launch {
            scResult = try {
                if (refresh || scClientId.isBlank()) {
                    scClientId = c.soundCloud.clientId(force = true)
                } else {
                    c.settings.setScClientId(scClientId)
                }
                "✓ Working: found ${c.soundCloud.searchTracks("music", limit = 5).size} tracks"
            } catch (e: Exception) {
                "✗ " + e.friendly()
            }
            testing = null
        }
    }

    val syncStatus = c.cloudSync.status

    fun syncNow() {
        c.cloudSync.syncNow()
        c.messages.tryEmit("Sync started")
    }

    fun saveGoogle() {
        viewModelScope.launch {
            c.settings.setGoogleClientId(googleClientId)
            c.messages.tryEmit("Google Client ID saved")
        }
    }

    fun clearDownloads() {
        viewModelScope.launch {
            c.library.clearAll()
            storage = c.library.storageBytes()
            c.messages.tryEmit("All downloads deleted")
        }
    }

    fun logout() {
        viewModelScope.launch {
            c.player.stop()
            c.auth.logout()
        }
    }
}

private fun formatBytes(b: Long): String = when {
    b >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", b / (1L shl 20).toDouble())
    else -> String.format(Locale.US, "%.0f KB", b / 1024.0)
}

@Composable
fun SettingsScreen(contentPadding: PaddingValues, onBack: () -> Unit) {
    val vm = appViewModel { SettingsViewModel(it) }
    val user by vm.user.collectAsStateWithLifecycle()
    val source by vm.source.collectAsStateWithLifecycle()
    val syncStatus by vm.syncStatus.collectAsStateWithLifecycle()
    var showSecrets by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Aqua,
        unfocusedBorderColor = Stroke,
        cursorColor = Aqua,
        focusedLabelColor = Aqua,
        unfocusedLabelColor = Muted,
    )
    val secretTransform = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation()
    val eye: @Composable () -> Unit = {
        IconButton(onClick = { showSecrets = !showSecrets }) {
            Icon(if (showSecrets) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null, tint = Muted)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.statusBarsPadding().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("Settings", style = MaterialTheme.typography.titleLarge)
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Account
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(user?.photoUrl, user?.displayName ?: "", size = 54.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(user?.displayName ?: "User", style = MaterialTheme.typography.titleMedium)
                        Text(user?.email.orEmpty(), color = Muted, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (user?.provider == "google") "Google sign-in" else "Email sign-in",
                            color = Aqua, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    IconButton(onClick = vm::logout) { Icon(Icons.AutoMirrored.Filled.Logout, "Sign out", tint = Muted) }
                }
            }

            // Source
            Panel {
                Text("Music source", style = MaterialTheme.typography.titleMedium)
                SourceSwitch(source, onChange = { vm.setSource(it) })
                Text(
                    "Pick where search and the home screen get music from. YouTube Music has the largest catalog.",
                    color = Muted, style = MaterialTheme.typography.bodySmall,
                )
            }

            // Audius
            Panel {
                Text("Audius API", style = MaterialTheme.typography.titleMedium)
                Text("Keys are issued at api.audius.co/plans. The default key is already filled in.", color = Muted, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = vm.apiKey, onValueChange = { vm.apiKey = it }, label = { Text("API key") },
                    singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = vm.bearer, onValueChange = { vm.bearer = it }, label = { Text("Bearer token (optional)") },
                    singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors,
                    visualTransformation = secretTransform, trailingIcon = eye, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = vm.host, onValueChange = { vm.host = it }, label = { Text("API address") },
                    singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors, modifier = Modifier.fillMaxWidth(),
                )
                TestRow(vm.testing == "audius", vm.audiusResult, onTest = vm::testAudius)
                TextButton(onClick = vm::resetAudius) { Text("Restore default key", color = Muted) }
            }

            // SoundCloud
            Panel {
                Text("SoundCloud API", style = MaterialTheme.typography.titleMedium, color = SoundCloudOrange)
                Text(
                    "The key is taken automatically from the SoundCloud website (unofficial). If SoundCloud stops " +
                        "working, tap “Refresh key”.",
                    color = Muted, style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = vm.scClientId, onValueChange = { vm.scClientId = it },
                    label = { Text("client_id (filled in automatically)") },
                    singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors, modifier = Modifier.fillMaxWidth(),
                )
                TestRow(vm.testing == "sc", vm.scResult, label = "Check", onTest = { vm.testSoundCloud(refresh = false) })
                TextButton(onClick = { vm.testSoundCloud(refresh = true) }) { Text("Refresh key from website", color = Muted) }
            }

            // Cloud sync
            Panel {
                Text("Cloud sync", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Playlists, downloads list and settings are saved to your account and restored on any phone " +
                        "where you sign in. Audio files are downloaded again on the new phone.",
                    color = Muted, style = MaterialTheme.typography.bodySmall,
                )
                Text(syncStatus, color = Aqua, style = MaterialTheme.typography.bodyMedium)
                NeonButton("Sync now", onClick = vm::syncNow, filled = false)
            }

            // Storage
            Panel {
                Text("Storage", style = MaterialTheme.typography.titleMedium)
                Text("DeBox uses on this device: ${formatBytes(vm.storage)}", color = Muted)
                NeonButton("Delete all downloads", onClick = { confirmClear = true }, filled = false)
            }

            Text(
                "DeBox 2.2 · YouTube Music, SoundCloud, Audius, Bandcamp",
                color = Muted, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = CardHigh,
            title = { Text("Delete all downloads?") },
            text = { Text("All offline music and imported files will be removed from DeBox.") },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; vm.clearDownloads() }) { Text("Delete", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel", color = Muted) } },
        )
    }
}

@Composable
private fun TestRow(testing: Boolean, result: String?, label: String = "Check", onTest: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            NeonButton(if (testing) "Checking…" else label, onClick = onTest, enabled = !testing)
            if (testing) {
                Spacer(Modifier.width(12.dp))
                CircularProgressIndicator(Modifier.size(20.dp), color = Aqua, strokeWidth = 2.dp)
            }
        }
        if (result != null) {
            Text(
                result, style = MaterialTheme.typography.bodyMedium,
                color = if (result.startsWith("✓")) Aqua else Danger,
            )
        }
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Card)
            .border(1.dp, Stroke, RoundedCornerShape(24.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}
