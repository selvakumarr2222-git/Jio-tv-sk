package com.omnijtv.app.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Real-time in-app PCM audio processor running directly inside ExoPlayer's DefaultAudioSink.
 * Unlike system AudioFX (which many OEM phones, TV boxes, and Bluetooth stacks silently ignore),
 * this processor works identically on every Android phone, tablet, and PCM TV output.
 *
 * - Voice Enhancement:
 *   1. Stereo Mid/Side dialogue isolation (lifts centered voices, ducks wide-panned music/FX).
 *   2. 3-band biquad EQ: cuts deep rumble/music (<250 Hz, -11 dB), boosts speech clarity
 *      (1.9 kHz, +7.5 dB), and softens harsh FX (>5.2 kHz, -4.5 dB).
 * - Volume Levelling:
 *   Smooth RMS AGC + peak limiter targeting -18 dBFS: lifts quiet whispers (+9 dB max above
 *   noise gate) and quickly ducks loud music/explosions/ads (-14 dB max).
 */
@OptIn(UnstableApi::class)
class DialogueAndLevellerAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var voiceEnabled: Boolean = false

    @Volatile
    private var levellingEnabled: Boolean = false

    @Volatile
    private var lastProcessedSampleRate: Int = 0

    @Volatile
    private var lastChannelCount: Int = 0

    private var lowShelfFilters: Array<Biquad> = emptyArray()
    private var speechPeakFilters: Array<Biquad> = emptyArray()
    private var highShelfFilters: Array<Biquad> = emptyArray()
    private var frameSamplesBuffer: FloatArray = FloatArray(0)

    // AGC / Volume Leveller state
    private var rmsEnvelope: Float = 0.08f
    private var currentGain: Float = 1.0f
    private var attackCoeff: Float = 0.002f
    private var releaseCoeff: Float = 0.0001f
    private var gainSmoothCoeff: Float = 0.004f

    fun updateSettings(voiceBoost: Boolean, volumeLevelling: Boolean) {
        val changed = (voiceEnabled != voiceBoost) || (levellingEnabled != volumeLevelling)
        voiceEnabled = voiceBoost
        levellingEnabled = volumeLevelling
        if (changed && !volumeLevelling) {
            currentGain = 1.0f
        }
    }

    fun isActiveOnCurrentStream(): Boolean = lastProcessedSampleRate > 0 && lastChannelCount > 0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount <= 0) {
            return AudioFormat.NOT_SET
        }
        val sr = inputAudioFormat.sampleRate.toFloat()
        val ch = inputAudioFormat.channelCount
        lastProcessedSampleRate = inputAudioFormat.sampleRate
        lastChannelCount = ch

        lowShelfFilters = Array(ch) { Biquad.lowShelf(sr, freq = 250f, gainDb = -11f, slope = 0.85f) }
        speechPeakFilters = Array(ch) { Biquad.peaking(sr, freq = 1900f, gainDb = 7.5f, q = 0.85f) }
        highShelfFilters = Array(ch) { Biquad.highShelf(sr, freq = 5200f, gainDb = -4.5f, slope = 0.85f) }
        if (frameSamplesBuffer.size != ch) {
            frameSamplesBuffer = FloatArray(ch)
        }

        attackCoeff = timeConstantCoeff(ms = 15f, sampleRate = sr)
        releaseCoeff = timeConstantCoeff(ms = 350f, sampleRate = sr)
        gainSmoothCoeff = timeConstantCoeff(ms = 8f, sampleRate = sr)
        rmsEnvelope = 0.1f
        currentGain = 1.0f

        return inputAudioFormat
    }

    override fun onFlush() {
        lowShelfFilters.forEach { it.reset() }
        speechPeakFilters.forEach { it.reset() }
        highShelfFilters.forEach { it.reset() }
        rmsEnvelope = 0.1f
        currentGain = 1.0f
    }

    override fun onReset() {
        onFlush()
        lastProcessedSampleRate = 0
        lastChannelCount = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val vOn = voiceEnabled
        val lOn = levellingEnabled
        val out = replaceOutputBuffer(remaining)

        if (!vOn && !lOn) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val channels = inputAudioFormat.channelCount
        val frames = remaining / (2 * channels)
        if (frames <= 0) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val frameSamples = if (frameSamplesBuffer.size == channels) {
            frameSamplesBuffer
        } else {
            FloatArray(channels).also { frameSamplesBuffer = it }
        }
        for (f in 0 until frames) {
            for (c in 0 until channels) {
                frameSamples[c] = inputBuffer.short.toFloat() / 32768f
            }

            if (vOn) {
                // 1. Stereo Mid/Side dialogue isolation (actors are centered; music/FX are wide)
                if (channels == 2) {
                    val mid = (frameSamples[0] + frameSamples[1]) * 0.5f
                    val side = (frameSamples[0] - frameSamples[1]) * 0.5f
                    val boostedMid = mid * MID_GAIN    // +3.0 dB centered voice
                    val duckedSide = side * SIDE_GAIN  // -6.5 dB wide music & FX
                    frameSamples[0] = boostedMid + duckedSide
                    frameSamples[1] = boostedMid - duckedSide
                }
                // 2. 3-band EQ separating speech presence from bass rumble & harsh highs
                for (c in 0 until channels) {
                    var s = frameSamples[c]
                    s = lowShelfFilters[c].process(s)
                    s = speechPeakFilters[c].process(s)
                    s = highShelfFilters[c].process(s)
                    frameSamples[c] = s
                }
            }

            if (lOn) {
                // Compute instantaneous frame RMS across all channels
                var sumSq = 0f
                for (c in 0 until channels) {
                    sumSq += frameSamples[c] * frameSamples[c]
                }
                val instRms = sqrt(sumSq / channels)
                val coeff = if (instRms > rmsEnvelope) attackCoeff else releaseCoeff
                rmsEnvelope += coeff * (instRms - rmsEnvelope)

                val desiredGain = if (rmsEnvelope < NOISE_GATE_RMS) {
                    1.0f // Don't amplify near-silence
                } else {
                    (TARGET_RMS / rmsEnvelope).coerceIn(MIN_AGC_GAIN, MAX_AGC_GAIN)
                }
                currentGain += gainSmoothCoeff * (desiredGain - currentGain)
                for (c in 0 until channels) {
                    frameSamples[c] *= currentGain
                }
            }

            // Soft-knee limiter + clamp to 16-bit PCM (zero harsh digital clipping)
            for (c in 0 until channels) {
                val limited = softLimit(frameSamples[c])
                val pcm = (limited * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out.putShort(pcm.toShort())
            }
        }
        out.flip()
    }

    /**
     * Pure-JVM helper for unit testing without needing ByteBuffer/ExoPlayer boilerplate.
     */
    internal fun processPcm16ForTest(
        samples: ShortArray,
        sampleRate: Int,
        channelCount: Int,
        voiceBoost: Boolean,
        volumeLevelling: Boolean
    ): ShortArray {
        val sr = sampleRate.toFloat()
        val low = Array(channelCount) { Biquad.lowShelf(sr, 250f, -11f, 0.85f) }
        val mid = Array(channelCount) { Biquad.peaking(sr, 1900f, 7.5f, 0.85f) }
        val high = Array(channelCount) { Biquad.highShelf(sr, 5200f, -4.5f, 0.85f) }
        val atk = timeConstantCoeff(15f, sr)
        val rel = timeConstantCoeff(350f, sr)
        val sm = timeConstantCoeff(8f, sr)
        var env = 0.1f
        var gain = 1.0f

        val out = ShortArray(samples.size)
        val frames = samples.size / channelCount
        val frame = FloatArray(channelCount)
        for (f in 0 until frames) {
            for (c in 0 until channelCount) frame[c] = samples[f * channelCount + c] / 32768f
            if (voiceBoost) {
                if (channelCount == 2) {
                    val m = (frame[0] + frame[1]) * 0.5f * MID_GAIN
                    val sd = (frame[0] - frame[1]) * 0.5f * SIDE_GAIN
                    frame[0] = m + sd
                    frame[1] = m - sd
                }
                for (c in 0 until channelCount) {
                    frame[c] = high[c].process(mid[c].process(low[c].process(frame[c])))
                }
            }
            if (volumeLevelling) {
                var sumSq = 0f
                for (c in 0 until channelCount) sumSq += frame[c] * frame[c]
                val rms = sqrt(sumSq / channelCount)
                val coeff = if (rms > env) atk else rel
                env += coeff * (rms - env)
                val desired = if (env < NOISE_GATE_RMS) 1f else (TARGET_RMS / env).coerceIn(MIN_AGC_GAIN, MAX_AGC_GAIN)
                gain += sm * (desired - gain)
                for (c in 0 until channelCount) frame[c] *= gain
            }
            for (c in 0 until channelCount) {
                val p = (softLimit(frame[c]) * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out[f * channelCount + c] = p.toShort()
            }
        }
        return out
    }

    private fun softLimit(x: Float): Float {
        val a = abs(x)
        if (a <= 0.85f) return x
        val sign = if (x >= 0f) 1f else -1f
        val excess = (a - 0.85f) / 0.15f
        return sign * (0.85f + 0.14f * tanh(excess.toDouble()).toFloat())
    }

    private fun timeConstantCoeff(ms: Float, sampleRate: Float): Float {
        val samples = max(1f, (ms / 1000f) * sampleRate)
        return min(1f, 1f / samples)
    }

    private class Biquad(
        private val b0: Float,
        private val b1: Float,
        private val b2: Float,
        private val a1: Float,
        private val a2: Float
    ) {
        private var z1 = 0f
        private var z2 = 0f

        fun process(x: Float): Float {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }

        fun reset() {
            z1 = 0f
            z2 = 0f
        }

        companion object {
            fun peaking(sampleRate: Float, freq: Float, gainDb: Float, q: Float): Biquad {
                val a = 10.0.pow(gainDb / 40.0).toFloat()
                val w0 = (2.0 * PI * freq / sampleRate).toFloat()
                val cosW0 = cos(w0)
                val alpha = sin(w0) / (2f * q)
                val a0 = 1f + alpha / a
                return Biquad(
                    b0 = (1f + alpha * a) / a0,
                    b1 = (-2f * cosW0) / a0,
                    b2 = (1f - alpha * a) / a0,
                    a1 = (-2f * cosW0) / a0,
                    a2 = (1f - alpha / a) / a0
                )
            }

            fun lowShelf(sampleRate: Float, freq: Float, gainDb: Float, slope: Float): Biquad {
                val a = 10.0.pow(gainDb / 40.0).toFloat()
                val w0 = (2.0 * PI * freq / sampleRate).toFloat()
                val cosW0 = cos(w0)
                val sinW0 = sin(w0)
                val alpha = (sinW0 / 2f) * sqrt((a + 1f / a) * (1f / slope - 1f) + 2f)
                val twoSqrtAAlpha = 2f * sqrt(a) * alpha
                val a0 = (a + 1f) + (a - 1f) * cosW0 + twoSqrtAAlpha
                return Biquad(
                    b0 = (a * ((a + 1f) - (a - 1f) * cosW0 + twoSqrtAAlpha)) / a0,
                    b1 = (2f * a * ((a - 1f) - (a + 1f) * cosW0)) / a0,
                    b2 = (a * ((a + 1f) - (a - 1f) * cosW0 - twoSqrtAAlpha)) / a0,
                    a1 = (-2f * ((a - 1f) + (a + 1f) * cosW0)) / a0,
                    a2 = ((a + 1f) + (a - 1f) * cosW0 - twoSqrtAAlpha) / a0
                )
            }

            fun highShelf(sampleRate: Float, freq: Float, gainDb: Float, slope: Float): Biquad {
                val a = 10.0.pow(gainDb / 40.0).toFloat()
                val w0 = (2.0 * PI * freq / sampleRate).toFloat()
                val cosW0 = cos(w0)
                val sinW0 = sin(w0)
                val alpha = (sinW0 / 2f) * sqrt((a + 1f / a) * (1f / slope - 1f) + 2f)
                val twoSqrtAAlpha = 2f * sqrt(a) * alpha
                val a0 = (a + 1f) - (a - 1f) * cosW0 + twoSqrtAAlpha
                return Biquad(
                    b0 = (a * ((a + 1f) + (a - 1f) * cosW0 + twoSqrtAAlpha)) / a0,
                    b1 = (-2f * a * ((a - 1f) + (a + 1f) * cosW0)) / a0,
                    b2 = (a * ((a + 1f) + (a - 1f) * cosW0 - twoSqrtAAlpha)) / a0,
                    a1 = (2f * ((a - 1f) - (a + 1f) * cosW0)) / a0,
                    a2 = ((a + 1f) - (a - 1f) * cosW0 - twoSqrtAAlpha) / a0
                )
            }
        }
    }

    companion object {
        // Stereo dialogue isolation: +3.0 dB centered speech, -6.5 dB wide-panned music/FX
        private const val MID_GAIN = 1.41f
        private const val SIDE_GAIN = 0.47f

        // Broadcast AGC target: -18 dBFS
        private const val TARGET_RMS = 0.126f
        private const val NOISE_GATE_RMS = 0.005f // ~ -46 dBFS
        private const val MAX_AGC_GAIN = 2.82f    // +9.0 dB lift for quiet dialogue
        private const val MIN_AGC_GAIN = 0.20f    // -14.0 dB ducking for loud music/explosions
    }
}
