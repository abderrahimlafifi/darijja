package com.mytube.app.util

import android.icu.text.CompactDecimalFormat
import java.util.Locale

private val compact: CompactDecimalFormat by lazy {
    CompactDecimalFormat.getInstance(Locale.getDefault(), CompactDecimalFormat.CompactStyle.SHORT)
}

fun formatCount(n: Long): String = if (n < 0) "" else compact.format(n)

fun formatViews(n: Long): String = when {
    n < 0 -> ""
    n == 1L -> "1 view"
    else -> "${formatCount(n)} views"
}

fun formatSubscribers(n: Long): String = if (n < 0) "" else "${formatCount(n)} subscribers"

fun formatDuration(seconds: Long): String {
    if (seconds <= 0) return ""
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatPosition(ms: Long): String = formatDuration(ms / 1000).ifEmpty { "0:00" }

/** "Uploader · 1.2M views · 2 days ago", skipping empty parts. */
fun joinDot(vararg parts: String?): String = parts.filter { !it.isNullOrBlank() }.joinToString(" · ")
