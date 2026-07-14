package com.example.presentation.device

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.BatteryManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.example.MyApplication
import com.example.data.local.ReadingEntity
import com.example.service.BluetoothSerialService
import com.example.service.UsbSerialService
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.*
import kotlin.math.abs
import kotlin.math.sin

// Thread-safe lightweight Microphone decibel reader
class MicAmplitudeReader {
    private var audioRecord: AudioRecord? = null
    private var bufferSize = 0
    private var isRecording = false
    private var latestDb = 30.0

    @android.annotation.SuppressLint("MissingPermission")
    fun start() {
        if (isRecording) return
        try {
            bufferSize = AudioRecord.getMinBufferSize(
                8000,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (bufferSize <= 0) bufferSize = 1024

            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                8000,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )

            if (audioRecord?.state == AudioRecord.STATE_INITIALIZED) {
                audioRecord?.startRecording()
                isRecording = true

                Thread {
                    val buffer = ShortArray(bufferSize)
                    while (isRecording) {
                        val read = audioRecord?.read(buffer, 0, bufferSize) ?: -1
                        if (read > 0) {
                            var maxVal = 0
                            for (i in 0 until read) {
                                val absVal = abs(buffer[i].toInt())
                                if (absVal > maxVal) {
                                    maxVal = absVal
                                }
                            }
                            if (maxVal > 0) {
                                val db = 20 * kotlin.math.log10(maxVal.toDouble() / 32767.0) + 90.0
                                latestDb = db.coerceIn(30.0, 110.0)
                            } else {
                                latestDb = 30.0
                            }
                        }
                        try { Thread.sleep(100) } catch (e: Exception) {}
                    }
                }.start()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun stop() {
        isRecording = false
        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (e: Exception) {
            // ignore
        }
        audioRecord = null
    }

    fun getDb(): Double = latestDb
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceActiveScreen(app: MyApplication, navController: NavHostController) {
    val context = LocalContext.current
    val recentReadings by app.container.appDatabase.appDao().getAllReadings()
        .collectAsStateWithLifecycle(initialValue = emptyList())
        
    val sessionLogs by app.container.serialLogs.collectAsStateWithLifecycle(initialValue = emptyList())

    val preferencesManager = app.container.preferencesManager
    
    val scope = rememberCoroutineScope()
    val syncRepository = app.container.syncRepository

    // Hardware Sensor Manager
    val sensorManager = remember { context.getSystemService(Context.SENSOR_SERVICE) as SensorManager }

    // Check for physical sensor availability
    val hasPhysicalLight = remember { sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT) != null }
    val hasPhysicalAccel = remember { sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null }
    val hasPhysicalGyro = remember { sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null }
    val hasPhysicalProximity = remember { sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY) != null }
    val hasPhysicalPressure = remember { sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE) != null }
    val hasPhysicalMagnetic = remember { sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null }

    // Permission tracking for microphone
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasMicPermission = isGranted
    }

    // Mic recording engine
    val micReader = remember { MicAmplitudeReader() }

    // Local simulated sliders (used as fallback or manual override)
    var simMicValue by remember { mutableStateOf(45.0) } // dB
    var simLightValue by remember { mutableStateOf(200.0) } // Lux
    var simAccelX by remember { mutableStateOf(0.0) }
    var simAccelY by remember { mutableStateOf(9.81) }
    var simAccelZ by remember { mutableStateOf(0.0) }
    var simGyroX by remember { mutableStateOf(0.0) }
    var simGyroY by remember { mutableStateOf(0.0) }
    var simGyroZ by remember { mutableStateOf(0.0) }
    var simProximity by remember { mutableStateOf(5.0) }
    var simPressure by remember { mutableStateOf(1013.25) }
    var simMagneticX by remember { mutableStateOf(15.0) }
    var simMagneticY by remember { mutableStateOf(25.0) }
    var simMagneticZ by remember { mutableStateOf(-30.0) }

    // Actual sensor live values
    var liveLightValue by remember { mutableStateOf(0f) }
    val liveAccelValues = remember { mutableStateListOf(0f, 9.8f, 0f) }
    val liveGyroValues = remember { mutableStateListOf(0f, 0f, 0f) }
    var liveProximityValue by remember { mutableStateOf(8f) }
    var livePressureValue by remember { mutableStateOf(1013f) }
    val liveMagneticValues = remember { mutableStateListOf(0f, 0f, 0f) }

