package com.debox.app.ui.auth

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.debox.app.AppContainer
import com.debox.app.data.GoogleNotConfigured
import com.debox.app.ui.appViewModel
import com.debox.app.ui.components.DeBoxWordmark
import com.debox.app.ui.components.NeonButton
import com.debox.app.ui.theme.Aqua
import com.debox.app.ui.theme.CardHigh
import com.debox.app.ui.theme.Danger
import com.debox.app.ui.theme.Haze
import com.debox.app.ui.theme.Muted
import com.debox.app.ui.theme.Night
import com.debox.app.ui.theme.Stroke
import kotlinx.coroutines.launch

class AuthViewModel(private val c: AppContainer) : ViewModel() {
    var isRegister by mutableStateOf(false)
    var name by mutableStateOf("")
    var email by mutableStateOf("")
    var password by mutableStateOf("")
    var repeat by mutableStateOf("")
    var loading by mutableStateOf(false)
        private set
    var googleLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var askClientId by mutableStateOf(false)
    var clientIdInput by mutableStateOf(c.settings.googleClientId.value)

    fun toggleMode() {
        isRegister = !isRegister
        error = null
    }

    fun submit() {
        if (loading) return
        loading = true
        error = null
        viewModelScope.launch {
            val result = if (isRegister) c.auth.register(name, email, password, repeat)
            else c.auth.login(email, password)
            loading = false
            result
                .onSuccess { password = ""; repeat = "" }
                .onFailure { error = it.message ?: "Error" }
        }
    }

    fun google(activity: Context) {
        if (googleLoading) return
        error = null
        googleLoading = true
        viewModelScope.launch {
            val result = c.auth.signInWithGoogle(activity)
            googleLoading = false
            val failure = result.exceptionOrNull()
            if (failure is GoogleNotConfigured) {
                askClientId = true
            } else if (failure != null) {
                error = failure.message ?: "Google error"
            }
        }
    }

    fun saveClientIdAndRetry(activity: Context) {
        askClientId = false
        viewModelScope.launch {
            c.settings.setGoogleClientId(clientIdInput)
            if (clientIdInput.isNotBlank()) google(activity)
        }
    }
}

@Composable
fun AuthScreen() {
    val vm = appViewModel { AuthViewModel(it) }
    val context = LocalContext.current
    var showPassword by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Aqua,
        unfocusedBorderColor = Stroke,
        cursorColor = Aqua,
        focusedLabelColor = Aqua,
        unfocusedLabelColor = Muted,
        focusedContainerColor = Night.copy(alpha = 0.6f),
        unfocusedContainerColor = Night.copy(alpha = 0.6f),
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    listOf(Aqua.copy(alpha = 0.22f), Haze.copy(alpha = 0.12f), Night),
                    radius = 1400f,
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(24.dp))
            DeBoxWordmark(fontSize = 46)
            Text(
                "Your music.\nYour wave.",
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
            )
            Text(
                if (vm.isRegister) "Create an account — and listen even without internet"
                else "Sign in to continue",
                color = Muted,
            )
            Spacer(Modifier.height(12.dp))

            // Google
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White)
                    .clickable(enabled = !vm.googleLoading) { vm.google(context) },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (vm.googleLoading) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = Night, strokeWidth = 2.dp)
                } else {
                    GoogleG()
                    Spacer(Modifier.width(12.dp))
                    Text("Continue with Google", color = Night, style = MaterialTheme.typography.labelLarge)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                HorizontalDivider(Modifier.weight(1f), color = Stroke)
                Text("  or with email  ", color = Muted, style = MaterialTheme.typography.bodySmall)
                HorizontalDivider(Modifier.weight(1f), color = Stroke)
            }

            if (vm.isRegister) {
                OutlinedTextField(
                    value = vm.name, onValueChange = { vm.name = it },
                    label = { Text("Name") }, singleLine = true,
                    shape = RoundedCornerShape(18.dp), colors = fieldColors,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = vm.email, onValueChange = { vm.email = it },
                label = { Text("Email") }, singleLine = true,
                shape = RoundedCornerShape(18.dp), colors = fieldColors,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = vm.password, onValueChange = { vm.password = it },
                label = { Text("Password") }, singleLine = true,
                shape = RoundedCornerShape(18.dp), colors = fieldColors,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = if (vm.isRegister) ImeAction.Next else ImeAction.Done,
                ),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            "Show password", tint = Muted,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (vm.isRegister) {
                OutlinedTextField(
                    value = vm.repeat, onValueChange = { vm.repeat = it },
                    label = { Text("Repeat password") }, singleLine = true,
                    shape = RoundedCornerShape(18.dp), colors = fieldColors,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            vm.error?.let {
                Text(it, color = Danger, style = MaterialTheme.typography.bodyMedium)
            }

            NeonButton(
                text = if (vm.loading) "Please wait…" else if (vm.isRegister) "Create account" else "Sign in",
                onClick = vm::submit,
                enabled = !vm.loading,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
            TextButton(onClick = vm::toggleMode, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(
                    if (vm.isRegister) "Already have an account? Sign in" else "No account? Sign up",
                    color = Aqua,
                )
            }
        }
    }

    if (vm.askClientId) {
        AlertDialog(
            onDismissRequest = { vm.askClientId = false },
            containerColor = CardHigh,
            title = { Text("Google sign-in setup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Paste the Web Client ID from Google Cloud Console (it ends with .apps.googleusercontent.com). " +
                            "Instructions are in the project README.",
                        color = Muted, style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(
                        value = vm.clientIdInput, onValueChange = { vm.clientIdInput = it },
                        label = { Text("Web Client ID") }, singleLine = true,
                        shape = RoundedCornerShape(14.dp), colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.saveClientIdAndRetry(context) }) { Text("Save & sign in", color = Aqua) }
            },
            dismissButton = {
                TextButton(onClick = { vm.askClientId = false }) { Text("Cancel", color = Muted) }
            },
        )
    }
}

/** Coloured letter G (not the official logo). */
@Composable
private fun GoogleG() {
    Box(
        Modifier.size(26.dp).clip(RoundedCornerShape(50)).border(2.dp, Color(0xFF4285F4), RoundedCornerShape(50)),
        contentAlignment = Alignment.Center,
    ) {
        Text("G", color = Color(0xFF4285F4), fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}
