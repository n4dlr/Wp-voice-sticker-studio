package com.example.core.audio

import com.example.core.common.TimeFormat
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tanh

enum class NormalizationTarget(
    val id: String,
    val label: String,
    val targetRmsDbfs: Float,
    val peakCeiling: Float
) {
    PUNCHY("punchy", "WhatsApp Punchy (-13 dB)", -13f, 0.94f),
    BALANCED("balanced", "Balanced (-16 dB)", -16f, 0.90f),
    PEAK_ONLY("peak_only", "Peak Safe (-1 dB)", -18f, 0.94f);

    companion object {
        fun fromId(id: String): NormalizationTarget =
            entries.firstOrNull { it.id == id } ?: PUNCHY
    }
}

enum class LoudnessStatus(val label: String) {
    SILENT("Silent"),
    VERY_QUIET("Very Quiet"),
    QUIET("Quiet"),
    BALANCED("Balanced"),
    LOUD("Loud"),
    CLIPPING("Clipping Risk")
}

data class AudioLoudnessReport(
    val peakLinear: Float,
    val rmsLinear: Float,
    val peakDbfs: Float,
    val rmsDbfs: Float,
    val recommendedGainDb: Float,
    val status: LoudnessStatus
) {
    val needsBoost: Boolean get() = status == LoudnessStatus.VERY_QUIET || status == LoudnessStatus.QUIET
    val peakLabel: String get() = if (peakLinear <= 0.0005f) "-∞ dB" else String.format(java.util.Locale.US, "%.1f dB", peakDbfs)
    val rmsLabel: String get() = if (rmsLinear <= 0.0005f) "-∞ dB" else String.format(java.util.Locale.US, "%.1f dB", rmsDbfs)
}

data class AudioEditParams(
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = TimeFormat.MAX_AUDIO_DURATION_MS,
    val volume: Float = 1.0f,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val normalize: Boolean = false,
    val normalizationTarget: NormalizationTarget = NormalizationTarget.PUNCHY,
    val removeSilence: Boolean = false,
    val voiceEffect: VoiceEffectParams = VoiceEffectParams(),
    val soundEffects: List<SoundEffectMix> = emptyList()
)

enum class TrimHandle { START, END }

