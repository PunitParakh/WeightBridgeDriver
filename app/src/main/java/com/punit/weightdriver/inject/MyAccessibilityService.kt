package com.punit.weightdriver.inject

import android.annotation.SuppressLint
import android.accessibilityservice.AccessibilityService
import android.content.*
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.content.ClipData
import android.content.ClipboardManager
import com.punit.weightdriver.core.UsbReaderService

class MyAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "MyAccessibilityService"

        private const val PREFS_NAME = "weight_prefs"
        private const val KEY_AUTO_INSERT = "auto_insert_enabled"
        private const val KEY_CLIPBOARD = "clipboard_enabled"
    }

    private val br = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == UsbReaderService.ACTION_WEIGHT) {
                var w = intent.getStringExtra(UsbReaderService.EXTRA_WEIGHT) ?: return

                // ✅ Trim leading zeros
                w = w.replaceFirst("^0+(\\d)".toRegex(), "$1")

                // ✅ Check switches from prefs
                val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val autoInsertEnabled = prefs.getBoolean(KEY_AUTO_INSERT, true)
                val clipboardEnabled = prefs.getBoolean(KEY_CLIPBOARD, true)

                Log.d(TAG, "Received weight: $w autoInsert=$autoInsertEnabled clipboard=$clipboardEnabled")

                try {
                    if (autoInsertEnabled) {
                        // try injecting to focused text field
                        val ok = injectWeightSmart(w)
                        Log.d(TAG, "injectWeightSmart success=$ok value=$w")
                    } else if (clipboardEnabled) {
                        // only copy to clipboard if enabled
                        try {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("weight", w))
                            Log.d(TAG, "Copied to clipboard only: $w")
                        } catch (cEx: Exception) {
                            Log.e(TAG, "Clipboard set failed", cEx)
                        }
                    } else {
                        // neither auto-insert nor clipboard → DB already handled in service
                        Log.d(TAG, "Both autoInsert & clipboard disabled → just DB")
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "inject exception", t)
                }
            }
        }
    }

    @SuppressLint("UnprotectedBroadcastReceiver")
    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "Accessibility service connected")
        val filter = IntentFilter().apply { addAction(UsbReaderService.ACTION_WEIGHT) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            registerReceiver(br, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(br, filter)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        try { unregisterReceiver(br) } catch (_: Exception) {}
        super.onDestroy()
    }

    private fun injectWeightSmart(weight: String): Boolean {
        if (tryInject(weight)) return true
        for (i in 1..3) {
            try { Thread.sleep(200L) } catch (_: InterruptedException) {}
            if (tryInject(weight)) {
                Log.d(TAG, "Retry #$i succeeded")
                return true
            }
        }
        Log.w(TAG, "Injection failed after retries")
        return false
    }

    private fun tryInject(weight: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findFocusEditable(root) ?: findFirstEditable(root) ?: return false

        try {
            val current = target.text?.toString() ?: ""
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) (target.hintText?.toString() ?: "") else ""
            val contentDesc = target.contentDescription?.toString() ?: ""

            val isPlaceholderByHint = current.isNotEmpty() && (current == hint || current == contentDesc)
            val isPlaceholderHeuristic = (!target.isFocused) && current.isNotEmpty() &&
                    current.length <= 20 && !current.any { it.isDigit() }

            val treatAsEmpty = current.isBlank() || isPlaceholderByHint || isPlaceholderHeuristic

            val selStart = runCatching { target.textSelectionStart }.getOrDefault(-1)
            val selEnd = runCatching { target.textSelectionEnd }.getOrDefault(-1)

            val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val clipboardEnabled = prefs.getBoolean(KEY_CLIPBOARD, true)

            if (!treatAsEmpty) {
                if (clipboardEnabled) {
                    // ✅ preserve formatting: use clipboard paste
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("weight", weight))
                    val insertPos = if (selStart >= 0) selStart else current.length
                    setSelectionSafe(target, insertPos, insertPos)
                    return target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                }
            }

            // Empty field or placeholder → safe set full text
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, weight)
            }
            if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                val pos = weight.length
                setSelectionSafe(target, pos, pos)
                return true
            }

            if (clipboardEnabled) {
                // fallback clipboard
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("weight", weight))
                val len = if (treatAsEmpty) 0 else current.length
                setSelectionSafe(target, len, len)
            }
            return target.performAction(AccessibilityNodeInfo.ACTION_PASTE)

        } catch (e: Exception) {
            Log.e(TAG, "tryInject failed", e)
            return false
        }
    }

    private fun setSelectionSafe(node: AccessibilityNodeInfo, start: Int, end: Int) {
        try {
            val selArgs = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end)
            }
            @Suppress("DEPRECATION")
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
        } catch (_: Throwable) { }
    }

    private fun findFocusEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable && node.isFocused) return node
        for (i in 0 until node.childCount) {
            val c = node.getChild(i) ?: continue
            val f = findFocusEditable(c)
            if (f != null) return f
        }
        return null
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val c = node.getChild(i) ?: continue
            val f = findFirstEditable(c)
            if (f != null) return f
        }
        return null
    }
}
