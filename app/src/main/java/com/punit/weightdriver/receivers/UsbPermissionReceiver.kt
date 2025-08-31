package com.punit.weightdriver.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Log
import com.punit.weightdriver.core.UsbReaderService

private const val TAG = "UsbPermReceiver"

class UsbPermissionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != UsbReaderService.ACTION_USB_PERMISSION) return

        val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }

        val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
        Log.d(TAG, "USB permission callback: granted=$granted device=$device")

        // Always restart the foreground service so it can react (start loop if permission given).
        val i = Intent(context, UsbReaderService::class.java).apply {
            if (device != null) {
                putExtra("vid", device.vendorId)
                putExtra("pid", device.productId)
            }
            // Tell service that this start comes from the permission callback and include the result.
            putExtra("permission_result_known", true)
            putExtra("permission_result", granted)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(i)
        } else {
            context.startService(i)
        }

        // Also notify UI that device is connected if granted — this helps lists refresh.
        if (granted && device != null) {
            context.sendBroadcast(
                Intent(UsbReaderService.ACTION_DEVICE_CONNECTED)
                    .putExtra("vid", device.vendorId)
                    .putExtra("pid", device.productId)
                    .setPackage(context.packageName)
            )
        }
    }
}
