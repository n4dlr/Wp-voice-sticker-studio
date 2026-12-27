package com.example.core.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

enum class VoiceEffectPreset(
    val id: String,
    val label: String,
    val shortLabel: String,
    val description: String
) {
    NONE("none", "Original", "Original", "Clean unmodified voice"),
    CHIPMUNK("chipmunk", "Chipmunk", "Chipmunk", "High playful pitch (+7 semitones)"),
    DEEP("deep", "Deep Voice", "Deep", "Rich low bass voice (-5 semitones)"),
    ECHO("echo", "Echo", "Echo", "Multi-tap feedback delay echo"),
    ROBOT("robot", "Robot", "Robot", "Metallic 55 Hz ring modulation"),
    MEGAPHONE("megaphone", "Megaphone", "Radio", "Bandpass megaphone grit & punch"),
    REVERB("reverb", "Hall", "Hall", "Spacious Schroeder room reverb"),
    CUSTOM("custom", "Custom", "Custom", "Manually tuned pitch, echo & robot");

    fun toParams(): VoiceEffectParams = when (this) {
        NONE -> VoiceEffectParams(preset = NONE)
        CHIPMUNK -> VoiceEffectParams(preset = CHIPMUNK, pitchSemitones = 7f)
        DEEP -> VoiceEffectParams(preset = DEEP, pitchSemitones = -5f)
        ECHO -> VoiceEffectParams(preset = ECHO, echoMix = 0.48f, echoDelayMs = 210, echoFeedback = 0.46f)
        ROBOT -> VoiceEffectParams(preset = ROBOT, robotMix = 0.88f, robotFreqHz = 55f)
        MEGAPHONE -> VoiceEffectParams(preset = MEGAPHONE, megaphone = true)
        REVERB -> VoiceEffectParams(preset = REVERB, reverbMix = 0.45f)
        CUSTOM -> VoiceEffectParams(preset = CUSTOM)
    }

    companion object {
        fun fromId(id: String): VoiceEffectPreset =
            entries.firstOrNull { it.id == id } ?: NONE
    }
}

data class VoiceEffectParams(
    val preset: VoiceEffectPreset = VoiceEffectPreset.NONE,
    val pitchSemitones: Float = 0f,
    val echoMix: Float = 0f,
    val echoDelayMs: Int = 200,
    val echoFeedback: Float = 0.42f,
    val robotMix: Float = 0f,
    val robotFreqHz: Float = 55f,
    val reverbMix: Float = 0f,
    val megaphone: Boolean = false
) {
    val isActive: Boolean
        get() = abs(pitchSemitones) > 0.05f ||
            echoMix > 0.01f ||
            robotMix > 0.01f ||
            reverbMix > 0.01f ||
            megaphone
}

/**
 * Pure Kotlin offline PCM DSP voice-effect engine for WhatsApp Sound Stickers.
 * All transforms preserve sample rate and duration so clips remain WhatsApp-compliant (≤ 10.00s).
 */
object VoiceEffectProcessor {

