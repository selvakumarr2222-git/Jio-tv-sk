package com.omnijtv.app.player

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class DialogueAndLevellerAudioProcessorTest {

    private val processor = DialogueAndLevellerAudioProcessor()
    private val sampleRate = 48_000

    private fun sineMono(freqHz: Double, amplitude: Double, frames: Int): ShortArray {
        return ShortArray(frames) { i ->
            (sin(2.0 * PI * freqHz * i / sampleRate) * amplitude * 32767.0).toInt().toShort()
        }
    }

    private fun rms(samples: ShortArray, skipFrames: Int = 2000): Double {
        var sum = 0.0
        var count = 0
        for (i in skipFrames until samples.size) {
            val v = samples[i] / 32768.0
            sum += v * v
            count++
        }
        return sqrt(sum / count.coerceAtLeast(1))
    }

    @Test
    fun `voice enhancement strongly separates 1900Hz speech over 80Hz bass music`() {
        val frames = sampleRate / 2
        val bassIn = sineMono(80.0, 0.25, frames)
        val voiceIn = sineMono(1900.0, 0.25, frames)

        val bassOut = processor.processPcm16ForTest(bassIn, sampleRate, 1, voiceBoost = true, volumeLevelling = false)
        val voiceOut = processor.processPcm16ForTest(voiceIn, sampleRate, 1, voiceBoost = true, volumeLevelling = false)

        val bassRatio = rms(bassOut) / rms(bassIn)
        val voiceRatio = rms(voiceOut) / rms(voiceIn)
        // Speech should be > 4x (+12 dB) stronger relative to deep bass after processing
        assertTrue("Expected voice/bass separation > 4x, got ${voiceRatio / bassRatio}", voiceRatio / bassRatio > 4.0)
    }

    @Test
    fun `voice enhancement boosts centered dialogue over wide-panned stereo music`() {
        val frames = sampleRate / 2
        val center = ShortArray(frames * 2)
        val wide = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * 1000.0 * i / sampleRate) * 0.25 * 32767.0).toInt().toShort()
            center[i * 2] = s
            center[i * 2 + 1] = s // L == R (centered dialogue)
            wide[i * 2] = s
            wide[i * 2 + 1] = (-s).toShort() // L == -R (wide panned music/FX)
        }
        val centerOut = processor.processPcm16ForTest(center, sampleRate, 2, voiceBoost = true, volumeLevelling = false)
        val wideOut = processor.processPcm16ForTest(wide, sampleRate, 2, voiceBoost = true, volumeLevelling = false)

        assertTrue("Centered dialogue must exceed wide music", rms(centerOut) > rms(wideOut) * 2.5)
    }

    @Test
    fun `volume leveller shrinks loudness gap between quiet and loud audio`() {
        val frames = sampleRate
        val quietIn = sineMono(1000.0, 0.05, frames)
        val loudIn = sineMono(1000.0, 0.85, frames)

        val quietOut = processor.processPcm16ForTest(quietIn, sampleRate, 1, voiceBoost = false, volumeLevelling = true)
        val loudOut = processor.processPcm16ForTest(loudIn, sampleRate, 1, voiceBoost = false, volumeLevelling = true)

        val inGap = rms(loudIn) / rms(quietIn)
        val outGap = rms(loudOut, skipFrames = frames / 2) / rms(quietOut, skipFrames = frames / 2)
        assertTrue("Expected loudness gap to shrink dramatically: in=$inGap, out=$outGap", outGap < inGap * 0.35)
    }
}
