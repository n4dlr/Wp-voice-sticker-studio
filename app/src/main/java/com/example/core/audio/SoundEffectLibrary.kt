package com.example.core.audio

import com.example.core.common.TimeFormat
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

enum class SoundEffectType(
    val id: String,
    val label: String,
    val shortLabel: String,
    val emoji: String,
    val durationMs: Long,
    val description: String
) {
    AIRHORN("airhorn", "Airhorn", "Airhorn", "📯", 1_350L, "Classic stacked brass hype blast"),
    RIMSHOT("rimshot", "Rimshot", "Rimshot", "🥁", 1_450L, "Ba-dum-tss comedy drum sting"),
    LAUGH_TRACK("laugh_track", "Laugh Track", "Laugh", "😂", 2_200L, "Crowd chuckle & sitcom laugh burst"),
    VINE_BOOM("vine_boom", "Bass Boom", "Boom", "💥", 1_100L, "Dramatic sub-bass impact drop"),
    SAD_TROMBONE("sad_trombone", "Sad Trombone", "Fail Horn", "🎺", 2_300L, "Descending wah-wah fail brass"),
    RECORD_SCRATCH("record_scratch", "Scratch", "Scratch", "💿", 650L, "Classic vinyl stop & chirp"),
    BOING("boing", "Boing", "Boing", "🌀", 750L, "Playful cartoon spring bounce"),
    APPLAUSE("applause", "Applause", "Clap", "👏", 2_000L, "Short rhythmic crowd applause");

    companion object {
        fun fromId(id: String): SoundEffectType =
            entries.firstOrNull { it.id == id } ?: AIRHORN
    }
}

enum class SfxPlacement(val label: String) {
    START("Start"),
    END("End"),
    PLAYHEAD("Playhead")
}

data class SoundEffectMix(
    val id: String = "sfx_${UUID.randomUUID().toString().replace("-", "").take(8)}",
    val type: SoundEffectType,
    val offsetMs: Long = 0L,
    val gain: Float = 0.72f
)

/**
 * Pure Kotlin embedded synthesizer & mixer for offline royalty-free meme sound effects.
 * Zero binary asset overhead; deterministic output safe for JVM unit tests and WhatsApp export.
 */
object SoundEffectLibrary {

    private val cache = mutableMapOf<Pair<SoundEffectType, Int>, PcmBuffer>()

    @Synchronized
    fun synthesize(type: SoundEffectType, sampleRate: Int = AudioProcessor.TARGET_SAMPLE_RATE): PcmBuffer {
        val rate = sampleRate.coerceIn(8_000, 96_000)
        cache[type to rate]?.let { return it }
        val generated = when (type) {
            SoundEffectType.AIRHORN -> synthAirhorn(rate)
            SoundEffectType.RIMSHOT -> synthRimshot(rate)
            SoundEffectType.LAUGH_TRACK -> synthLaughTrack(rate)
            SoundEffectType.VINE_BOOM -> synthVineBoom(rate)
            SoundEffectType.SAD_TROMBONE -> synthSadTrombone(rate)
            SoundEffectType.RECORD_SCRATCH -> synthRecordScratch(rate)
            SoundEffectType.BOING -> synthBoing(rate)
            SoundEffectType.APPLAUSE -> synthApplause(rate)
        }
        cache[type to rate] = generated
        return generated
    }

