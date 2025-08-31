package com.punit.weightdriver.receivers

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Log
import com.punit.weightdriver.core.UsbReaderService

class UsbAttachReceiver : BroadcastReceiver() {
    companion object { private const val TAG = "UsbAttachReceiver" }

    override fun onReceive(context: Context, intent: Intent) {
        val intentAction = intent.action ?: return
        val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager

        when (intentAction) {
            UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                val device: UsbDevice? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                }

                if (device == null) {
                    Log.w(TAG, "ACTION_USB_DEVICE_ATTACHED but EXTRA_DEVICE missing")
                    return
                }

                Log.d(TAG, "USB attached: vid=${device.vendorId} pid=${device.productId}")

                if (usb.hasPermission(device)) {
                    // Permission already granted — start service immediately
                    startReaderService(context, device)
                } else {
                    // Request permission via PendingIntent -> UsbPermissionReceiver (manifest-registered)
                    val permIntent = Intent(context, UsbPermissionReceiver::class.java).apply {
                        action = UsbReaderService.ACTION_USB_PERMISSION
                        putExtra("vid", device.vendorId)
                        putExtra("pid", device.productId)
                    }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
                    val pi = PendingIntent.getBroadcast(context, 0, permIntent, flags)
                    usb.requestPermission(device, pi)
                    Log.d(TAG, "No permission -> requesting it (PendingIntent -> UsbPermissionReceiver)")
                }
            }

            UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                val device: UsbDevice? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                }

                Log.d(TAG, "USB detached: device=${device?.deviceName ?: "unknown"}")

                // broadcast device disconnected so UI/service can react (optional extras)
                val b = Intent(UsbReaderService.ACTION_DEVICE_DISCONNECTED).apply {
                    device?.let {
                        putExtra("vid", it.vendorId)
                        putExtra("pid", it.productId)
                    }
                    setPackage(context.packageName)
                }
                context.sendBroadcast(b)
            }
        }
    }

    /**
     * Start the foreground reader service and broadcast a device-connected intent.
     * Accepts nullable device and returns early when null (safer than forcing non-null).
     */
    private fun startReaderService(context: Context, device: UsbDevice?) {
        if (device == null) return

        val svc = Intent(context, com.punit.weightdriver.core.UsbReaderService::class.java).apply {
            putExtra("vid", device.vendorId)
            putExtra("pid", device.productId)
            putExtra("devName", device.deviceName)
            try { putExtra("serial", device.serialNumber) } catch (_: Exception) {}
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(svc)
        } else {
            context.startService(svc)
        }

        // notify app components that a device was connected
        val b = Intent(UsbReaderService.ACTION_DEVICE_CONNECTED).apply {
            putExtra("vid", device.vendorId)
            putExtra("pid", device.productId)
            try { putExtra("serial", device.serialNumber) } catch (_: Exception) {}
            setPackage(context.packageName)
        }
        context.sendBroadcast(b)
    }
}
