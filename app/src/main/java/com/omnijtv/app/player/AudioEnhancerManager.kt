package com.omnijtv.app.player

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AudioFxStatus(
    val voiceBoostActive: Boolean = false,
    val volumeLevellingActive: Boolean = false,
    val hardwareNote: String? = null
)

/**
 * Applies real-time Android AudioFX to ExoPlayer's active audio session:
 * - Voice Enhancement: EQ trims low bass/music rumble (<250 Hz) and boosts speech presence (1–3.5 kHz).
 * - Volume Levelling: Uses DynamicsProcessing limiter/compressor (API 28+) to tame sudden loud
 *   background music and channel-to-channel loudness jumps, with LoudnessEnhancer fallback (API 24–27).
 *
 * Note: Works on PCM/Stereo decoded audio across phones, tablets, Bluetooth, and PCM TV output.
 * Hardware bitstream passthrough (HDMI Dolby/AC3/EAC3) may bypass Android AudioFX on some TV boxes.
 */
class AudioEnhancerManager {

    private var activeSessionId: Int = 0
    private var equalizer: Equalizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var dynamicsProcessing: DynamicsProcessing? = null

    private var voiceEnabled: Boolean = false
    private var levellingEnabled: Boolean = false

    private val _status = MutableStateFlow(AudioFxStatus())
    val status: StateFlow<AudioFxStatus> = _status.asStateFlow()

    fun attachAudioSession(sessionId: Int, voiceBoost: Boolean, volumeLevelling: Boolean) {
        voiceEnabled = voiceBoost
        levellingEnabled = volumeLevelling
        if (sessionId <= 0) {
            release()
            return
        }
        if (sessionId != activeSessionId) {
            release()
            activeSessionId = sessionId
        }
        applyEffects()
    }

    fun updateSettings(voiceBoost: Boolean, volumeLevelling: Boolean) {
        voiceEnabled = voiceBoost
        levellingEnabled = volumeLevelling
        if (activeSessionId > 0) {
            applyEffects()
        } else {
            _status.value = AudioFxStatus()
        }
    }