    // Battery values
    var batteryLevel by remember { mutableStateOf(100) }
    var batteryTemp by remember { mutableStateOf(25f) }
    var batteryVolt by remember { mutableStateOf(4.2f) }
    var batteryIsCharging by remember { mutableStateOf(false) }

    // Active mic decibels state
    var liveMicDb by remember { mutableStateOf(30.0) }

    // Streaming engine states
    var isStreamingSensors by remember { mutableStateOf(false) }
    var pollingIntervalSecs by remember { mutableStateOf(2.0) } // polling frequency in seconds

    // Multi-sensor configuration selections
    val selectedSensors = remember { mutableStateMapOf(
        "microphone" to true,
        "light" to true,
        "accelerometer" to true,
        "battery" to true,
        "proximity" to false,
        "pressure" to false,
        "gyroscope" to false,
        "magnetic" to false
    ) }

    // Start background listeners for sensors and battery
    DisposableEffect(context, hasMicPermission, isStreamingSensors) {
        // Battery Receiver
        val batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                batteryLevel = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 100)
                val tempRaw = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 250)
                batteryTemp = tempRaw / 10f
                val voltRaw = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 4200)
                batteryVolt = voltRaw / 1000f
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                batteryIsCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            }
        }
        context.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        // Microphone reader (only if streaming and has permission)
        if (hasMicPermission && isStreamingSensors) {
            micReader.start()
        }

        // Hardware Sensor Listeners
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_LIGHT -> liveLightValue = event.values[0]
                    Sensor.TYPE_ACCELEROMETER -> {
                        liveAccelValues[0] = event.values[0]
                        liveAccelValues[1] = event.values[1]
                        liveAccelValues[2] = event.values[2]
                    }
                    Sensor.TYPE_GYROSCOPE -> {
                        liveGyroValues[0] = event.values[0]
                        liveGyroValues[1] = event.values[1]
                        liveGyroValues[2] = event.values[2]
                    }
                    Sensor.TYPE_PROXIMITY -> liveProximityValue = event.values[0]
                    Sensor.TYPE_PRESSURE -> livePressureValue = event.values[0]
                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        liveMagneticValues[0] = event.values[0]
                        liveMagneticValues[1] = event.values[1]
                        liveMagneticValues[2] = event.values[2]
                    }
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        if (hasPhysicalLight) sensorManager.registerListener(listener, sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT), SensorManager.SENSOR_DELAY_UI)
        if (hasPhysicalAccel) sensorManager.registerListener(listener, sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_UI)
        if (hasPhysicalGyro) sensorManager.registerListener(listener, sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE), SensorManager.SENSOR_DELAY_UI)
        if (hasPhysicalProximity) sensorManager.registerListener(listener, sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY), SensorManager.SENSOR_DELAY_UI)
        if (hasPhysicalPressure) sensorManager.registerListener(listener, sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE), SensorManager.SENSOR_DELAY_UI)
        if (hasPhysicalMagnetic) sensorManager.registerListener(listener, sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD), SensorManager.SENSOR_DELAY_UI)

        onDispose {
            context.unregisterReceiver(batteryReceiver)
            micReader.stop()
            sensorManager.unregisterListener(listener)
        }
    }

    // Periodically sample microphone
    LaunchedEffect(hasMicPermission, isStreamingSensors) {
        while (isStreamingSensors) {
            delay(150)
            if (hasMicPermission) {
                liveMicDb = micReader.getDb()
            }
        }
    }

    // Transmission coroutine loop for local phone sensors
    LaunchedEffect(isStreamingSensors, pollingIntervalSecs, hasMicPermission) {
        if (!isStreamingSensors) return@LaunchedEffect
        app.container.addSerialLog("[Sensores] ▶️ Captura de sensores iniciada. Intervalo: ${pollingIntervalSecs}s")
        while (isActive) {
            delay((pollingIntervalSecs * 1000).toLong())
            
            val ts = Instant.now().toString()
            val deviceId = preferencesManager.targetDeviceIdentifier.ifBlank { "DEV-MOBILE" }.trim()
            val activeReadings = mutableListOf<ReadingEntity>()

            // 1. Microphone
            if (selectedSensors["microphone"] == true) {
                val db = if (hasMicPermission) liveMicDb else simMicValue
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "microphone_db", value = db))
            }

            // 2. Light
            if (selectedSensors["light"] == true) {
                val lux = if (hasPhysicalLight) liveLightValue.toDouble() else simLightValue
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "lux_light", value = lux))
            }

            // 3. Accelerometer
            if (selectedSensors["accelerometer"] == true) {
                val ax = if (hasPhysicalAccel) liveAccelValues[0].toDouble() else simAccelX
                val ay = if (hasPhysicalAccel) liveAccelValues[1].toDouble() else simAccelY
                val az = if (hasPhysicalAccel) liveAccelValues[2].toDouble() else simAccelZ
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "accel_x", value = ax))
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "accel_y", value = ay))
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "accel_z", value = az))
            }

            // 4. Battery
            if (selectedSensors["battery"] == true) {
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "battery_level", value = batteryLevel.toDouble()))
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "battery_temp", value = batteryTemp.toDouble()))
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "battery_volt", value = batteryVolt.toDouble()))
            }

            // 5. Proximity
            if (selectedSensors["proximity"] == true) {
                val prox = if (hasPhysicalProximity) liveProximityValue.toDouble() else simProximity
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "proximity", value = prox))
            }

            // 6. Pressure
            if (selectedSensors["pressure"] == true) {
                val pres = if (hasPhysicalPressure) livePressureValue.toDouble() else simPressure
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "pressure_hpa", value = pres))
            }

            // 7. Gyroscope
            if (selectedSensors["gyroscope"] == true) {
                val gx = if (hasPhysicalGyro) liveGyroValues[0].toDouble() else simGyroX
                val gy = if (hasPhysicalGyro) liveGyroValues[1].toDouble() else simGyroY
                val gz = if (hasPhysicalGyro) liveGyroValues[2].toDouble() else simGyroZ
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "gyro_x", value = gx))
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "gyro_y", value = gy))
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "gyro_z", value = gz))
            }

            // 8. Magnetic Field
            if (selectedSensors["magnetic"] == true) {
                val mx = if (hasPhysicalMagnetic) liveMagneticValues[0].toDouble() else simMagneticX
                val my = if (hasPhysicalMagnetic) liveMagneticValues[1].toDouble() else simMagneticY
                val mz = if (hasPhysicalMagnetic) liveMagneticValues[2].toDouble() else simMagneticZ
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "mag_x", value = mx))
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "mag_y", value = my))
                activeReadings.add(ReadingEntity(deviceIdentifier = deviceId, timestamp = ts, variable = "mag_z", value = mz))
            }

            // Save to pipeline
            if (activeReadings.isNotEmpty()) {
                activeReadings.forEach { reading ->
                    syncRepository.saveReading(reading)
                }
                
                val vars = activeReadings.map { "${it.variable}: ${String.format(Locale.US, "%.1f", it.value)}" }.joinToString(", ")
                app.container.addSerialLog("[Sensores] Guardadas ${activeReadings.size} lecturas (${deviceId}): $vars")
            }
        }
    }

    // Animation frames for waveform
    val infiniteTransition = rememberInfiniteTransition(label = "wave")
    val waveOffset by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 2f * Math.PI.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_shift"
    )
    


    DisposableEffect(context) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, intent: Intent) {
                if ("com.example.USB_PERMISSION" == intent.action) {
                    synchronized(this) {
                        val device: android.hardware.usb.UsbDevice? = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(android.hardware.usb.UsbManager.EXTRA_DEVICE, android.hardware.usb.UsbDevice::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(android.hardware.usb.UsbManager.EXTRA_DEVICE)
                        }

                        if (intent.getBooleanExtra(android.hardware.usb.UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                            if (device != null) {
                                val serviceIntent = Intent(context, UsbSerialService::class.java).apply {
                                    putExtra("DEVICE_ID", preferencesManager.targetDeviceIdentifier)
                                    putExtra("BAUD_RATE", preferencesManager.defaultBaudRate)
                                }
                                context.startService(serviceIntent)
                                Toast.makeText(context, "Permission granted. Starting USB...", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            Toast.makeText(context, "USB permission denied", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
        val filter = android.content.IntentFilter("com.example.USB_PERMISSION")
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, android.content.Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        onDispose {
            context.unregisterReceiver(receiver)
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Active Capture") }) }
    ) { innerPadding ->
        androidx.compose.foundation.lazy.LazyColumn(
            modifier = Modifier
                .padding(innerPadding)
                .padding(16.dp)
                .fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("USB OTG", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                val manager = context.getSystemService(android.content.Context.USB_SERVICE) as android.hardware.usb.UsbManager
                                app.container.addSerialLog("UI: Raw USB devices connected: ${manager.deviceList.size}")
                                val drivers = com.hoho.android.usbserial.driver.UsbSerialProber.getDefaultProber().findAllDrivers(manager)
                                if (drivers.isEmpty()) {
                                    app.container.addSerialLog("UI: No compatible USB Serial device found. If a device is plugged in, it might not have a recognized serial chip.")
                                    Toast.makeText(context, "No USB device found", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                val driver = drivers[0]
                                if (!manager.hasPermission(driver.device)) {
                                    app.container.addSerialLog("UI: Requesting USB permission for ${driver.device.deviceName}...")
                                    val intent = Intent("com.example.USB_PERMISSION").apply { setPackage(context.packageName) }
                                    var flags = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) android.app.PendingIntent.FLAG_MUTABLE else 0
                                    if (android.os.Build.VERSION.SDK_INT >= 34) {
                                        flags = flags or 0x01000000 // FLAG_ALLOW_UNSAFE_IMPLICIT_INTENT
                                    }
                                    val pi = android.app.PendingIntent.getBroadcast(context, 0, intent, flags)
                                    manager.requestPermission(driver.device, pi)
                                    return@Button
                                }
                                app.container.addSerialLog("UI: Starting USB Service...")
                                val intent = Intent(context, UsbSerialService::class.java)
                                intent.putExtra("DEVICE_ID", preferencesManager.targetDeviceIdentifier)
                                intent.putExtra("BAUD_RATE", preferencesManager.defaultBaudRate)
                                context.startService(intent)
                                Toast.makeText(context, "Starting USB...", Toast.LENGTH_SHORT).show()
                            }, shape = RoundedCornerShape(12.dp)) {
                                Text("Start USB")
                            }
                            OutlinedButton(onClick = {
                                val intent = Intent(context, UsbSerialService::class.java)
                                context.stopService(intent)
                            }, shape = RoundedCornerShape(12.dp)) {
                                Text("Stop")
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Bluetooth SPP", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.tertiary)
                        Spacer(modifier = Modifier.height(8.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                app.container.addSerialLog("UI: Starting Bluetooth SPP for MAC ${preferencesManager.targetBluetoothMac}")
                                val intent = Intent(context, BluetoothSerialService::class.java)
                                intent.putExtra("DEVICE_ID", preferencesManager.targetDeviceIdentifier)
                                intent.putExtra("MAC_ADDRESS", preferencesManager.targetBluetoothMac)
                                context.startService(intent)
                                Toast.makeText(context, "Starting Bluetooth...", Toast.LENGTH_SHORT).show()
                            }, shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)) {
                                Text("Start BT")
                            }
                            OutlinedButton(onClick = {
                                val intent = Intent(context, BluetoothSerialService::class.java)
                                context.stopService(intent)
                            }, shape = RoundedCornerShape(12.dp)) {
                                Text("Stop")
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    "Sensores Internos (Telemetría)",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Móvil como nodo sensor físico",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Surface(
                                shape = CircleShape,
                                color = if (isStreamingSensors) Color(0xFF4CAF50).copy(alpha = 0.15f) else Color.Gray.copy(alpha = 0.15f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(modifier = Modifier.size(8.dp).background(if (isStreamingSensors) Color(0xFF4CAF50) else Color.Gray, CircleShape))
                                    Text(
                                        if (isStreamingSensors) "ONLINE" else "STANDBY",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isStreamingSensors) Color(0xFF4CAF50) else Color.Gray
                                    )
                                }
                            }
                        }

                        // Activation switch
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Capturar y Enviar", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    if (isStreamingSensors) "Transmitiendo datos locales..." else "Transmisión inactiva",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isStreamingSensors) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = isStreamingSensors,
                                onCheckedChange = { active ->
                                    if (active && selectedSensors["microphone"] == true && !hasMicPermission) {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                    isStreamingSensors = active
                                }
                            )
                        }

                        // Sampling interval slider
                        Column {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Intervalo de Muestreo", style = MaterialTheme.typography.bodyMedium)
                                Text("${pollingIntervalSecs}s", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            }
                            Slider(
                                value = pollingIntervalSecs.toFloat(),
                                onValueChange = { pollingIntervalSecs = it.coerceIn(0.5f, 10f).toDouble() },
                                valueRange = 0.5f..10f,
                                steps = 19
                            )
                        }

                        Text("Seleccionar Sensores Activos:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                        // Sensor Selection Grid
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            // Row 1
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = selectedSensors["microphone"] == true,
                                    onClick = {
                                        val next = !(selectedSensors["microphone"] ?: false)
                                        if (next && !hasMicPermission) {
                                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                        selectedSensors["microphone"] = next
                                    },
                                    label = { Text("🎙️ Micrófono") },
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = selectedSensors["light"] == true,
                                    onClick = { selectedSensors["light"] = !(selectedSensors["light"] ?: false) },
                                    label = { Text("💡 Luz (${if (hasPhysicalLight) "Física" else "Sim"})") },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            // Row 2
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = selectedSensors["accelerometer"] == true,
                                    onClick = { selectedSensors["accelerometer"] = !(selectedSensors["accelerometer"] ?: false) },
                                    label = { Text("🚀 Acel. (${if (hasPhysicalAccel) "Física" else "Sim"})") },
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = selectedSensors["battery"] == true,
                                    onClick = { selectedSensors["battery"] = !(selectedSensors["battery"] ?: false) },
                                    label = { Text("🔋 Batería") },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            // Row 3 (Extra Sensors)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = selectedSensors["proximity"] == true,
                                    onClick = { selectedSensors["proximity"] = !(selectedSensors["proximity"] ?: false) },
                                    label = { Text("👁️ Proximidad") },
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = selectedSensors["pressure"] == true,
                                    onClick = { selectedSensors["pressure"] = !(selectedSensors["pressure"] ?: false) },
                                    label = { Text("🌡️ Barómetro") },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            // Row 4
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = selectedSensors["gyroscope"] == true,
                                    onClick = { selectedSensors["gyroscope"] = !(selectedSensors["gyroscope"] ?: false) },
                                    label = { Text("⏱️ Giroscopio") },
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = selectedSensors["magnetic"] == true,
                                    onClick = { selectedSensors["magnetic"] = !(selectedSensors["magnetic"] ?: false) },
                                    label = { Text("🧭 Brújula/Mag") },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                        Text("Previsualizaciones en Tiempo Real:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                        // Microphone Wave preview
                        if (selectedSensors["microphone"] == true) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("Amplitud Micrófono", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                        val activeDb = if (hasMicPermission) liveMicDb else simMicValue
                                        Text("${String.format(Locale.US, "%.1f", activeDb)} dB", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                                    }
                                    
                                    if (!hasMicPermission) {
                                        Text("⚠️ Permiso de audio denegado. Usando valor simulado:", fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary)
                                        Slider(
                                            value = simMicValue.toFloat(),
                                            onValueChange = { simMicValue = it.toDouble() },
                                            valueRange = 30f..110f,
                                            modifier = Modifier.height(24.dp)
                                        )
                                    }

                                    val ampDb = if (hasMicPermission) liveMicDb else simMicValue
                                    val heightScale = ((ampDb - 30.0) / 80.0).coerceIn(0.0, 1.0)
                                    
                                    // Animated Wave Canvas
                                    Canvas(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .background(Color.Black.copy(alpha = 0.05f), RoundedCornerShape(8.dp))
                                    ) {
                                        val width = size.width
                                        val height = size.height
                                        val midY = height / 2f
                                        val points = 80
                                        val path = androidx.compose.ui.graphics.Path()
                                        
                                        for (i in 0..points) {
                                            val x = (i.toFloat() / points.toFloat()) * width
                                            val angle = (i.toFloat() / points.toFloat()) * 4f * Math.PI.toFloat() + waveOffset
                                            val y = midY + (sin(angle) * (midY - 4.dp.toPx()) * heightScale).toFloat()
                                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                        }
                                        drawPath(
                                            path = path,
                                            color = if (hasMicPermission) Color(0xFF4CAF50) else Color(0xFF2196F3),
                                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                                        )
                                    }
                                }
                            }
                        }

                        // Light Glow Bulb preview
                        if (selectedSensors["light"] == true) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("Lux Luz Ambiental", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                        val activeLux = if (hasPhysicalLight) liveLightValue.toDouble() else simLightValue
                                        Text("${String.format(Locale.US, "%.1f", activeLux)} Lux", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodyMedium)
                                        
                                        if (!hasPhysicalLight) {
                                            Text("⚠️ Sensor de luz no disponible. Simular:", fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary)
                                            Slider(
                                                value = simLightValue.toFloat(),
                                                onValueChange = { simLightValue = it.toDouble() },
                                                valueRange = 0f..1000f,
                                                modifier = Modifier.height(24.dp)
                                            )
                                        }
                                    }

                                    val currentLux = if (hasPhysicalLight) liveLightValue.toDouble() else simLightValue
                                    val intensity = (currentLux / 1000.0).coerceIn(0.1, 1.0).toFloat()
                                    
                                    Box(
                                        modifier = Modifier
                                            .size(54.dp)
                                            .background(
                                                color = Color(0xFFFFEB3B).copy(alpha = 0.15f + intensity * 0.45f),
                                                shape = CircleShape
                                            )
                                            .border(1.dp, Color(0xFFFFD54F).copy(alpha = intensity), CircleShape),
                                        contentAlignment = Alignment.Center
                                            
                                    ) {
                                        Text("💡", fontSize = (18f + intensity * 10f).sp)
                                    }
                                }
                            }
                        }

                        // Accelerometer Tilt preview
                        if (selectedSensors["accelerometer"] == true) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val ax = if (hasPhysicalAccel) liveAccelValues[0].toDouble() else simAccelX
                                    val ay = if (hasPhysicalAccel) liveAccelValues[1].toDouble() else simAccelY
                                    val az = if (hasPhysicalAccel) liveAccelValues[2].toDouble() else simAccelZ
                                    
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column {
                                            Text("Acelerómetro (G-Force)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "X: ${String.format(Locale.US, "%.2f", ax)} | Y: ${String.format(Locale.US, "%.2f", ay)} | Z: ${String.format(Locale.US, "%.2f", az)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                        Icon(Icons.Default.Build, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                                    }

                                    if (!hasPhysicalAccel) {
                                        Text("⚠️ Sensor físico ausente. Simular inclinación X/Y:", fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary)
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("X: ${String.format(Locale.US, "%.1f", simAccelX)}", fontSize = 10.sp)
                                                Slider(value = simAccelX.toFloat(), onValueChange = { simAccelX = it.toDouble() }, valueRange = -10f..10f)
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("Y: ${String.format(Locale.US, "%.1f", simAccelY)}", fontSize = 10.sp)
                                                Slider(value = simAccelY.toFloat(), onValueChange = { simAccelY = it.toDouble() }, valueRange = -10f..10f)
                                            }
                                        }
                                    }

                                    // Bubble Leveler Canvas
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(64.dp)
                                            .background(Color.Black.copy(alpha = 0.04f), RoundedCornerShape(12.dp))
                                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f), RoundedCornerShape(12.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            val w = size.width
                                            val h = size.height
                                            val centerX = w / 2f
                                            val centerY = h / 2f
                                            
                                            // Draw target ring
                                            drawCircle(color = Color.LightGray.copy(alpha = 0.5f), radius = 24.dp.toPx(), center = Offset(centerX, centerY), style = Stroke(width = 1.dp.toPx()))
                                            drawCircle(color = Color.LightGray.copy(alpha = 0.8f), radius = 6.dp.toPx(), center = Offset(centerX, centerY), style = Stroke(width = 1.dp.toPx()))
                                            
                                            // Calculate bubble offset based on accelerometer values
                                            // Standard gravity is ~9.8 m/s^2. Tilt ranges from -10 to 10
                                            val maxOffsetPx = 30.dp.toPx()
                                            val offX = (-ax / 9.81).coerceIn(-1.0, 1.0) * maxOffsetPx
                                            val offY = (ay / 9.81).coerceIn(-1.0, 1.0) * maxOffsetPx
                                            
                                            // Draw fluid level bubble
                                            drawCircle(
                                                color = Color(0xFFE91E63).copy(alpha = 0.85f),
                                                radius = 10.dp.toPx(),
                                                center = Offset(centerX + offX.toFloat(), centerY + offY.toFloat())
                                            )
                                        }
                                        Text("NIVELADOR", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.Gray.copy(alpha = 0.4f), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp))
                                    }
                                }
                            }
                        }

                        // Battery Level preview
                        if (selectedSensors["battery"] == true) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("Estado de Batería", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "$batteryLevel% ${if (batteryIsCharging) "⚡ (Cargando)" else "🔋 (Descargando)"}",
                                            fontWeight = FontWeight.Bold,
                                            color = if (batteryIsCharging) Color(0xFF4CAF50) else MaterialTheme.colorScheme.primary,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { batteryLevel / 100f },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(4.dp)),
                                        color = if (batteryLevel > 20) MaterialTheme.colorScheme.primary else Color.Red,
                                        trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
                                    )
                                    Text(
                                        "Temp: ${String.format(Locale.US, "%.1f", batteryTemp)}°C | Voltaje: ${String.format(Locale.US, "%.2f", batteryVolt)}V",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        // Extra physical sensors values review list
                        val anyExtraActive = selectedSensors["proximity"] == true || selectedSensors["pressure"] == true || selectedSensors["gyroscope"] == true || selectedSensors["magnetic"] == true
                        if (anyExtraActive) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Lecturas de Sensores de Precisión", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                    
                                    if (selectedSensors["proximity"] == true) {
                                        val activeProx = if (hasPhysicalProximity) liveProximityValue.toDouble() else simProximity
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("👁️ Proximidad:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text("${String.format(Locale.US, "%.1f", activeProx)} cm", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                        if (!hasPhysicalProximity) {
                                            Slider(value = simProximity.toFloat(), onValueChange = { simProximity = it.toDouble() }, valueRange = 0f..10f, modifier = Modifier.height(20.dp))
                                        }
                                    }
                                    
                                    if (selectedSensors["pressure"] == true) {
                                        val activePres = if (hasPhysicalPressure) livePressureValue.toDouble() else simPressure
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("🌡️ Barómetro:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text("${String.format(Locale.US, "%.2f", activePres)} hPa", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                        if (!hasPhysicalPressure) {
                                            Slider(value = simPressure.toFloat(), onValueChange = { simPressure = it.toDouble() }, valueRange = 950f..1050f, modifier = Modifier.height(20.dp))
                                        }
                                    }

                                    if (selectedSensors["gyroscope"] == true) {
                                        val gx = if (hasPhysicalGyro) liveGyroValues[0].toDouble() else simGyroX
                                        val gy = if (hasPhysicalGyro) liveGyroValues[1].toDouble() else simGyroY
                                        val gz = if (hasPhysicalGyro) liveGyroValues[2].toDouble() else simGyroZ
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("⏱️ Giroscopio:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text("X: ${String.format(Locale.US, "%.1f", gx)} | Y: ${String.format(Locale.US, "%.1f", gy)} | Z: ${String.format(Locale.US, "%.1f", gz)} rad/s", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                        if (!hasPhysicalGyro) {
                                            Slider(value = simGyroX.toFloat(), onValueChange = { simGyroX = it.toDouble() }, valueRange = -5f..5f, modifier = Modifier.height(20.dp))
                                        }
                                    }

                                    if (selectedSensors["magnetic"] == true) {
                                        val mx = if (hasPhysicalMagnetic) liveMagneticValues[0].toDouble() else simMagneticX
                                        val my = if (hasPhysicalMagnetic) liveMagneticValues[1].toDouble() else simMagneticY
                                        val mz = if (hasPhysicalMagnetic) liveMagneticValues[2].toDouble() else simMagneticZ
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("🧭 Campo Magnético:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text("X: ${String.format(Locale.US, "%.1f", mx)} | Y: ${String.format(Locale.US, "%.1f", my)} | Z: ${String.format(Locale.US, "%.1f", mz)} uT", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                        if (!hasPhysicalMagnetic) {
                                            Slider(value = simMagneticX.toFloat(), onValueChange = { simMagneticX = it.toDouble() }, valueRange = -60f..60f, modifier = Modifier.height(20.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Monitor Serial (${sessionLogs.size}):", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { app.container.clearSerialLogs() }) {
                        Text("Limpiar")
                    }
                }
            }

            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(350.dp)
                        .background(Color.Black, RoundedCornerShape(8.dp))
                        .padding(8.dp)
                ) {
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        val scrollState = androidx.compose.foundation.rememberScrollState()
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(scrollState)
                        ) {
                            val displayed = sessionLogs.take(100).reversed()
                            displayed.forEach { log ->
                                Text(
                                    text = log,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color.Green,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
