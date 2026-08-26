package com.khaznati.app.core.util

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import com.khaznati.app.R
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

object Format {

    fun bytes(context: Context, size: Long): String = when {
        size < 1024 -> context.getString(R.string.size_bytes, size.toFloat())
        size < 1024 * 1024 -> context.getString(R.string.size_kb, size / 1024f)
        size < 1024 * 1024 * 1024 -> context.getString(R.string.size_mb, size / (1024f * 1024f))
        else -> context.getString(R.string.size_gb, size / (1024f * 1024f * 1024f))
    }

    fun duration(millis: Long?): String {
        if (millis == null || millis <= 0) return ""
        val hours = TimeUnit.MILLISECONDS.toHours(millis)
        val minutes = TimeUnit.MILLISECONDS.toMinutes(millis) % 60
        val seconds = TimeUnit.MILLISECONDS.toSeconds(millis) % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun date(millis: Long?): String =
        millis?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) } ?: ""

    fun dateTime(millis: Long): String =
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))

    fun timeOfDay(millis: Long): String =
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(millis))
}

/**
 * Clipboard helper for credentials: marks the clip sensitive (Android 13+ hides the
 * preview) and best-effort clears it after 60 s if it has not been replaced.
 */
object SensitiveClipboard {

    fun copy(context: Context, label: String, value: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        clipboard.setPrimaryClip(clip)
        Handler(Looper.getMainLooper()).postDelayed({
            runCatching {
                if (clipboard.primaryClip?.getItemAt(0)?.text?.toString() == value) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        clipboard.clearPrimaryClip()
                    } else {
                        clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
                    }
                }
            }
        }, 60_000)
    }
}