    /**
     * Mixes one or more [SoundEffectMix] overlays onto [base], preserving WhatsApp's 10.00s cap
     * and applying smooth soft-clip limiting so stacked SFX never distort harshly.
     */
    fun mixOnto(
        base: PcmBuffer,
        effects: List<SoundEffectMix>,
        maxDurationMs: Long = TimeFormat.MAX_AUDIO_DURATION_MS
    ): PcmBuffer {
        if (effects.isEmpty() || base.sampleRate <= 0) return base
        val rate = base.sampleRate
        val maxSamples = ((maxDurationMs * rate) / 1000L).toInt().coerceAtLeast(1)

        val prepared = effects.map { mix ->
            mix to synthesize(mix.type, rate)
        }
        var totalSamples = base.samples.size.coerceAtMost(maxSamples)
        for ((mix, sfx) in prepared) {
            val startIdx = ((mix.offsetMs.coerceAtLeast(0L) * rate) / 1000L).toInt()
            val endIdx = (startIdx + sfx.samples.size).coerceAtMost(maxSamples)
            if (endIdx > totalSamples) totalSamples = endIdx
        }

        val acc = FloatArray(totalSamples)
        val baseCopyLen = minOf(base.samples.size, totalSamples)
        for (i in 0 until baseCopyLen) {
            acc[i] = base.samples[i] / Short.MAX_VALUE.toFloat()
        }

        for ((mix, sfx) in prepared) {
            val startIdx = ((mix.offsetMs.coerceAtLeast(0L) * rate) / 1000L).toInt()
            if (startIdx >= totalSamples) continue
            val g = mix.gain.coerceIn(0f, 1.5f)
            val avail = minOf(sfx.samples.size, totalSamples - startIdx)
            for (i in 0 until avail) {
                acc[startIdx + i] += (sfx.samples[i] / Short.MAX_VALUE.toFloat()) * g
            }
        }

        var peak = 0f
        for (v in acc) {
            val a = abs(v)
            if (a > peak) peak = a
        }
        val out = ShortArray(totalSamples) { i ->
            val shaped = if (peak > 0.96f) {
                tanh((acc[i] * 1.15f).toDouble()).toFloat() * 0.94f
            } else {
                acc[i]
            }
            (shaped * Short.MAX_VALUE)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return PcmBuffer(out, rate)
    }

    private fun finalize(samples: FloatArray, rate: Int, targetPeak: Float = 0.88f): PcmBuffer {
        var peak = 0.0001f
        for (v in samples) {
            val a = abs(v)
            if (a > peak) peak = a
        }
        val scale = targetPeak / peak
        val out = ShortArray(samples.size) { i ->
            (samples[i] * scale * Short.MAX_VALUE)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return PcmBuffer(out, rate)
    }

    private fun synthAirhorn(rate: Int): PcmBuffer {
        val len = ((SoundEffectType.AIRHORN.durationMs * rate) / 1000L).toInt()
        val buf = FloatArray(len)
        val freqs = floatArrayOf(466.16f, 471.5f, 461.0f, 698.46f, 932.33f) // Detuned brass triad
        val phases = FloatArray(freqs.size)
        val bursts = listOf(0f to 0.16f, 0.18f to 0.34f, 0.36f to 0.52f, 0.55f to 1.0f)
        for (i in 0 until len) {
            val t = i.toFloat() / len
            var env = 0f
            for ((a, b) in bursts) {
                if (t in a..b) {
                    val local = (t - a) / (b - a)
                    val atk = (local / 0.05f).coerceIn(0f, 1f)
                    val rel = if (b >= 0.99f) ((1f - local) / 0.25f).coerceIn(0f, 1f) else ((1f - local) / 0.12f).coerceIn(0f, 1f)
                    env = max(env, atk * rel)
                }
            }
            val bend = if (t > 0.72f) 1f - (t - 0.72f) * 0.08f else 1f
            var sum = 0f
            for (h in freqs.indices) {
                phases[h] = (phases[h] + (freqs[h] * bend) / rate) % 1f
                val saw = 2f * phases[h] - 1f
                val pulse = if (phases[h] < 0.45f) 0.5f else -0.5f
                sum += (saw * 0.7f + pulse * 0.3f) * if (h < 3) 0.34f else 0.18f
            }
            buf[i] = tanh((sum * 2.1f).toDouble()).toFloat() * env
        }
        return finalize(buf, rate, 0.90f)
    }

    private fun synthRimshot(rate: Int): PcmBuffer {
        val len = ((SoundEffectType.RIMSHOT.durationMs * rate) / 1000L).toInt()
        val buf = FloatArray(len)
        val rng = Random(42)

        // Helper timings: ba (0.0s), dum (0.20s), tss (0.42s)
        val baStart = 0
        val dumStart = (rate * 0.21f).toInt()
        val tssStart = (rate * 0.44f).toInt()

        var phaseBa = 0f
        var phaseDum = 0f
        var hpPrevIn = 0f
        var hpPrevOut = 0f

        for (i in 0 until len) {
            var s = 0f
            // High tom "ba"
            if (i >= baStart) {
                val dt = (i - baStart).toFloat() / rate
                if (dt < 0.20f) {
                    val f = 195f * exp(-dt * 4.2f) + 115f
                    phaseBa += f / rate
                    val env = exp(-dt * 18f)
                    val snap = (rng.nextFloat() * 2f - 1f) * exp(-dt * 65f) * 0.45f
                    s += (sin(2f * PI.toFloat() * phaseBa) * env * 0.9f + snap)
                }
            }
            // Low tom + snare "dum"
            if (i >= dumStart) {
                val dt = (i - dumStart).toFloat() / rate
                if (dt < 0.28f) {
                    val f = 140f * exp(-dt * 5.0f) + 72f
                    phaseDum += f / rate
                    val env = exp(-dt * 14f)
                    val snare = (rng.nextFloat() * 2f - 1f) * exp(-dt * 28f) * 0.55f
                    s += (sin(2f * PI.toFloat() * phaseDum) * env * 1.0f + snare)
                }
            }
            // Crash cymbal "tss"
            if (i >= tssStart) {
                val dt = (i - tssStart).toFloat() / rate
                val rawNoise = rng.nextFloat() * 2f - 1f
                val hp = 0.88f * (hpPrevOut + rawNoise - hpPrevIn)
                hpPrevIn = rawNoise
                hpPrevOut = hp
                val metallic = sin(2f * PI.toFloat() * 6200f * dt) * 0.14f +
                    sin(2f * PI.toFloat() * 8300f * dt) * 0.10f
                val env = (dt / 0.008f).coerceIn(0f, 1f) * exp(-dt * 3.1f)
                s += (hp * 0.85f + metallic) * env
            }
            buf[i] = s
        }
        return finalize(buf, rate, 0.90f)
    }

    private fun synthLaughTrack(rate: Int): PcmBuffer {
        val len = ((SoundEffectType.LAUGH_TRACK.durationMs * rate) / 1000L).toInt()
        val buf = FloatArray(len)
        val rng = Random(99)

        // Multi-voice rhythmic chuckle bursts ("ha-ha-ha-ha") + filtered vocal formant noise
        val voiceCount = 6
        val bpStates = FloatArray(voiceCount)
        val lpStates = FloatArray(voiceCount)
        val voiceRates = floatArrayOf(4.6f, 5.1f, 5.8f, 4.2f, 6.2f, 5.4f)
        val voiceOffsets = floatArrayOf(0.0f, 0.08f, 0.16f, 0.04f, 0.22f, 0.12f)
        val voicePitches = floatArrayOf(210f, 265f, 320f, 185f, 355f, 290f)
        val voicePhases = FloatArray(voiceCount)

        for (i in 0 until len) {
            val tSec = i.toFloat() / rate
            val tNorm = i.toFloat() / len
            val masterEnv = (tNorm / 0.08f).coerceIn(0f, 1f) * ((1f - tNorm) / 0.30f).coerceIn(0f, 1f)
            var sum = 0f
            for (v in 0 until voiceCount) {
                val mod = sin(2f * PI.toFloat() * voiceRates[v] * (tSec + voiceOffsets[v]))
                val burst = ((mod - 0.1f) * 1.4f).coerceIn(0f, 1f).pow(1.6f)
                val breath = rng.nextFloat() * 2f - 1f
                lpStates[v] += 0.18f * (breath - lpStates[v])
                bpStates[v] += 0.04f * (lpStates[v] - bpStates[v])
                val formantNoise = lpStates[v] - bpStates[v]
                val pitch = voicePitches[v] * (1f + burst * 0.14f - tNorm * 0.12f)
                voicePhases[v] = (voicePhases[v] + pitch / rate) % 1f
                val vowel = sin(2f * PI.toFloat() * voicePhases[v]) * 0.5f +
                    sin(4f * PI.toFloat() * voicePhases[v]) * 0.28f
                sum += (formantNoise * 0.85f + vowel * 0.45f) * burst
            }
            buf[i] = tanh((sum * 0.65f).toDouble()).toFloat() * masterEnv
        }
        return finalize(buf, rate, 0.86f)
    }

    private fun synthVineBoom(rate: Int): PcmBuffer {
        val len = ((SoundEffectType.VINE_BOOM.durationMs * rate) / 1000L).toInt()
        val buf = FloatArray(len)
        var phase = 0f
        for (i in 0 until len) {
            val dt = i.toFloat() / rate
            val freq = 42f + 130f * exp(-dt * 12f)
            phase += freq / rate
            val env = (dt / 0.005f).coerceIn(0f, 1f) * exp(-dt * 3.0f)
            val sub = sin(2f * PI.toFloat() * phase)
            val grit = sin(4f * PI.toFloat() * phase) * 0.35f
            buf[i] = tanh(((sub + grit) * 2.4f).toDouble()).toFloat() * env
        }
        return finalize(buf, rate, 0.94f)
    }

    private fun synthSadTrombone(rate: Int): PcmBuffer {
        val len = ((SoundEffectType.SAD_TROMBONE.durationMs * rate) / 1000L).toInt()
        val buf = FloatArray(len)
        val notes = listOf(
            Triple(0.00f, 0.22f, 293.66f), // D4
            Triple(0.24f, 0.46f, 277.18f), // C#4
            Triple(0.48f, 0.70f, 261.63f), // C4
            Triple(0.72f, 1.00f, 246.94f)  // B3 slide down
        )
        var phase = 0f
        var lp = 0f
        for (i in 0 until len) {
            val t = i.toFloat() / len
            var env = 0f
            var freq = 246.94f
            for ((idx, note) in notes.withIndex()) {
                val (a, b, baseF) = note
                if (t in a..b) {
                    val local = (t - a) / (b - a)
                    val atk = (local / 0.09f).coerceIn(0f, 1f)
                    val rel = ((1f - local) / 0.14f).coerceIn(0f, 1f)
                    env = atk * rel
                    freq = if (idx == 3) {
                        baseF * (1f - local * 0.12f) + sin(local * 2f * PI.toFloat() * 5.5f) * 5.5f
                    } else {
                        baseF
                    }
                }
            }
            phase = (phase + freq / rate) % 1f
            val brass = (2f * phase - 1f) * 0.6f + sin(2f * PI.toFloat() * phase) * 0.4f
            // Muted wah low-pass filter
            lp += (0.09f + 0.08f * env) * (brass - lp)
            buf[i] = lp * env
        }
        return finalize(buf, rate, 0.88f)
    }

    private fun synthRecordScratch(rate: Int): PcmBuffer {
        val len = ((SoundEffectType.RECORD_SCRATCH.durationMs * rate) / 1000L).toInt()
        val buf = FloatArray(len)
        val rng = Random(7)
        var phase = 0f
        for (i in 0 until len) {
            val t = i.toFloat() / len
            val env = (t / 0.05f).coerceIn(0f, 1f) * ((1f - t) / 0.15f).coerceIn(0f, 1f)
            val sweep = when {
                t < 0.35f -> 950f - t * 1800f
                t < 0.68f -> 260f + (t - 0.35f) * 2400f
                else -> 1150f - (t - 0.68f) * 2600f
            }.coerceIn(90f, 1600f)
            phase += sweep / rate
            val chirp = sin(2f * PI.toFloat() * phase) * 0.65f +
                (if ((phase % 1f) < 0.5f) 0.25f else -0.25f)
            val vinyl = (rng.nextFloat() * 2f - 1f) * 0.22f
            buf[i] = tanh(((chirp + vinyl) * 1.4f).toDouble()).toFloat() * env
        }
        return finalize(buf, rate, 0.86f)
    }

    private fun synthBoing(rate: Int): PcmBuffer {
        val len = ((SoundEffectType.BOING.durationMs * rate) / 1000L).toInt()
        val buf = FloatArray(len)
        var phase = 0f
        for (i in 0 until len) {
            val dt = i.toFloat() / rate
            val t = i.toFloat() / len
            val env = (dt / 0.01f).coerceIn(0f, 1f) * exp(-dt * 4.2f)
            val wobble = sin(2f * PI.toFloat() * 14f * dt) * 95f * exp(-dt * 2.5f)
            val freq = (160f + t * 240f + wobble).coerceAtLeast(80f)
            phase += freq / rate
            buf[i] = (sin(2f * PI.toFloat() * phase) * 0.8f + sin(4f * PI.toFloat() * phase) * 0.25f) * env
        }
        return finalize(buf, rate, 0.86f)
    }

    private fun synthApplause(rate: Int): PcmBuffer {
        val len = ((SoundEffectType.APPLAUSE.durationMs * rate) / 1000L).toInt()
        val buf = FloatArray(len)
        val rng = Random(2025)
        val clapCount = 48
        val clapTimes = IntArray(clapCount) { rng.nextInt((len * 0.88f).toInt().coerceAtLeast(1)) }
        var hpIn = 0f
        var hpOut = 0f
        val envArr = FloatArray(len)
        for (start in clapTimes) {
            val clapLen = (rate * 0.065f).toInt()
            val strength = 0.45f + rng.nextFloat() * 0.55f
            for (k in 0 until clapLen) {
                val idx = start + k
                if (idx >= len) break
                val dt = k.toFloat() / rate
                envArr[idx] += exp(-dt * 55f) * strength
            }
        }
        for (i in 0 until len) {
            val t = i.toFloat() / len
            val fade = (t / 0.1f).coerceIn(0f, 1f) * ((1f - t) / 0.28f).coerceIn(0f, 1f)
            val raw = rng.nextFloat() * 2f - 1f
            val crisp = 0.72f * (hpOut + raw - hpIn)
            hpIn = raw
            hpOut = crisp
            buf[i] = tanh((crisp * envArr[i] * 0.85f).toDouble()).toFloat() * fade
        }
        return finalize(buf, rate, 0.84f)
    }
}
