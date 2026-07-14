package com.example.presentation.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.di.AppContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    appContainer: AppContainer,
    onLogout: () -> Unit,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModelFactory(appContainer))
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
    val context = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                is SettingsEvent.LoggedOut -> onLogout()
                is SettingsEvent.Saved -> snackbarHostState.showSnackbar(
                    message = "Configuración guardada: ${event.field}",
                    duration = SnackbarDuration.Short
                )
            }
        }
    }

    var showLogoutDialog by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }

    val infoText = """
        Esta aplicación es un cliente Edge para la recolección, almacenamiento y sincronización de datos de telemetría en entornos industriales o de IoT.
        
        Funciones principales:
        
        1. Almacenamiento Local (Store): 
        Guarda de forma segura los datos leídos de sensores cuando no hay conexión a internet mediante una Base de Datos Local (SQLite/Room). Garantiza que no se pierda ninguna lectura de telemetría durante intermitencias en la red.
        
        2. Envío en Diferido (Forward): 
        Cuando la conexión se recupera, los datos pendientes se agrupan y se envían por lotes (batching) al servidor a través de HTTP REST. Optimizado para minimizar la sobrecarga.
        
        3. Transmisión en Tiempo Real (MQTT): 
        Si hay conexión, envía los datos directamente al broker pub/sub en tiempo real con mínima latencia y consumo de ancho de banda.
        
        4. Modo Offline Completo:
        Permite a los operarios seguir utilizando la aplicación visualmente en ambientes remotos sin cobertura, guardando los cambios localmente en el buffer.
        
        5. Lotes Configurables (Batch Size):
        Adapta el tamaño de los paquetes HTTP (ej: 50, 100, 500 registros) para sincronizaciones masivas rápidas y eficientes a través de redes inestables.
    """.trimIndent()

    if (showInfoDialog) {
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            title = { Text("Información de la App") },
            text = { 
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        Text(infoText, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfoDialog = false }) {
                    Text("Cerrar")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(infoText))
                        android.widget.Toast.makeText(context, "Texto copiado al portapapeles", android.widget.Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("Copiar a portapapeles")
                }
            }
        )
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = { Text("Cerrar sesión") },
            text = { Text("¿Estás seguro que deseas cerrar sesión?") },
            confirmButton = {
                Button(
                    onClick = {
                        showLogoutDialog = false
                        viewModel.logout()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Cerrar sesión")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    Scaffold(
        topBar = { 
            TopAppBar(
                title = { Text("Ajustes") },
                actions = {
                    IconButton(onClick = { showInfoDialog = true }) {
                        Icon(Icons.Default.Info, contentDescription = "Información sobre la App")
                    }
                }
            ) 
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // SECCIÓN 1: Conexión al servidor
            SectionHeader("Conexión al servidor")
            ServerSection(state, viewModel)
            HorizontalDivider()

            // SECCIÓN 2: Credenciales de Dispositivo
            SectionHeader("Credenciales de Dispositivo")
            CredentialsSection(state, viewModel)
            HorizontalDivider()

            // SECCIÓN 3: Sincronización Store-and-Forward
            SectionHeader("Sincronización Store-and-Forward")
            SyncSection(state, viewModel)
            HorizontalDivider()

            // SECCIÓN 4: Almacenamiento offline
            SectionHeader("Almacenamiento offline")
            OfflineSection(state, viewModel)
            HorizontalDivider()

            // SECCIÓN 5: Serial / Bluetooth
            SectionHeader("Serial / Bluetooth")
            SerialSection(state, viewModel)
            HorizontalDivider()

            // SECCIÓN 6: MQTT
            SectionHeader("Transmisión MQTT (Tiempo Real)")
            MqttSection(state, viewModel)
            HorizontalDivider()

            // LÍMITES CONSTANTES
            ServerLimitsSection()
            HorizontalDivider()

            // SECCIÓN 7: Administración de Datos
            SectionHeader("Administración de Datos")
            DataAdminSection(state, viewModel, onResetCompleted = onLogout)
            HorizontalDivider()

            // SECCIÓN 6: Cuenta
            SectionHeader("Cuenta")
            AccountSection(state, onLogoutRequest = { showLogoutDialog = true })
            
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
fun ServerSection(state: SettingsState, viewModel: SettingsViewModel) {
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = state.serverUrl,
            onValueChange = viewModel::updateServerUrl,
            label = { Text("URL del servidor") },
            isError = state.serverUrlError != null,
            supportingText = { if (state.serverUrlError != null) Text(state.serverUrlError) },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = viewModel::testConnection,
                enabled = !state.testingConnection && state.serverUrlError == null
            ) {
                if (state.testingConnection) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text("Probar conexión")
            }
            when (state.connectionTestResult) {
                is ConnectionResult.Success -> Text("✅ Servidor disponible")
                is ConnectionResult.Failure -> Text("❌ ${state.connectionTestResult.message}")
                null -> {}
            }
        }
    }
}

@Composable
fun CredentialsSection(state: SettingsState, viewModel: SettingsViewModel) {
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = state.targetDeviceIdentifier,
            onValueChange = viewModel::updateTargetDeviceIdentifier,
            label = { Text("Device ID") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedTextField(
            value = state.deviceToken,
            onValueChange = viewModel::updateDeviceToken,
            label = { Text("Device Token") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedTextField(
            value = state.hmacSecret,
            onValueChange = viewModel::updateHmacSecret,
            label = { Text("HMAC Secret") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        )
    }
}

@Composable
fun SyncSection(state: SettingsState, viewModel: SettingsViewModel) {
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        // Batch Size
        val batchKb = (state.batchSize * 5 * 110) / 1024
        SliderWithText(
            label = "Lecturas por batch",
            value = state.batchSize,
            onValueChange = viewModel::updateBatchSize,
            range = 5f..500f,
            supportingText = "Con este valor cada envío pesa ~$batchKb KB"
        )
        if (state.batchSize < 5) Text("Mínimo 5 lecturas por envío", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        else if (state.batchSize > 500) Text("Máximo 500 (límite del servidor)", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

        Spacer(modifier = Modifier.height(16.dp))

        // Sync Interval
        val intervalText = if (state.syncIntervalSecs < 60) {
            "cada ${state.syncIntervalSecs} segundos"
        } else if (state.syncIntervalSecs == 3600) {
            "cada 1 hora"
        } else {
            "cada ${state.syncIntervalSecs / 60} minutos"
        }
        SliderWithText(
            label = "Intervalo (segundos)",
            value = state.syncIntervalSecs,
            onValueChange = viewModel::updateSyncInterval,
            range = 15f..3600f,
            supportingText = intervalText
        )
        if (state.syncIntervalSecs < 15) Text("Mínimo 15 segundos", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        else if (state.syncIntervalSecs > 3600) Text("Máximo 1 hora", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

        Spacer(modifier = Modifier.height(16.dp))

        // History Limit
        SliderWithText(
            label = "Límite de historial",
            value = state.historyLimit,
            onValueChange = viewModel::updateHistoryLimit,
            range = 100f..10000f,
            supportingText = "Se pedirán hasta ${state.historyLimit} puntos por gráfico"
        )
        if (state.historyLimit > 10000) Text("Máximo 10 000 (límite del servidor)", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun OfflineSection(state: SettingsState, viewModel: SettingsViewModel) {
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        // Cache Max
        val cacheMb = (state.cacheMax * 200) / 1048576
        SliderWithText(
            label = "Máximo lecturas",
            value = state.cacheMax,
            onValueChange = viewModel::updateCacheMax,
            range = 1000f..100000f,
            supportingText = "~$cacheMb MB en disco"
        )
        if (state.cacheMax < 1000) Text("Mínimo 1 000 filas", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        else if (state.cacheMax > 100000) Text("Máximo 100 000 filas", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

        Spacer(modifier = Modifier.height(16.dp))

        // Retention Days
        SliderWithText(
            label = "Retención (días)",
            value = state.retentionDays,
            onValueChange = viewModel::updateRetentionDays,
            range = 1f..30f,
            supportingText = "Datos sin sincronizar por más de ${state.retentionDays} día(s) se eliminarán automáticamente"
        )
        if (state.retentionDays < 1) Text("Mínimo 1 día", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        else if (state.retentionDays > 30) Text("Máximo 30 días", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SerialSection(state: SettingsState, viewModel: SettingsViewModel) {
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        DropdownSetting(
            label = "Baud rate",
            value = state.baudRate.toString(),
            options = listOf("9600", "19200", "38400", "57600", "115200", "230400"),
            onSelect = { viewModel.updateBaudRate(it.toInt()) }
        )
        Spacer(modifier = Modifier.height(16.dp))
        DropdownSetting(
            label = "Bits de datos",
            value = state.dataBits.toString(),
            options = listOf("7", "8"),
            onSelect = { viewModel.updateDataBits(it.toInt()) }
        )
        Spacer(modifier = Modifier.height(16.dp))
        DropdownSetting(
            label = "Paridad",
            value = state.parity.replaceFirstChar { it.uppercase() },
            options = listOf("None", "Even", "Odd"),
            onSelect = { viewModel.updateParity(it.lowercase()) }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DropdownSetting(
    label: String,
    value: String,
    options: List<String>,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded }
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(),
            shape = RoundedCornerShape(12.dp)
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
fun ServerLimitsSection() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
            .padding(16.dp)
    ) {
        Text("Límites del servidor (solo lectura)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.height(8.dp))
        val limits = listOf(
            "Dispositivos máx por cuenta" to "20",
            "Lecturas máx por batch" to "500",
            "Variables máx por lectura" to "20",
            "Tamaño máx por envío" to "200 KB",
            "Registros máx por consulta" to "10 000"
        )
        limits.forEach { (label, value) ->
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(label, style = MaterialTheme.typography.bodySmall)
                Text(value, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun AccountSection(state: SettingsState, onLogoutRequest: () -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        Text("Email: ${state.userEmail}", style = MaterialTheme.typography.bodyLarge)
        Text("Rol: ${state.userRole}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = onLogoutRequest,
            colors = ButtonDefaults.buttonColors(
                containerColor = androidx.compose.ui.graphics.Color.Red,
                contentColor = androidx.compose.ui.graphics.Color.White
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Cerrar sesión")
        }
    }
}

@Composable
fun MqttSection(state: SettingsState, viewModel: SettingsViewModel) {
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Habilitar Modo MQTT", style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = "Publica lecturas en tiempo real a tu broker",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = state.mqttEnabled,
                onCheckedChange = { viewModel.updateMqttEnabled(it) }
            )
        }
        
        if (state.mqttEnabled) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Habilitar Modo Dual (Store & Forward)", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "Guarda las lecturas localmente en offline y las reenvía al broker al recuperar conexión",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = state.mqttDualMode,
                    onCheckedChange = { viewModel.updateMqttDualMode(it) }
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedTextField(
                value = state.mqttBrokerUrl,
                onValueChange = viewModel::updateMqttBrokerUrl,
                label = { Text("Broker MQTT URL") },
                placeholder = { Text("tcp://broker.hivemq.com:1883") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedTextField(
                value = "v1/devices/${state.targetDeviceIdentifier}/telemetry",
                onValueChange = {},
                readOnly = true,
                label = { Text("Tema (Topic) de Publicación") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                supportingText = { Text("Auto-generado basado en el Device ID") }
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedTextField(
                value = state.mqttClientId,
                onValueChange = viewModel::updateMqttClientId,
                label = { Text("Cliente ID") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedTextField(
                value = state.targetDeviceIdentifier,
                onValueChange = {},
                readOnly = true,
                label = { Text("Usuario (basado en Device ID)") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                supportingText = { Text("Se reutiliza el Device ID") }
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedTextField(
                value = state.deviceToken,
                onValueChange = {},
                readOnly = true,
                label = { Text("Contraseña (basado en Device Token)") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                supportingText = { Text("Se reutiliza el Device Token") }
            )
        }
    }
}

@Composable
fun SliderWithText(
    label: String,
    value: Int,
    onValueChange: (Int) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    supportingText: String
) {
    var textValue by remember(value) { mutableStateOf(value.toString()) }

    Column {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = value.toFloat().coerceIn(range),
                onValueChange = { onValueChange(it.toInt()) },
                valueRange = range,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedTextField(
                value = textValue,
                onValueChange = { newValue ->
                    textValue = newValue
                    newValue.toIntOrNull()?.let { num ->
                        onValueChange(num)
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(80.dp),
                singleLine = true
            )
        }
        Text(supportingText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun DataAdminSection(
    state: SettingsState,
    viewModel: SettingsViewModel,
    onResetCompleted: () -> Unit
) {
    val pendingCount by viewModel.pendingCount.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    var showResetConfirm by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("Restablecer de Fábrica") },
            text = { Text("Se borrarán DEFINITIVAMENTE todos los ajustes, datos almacenados y registros de sesión de este dispositivo. Esta acción es irreversible.") },
            confirmButton = {
                Button(
                    onClick = {
                        showResetConfirm = false
                        viewModel.factoryReset(onResetCompleted)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Restablecer")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Eliminar Datos Pendientes") },
            text = { Text("¿Deseas borrar de forma definitiva todas las lecturas guardadas localmente que aún no han sido subidas? Perderás estas lecturas.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deletePendingReadings()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = androidx.compose.ui.graphics.Color.Red,
                        contentColor = androidx.compose.ui.graphics.Color.White
                    )
                ) {
                    Text("Eliminar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        Text(
            text = "Datos pendientes de subir: $pendingCount",
            style = MaterialTheme.typography.bodyLarge,
            color = if (pendingCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = { viewModel.exportData(context, "json") },
                modifier = Modifier.weight(1f)
            ) {
                Text("Exportar JSON")
            }
            OutlinedButton(
                onClick = { viewModel.exportData(context, "csv") },
                modifier = Modifier.weight(1f)
            ) {
                Text("Exportar CSV")
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        Button(
            onClick = { showDeleteConfirm = true },
            colors = ButtonDefaults.buttonColors(
                containerColor = androidx.compose.ui.graphics.Color.Red,
                contentColor = androidx.compose.ui.graphics.Color.White
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Eliminar datos pendientes")
        }
        Spacer(modifier = Modifier.height(12.dp))

        val canReset = pendingCount == 0
        Button(
            onClick = { showResetConfirm = true },
            enabled = canReset,
            colors = ButtonDefaults.buttonColors(
                containerColor = androidx.compose.ui.graphics.Color.Red,
                contentColor = androidx.compose.ui.graphics.Color.White,
                disabledContainerColor = androidx.compose.ui.graphics.Color.Red.copy(alpha = 0.5f),
                disabledContentColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.5f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Restablecer ajustes de fábrica")
        }
        if (!canReset) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Debes subir o eliminar los datos pendientes antes de restablecer los ajustes.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}
