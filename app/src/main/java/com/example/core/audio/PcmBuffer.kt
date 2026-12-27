package com.example.core.audio

/**
 * Mono 16-bit signed linear PCM audio buffer.
 * Duration is always computed from exact sample count and sample rate, never stale metadata.
 */
data class PcmBuffer(
    val samples: ShortArray,
    val sampleRate: Int
) {
    val durationMs: Long
        get() = if (sampleRate <= 0 || samples.isEmpty()) 0L
        else (samples.size.toLong() * 1000L) / sampleRate.toLong()

    val isEmpty: Boolean get() = samples.isEmpty()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PcmBuffer) return false
        return sampleRate == other.sampleRate && samples.contentEquals(other.samples)
    }

    override fun hashCode(): Int = 31 * sampleRate + samples.contentHashCode()
}