data class TrimClampResult(
    val startMs: Long,
    val endMs: Long,
    val wasClamped: Boolean,
    val alertMessage: String? = null
) {
    val selectedDurationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

sealed class DurationValidationResult {
    data class Valid(val durationMs: Long) : DurationValidationResult()
    data object Empty : DurationValidationResult()
    data class ExceedsLimit(val durationMs: Long, val maxMs: Long = TimeFormat.MAX_AUDIO_DURATION_MS) :
        DurationValidationResult()
}

/**
 * Pure Kotlin DSP engine for trimming, fading, gain, peak normalization,
 * silence removal, resampling, waveform extraction, and strict 10-second enforcement.
 */
object AudioProcessor {
    const val MAX_DURATION_MS: Long = TimeFormat.MAX_AUDIO_DURATION_MS
    const val MIN_TRIM_SPAN_MS: Long = 250L
    const val TARGET_SAMPLE_RATE: Int = 48_000

    fun validateDuration(durationMs: Long): DurationValidationResult = when {
        durationMs <= 0L -> DurationValidationResult.Empty
        durationMs > MAX_DURATION_MS -> DurationValidationResult.ExceedsLimit(durationMs, MAX_DURATION_MS)
        else -> DurationValidationResult.Valid(durationMs)
    }

    /**
     * Validates and optionally auto-clamps a proposed [proposedStartMs]..[proposedEndMs] trim window
     * against [totalDurationMs] and WhatsApp's strict [maxDurationMs] (10.00s).
     */
    fun clampTrimWindow(
        proposedStartMs: Long,
        proposedEndMs: Long,
        totalDurationMs: Long,
        activeHandle: TrimHandle = TrimHandle.END,
        autoClampToLimit: Boolean = true,
        maxDurationMs: Long = MAX_DURATION_MS
    ): TrimClampResult {
        if (totalDurationMs <= 0L) {
            return TrimClampResult(0L, 0L, wasClamped = false)
        }
        val minSpan = minOf(MIN_TRIM_SPAN_MS, totalDurationMs)
        var start = proposedStartMs.coerceIn(0L, totalDurationMs)
        var end = proposedEndMs.coerceIn(0L, totalDurationMs)
        var clamped = false
        var message: String? = null

        // Enforce minimum window length
        if (end - start < minSpan) {
            if (activeHandle == TrimHandle.START) {
                start = (end - minSpan).coerceAtLeast(0L)
            } else {
                end = (start + minSpan).coerceAtMost(totalDurationMs)
            }
            clamped = true
            message = "Minimum clip length is ${TimeFormat.formatPrecise(minSpan)}."
        }

        // Enforce WhatsApp 10.00s maximum ceiling
        if (end - start > maxDurationMs) {
            if (autoClampToLimit) {
                if (activeHandle == TrimHandle.START) {
                    start = (end - maxDurationMs).coerceAtLeast(0L)
                } else {
                    end = (start + maxDurationMs).coerceAtMost(totalDurationMs)
                }
                clamped = true
                message = "Auto-clamped to ${TimeFormat.formatPrecise(maxDurationMs)} for WhatsApp compatibility."
            } else {
                message = "Selected segment exceeds ${TimeFormat.formatPrecise(maxDurationMs)} WhatsApp limit."
            }
        }

        return TrimClampResult(start, end, wasClamped = clamped, alertMessage = message)
    }

    /** Returns normalized linear peak [0f..1f] and peak dBFS string (e.g., "-3.2 dB"). */
    fun computePeakLevel(buffer: PcmBuffer): Float {
        if (buffer.isEmpty) return 0f
        var maxAmp = 0
        for (s in buffer.samples) {
            val a = abs(s.toInt())
            if (a > maxAmp) maxAmp = a
        }
        return (maxAmp.toFloat() / Short.MAX_VALUE.toFloat()).coerceIn(0f, 1f)
    }

    fun formatDbfs(linearLevel: Float): String {
        if (linearLevel <= 0.0005f) return "-∞ dB"
        val db = 20.0 * log10(linearLevel.toDouble())
        return String.format(java.util.Locale.US, "%.1f dB", db.coerceIn(-60.0, 0.0))
    }

    /** Computes RMS loudness, peak level, status classification, and suggested makeup gain in dB. */
    fun analyzeLoudness(
        buffer: PcmBuffer,
        target: NormalizationTarget = NormalizationTarget.PUNCHY
    ): AudioLoudnessReport {
        if (buffer.isEmpty) {
            return AudioLoudnessReport(0f, 0f, -60f, -60f, 0f, LoudnessStatus.SILENT)
        }
        var maxAmp = 0
        var sumSq = 0.0
        for (s in buffer.samples) {
            val v = s.toDouble() / Short.MAX_VALUE.toDouble()
            val a = abs(s.toInt())
            if (a > maxAmp) maxAmp = a
            sumSq += v * v
        }
        val peak = (maxAmp.toFloat() / Short.MAX_VALUE.toFloat()).coerceIn(0f, 1f)
        val rms = sqrt(sumSq / buffer.samples.size.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)
        val peakDb = if (peak <= 0.0005f) -60f else (20.0 * log10(peak.toDouble())).toFloat().coerceIn(-60f, 0f)
        val rmsDb = if (rms <= 0.0005f) -60f else (20.0 * log10(rms.toDouble())).toFloat().coerceIn(-60f, 0f)

        val status = when {
            peak < 0.008f -> LoudnessStatus.SILENT
            peak >= 0.985f -> LoudnessStatus.CLIPPING
            rmsDb < -26f -> LoudnessStatus.VERY_QUIET
            rmsDb < -19f -> LoudnessStatus.QUIET
            rmsDb <= -11f -> LoudnessStatus.BALANCED
            else -> LoudnessStatus.LOUD
        }
        val recDb = if (status == LoudnessStatus.SILENT) {
            0f
        } else {
            (target.targetRmsDbfs - rmsDb).coerceIn(-6f, 24f)
        }
        return AudioLoudnessReport(peak, rms, peakDb, rmsDb, recDb, status)
    }

    /**
     * Automated RMS + peak soft-limiter normalizer. Safely raises quiet microphone recordings
     * to WhatsApp-friendly loudness while preventing harsh digital clipping.
     */
    fun autoNormalize(
        source: PcmBuffer,
        target: NormalizationTarget = NormalizationTarget.PUNCHY
    ): PcmBuffer {
        if (source.isEmpty) return source
        if (target == NormalizationTarget.PEAK_ONLY) {
            return normalizePeak(source, target.peakCeiling)
        }
        val report = analyzeLoudness(source, target)
        if (report.status == LoudnessStatus.SILENT) return source

        val makeupGain = 10.0.pow(report.recommendedGainDb.toDouble() / 20.0).toFloat().coerceIn(0.5f, 16f)
        val ceiling = target.peakCeiling.coerceIn(0.5f, 0.98f)
        val out = ShortArray(source.samples.size)
        val knee = 0.72f

        for (i in source.samples.indices) {
            var x = (source.samples[i] / Short.MAX_VALUE.toFloat()) * makeupGain
            val ax = abs(x)
            if (ax > knee) {
                val excess = (ax - knee) / (ceiling - knee).coerceAtLeast(0.05f)
                val compressed = knee + (ceiling - knee) * tanh(excess.toDouble()).toFloat()
                x = if (x >= 0f) compressed else -compressed
            }
            out[i] = (x.coerceIn(-ceiling, ceiling) * Short.MAX_VALUE)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return PcmBuffer(out, source.sampleRate)
    }

    fun applyEdits(source: PcmBuffer, params: AudioEditParams, targetRate: Int = source.sampleRate): PcmBuffer {
        if (source.isEmpty && params.soundEffects.isEmpty()) return source
        var processed = trim(source, params.trimStartMs, params.trimEndMs)
        if (params.removeSilence && !processed.isEmpty) {
            processed = trimSilence(processed)
        }
        if (params.normalize && !processed.isEmpty) {
            processed = autoNormalize(processed, params.normalizationTarget)
        }
        if (params.voiceEffect.isActive && !processed.isEmpty) {
            processed = VoiceEffectProcessor.apply(processed, params.voiceEffect)
        }
        if (abs(params.volume - 1.0f) > 0.005f && !processed.isEmpty) {
            processed = applyGain(processed, params.volume.coerceIn(0f, 2.5f))
        }
        if (params.soundEffects.isNotEmpty()) {
            processed = SoundEffectLibrary.mixOnto(processed, params.soundEffects, MAX_DURATION_MS)
        }
        if (processed.isEmpty) return processed
        if (params.fadeInMs > 0L || params.fadeOutMs > 0L) {
            processed = applyFades(processed, params.fadeInMs, params.fadeOutMs)
        }
        if (targetRate > 0 && targetRate != processed.sampleRate) {
            processed = resample(processed, targetRate)
        }
        return processed
    }

    fun trim(source: PcmBuffer, startMs: Long, endMs: Long): PcmBuffer {
        if (source.isEmpty || source.sampleRate <= 0) return PcmBuffer(ShortArray(0), source.sampleRate)
        val totalSamples = source.samples.size
        val startIdx = ((startMs.coerceAtLeast(0L) * source.sampleRate) / 1000L)
            .toInt()
            .coerceIn(0, totalSamples)
        val endIdx = ((endMs.coerceAtLeast(startMs) * source.sampleRate) / 1000L)
            .toInt()
            .coerceIn(startIdx, totalSamples)
        return PcmBuffer(source.samples.copyOfRange(startIdx, endIdx), source.sampleRate)
    }

    fun applyGain(source: PcmBuffer, gain: Float): PcmBuffer {
        val out = ShortArray(source.samples.size)
        for (i in source.samples.indices) {
            val v = (source.samples[i] * gain).roundToInt()
            out[i] = v.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return PcmBuffer(out, source.sampleRate)
    }

    fun normalizePeak(source: PcmBuffer, targetPeak: Float = 0.92f): PcmBuffer {
        var maxAmp = 0
        for (s in source.samples) {
            val a = abs(s.toInt())
            if (a > maxAmp) maxAmp = a
        }
        if (maxAmp < 64) return source
        val desired = Short.MAX_VALUE * targetPeak.coerceIn(0.1f, 0.99f)
        val gain = (desired / maxAmp.toFloat()).coerceIn(0.1f, 12f)
        return applyGain(source, gain)
    }

    fun applyFades(source: PcmBuffer, fadeInMs: Long, fadeOutMs: Long): PcmBuffer {
        if (source.isEmpty) return source
        val out = source.samples.copyOf()
        val fadeInSamples = ((fadeInMs.coerceAtLeast(0L) * source.sampleRate) / 1000L)
            .toInt()
            .coerceAtMost(out.size)
        val fadeOutSamples = ((fadeOutMs.coerceAtLeast(0L) * source.sampleRate) / 1000L)
            .toInt()
            .coerceAtMost(out.size)
        for (i in 0 until fadeInSamples) {
            val factor = i.toFloat() / fadeInSamples.coerceAtLeast(1).toFloat()
            out[i] = (out[i] * factor).roundToInt().toShort()
        }
        for (i in 0 until fadeOutSamples) {
            val idx = out.size - 1 - i
            val factor = i.toFloat() / fadeOutSamples.coerceAtLeast(1).toFloat()
            out[idx] = (out[idx] * factor).roundToInt().toShort()
        }
        return PcmBuffer(out, source.sampleRate)
    }

    /** Trims leading and trailing near-silent samples while retaining a small 40ms cushion. */
    fun trimSilence(source: PcmBuffer, thresholdRatio: Float = 0.025f): PcmBuffer {
        if (source.isEmpty) return source
        val threshold = (Short.MAX_VALUE * thresholdRatio).roundToInt().coerceAtLeast(120)
        var first = 0
        while (first < source.samples.size && abs(source.samples[first].toInt()) < threshold) {
            first++
        }
        if (first >= source.samples.size) {
            // Entire clip is silent; keep original so user sees warning instead of crash
            return source
        }
        var last = source.samples.size - 1
        while (last > first && abs(source.samples[last].toInt()) < threshold) {
            last--
        }
        val pad = (source.sampleRate * 0.04f).roundToInt()
        val safeStart = (first - pad).coerceAtLeast(0)
        val safeEnd = (last + 1 + pad).coerceAtMost(source.samples.size)
        return PcmBuffer(source.samples.copyOfRange(safeStart, safeEnd), source.sampleRate)
    }

    /** Linear interpolation resampler to convert any decoded rate into 48 kHz or target rate. */
    fun resample(source: PcmBuffer, targetRate: Int): PcmBuffer {
        if (source.isEmpty || source.sampleRate == targetRate || targetRate <= 0) return source
        val ratio = source.sampleRate.toDouble() / targetRate.toDouble()
        val outLength = max(1, (source.samples.size / ratio).roundToInt())
        val out = ShortArray(outLength)
        for (i in 0 until outLength) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, source.samples.size - 1)
            val idx1 = (idx0 + 1).coerceIn(0, source.samples.size - 1)
            val frac = (srcPos - idx0).toFloat()
            val sample = source.samples[idx0] * (1f - frac) + source.samples[idx1] * frac
            out[i] = sample.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return PcmBuffer(out, targetRate)
    }

    /** Generates normalized waveform peak bars in [0f, 1f] for UI rendering. */
    fun extractWaveformPeaks(buffer: PcmBuffer, barCount: Int = 80): FloatArray {
        val count = barCount.coerceIn(16, 256)
        val peaks = FloatArray(count)
        if (buffer.isEmpty) return peaks
        val samples = buffer.samples
        val step = samples.size.toDouble() / count.toDouble()
        var globalMax = 1f
        for (i in 0 until count) {
            val start = (i * step).toInt().coerceIn(0, samples.size - 1)
            val end = ((i + 1) * step).toInt().coerceIn(start + 1, samples.size)
            var localMax = 0
            for (j in start until end) {
                val amp = abs(samples[j].toInt())
                if (amp > localMax) localMax = amp
            }
            peaks[i] = localMax.toFloat()
            if (peaks[i] > globalMax) globalMax = peaks[i]
        }
        for (i in peaks.indices) {
            peaks[i] = (peaks[i] / globalMax).coerceIn(0.06f, 1f)
        }
        return peaks
    }
}
