package com.omnijtv.app.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AudioFxStatus(
    val voiceBoostActive: Boolean = false,
    val volumeLevellingActive: Boolean = false,
    val hardwareNote: String? = null
)

/**
 * Coordinates Omni JTV's in-app PCM DSP (`DialogueAndLevellerAudioProcessor`) running directly
 * inside ExoPlayer's `DefaultAudioSink` — works reliably across phones, tablets, Bluetooth,
 * and PCM TV output without vendor AudioFX bugs.
 */
class AudioEnhancerManager {

    val audioProcessor = DialogueAndLevellerAudioProcessor()

    private val _status = MutableStateFlow(AudioFxStatus())
    val status: StateFlow<AudioFxStatus> = _status.asStateFlow()

    fun attachAudioSession(sessionId: Int, voiceBoost: Boolean, volumeLevelling: Boolean) {
        updateSettings(voiceBoost, volumeLevelling)
    }

    fun updateSettings(voiceBoost: Boolean, volumeLevelling: Boolean) {
        audioProcessor.updateSettings(voiceBoost = voiceBoost, volumeLevelling = volumeLevelling)
        val note = if ((voiceBoost || volumeLevelling) && !audioProcessor.isActiveOnCurrentStream()) {
            "In-app DSP applies on PCM/Stereo audio (raw HDMI Dolby passthrough bypasses it)."
        } else {
            null
        }
        _status.value = AudioFxStatus(
            voiceBoostActive = voiceBoost,
            volumeLevellingActive = volumeLevelling,
            hardwareNote = note
        )
    }

    fun release() {
        audioProcessor.updateSettings(voiceBoost = false, volumeLevelling = false)
        _status.value = AudioFxStatus()
    }
}
