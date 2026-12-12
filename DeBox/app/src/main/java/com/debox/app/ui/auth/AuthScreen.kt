package com.debox.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.debox.app.AppContainer
import com.debox.app.ui.appViewModel
import com.debox.app.ui.components.DeBoxLogo
import com.debox.app.ui.theme.DeBoxRed
import com.debox.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch

class AuthViewModel(private val c: AppContainer) : ViewModel() {
    var isRegister by mutableStateOf(false)
    var name by mutableStateOf("")
    var email by mutableStateOf("")
    var password by mutableStateOf("")
    var repeat by mutableStateOf("")
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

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
                .onFailure { error = it.message ?: "Помилка" }
        }
    }
}

@Composable
fun AuthScreen() {
    val vm = appViewModel { AuthViewModel(it) }
    var showPassword by androidx.compose.runtime.remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Color.White,
        unfocusedBorderColor = Color(0xFF3D3D3D),
        cursorColor = Color.White,
        focusedLabelColor = Color.White,
    )

    Box(
        modifier = Modifier.fillMaxSize().systemBarsPadding().imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DeBoxLogo(size = 48.dp, textSize = 36)
            Text(
                if (vm.isRegister) "Створіть акаунт, щоб слухати музику"
                else "Увійдіть, щоб продовжити",
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))

            if (vm.isRegister) {
                OutlinedTextField(
                    value = vm.name, onValueChange = { vm.name = it },
                    label = { Text("Ім'я") }, singleLine = true,
                    shape = RoundedCornerShape(12.dp), colors = fieldColors,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = vm.email, onValueChange = { vm.email = it },
                label = { Text("Пошта") }, singleLine = true,
                shape = RoundedCornerShape(12.dp), colors = fieldColors,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = vm.password, onValueChange = { vm.password = it },
                label = { Text("Пароль") }, singleLine = true,
                shape = RoundedCornerShape(12.dp), colors = fieldColors,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = if (vm.isRegister) ImeAction.Next else ImeAction.Done,
                ),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            "Показати пароль",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (vm.isRegister) {
                OutlinedTextField(
                    value = vm.repeat, onValueChange = { vm.repeat = it },
                    label = { Text("Повторіть пароль") }, singleLine = true,
                    shape = RoundedCornerShape(12.dp), colors = fieldColors,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            vm.error?.let {
                Text(it, color = DeBoxRed, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }

            Button(
                onClick = vm::submit,
                enabled = !vm.loading,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                if (vm.loading) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = Color.Black, strokeWidth = 2.dp)
                } else {
                    Text(if (vm.isRegister) "Зареєструватися" else "Увійти")
                }
            }
            TextButton(onClick = vm::toggleMode) {
                Text(
                    if (vm.isRegister) "Вже є акаунт? Увійти" else "Немає акаунта? Зареєструватися",
                    color = Color.White,
                )
            }
        }
    }
}
