package com.punit.weightdriver.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.*
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.punit.weightdriver.R
import com.punit.weightdriver.data.AppDatabase
import com.punit.weightdriver.data.WeightEntity
import kotlinx.coroutines.*

private const val TAG = "UsbReaderService"

class UsbReaderService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val usb by lazy { getSystemService(Context.USB_SERVICE) as UsbManager }

    private var port: UsbSerialPort? = null
    private var running = false
    private val buf = ByteArray(1024)

    private var preferredVid: Int? = null
    private var preferredPid: Int? = null

    private val PREFS_NAME = "weight_prefs"
    private val KEY_SERVICE_RUNNING = "service_running"

    // ✅ DB handle
    private val db by lazy { AppDatabase.getInstance(this) }
    private val weightDao by lazy { db.weightDao() }

    // listen for detach so we can stop the loop (but keep service alive)
    private val detachReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == UsbManager.ACTION_USB_DEVICE_DETACHED) {
                Log.d(TAG, "Device detached broadcast received")
                updateNotif("Device detached")
                stopLoop()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "onCreate")

        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit().putBoolean(KEY_SERVICE_RUNNING, true).apply()

        registerReceiver(detachReceiver, IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED))

        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand intent=$intent")

        // ✅ Start foreground here instead of onCreate
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
                NOTIF_ID,
                buildNotif("Waiting for device…"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIF_ID, buildNotif("Waiting for device…"))
        }

        intent?.getIntExtra("vid", -1)?.takeIf { it > 0 }?.let { preferredVid = it }
        intent?.getIntExtra("pid", -1)?.takeIf { it > 0 }?.let { preferredPid = it }

        val permKnown = intent?.getBooleanExtra("permission_result_known", false) ?: false
        val permGranted = intent?.getBooleanExtra("permission_result", false) ?: false

        if (permKnown && !permGranted) {
            Log.d(TAG, "Permission result known: denied")
            updateNotif("USB permission denied")
            serviceScope.launch {
                delay(1000)
                restartIfDeviceAvailable()
            }
            return START_STICKY
        }

        if (permKnown && permGranted) {
            Log.d(TAG, "Permission result known: granted -> attempt to start immediately")
            restartIfDeviceAvailable()
            serviceScope.launch {
                delay(800)
                if (!running) restartIfDeviceAvailable()
            }
            return START_STICKY
        }

        if (!running) {
            val device = selectDevice()
            if (device == null) {
                Log.d(TAG, "No device found on start")
                updateNotif("No USB device")
            } else if (!usb.hasPermission(device)) {
                Log.d(TAG, "Device found but no permission yet")
                updateNotif("Waiting for permission…")
            } else {
                Log.d(TAG, "Device found and permission present — starting loop")
                startLoop(device)
            }
        }

        // debug/test injection
        intent?.getStringExtra(EXTRA_WEIGHT)?.let { w ->
            broadcastWeight(w)
        }

        return START_STICKY
    }


    private fun selectDevice(): UsbDevice? {
        val vid = preferredVid
        val pid = preferredPid
        val devices = usb.deviceList.values
        return if (vid != null && pid != null) {
            devices.firstOrNull { it.vendorId == vid && it.productId == pid }
        } else {
            devices.firstOrNull()
        }
    }

    private fun startLoop(device: UsbDevice) {
        if (running) return
        running = true

        serviceScope.launch {
            try {
                Log.d(TAG, "Probing device: vid=${device.vendorId} pid=${device.productId}")
                val driver = UsbSerialProber.getDefaultProber().probeDevice(device)
                if (driver == null) {
                    updateNotif("No serial driver for device")
                    stopLoop(); return@launch
                }
                if (!usb.hasPermission(device)) {
                    updateNotif("Permission denied")
                    stopLoop(); return@launch
                }

                val conn = usb.openDevice(device) ?: run {
                    updateNotif("Open failed"); stopLoop(); return@launch
                }

                val p = driver.ports.firstOrNull() ?: run {
                    updateNotif("No serial ports"); stopLoop(); return@launch
                }

                port = p
                p.open(conn)
                p.setParameters(9600, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)

                updateNotif("Reading…")
                Log.d(TAG, "Port opened, entering read loop")

                val sb = StringBuilder()
                while (isActive && running) {
                    val n = try { p.read(buf, 1000) } catch (e: Exception) { 0 }
                    if (n > 0) {
                        val s = String(buf, 0, n, Charsets.UTF_8)
                        sb.append(s)
                        val parts = sb.toString().split(Regex("[\r\n]+"))
                        val lastFrag = if (sb.endsWith("\n") || sb.endsWith("\r")) "" else parts.lastOrNull() ?: ""
                        val complete = if (lastFrag.isEmpty()) parts else parts.dropLast(1)
                        for (line in complete) {
                            val weight = line.trim()
                            if (weight.isNotEmpty()) {
                                broadcastWeight(weight)
                                // ✅ save to DB
//                                saveWeight(weight)
                            }
                        }
                        sb.setLength(0)
                        if (lastFrag.isNotEmpty()) sb.append(lastFrag)
                    } else {
                        delay(100)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "startLoop exception", e)
                updateNotif("Error: ${e.message ?: "unknown"}")
                stopLoop()
            } finally {
                try { port?.close() } catch (_: Exception) {}
                port = null
            }
        }
    }

    private fun normalizeWeight(raw: String): String {
        return try {
            val cleaned = raw.trim().replace(Regex("[^0-9.]"), "")
            if (cleaned.isEmpty()) return raw
            val d = cleaned.toDouble()
            if (cleaned.contains(".")) String.format("%.2f", d) else d.toString()
        } catch (_: Exception) {
            raw
        }
    }

    private fun broadcastWeight(weight: String) {
        val b = Intent(ACTION_WEIGHT).putExtra(EXTRA_WEIGHT, weight).setPackage(packageName)
        sendBroadcast(b)
        updateNotif("Last: $weight")
        Log.d(TAG, "Read weight: $weight")
    }

    private fun saveWeight(weight: String) {
        serviceScope.launch {
            try {
                weightDao.insert(
                    WeightEntity(
                        value = weight,
                        timestamp = System.currentTimeMillis()
                    )
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to insert weight", e)
            }
        }
    }

    private fun stopLoop() {
        running = false
        try { port?.close() } catch (_: Exception) {}
        port = null
    }

    fun restartIfDeviceAvailable() {
        serviceScope.launch {
            stopLoop()
            delay(200)
            val device = selectDevice()
            if (device != null && usb.hasPermission(device)) {
                Log.d(TAG, "Restarting loop after permission / event")
                startLoop(device)
            } else {
                updateNotif("Waiting for device/permission…")
            }
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(CHANNEL_ID, "Weight Driver", NotificationManager.IMPORTANCE_LOW)
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotif(text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("WeightDriver running")
            .setContentText(text)
            .setOngoing(true)
            .build()
    }

    private fun updateNotif(text: String) {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotif(text))
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy")
        stopLoop()
        serviceScope.cancel()
        try { unregisterReceiver(detachReceiver) } catch (_: Exception) {}

        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit().putBoolean(KEY_SERVICE_RUNNING, false).apply()

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "weight_driver"
        const val NOTIF_ID = 1001

        const val ACTION_USB_PERMISSION = "com.punit.weightdriver.USB_PERMISSION"
        const val ACTION_DEVICE_CONNECTED = "com.punit.weightdriver.DEVICE_CONNECTED"
        const val ACTION_DEVICE_DISCONNECTED = "com.punit.weightdriver.DEVICE_DISCONNECTED"

        const val ACTION_WEIGHT = "com.punit.weightdriver.WEIGHT"
        const val EXTRA_WEIGHT = "extra.weight"

        const val ACTION_PROFILE_UPDATED = "com.punit.weightdriver.PROFILE_UPDATED"
    }
}