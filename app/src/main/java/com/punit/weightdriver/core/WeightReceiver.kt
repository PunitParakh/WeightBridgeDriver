package com.punit.weightdriver.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.punit.weightdriver.data.WeightRepository

/**
 * Manifest-registered receiver used for external broadcasts (adb testing, etc).
 *
 * Important behaviour:
 * - If a broadcast comes *from our service* (extra "extra.source" == "service") we IGNORE it here,
 *   because the service already handled DB + clipboard. This avoids duplicates.
 * - For *external* broadcasts (no source or other source), this receiver:
 *     1) Inserts the weight into DB (so Recent tab is updated)
 *     2) Copies to clipboard if user prefs allow
 *     3) Does NOT call AccessibilityService directly — AccessibilityService (if enabled)
 *        will also receive the same broadcast (dynamic receiver) and will perform injection.
 */
class WeightReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "WeightReceiver"

        // local keys/constants to avoid unresolved references across files/branches
        private const val ACTION_WEIGHT = "com.punit.weightdriver.WEIGHT"
        private const val EXTRA_WEIGHT = "extra.weight"
        private const val EXTRA_SOURCE = "extra.source"
        private const val SOURCE_SERVICE = "service"

        private const val PREFS_NAME = "weight_prefs"
        private const val KEY_CLIPBOARD = "clipboard_enabled"
        private const val KEY_AUTO_INSERT = "auto_insert_enabled"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_WEIGHT) return

        val weight = intent.getStringExtra(EXTRA_WEIGHT)?.trim() ?: return
        val source = intent.getStringExtra(EXTRA_SOURCE)

        Log.d(TAG, "onReceive: weight=$weight source=$source")

        // If this broadcast came from our own service, skip — service already inserted/copyed.
        if (source == SOURCE_SERVICE) {
            Log.d(TAG, "Ignoring broadcast from service (already handled): $weight")
            return
        }

        // Keep receiver alive for async work
        val pending = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                // 1) Insert into DB (so Recent tab always gets a record when broadcast comes externally)
                try {
                    WeightRepository.getInstance(context.applicationContext).insert(weight)
                    Log.d(TAG, "DB insert complete: $weight")
                } catch (dbEx: Exception) {
                    Log.e(TAG, "DB insert failed", dbEx)
                }

                // 2) Copy to clipboard if enabled in prefs
                try {
                    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    val copyEnabled = prefs.getBoolean(KEY_CLIPBOARD, true)
                    if (copyEnabled) {
                        withContext(Dispatchers.Main) {
                            try {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = ClipData.newPlainText("weight", weight)
                                cm.setPrimaryClip(clip)
                                Log.d(TAG, "Clipboard set: $weight")
                            } catch (cEx: Exception) {
                                Log.e(TAG, "Clipboard set failed", cEx)
                            }
                        }
                    } else {
                        Log.d(TAG, "Clipboard disabled by prefs")
                    }
                } catch (cOuter: Exception) {
                    Log.e(TAG, "Clipboard branch failed", cOuter)
                }

                // 3) Auto-insert: do NOT directly call AccessibilityService here.
                //    The AccessibilityService already registers a dynamic receiver for ACTION_WEIGHT
                //    and will receive the same broadcast (if accessibility is enabled) and perform injection.
                //    (No extra action required here.)
                Log.d(TAG, "External weight processed (no direct injection).")

            } finally {
                pending.finish()
            }
        }
    }
}