    private fun applyEffects() {
        var note: String? = null
        var eqOk = false
        var levellerOk = false

        // 1. Voice Enhancement (Equalizer dialogue boost)
        if (voiceEnabled) {
            try {
                val eq = equalizer ?: Equalizer(0, activeSessionId).also { equalizer = it }
                val range = eq.bandLevelRange
                val minDb = range[0].toInt()
                val maxDb = range[1].toInt()
                val bands = eq.numberOfBands.toInt()
                for (i in 0 until bands) {
                    val centerHz = eq.getCenterFreq(i.toShort()) / 1000 // milliHz -> Hz
                    val targetGain = when {
                        centerHz < 220 -> (minDb * 0.45f).toInt().coerceAtLeast(-600) // cut rumble/music bass
                        centerHz in 220..500 -> -150
                        centerHz in 900..3800 -> (maxDb * 0.55f).toInt().coerceAtMost(600) // boost speech clarity
                        centerHz in 3801..6500 -> 200
                        else -> -100
                    }.coerceIn(minDb, maxDb).toShort()
                    eq.setBandLevel(i.toShort(), targetGain)
                }
                eq.enabled = true
                eqOk = true
            } catch (e: Exception) {
                Log.w(TAG, "Equalizer unsupported on this device/output: ${e.message}")
                note = "Voice DSP unavailable on current audio output (HDMI passthrough may bypass it)."
                releaseEqualizer()
            }
        } else {
            releaseEqualizer()
        }

        // 2. Volume Levelling (DynamicsProcessing MBC + Limiter on API 28+, LoudnessEnhancer fallback)
        if (levellingEnabled) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                try {
                    val dp = dynamicsProcessing ?: createDynamicsProcessing(activeSessionId).also {
                        dynamicsProcessing = it
                    }
                    dp.enabled = true
                    levellerOk = true
                } catch (e: Exception) {
                    Log.w(TAG, "DynamicsProcessing unsupported, trying LoudnessEnhancer: ${e.message}")
                    releaseDynamics()
                    levellerOk = applyLoudnessFallback()
                    if (!levellerOk) {
                        note = "Volume levelling unavailable on current audio output."
                    }
                }
            } else {
                levellerOk = applyLoudnessFallback()
                if (!levellerOk) {
                    note = "Volume levelling requires Android 9+ or supported LoudnessEnhancer."
                }
            }
        } else {
            releaseDynamics()
            releaseLoudness()
        }

        _status.value = AudioFxStatus(
            voiceBoostActive = eqOk,
            volumeLevellingActive = levellerOk,
            hardwareNote = note
        )
    }

    private fun applyLoudnessFallback(): Boolean {
        return try {
            val le = loudnessEnhancer ?: LoudnessEnhancer(activeSessionId).also { loudnessEnhancer = it }
            le.setTargetGain(450) // +4.5 dB gentle lift for quiet channels/dialogue
            le.enabled = true
            true
        } catch (e: Exception) {
            Log.w(TAG, "LoudnessEnhancer unavailable: ${e.message}")
            releaseLoudness()
            false
        }
    }

    private fun createDynamicsProcessing(sessionId: Int): DynamicsProcessing {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            throw UnsupportedOperationException("Requires API 28+")
        }
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            1, // channelCount
            false, 0, // preEq
            true, 3, // multi-band compressor (3 bands: low/music, mid/voice, high)
            false, 0, // postEq
            true // hard limiter to tame sudden loud spikes
        ).build()

        val dp = DynamicsProcessing(0, sessionId, config)

        // Compress dynamic range so quiet dialogue rises and loud music/explosions stay controlled
        val mbc = config.getChannelByChannelIndex(0).mbc
        if (mbc.isEnabled) {
            val lowBand = mbc.getBand(0).apply {
                cutoffFrequency = 300f
                threshold = -26f
                ratio = 4.0f
                kneeWidth = 6f
                noiseGateThreshold = -65f
                expanderRatio = 1.0f
                attackTime = 8f
                releaseTime = 120f
                preGain = 0f
                postGain = -1.5f
            }
            val midBand = mbc.getBand(1).apply {
                cutoffFrequency = 3500f
                threshold = -24f
                ratio = 3.0f
                kneeWidth = 6f
                noiseGateThreshold = -65f
                expanderRatio = 1.0f
                attackTime = 5f
                releaseTime = 100f
                preGain = 1.5f
                postGain = 2.0f
            }
            val highBand = mbc.getBand(2).apply {
                cutoffFrequency = 20000f
                threshold = -26f
                ratio = 3.5f
                kneeWidth = 6f
                noiseGateThreshold = -65f
                expanderRatio = 1.0f
                attackTime = 5f
                releaseTime = 100f
                preGain = 0f
                postGain = 0f
            }
            mbc.setBand(0, lowBand)
            mbc.setBand(1, midBand)
            mbc.setBand(2, highBand)
            dp.setMbcAllChannelsTo(mbc)
        }

        val limiter = DynamicsProcessing.Limiter(
            /* inUse = */ true,
            /* enabled = */ true,
            /* linkGroup = */ 0,
            /* attackTime = */ 2f,
            /* releaseTime = */ 80f,
            /* ratio = */ 10f,
            /* threshold = */ -4f,
            /* postGain = */ 0f
        )
        dp.setLimiterAllChannelsTo(limiter)
        return dp
    }

    fun release() {
        releaseEqualizer()
        releaseDynamics()
        releaseLoudness()
        activeSessionId = 0
        _status.value = AudioFxStatus()
    }

    private fun releaseEqualizer() {
        runCatching { equalizer?.release() }
        equalizer = null
    }

    private fun releaseDynamics() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { dynamicsProcessing?.release() }
        }
        dynamicsProcessing = null
    }

    private fun releaseLoudness() {
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
    }

    companion object {
        private const val TAG = "AudioEnhancerManager"
    }
}
