package com.debox.app.ui.settings

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.debox.app.AppContainer
import com.debox.app.data.SettingsRepository
import com.debox.app.data.friendly
import com.debox.app.ui.appViewModel
import com.debox.app.ui.theme.DeBoxRed
import com.debox.app.ui.theme.Surface1
import com.debox.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import java.util.Locale

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    private val cfg = c.settings.config.value
    var apiKey by mutableStateOf(cfg.apiKey)
    var bearer by mutableStateOf(cfg.bearer)
    var host by mutableStateOf(cfg.host)
    var userName by mutableStateOf("")
        private set
    var email by mutableStateOf(c.settings.session.value.orEmpty())
        private set
    var storage by mutableStateOf(0L)
        private set
    var testing by mutableStateOf(false)
        private set
    var testResult by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch {
            c.auth.currentUser()?.let { userName = it.displayName; email = it.email }
            storage = c.library.storageBytes()
        }
    }

    fun save() {
        viewModelScope.launch {
            c.settings.saveApi(apiKey, bearer, host)
            c.messages.tryEmit("Налаштування API збережено")
        }
    }

    fun reset() {
        viewModelScope.launch {
            c.settings.resetApi()
            apiKey = SettingsRepository.DEFAULT_API_KEY
            bearer = ""
            host = SettingsRepository.DEFAULT_HOST
            c.messages.tryEmit("Відновлено стандартний ключ")
        }
    }

    /** Зберігає введені значення і робить пробний запит. */
    fun test() {
        testing = true
        testResult = null
        viewModelScope.launch {
            c.settings.saveApi(apiKey, bearer, host)
            testResult = try {
                val n = c.api.trendingTracks().size
                "✓ З'єднання працює (отримано $n треків)"
            } catch (e: Exception) {
                "✗ " + e.friendly()
            }
            testing = false
        }
    }

    fun clearDownloads() {
        viewModelScope.launch {
            c.library.clearAll()
            storage = c.library.storageBytes()
            c.messages.tryEmit("Усі завантаження видалено")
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
    b >= 1L shl 30 -> String.format(Locale.US, "%.2f ГБ", b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> String.format(Locale.US, "%.1f МБ", b / (1L shl 20).toDouble())
    else -> String.format(Locale.US, "%.0f КБ", b / 1024.0)
}

@Composable
fun SettingsScreen(contentPadding: PaddingValues, onBack: () -> Unit) {
    val vm = appViewModel { SettingsViewModel(it) }
    var showKey by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Color.White,
        unfocusedBorderColor = Color(0xFF3D3D3D),
        cursorColor = Color.White,
        focusedLabelColor = Color.White,
    )

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            Text("Налаштування", style = MaterialTheme.typography.titleLarge)
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Акаунт
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(DeBoxRed),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            (vm.userName.ifBlank { vm.email }).take(1).uppercase(),
                            fontSize = 22.sp, fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(vm.userName.ifBlank { "Користувач" }, style = MaterialTheme.typography.titleMedium)
                        Text(vm.email, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                    IconButton(onClick = vm::logout) {
                        Icon(Icons.AutoMirrored.Filled.Logout, "Вийти")
                    }
                }
            }

            // API
            Card {
                Text("Audius API", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Музика надається сервісом Audius. Можна вставити власний ключ — його видають на api.audius.co/plans.",
                    color = TextSecondary, style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = vm.apiKey, onValueChange = { vm.apiKey = it },
                    label = { Text("Ключ API") }, singleLine = true,
                    shape = RoundedCornerShape(12.dp), colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = vm.bearer, onValueChange = { vm.bearer = it },
                    label = { Text("Bearer-токен (необов'язково)") }, singleLine = true,
                    shape = RoundedCornerShape(12.dp), colors = fieldColors,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = vm.host, onValueChange = { vm.host = it },
                    label = { Text("Адреса API") }, singleLine = true,
                    shape = RoundedCornerShape(12.dp), colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = vm::save, modifier = Modifier.weight(1f)) { Text("Зберегти") }
                    OutlinedButton(onClick = vm::test, enabled = !vm.testing, modifier = Modifier.weight(1f)) {
                        if (vm.testing) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        else Text("Перевірити", color = Color.White)
                    }
                }
                vm.testResult?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = if (it.startsWith("✓")) Color(0xFF7CE38B) else DeBoxRed)
                }
                TextButton(onClick = vm::reset) { Text("Повернути стандартний ключ", color = TextSecondary) }
            }

            // Сховище
            Card {
                Text("Завантаження", style = MaterialTheme.typography.titleMedium)
                Text("Зайнято на пристрої: ${formatBytes(vm.storage)}", color = TextSecondary)
                OutlinedButton(onClick = { confirmClear = true }) {
                    Text("Видалити всі завантаження", color = DeBoxRed)
                }
            }

            Text(
                "DeBox 1.0 • музика з каталогу Audius",
                color = TextSecondary, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Spacer(Modifier.height(8.dp))
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Видалити всі завантаження?") },
            text = { Text("Уся офлайн-музика буде видалена з пристрою.") },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; vm.clearDownloads() }) { Text("Видалити") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Скасувати") } },
        )
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface1)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}
