package com.example.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Binder
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MyApplication
import com.example.data.local.SessionLogEntity
import com.example.domain.usecase.ParseSerialLineUseCase
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

class UsbSerialService : Service(), SerialInputOutputManager.Listener {

    private val binder = LocalBinder()
    private var usbIoManager: SerialInputOutputManager? = null
    private var port: UsbSerialPort? = null
    private var connection: UsbDeviceConnection? = null
    
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private lateinit var app: MyApplication

    private val _dataFlow = MutableSharedFlow<String>(extraBufferCapacity = 100)
    val dataFlow: SharedFlow<String> = _dataFlow

    private var activeDeviceIdentifier = "USB-DEFAULT"
    private var buffer = StringBuilder()

    inner class LocalBinder : Binder() {
        fun getService(): UsbSerialService = this@UsbSerialService
    }

    private var wakeLock: android.os.PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        app = applicationContext as MyApplication
        createNotificationChannel()
        
        val powerManager = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        wakeLock = powerManager.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "IIoT::UsbWakeLock")
        wakeLock?.acquire()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = NotificationCompat.Builder(this, "usb_channel")
            .setContentTitle("IIoT Platform")
            .setContentText("Capturando datos por USB...")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .build()
            
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(1, notification)
        }

        val deviceId = intent?.getStringExtra("DEVICE_ID") ?: activeDeviceIdentifier
        val baudRate = intent?.getIntExtra("BAUD_RATE", 115200) ?: 115200
        
        connect(baudRate, deviceId)
        
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        disconnect()
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (e: Exception) {
            Log.e("USB", "Error releasing wakelock", e)
        }
        try {
            scope.cancel()
        } catch (e: Exception) {
            // ignore
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    fun connect(baudRate: Int, deviceId: String) {
        stopCapture()
        isDisconnecting = false
        buffer.clear()
        
        scope.launch {
            val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
            val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
            if (drivers.isEmpty()) {
                Log.e("USB", "No drivers found")
                app.container.addSerialLog("System Error: No USB drivers found.")
                return@launch
            }

            val driver = drivers[0]
            app.container.addSerialLog("Connecting to ${driver.device.deviceName} at $baudRate baud...")
            connection = usbManager.openDevice(driver.device)
            if (connection == null) {
                app.container.addSerialLog("Connection failed. Check USB permission.")
                Log.e("USB", "Connection failed. Need permission?")
                return@launch
            }

            port = driver.ports[0]
            try {
                port?.open(connection)
                port?.setParameters(baudRate, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
                port?.dtr = true
                port?.rts = true
                activeDeviceIdentifier = deviceId

                usbIoManager = SerialInputOutputManager(port, this@UsbSerialService)
                usbIoManager?.start()
                Log.d("USB", "Connected successfully")
                app.container.addSerialLog("Connected to ${driver.device.deviceName} successfully.")
            } catch (e: Exception) {
                Log.e("USB", "Error connecting", e)
                app.container.addSerialLog("Error connecting: ${e.message}")
            }
        }
    }
    
    @Volatile private var isDisconnecting = false
    
    private fun stopCapture() {
        isDisconnecting = true
        usbIoManager?.stop()
        usbIoManager = null
        try {
            port?.close()
        } catch (e: Exception) {
            // ignore
        }
        port = null
        try {
            connection?.close()
        } catch (e: Exception) {}
        connection = null
    }

    fun disconnect() {
        stopCapture()
        stopSelf()
    }

    override fun onNewData(data: ByteArray?) {
        data?.let {
            val str = String(it, Charsets.UTF_8)
            buffer.append(str)
            processBuffer()
        }
    }

    private fun processBuffer() {
        var newlineIndex = buffer.indexOf('\n')
        while (newlineIndex != -1) {
            val line = buffer.substring(0, newlineIndex).trim()
            buffer.delete(0, newlineIndex + 1)
            
            if (line.isNotEmpty()) {
                scope.launch {
                    _dataFlow.emit(line)
                    app.container.addSerialLog(line)
                    val readings = ParseSerialLineUseCase.parseLine(line, activeDeviceIdentifier)
                    if (readings.isNotEmpty()) {
                        app.container.syncRepository.saveReading(readings.first())
                        if (readings.size > 1) {
                            readings.drop(1).forEach { app.container.syncRepository.saveReading(it) }
                        }
                    }
                }
            }
            newlineIndex = buffer.indexOf('\n')
        }
    }

    override fun onRunError(e: java.lang.Exception?) {
        if (!isDisconnecting) {
            Log.e("USB", "Runner disconnected", e)
            disconnect()
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            "usb_channel",
            "USB Capture Service",
            NotificationManager.IMPORTANCE_LOW
        )
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }
}
