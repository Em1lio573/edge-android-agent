package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.pm.ServiceInfo
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MyApplication
import com.example.data.local.SessionLogEntity
import com.example.domain.usecase.ParseSerialLineUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import java.io.InputStream
import java.util.UUID

class BluetoothSerialService : Service() {

    private val binder = LocalBinder()
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private lateinit var app: MyApplication

    private val _dataFlow = MutableSharedFlow<String>(extraBufferCapacity = 100)
    val dataFlow: SharedFlow<String> = _dataFlow

    private var socket: BluetoothSocket? = null
    private var activeDeviceIdentifier = "BT-DEFAULT"
    private var isCapturing = false

    // Standard SPP UUID
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    inner class LocalBinder : Binder() {
        fun getService(): BluetoothSerialService = this@BluetoothSerialService
    }

    private var wakeLock: android.os.PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        app = applicationContext as MyApplication
        createNotificationChannel()
        
        val powerManager = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        wakeLock = powerManager.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "IIoT::BtWakeLock")
        wakeLock?.acquire()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = NotificationCompat.Builder(this, "bt_channel")
            .setContentTitle("IIoT Platform")
            .setContentText("Capturando datos por Bluetooth...")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .build()
            
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            startForeground(2, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(2, notification)
        }

        val deviceId = intent?.getStringExtra("DEVICE_ID") ?: activeDeviceIdentifier
        val macAddress = intent?.getStringExtra("MAC_ADDRESS") ?: ""
        
        if (macAddress.isNotEmpty()) {
            connect(macAddress, deviceId)
        }
        
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        disconnect()
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (e: Exception) {
            Log.e("BT", "Error releasing wakelock", e)
        }
        try {
            scope.cancel()
        } catch (e: Exception) {
            // ignore
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    @SuppressLint("MissingPermission")
    fun connect(macAddress: String, deviceId: String) {
        stopCapture()
        isCapturing = true
        activeDeviceIdentifier = deviceId
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = btManager.adapter
        if (adapter == null) return

        val device = adapter.getRemoteDevice(macAddress)
        app.container.addSerialLog("Connecting to BT $macAddress...")
        scope.launch {
            try {
                socket = device.createRfcommSocketToServiceRecord(sppUuid)
                socket?.connect()
                isCapturing = true
                Log.d("BT", "Connected to $macAddress")
                app.container.addSerialLog("Connected to BT $macAddress")
                startListening(socket?.inputStream)
            } catch (e: Exception) {
                Log.e("BT", "Error connecting", e)
                app.container.addSerialLog("BT Connection failed: ${e.message}")
                try { socket?.close() } catch (ignored: Exception) {}
            }
        }
    }

    private fun startListening(inputStream: InputStream?) {
        inputStream ?: return
        val buffer = ByteArray(1024)
        val stringBuilder = java.lang.StringBuilder()

        while (isCapturing) {
            try {
                val bytes = inputStream.read(buffer)
                if (bytes <= 0) {
                    app.container.addSerialLog("BT connection disconnected or EOF.")
                    break
                }
                val str = String(buffer, 0, bytes, Charsets.UTF_8)
                stringBuilder.append(str)
                
                var newlineIndex = stringBuilder.indexOf('\n')
                while (newlineIndex != -1) {
                    val line = stringBuilder.substring(0, newlineIndex).trim()
                    stringBuilder.delete(0, newlineIndex + 1)
                    
                    if (line.isNotEmpty()) {
                        _dataFlow.tryEmit(line)
                        app.container.addSerialLog(line)
                        val readings = ParseSerialLineUseCase.parseLine(line, activeDeviceIdentifier)
                        scope.launch {
                            if (readings.isNotEmpty()) {
                                app.container.syncRepository.saveReading(readings.first())
                                if (readings.size > 1) {
                                    readings.drop(1).forEach { app.container.syncRepository.saveReading(it) }
                                }
                            }
                        }
                    }
                    newlineIndex = stringBuilder.indexOf('\n')
                }
            } catch (e: Exception) {
                Log.e("BT", "Lost connection", e)
                break
            }
        }
    }

    private fun stopCapture() {
        isCapturing = false
        try {
            socket?.close()
        } catch (e: Exception) {}
        socket = null
    }

    fun disconnect() {
        stopCapture()
        stopSelf()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            "bt_channel",
            "Bluetooth Capture Service",
            NotificationManager.IMPORTANCE_LOW
        )
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }
}
