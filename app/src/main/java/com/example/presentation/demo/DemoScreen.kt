package com.example.presentation.demo

import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.di.AppContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

// Packet for dual protocol visualization
data class DemoPacket(
    val id: String,
    val type: Int, // 0 = Store (Sensor->DB), 1 = Forward HTTP (DB->Server), 2 = Realtime MQTT (Sensor->Server)
    var progress: Float = 0f,
    val batchSize: Int = 1
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DemoScreen(appContainer: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferencesManager = appContainer.preferencesManager
    val syncRepository = appContainer.syncRepository

    // Logging & Transmission Config
    val logs = remember { mutableStateListOf<String>() }
    val addLog = remember {
        { msg: String ->
            val t = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            logs.add(0, "[$t] $msg")
            if (logs.size > 100) logs.removeLast()
        }
    }

    // Initial logs
    LaunchedEffect(Unit) {
        if (logs.isEmpty()) {
            addLog("🤖 Simulador de topología de red listo.")
            addLog("💡 Elige entre MQTT Directo o HTTP en Ajustes para ver cómo fluyen los datos.")
        }
    }

    // Transmission Engine
    var isStreaming by remember { mutableStateOf(false) }
    var pollingIntervalSecs by remember { mutableStateOf(1.5) }

    // Live packet synchronization animations
    var packets by remember { mutableStateOf(listOf<DemoPacket>()) }
    var time by remember { mutableStateOf(0L) }
    var simulatedDbCount by remember { mutableStateOf(0) }
    var sentMqttCount by remember { mutableStateOf(0) }
    var sentHttpCount by remember { mutableStateOf(0) }

    // Sync database state with real backend queues
    val realPendingCount by syncRepository.pendingCount.collectAsState(initial = 0)
    
    // We blend real pending readings with simulated counts for visual richness
    val totalPendingCount = realPendingCount + simulatedDbCount

    // Periodically generate simulated packets
    LaunchedEffect(isStreaming, pollingIntervalSecs) {
        if (!isStreaming) return@LaunchedEffect
        addLog("▶️ Simulación iniciada. Frecuencia de muestreo: ${pollingIntervalSecs}s")
        while (isActive) {
            delay((pollingIntervalSecs * 1000).toLong())
            
            val isMqtt = preferencesManager.mqttEnabled
            val isSF = preferencesManager.mqttDualMode
            val mockBatchSize = (1..4).random()

            if (isMqtt) {
                if (isSF) {
                    // MQTT Store & Forward: Travels to local SQLite first (type 0)
                    simulatedDbCount += mockBatchSize
                    packets = packets + DemoPacket(
                        id = UUID.randomUUID().toString(),
                        type = 0,
                        batchSize = mockBatchSize
                    )
                    addLog("📥 [SQLite] Datos sintéticos guardados localmente ($mockBatchSize lecturas)")
                } else {
                    // MQTT Direct: Travels straight from Node to Server (type 2)
                    packets = packets + DemoPacket(
                        id = UUID.randomUUID().toString(),
                        type = 2,
                        batchSize = mockBatchSize
                    )
                    addLog("🚀 [MQTT] Enviando $mockBatchSize lecturas en tiempo real...")
                }
            } else {
                // HTTP REST: Travels to local SQLite first (type 0)
                simulatedDbCount += mockBatchSize
                packets = packets + DemoPacket(
                    id = UUID.randomUUID().toString(),
                    type = 0,
                    batchSize = mockBatchSize
                )
                addLog("📥 [SQLite] Datos sintéticos guardados localmente ($mockBatchSize lecturas)")
            }
        }
    }

    // Packet Canvas Animation loop
    LaunchedEffect(Unit) {
        val speed = 0.015f
        while (true) {
            withInfiniteAnimationFrameMillis { frameTimeMillis ->
                time = frameTimeMillis
                var mqttDelta = 0
                var httpDelta = 0

                val updatedPackets = packets.mapNotNull { p ->
                    val nextProgress = p.progress + speed
                    if (nextProgress >= 1f) {
                        when (p.type) {
                            0 -> {
                                // Arrived in SQLite
                            }
                            1 -> {
                                httpDelta += p.batchSize
                                addLog("☁️ [HTTP] Servidor REST Cloud recibió lote de ${p.batchSize} lecturas.")
                            }
                            2 -> {
                                mqttDelta += p.batchSize
                                addLog("⚡ [MQTT] Broker recibió ${p.batchSize} lecturas en tiempo real.")
                            }
                        }
                        null // remove packet
                    } else {
                        p.copy(progress = nextProgress)
                    }
                }

                if (mqttDelta > 0) sentMqttCount += mqttDelta
                if (httpDelta > 0) sentHttpCount += httpDelta
                packets = updatedPackets
            }
        }
    }

    // Auto-forward local DB to Server periodically if simulating
    LaunchedEffect(isStreaming, simulatedDbCount) {
        if (!isStreaming) return@LaunchedEffect
        while (isActive) {
            delay(3500)
            if (simulatedDbCount > 0) {
                val batchLimit = preferencesManager.batchSize
                val chunk = if (simulatedDbCount >= batchLimit) batchLimit else simulatedDbCount
                simulatedDbCount -= chunk
                
                // Animate sync packet flying from SQLite to Server (type 1)
                packets = packets + DemoPacket(
                    id = UUID.randomUUID().toString(),
                    type = 1,
                    batchSize = chunk
                )
                addLog("📤 [Sync] Sincronizando lote de $chunk lecturas desde SQLite SQLite...")
            }
        }
    }

    val textMeasurer = rememberTextMeasurer()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Simulador de Flujos", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        val devId = preferencesManager.targetDeviceIdentifier.ifBlank { "SIN ID" }
                        Text("Nodo Virtual: $devId", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                actions = {
                    IconButton(onClick = {
                        sentMqttCount = 0
                        sentHttpCount = 0
                        simulatedDbCount = 0
                        packets = emptyList()
                        logs.clear()
                        addLog("🗑️ Simulación reiniciada.")
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reiniciar")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "Comparador de Arquitectura de Red",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center
            )
            
            Text(
                "Visualiza la diferencia entre una transmisión directa en tiempo real y una arquitectura Store & Forward (Almacenamiento y Envío) con base de datos SQLite.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp)
            )

            // Transmission control card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Generar Tráfico Sintético", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (isStreaming) "Simulando envío..." else "Simulador en pausa",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isStreaming) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isStreaming,
                            onCheckedChange = { isStreaming = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary)
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Frecuencia de Simulación", style = MaterialTheme.typography.bodyMedium)
                            Text("${pollingIntervalSecs}s", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                        Slider(
                            value = pollingIntervalSecs.toFloat(),
                            onValueChange = { pollingIntervalSecs = it.coerceIn(0.5f, 5.0f).toDouble() },
                            valueRange = 0.5f..5.0f,
                            steps = 9
                        )
                    }

                    // Network protocol summary
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Protocolo Configurado", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            val isMqtt = preferencesManager.mqttEnabled
                            val isSF = preferencesManager.mqttDualMode
                            Text(
                                if (isMqtt) {
                                    if (isSF) "MQTT Dual (Store & Forward)" else "MQTT Directo (Tiempo Real)"
                                } else {
                                    "HTTP REST (Lotes S&F)"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = if (isStreaming) Color(0xFF4CAF50).copy(alpha = 0.15f) else Color.Gray.copy(alpha = 0.15f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                              ) {
                                Box(modifier = Modifier.size(8.dp).background(if (isStreaming) Color(0xFF4CAF50) else Color.Gray, CircleShape))
                                Text(
                                    if (isStreaming) "ONLINE" else "STANDBY",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isStreaming) Color(0xFF4CAF50) else Color.Gray
                                )
                            }
                        }
                    }

                    // Counters stats
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("SQLite (Pendiente)", fontSize = 11.sp, color = Color(0xFFFF9800), fontWeight = FontWeight.Bold)
                            Text("$totalPendingCount", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Broker MQTT", fontSize = 11.sp, color = Color(0xFF00BCD4), fontWeight = FontWeight.Bold)
                            Text("$sentMqttCount", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Servidor HTTP", fontSize = 11.sp, color = Color(0xFF9C27B0), fontWeight = FontWeight.Bold)
                            Text("$sentHttpCount", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }

            // Interactive Flow Canvas
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            ) {
                val isDark = MaterialTheme.colorScheme.surfaceTint == MaterialTheme.colorScheme.primary // simple theme detection
                val gridColor = if (isDark) Color(0xFF303030) else Color(0xFFE5E5E5)
                val activeProtocol = if (preferencesManager.mqttEnabled) {
                    if (preferencesManager.mqttDualMode) "MQTT S&F" else "MQTT Direct"
                } else "HTTP REST"

                Box(modifier = Modifier.fillMaxSize()) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height

                        // Draw schematic grid background
                        val cellSize = 20.dp.toPx()
                        for (x in 0..(w / cellSize).toInt()) {
                            drawLine(color = gridColor.copy(alpha = 0.3f), start = Offset(x * cellSize, 0f), end = Offset(x * cellSize, h), strokeWidth = 1f)
                        }
                        for (y in 0..(h / cellSize).toInt()) {
                            drawLine(color = gridColor.copy(alpha = 0.3f), start = Offset(0f, y * cellSize), end = Offset(w, y * cellSize), strokeWidth = 1f)
                        }

                        // Coordinates for elements
                        val nodeX = 60.dp.toPx()
                        val nodeY = h / 2f
                        
                        val dbX = w / 2f
                        val dbY = h - 50.dp.toPx()
                        
                        val cloudX = w - 60.dp.toPx()
                        val cloudY = h / 2f

                        // Draw connections (Topology Lines)
                        // Route 1: Node -> Cloud direct (MQTT Direct)
                        drawLine(
                            color = Color(0xFF00BCD4).copy(alpha = 0.4f),
                            start = Offset(nodeX, nodeY),
                            end = Offset(cloudX, cloudY),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round
                        )

                        // Route 2: Node -> DB (Local Store)
                        drawLine(
                            color = Color(0xFFFF9800).copy(alpha = 0.4f),
                            start = Offset(nodeX, nodeY),
                            end = Offset(dbX, dbY),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round
                        )

                        // Route 3: DB -> Cloud (HTTP / S&F forward)
                        drawLine(
                            color = Color(0xFF9C27B0).copy(alpha = 0.4f),
                            start = Offset(dbX, dbY),
                            end = Offset(cloudX, cloudY),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round
                        )

                        // Draw flying packets (glowing circles)
                        packets.forEach { p ->
                            val startX: Float
                            val startY: Float
                            val endX: Float
                            val endY: Float
                            val pColor: Color

                            when (p.type) {
                                0 -> { // Node -> DB
                                    startX = nodeX; startY = nodeY
                                    endX = dbX; endY = dbY
                                    pColor = Color(0xFFFF9800)
                                }
                                1 -> { // DB -> Cloud
                                    startX = dbX; startY = dbY
                                    endX = cloudX; endY = cloudY
                                    pColor = Color(0xFF9C27B0)
                                }
                                else -> { // Node -> Cloud Direct
                                    startX = nodeX; startY = nodeY
                                    endX = cloudX; endY = cloudY
                                    pColor = Color(0xFF00BCD4)
                                }
                            }

                            val curX = startX + (endX - startX) * p.progress
                            val curY = startY + (endY - startY) * p.progress

                            // Packet Glow
                            drawCircle(
                                color = pColor.copy(alpha = 0.4f),
                                radius = 10.dp.toPx(),
                                center = Offset(curX, curY)
                            )
                            // Packet Core
                            drawCircle(
                                color = pColor,
                                radius = 5.dp.toPx(),
                                center = Offset(curX, curY)
                            )
                        }

                        // Draw Elements
                        // 1. Phone Node
                        drawCircle(color = Color(0xFF2196F3), radius = 22.dp.toPx(), center = Offset(nodeX, nodeY))
                        drawCircle(color = Color.White, radius = 18.dp.toPx(), center = Offset(nodeX, nodeY), style = Stroke(width = 2.dp.toPx()))

                        // 2. Local SQLite DB
                        drawCircle(color = Color(0xFFFF9800), radius = 22.dp.toPx(), center = Offset(dbX, dbY))
                        drawCircle(color = Color.White, radius = 18.dp.toPx(), center = Offset(dbX, dbY), style = Stroke(width = 2.dp.toPx()))

                        // 3. Cloud Server
                        drawCircle(color = Color(0xFF9C27B0), radius = 22.dp.toPx(), center = Offset(cloudX, cloudY))
                        drawCircle(color = Color.White, radius = 18.dp.toPx(), center = Offset(cloudX, cloudY), style = Stroke(width = 2.dp.toPx()))

                        // Text labels inside elements
                        drawText(
                            textMeasurer = textMeasurer,
                            text = "NODE",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White),
                            topLeft = Offset(nodeX - 13.dp.toPx(), nodeY - 7.dp.toPx())
                        )
                        drawText(
                            textMeasurer = textMeasurer,
                            text = "DB",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White),
                            topLeft = Offset(dbX - 7.dp.toPx(), dbY - 7.dp.toPx())
                        )
                        drawText(
                            textMeasurer = textMeasurer,
                            text = "CLOUD",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White),
                            topLeft = Offset(cloudX - 16.dp.toPx(), cloudY - 7.dp.toPx())
                        )

                        // Outer labels
                        drawText(
                            textMeasurer = textMeasurer,
                            text = "Dispositivo Móvil",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 10.sp, color = Color.Gray),
                            topLeft = Offset(nodeX - 45.dp.toPx(), nodeY + 28.dp.toPx())
                        )
                        drawText(
                            textMeasurer = textMeasurer,
                            text = "SQLite Local (S&F)",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 10.sp, color = Color.Gray),
                            topLeft = Offset(dbX - 45.dp.toPx(), dbY - 38.dp.toPx())
                        )
                        drawText(
                            textMeasurer = textMeasurer,
                            text = "Plataforma Cloud",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 10.sp, color = Color.Gray),
                            topLeft = Offset(cloudX - 45.dp.toPx(), cloudY + 28.dp.toPx())
                        )
                    }
                    
                    // Display overlay of active route
                    Text(
                        text = "FLUJO ACTIVO: $activeProtocol",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(8.dp)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f), RoundedCornerShape(8.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }

            // Real-time Simulation Logs Console
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Consola del Simulador:",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Start
                )
                Spacer(modifier = Modifier.height(8.dp))
                
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .background(Color.Black, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    val scrollState = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                    ) {
                        if (logs.isEmpty()) {
                            Text(
                                "Esperando inicio de la simulación...",
                                color = Color.Gray,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            logs.forEach { log ->
                                Text(
                                    text = log,
                                    color = if (log.contains("⚠️")) Color.Yellow else if (log.contains("🚀") || log.contains("⚡")) Color(0xFF00BCD4) else Color(0xFF4CAF50),
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
