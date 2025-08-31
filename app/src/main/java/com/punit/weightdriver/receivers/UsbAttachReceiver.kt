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

private const val TAG = "UsbAttachReceiver"

class UsbAttachReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val act = intent.action ?: return
        val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager

        when (act) {
            UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                }

                if (device == null) {
                    Log.w(TAG, "USB attached but device extra is null")
                    return
                }

                Log.d(TAG, "USB attached: vid=${device.vendorId} pid=${device.productId}")

                if (usb.hasPermission(device)) {
                    Log.d(TAG, "Already have permission → starting service")
                    startReaderService(context, device)
                } else {
                    Log.d(TAG, "No permission → requesting it (PendingIntent -> UsbPermissionReceiver)")

                    val permIntent = Intent(context, UsbPermissionReceiver::class.java).apply {
                        action = UsbReaderService.ACTION_USB_PERMISSION
                    }

                    // Use deviceId as requestCode so different device requests don't collide
                    val requestCode = device.deviceId
                    val pi = PendingIntent.getBroadcast(
                        context,
                        requestCode,
                        permIntent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    usb.requestPermission(device, pi)

                    // Start the service now so process stays alive while permission dialog is shown.
                    startReaderService(context, device, awaitingPermission = true)
                }
            }

            UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                Log.d(TAG, "USB detached")
                context.sendBroadcast(
                    Intent(UsbReaderService.ACTION_DEVICE_DISCONNECTED)
                        .setPackage(context.packageName)
                )
            }

            else -> {
                // ignore other actions
            }
        }
    }

    private fun startReaderService(context: Context, device: UsbDevice, awaitingPermission: Boolean = false) {
        val i = Intent(context, UsbReaderService::class.java).apply {
            putExtra("vid", device.vendorId)
            putExtra("pid", device.productId)
            putExtra("devName", device.deviceName)
            if (awaitingPermission) putExtra("awaiting_permission", true)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(i)
        } else {
            context.startService(i)
        }

        // Notify app/UI of connected device (helps device list refresh)
        context.sendBroadcast(
            Intent(UsbReaderService.ACTION_DEVICE_CONNECTED)
                .putExtra("vid", device.vendorId)
                .putExtra("pid", device.productId)
                .setPackage(context.packageName)
        )
    }
}
