package com.punit.weightdriver.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.punit.weightdriver.core.UsbReaderService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            context?.let {
                val i = Intent(it, UsbReaderService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) it.startForegroundService(i) else it.startService(i)
            }
        }
    }
}