    fun apply(source: PcmBuffer, params: VoiceEffectParams): PcmBuffer {
        if (source.isEmpty || !params.isActive || source.sampleRate <= 0) return source
        val rate = source.sampleRate
        var work = FloatArray(source.samples.size) { source.samples[it] / Short.MAX_VALUE.toFloat() }

        if (abs(params.pitchSemitones) > 0.05f) {
            work = shiftPitchGranular(work, rate, params.pitchSemitones.coerceIn(-12f, 12f))
        }
        if (params.megaphone) {
            work = applyMegaphone(work, rate)
        }
        if (params.robotMix > 0.01f) {
            work = applyRobot(work, rate, params.robotMix.coerceIn(0f, 1f), params.robotFreqHz.coerceIn(25f, 160f))
        }
        if (params.reverbMix > 0.01f) {
            work = applyReverb(work, rate, params.reverbMix.coerceIn(0f, 0.85f))
        }
        if (params.echoMix > 0.01f) {
            work = applyEcho(
                work,
                rate,
                delayMs = params.echoDelayMs.coerceIn(60, 500),
                feedback = params.echoFeedback.coerceIn(0f, 0.72f),
                mix = params.echoMix.coerceIn(0f, 0.85f)
            )
        }

        // Gentle peak limiter so stacked effects never hard-clip
        var peak = 0f
        for (v in work) {
            val a = abs(v)
            if (a > peak) peak = a
        }
        val normScale = if (peak > 0.96f) 0.96f / peak else 1f
        val out = ShortArray(work.size) { i ->
            (work[i] * normScale * Short.MAX_VALUE)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return PcmBuffer(out, rate)
    }

    /**
     * Time-preserving dual-tap Hann-windowed granular pitch shifter.
     * Keeps output length identical to input length so 10-second WhatsApp limits are preserved.
     */
    private fun shiftPitchGranular(input: FloatArray, sampleRate: Int, semitones: Float): FloatArray {
        val ratio = 2.0.pow(semitones.toDouble() / 12.0).toFloat()
        val windowSize = (sampleRate * 0.045f).roundToInt().coerceIn(512, 4096)
        val out = FloatArray(input.size)
        val half = windowSize / 2
        val maxDelay = windowSize.toFloat()

        // Relative delay drift rate: positive slows read pointer (pitch down), negative speeds up (pitch up)
        val rateDelta = 1f - ratio
        var phaseA = 0f
        var phaseB = 0.5f
        val phaseInc = abs(rateDelta) / maxDelay

        for (i in input.indices) {
            val delayA = if (rateDelta >= 0f) phaseA * maxDelay else (1f - phaseA) * maxDelay
            val delayB = if (rateDelta >= 0f) phaseB * maxDelay else (1f - phaseB) * maxDelay

            val sampleA = readInterpolated(input, i - delayA)
            val sampleB = readInterpolated(input, i - delayB)

            val winA = 0.5f * (1f - cos((2.0 * PI * phaseA).toFloat()))
            val winB = 0.5f * (1f - cos((2.0 * PI * phaseB).toFloat()))

            out[i] = sampleA * winA + sampleB * winB

            phaseA += phaseInc
            if (phaseA >= 1f) phaseA -= 1f
            phaseB += phaseInc
            if (phaseB >= 1f) phaseB -= 1f
        }
        // Compensate initial tiny ramp if window is large relative to clip
        if (input.size <= half) return input
        return out
    }

    private fun readInterpolated(buffer: FloatArray, pos: Float): Float {
        if (pos < 0f || pos >= buffer.size - 1) return 0f
        val idx = pos.toInt()
        val frac = pos - idx
        return buffer[idx] * (1f - frac) + buffer[idx + 1] * frac
    }

    /** Multi-tap feedback echo preserving exact clip duration for WhatsApp compliance. */
    private fun applyEcho(
        input: FloatArray,
        sampleRate: Int,
        delayMs: Int,
        feedback: Float,
        mix: Float
    ): FloatArray {
        val delaySamples = ((delayMs * sampleRate) / 1000).coerceIn(1, sampleRate)
        val delayLine = FloatArray(delaySamples)
        val out = FloatArray(input.size)
        var cursor = 0
        for (i in input.indices) {
            val dry = input[i]
            val delayed = delayLine[cursor]
            val wet = dry + delayed * feedback
            delayLine[cursor] = wet.coerceIn(-1.2f, 1.2f)
            out[i] = dry * (1f - mix * 0.35f) + delayed * mix
            cursor++
            if (cursor >= delaySamples) cursor = 0
        }
        return out
    }

    /** Metallic robot voice combining ring modulation and a short harmonic comb filter. */
    private fun applyRobot(
        input: FloatArray,
        sampleRate: Int,
        mix: Float,
        carrierHz: Float
    ): FloatArray {
        val combDelay = (sampleRate * 0.0085f).roundToInt().coerceIn(8, 2048)
        val combBuf = FloatArray(combDelay)
        val out = FloatArray(input.size)
        val twoPiF = (2.0 * PI * carrierHz) / sampleRate.toDouble()
        var combIdx = 0
        for (i in input.indices) {
            val dry = input[i]
            val mod = sin(twoPiF * i).toFloat()
            val ring = dry * mod * 1.35f
            val combDelayed = combBuf[combIdx]
            val metallic = ring + combDelayed * 0.42f
            combBuf[combIdx] = metallic.coerceIn(-1.2f, 1.2f)
            combIdx = (combIdx + 1) % combDelay
            out[i] = dry * (1f - mix) + tanh((metallic * 1.25f).toDouble()).toFloat() * mix
        }
        return out
    }

    /** Classic megaphone / walkie-talkie bandpass (450 Hz – 3.0 kHz) with warm soft-clipping. */
    private fun applyMegaphone(input: FloatArray, sampleRate: Int): FloatArray {
        val out = FloatArray(input.size)
        val hpAlpha = sampleRate / (sampleRate + 2f * PI.toFloat() * 440f)
        val lpAlpha = (2f * PI.toFloat() * 3000f) / (sampleRate + 2f * PI.toFloat() * 3000f)
        var prevIn = 0f
        var hpOut = 0f
        var lpOut = 0f
        for (i in input.indices) {
            val x = input[i]
            hpOut = hpAlpha * (hpOut + x - prevIn)
            prevIn = x
            lpOut += lpAlpha * (hpOut - lpOut)
            // Soft overdrive for crisp megaphone bite
            out[i] = (tanh((lpOut * 2.8f).toDouble()) * 0.85).toFloat()
        }
        return out
    }

    /** Parallel Schroeder-style room reverb with gentle high-frequency damping. */
    private fun applyReverb(input: FloatArray, sampleRate: Int, mix: Float): FloatArray {
        val combMs = floatArrayOf(29.7f, 37.1f, 41.1f, 43.7f)
        val feedbacks = floatArrayOf(0.72f, 0.69f, 0.66f, 0.64f)
        val buffers = combMs.map { FloatArray(((it * sampleRate) / 1000f).roundToInt().coerceAtLeast(16)) }
        val indices = IntArray(buffers.size)
        val damped = FloatArray(buffers.size)
        val out = FloatArray(input.size)

        for (i in input.indices) {
            val dry = input[i]
            var wetSum = 0f
            for (c in buffers.indices) {
                val buf = buffers[c]
                val idx = indices[c]
                val delayed = buf[idx]
                // Simple low-pass damping in feedback loop
                damped[c] = delayed * 0.72f + damped[c] * 0.28f
                buf[idx] = (dry * 0.5f + damped[c] * feedbacks[c]).coerceIn(-1.2f, 1.2f)
                indices[c] = (idx + 1) % buf.size
                wetSum += delayed
            }
            val wet = wetSum / buffers.size.toFloat()
            out[i] = dry * (1f - mix * 0.4f) + wet * mix
        }
        return out
    }
}
