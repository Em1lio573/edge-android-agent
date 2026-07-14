package com.example.presentation.login

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.remote.LoginRequest
import com.example.di.AppContainer
import kotlinx.coroutines.launch

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info

@Composable
fun LoginScreen(
    appContainer: AppContainer, 
    onLoginSuccess: () -> Unit,
    viewModel: LoginViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
        factory = LoginViewModelFactory(appContainer)
    )
) {
    var email by remember { mutableStateOf(appContainer.preferencesManager.lastLoginEmail ?: "") }
    var password by remember { mutableStateOf(appContainer.preferencesManager.lastLoginPassword ?: "") }
    var passwordVisible by remember { mutableStateOf(false) }
    var serverUrl by remember { mutableStateOf(appContainer.preferencesManager.serverUrl) }
    
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    fun formatServerUrl(currentUrl: String): String {
        var formatted = currentUrl.trim()
        if (formatted.isNotEmpty() && !formatted.startsWith("http://") && !formatted.startsWith("https://")) {
            val isIpAddress = formatted.matches(Regex("^[0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+(:[0-9]+)?$"))
            val isLocalhost = formatted.contains("localhost")
            val hasPort = formatted.contains(":")
            // Default to http for IP addresses, localhost, or if a port is specified. Otherwise https for domains.
            formatted = if (isIpAddress || isLocalhost || hasPort) {
                "http://$formatted"
            } else {
                "https://$formatted"
            }
        }
        return formatted
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("EdgeSync Login", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.height(32.dp))
            OutlinedTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it },
                label = { Text("Server URL") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Next
                )
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Email,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Next
                )
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Contraseña") },
                visualTransformation = if (passwordVisible) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done
                ),
                trailingIcon = {
                    val image = if (passwordVisible)
                        Icons.Default.Info
                    else Icons.Default.Info

                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(image, "Toggle password visibility")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
            Spacer(modifier = Modifier.height(32.dp))
            if (uiState.requiresOrganizationSelection) {
                Spacer(modifier = Modifier.height(32.dp))
                Text("Selecciona una Organización", style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(16.dp))
                androidx.compose.foundation.lazy.LazyColumn {
                    items(uiState.organizations.size) { i ->
                        val org = uiState.organizations[i]
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            onClick = { viewModel.selectOrganization(org, onLoginSuccess) }
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(org.name ?: "Unknown", style = MaterialTheme.typography.titleMedium)
                                val translatedRole = when(org.myRole) {
                                    "company_admin", "admin" -> "Administrador de Organización"
                                    "analyst" -> "Analista"
                                    null -> "No especificado"
                                    else -> org.myRole.replaceFirstChar { if (it.isLowerCase()) it.titlecase(java.util.Locale.getDefault()) else it.toString() }
                                }
                                Text("Rol: $translatedRole", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            } else {
                Button(
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(12.dp),
                    enabled = !uiState.loading,
                    onClick = { 
                        val formattedUrl = formatServerUrl(serverUrl)
                        serverUrl = formattedUrl
                        appContainer.preferencesManager.serverUrl = formattedUrl
                        appContainer.apiClient.rebuild()
                        viewModel.login(email, password, onLoginSuccess) 
                    }
                ) {
                    if (uiState.loading) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Ingresar")
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(12.dp),
                    enabled = !uiState.loading,
                    onClick = {
                        val formattedUrl = formatServerUrl(serverUrl)
                        serverUrl = formattedUrl
                        appContainer.preferencesManager.serverUrl = formattedUrl
                        appContainer.preferencesManager.jwtToken = "offline"
                        val mockUser = com.example.data.remote.UserDto(
                            id = "offline",
                            email = "offline@edgesync.internal",
                            fullName = "Modo Offline",
                            isSuperAdmin = false,
                            telegramChatId = null,
                            telegramBotToken = null,
                            createdAt = java.time.Instant.now().toString()
                        )
                        val moshi = com.squareup.moshi.Moshi.Builder().build()
                        val adapter = moshi.adapter(com.example.data.remote.UserDto::class.java)
                        appContainer.preferencesManager.userJson = adapter.toJson(mockUser)
                        appContainer.apiClient.rebuild()
                        onLoginSuccess()
                    }
                ) {
                    Text("Modo Offline")
                }
            }
            if (uiState.error != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(text = uiState.error!!, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
