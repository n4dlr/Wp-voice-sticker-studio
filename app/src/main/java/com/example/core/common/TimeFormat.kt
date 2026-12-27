package com.example.core.common

import java.util.Locale

object TimeFormat {
    const val MAX_AUDIO_DURATION_MS: Long = 10_000L

    /** Formats milliseconds as MM:SS.cc (e.g. 00:07.35). */
    fun formatPrecise(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSeconds = clamped / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val centiseconds = (clamped % 1000L) / 10L
        return String.format(Locale.US, "%02d:%02d.%02d", minutes, seconds, centiseconds)
    }

    /** Formats duration against the 10-second cap (e.g. "00:07.35 / 00:10.00"). */
    fun formatWithLimit(ms: Long, limitMs: Long = MAX_AUDIO_DURATION_MS): String {
        return "${formatPrecise(ms)} / ${formatPrecise(limitMs)}"
    }

    /** Formats bytes into a concise human-readable label (e.g. "42.3 KB"). */
    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.2f MB", mb)
    }
}
