package com.punit.weightdriver.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class DeviceKey(val vid: Int, val pid: Int, val serial: String?)

class UsbDeviceMonitor private constructor(private val app: Context) {
    private val scope = CoroutineScope(Dispatchers.Default)

    private val _connected: MutableStateFlow<Set<DeviceKey>> = MutableStateFlow(emptySet())
    val connected: StateFlow<Set<DeviceKey>> = _connected

    private val usb by lazy { app.getSystemService(Context.USB_SERVICE) as UsbManager }

    private val br = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // Refresh asynchronously to avoid doing heavy work on broadcast thread
            refresh()
        }
    }

    init {
        // initial snapshot and continuous updates
        refresh()
        val f = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
//            addAction(UsbManager.ACTION_USB_STATE)
        }
        try {
            app.registerReceiver(br, f)
        } catch (_: Exception) { /* ignore registration errors on some devices */ }
    }

    /**
     * Refresh the tracked connected set. Only attempt to read serialNumber when
     * usb.hasPermission(device) is true. Wrap serial read in try/catch to avoid RemoteException.
     */
    fun refresh() {
        scope.launch {
            val set = usb.deviceList.values.mapNotNull { d ->
                try {
                    val serial = if (usb.hasPermission(d)) {
                        try {
                            // Some OEMs may still throw — guard it
                            d.serialNumber
                        } catch (_: Exception) {
                            null
                        }
                    } else {
                        null
                    }
                    DeviceKey(d.vendorId, d.productId, serial)
                } catch (_: Exception) {
                    // Defensive: skip devices that cause problems
                    null
                }
            }.toSet()
            _connected.value = set
        }
    }

    fun shutdown() {
        try { app.unregisterReceiver(br) } catch (_: Exception) {}
    }

    companion object {
        @Volatile private var inst: UsbDeviceMonitor? = null
        fun getInstance(ctx: Context): UsbDeviceMonitor {
            return inst ?: synchronized(this) {
                UsbDeviceMonitor(ctx.applicationContext).also { inst = it }
            }
        }
    }
}
