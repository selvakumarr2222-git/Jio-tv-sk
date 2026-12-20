package com.omnijtv.app.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import com.omnijtv.app.core.model.AspectRatioMode
import com.omnijtv.app.core.model.VideoQuality

data class AudioTrackOption(
    val id: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val languageCode: String,
    val channelCount: Int,
    val isSelected: Boolean
)

data class SubtitleTrackOption(
    val id: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val languageCode: String,
    val isSelected: Boolean
)

data class VideoStreamInfo(
    val width: Int = 0,
    val height: Int = 0,
    val pixelWidthHeightRatio: Float = 1f,
    val bitrateBps: Int = 0
) {
    val resolutionBadge: String?
        get() = when {
            height >= 2000 || width >= 3800 -> "4K UHD"
            height >= 1000 || width >= 1900 -> "1080p FHD"
            height >= 700 -> "720p HD"
            height >= 450 -> "480p SD"
            height > 0 -> "${height}p"
            else -> null
        }

    val effectiveAspectRatio: Float
        get() = if (width > 0 && height > 0) {
            (width.toFloat() * pixelWidthHeightRatio) / height.toFloat()
        } else {
            16f / 9f
        }
}

@OptIn(UnstableApi::class)
object PlayerTrackAndAspectHelper {

    /**
     * Resolves Media3 AspectRatioFrameLayout resize mode.
     * In AUTO mode, 16:9 HD/4K content fills widescreen displays cleanly without thin bars,
     * while legacy 4:3 PAL SD streams (ratio <= 1.45) remain properly proportioned via FIT.
     */
    fun resolveResizeMode(
        mode: AspectRatioMode,
        videoWidth: Int,
        videoHeight: Int,
        pixelWidthHeightRatio: Float = 1f
    ): Int {
        return when (mode) {
            AspectRatioMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            AspectRatioMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            AspectRatioMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            AspectRatioMode.AUTO -> {
                if (videoWidth <= 0 || videoHeight <= 0) {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                } else {
                    val trueRatio = (videoWidth.toFloat() * pixelWidthHeightRatio) / videoHeight.toFloat()
                    if (trueRatio <= 1.45f) {
                        // Legacy PAL/NTSC 4:3 SD: preserve geometry without stretching
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    } else if (trueRatio in 1.65f..1.90f) {
                        // Standard 16:9 HD / 4K UHD: fill 16:9 panels cleanly
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                }
            }
        }
    }

    /**
     * Builds Media3 TrackSelectionParameters honoring 4K UHD (2160p) when AUTO or UHD_4K is chosen,
     * and applying the user's ordered audio language preferences.
     */
    fun applyQualityAndAudioPreferences(
        base: TrackSelectionParameters,
        quality: VideoQuality,
        audioPriorityOrder: List<String>
    ): TrackSelectionParameters {
        val builder = base.buildUpon()
        val preferredLanguages = audioPriorityOrder
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() && it != "orig" }
            .toTypedArray()

        if (preferredLanguages.isNotEmpty()) {
            builder.setPreferredAudioLanguages(*preferredLanguages)
        }

        when (quality) {
            VideoQuality.AUTO -> {
                // Explicitly remove any artificial resolution/bitrate cap so 4K streams can play
                builder
                    .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                    .setMaxVideoBitrate(Int.MAX_VALUE)
                    .setForceHighestSupportedBitrate(false)
            }
            VideoQuality.UHD_4K -> {
                builder
                    .setMaxVideoSize(4096, 2160)
                    .setMaxVideoBitrate(Int.MAX_VALUE)
                    .setForceHighestSupportedBitrate(true)
            }
            else -> {
                builder
                    .setMaxVideoSize(quality.maxWidth, quality.maxHeight)
                    .setMaxVideoBitrate(Int.MAX_VALUE)
                    .setForceHighestSupportedBitrate(false)
            }
        }

        builder.setSelectUndeterminedTextLanguage(false)
        return builder.build()
    }

    /**
     * Finds the best matching audio track index given the user's priority list.
     * Useful when displaying or pre-selecting tracks across multi-audio live manifests.
     */
    fun pickBestAudioLanguageIndex(
        availableLanguages: List<String>,
        priorityOrder: List<String>
    ): Int {
        for (preferred in priorityOrder) {
            val idx = availableLanguages.indexOfFirst {
                it.equals(preferred, ignoreCase = true)
            }
            if (idx >= 0) return idx
        }
        return if (availableLanguages.isNotEmpty()) 0 else C.INDEX_UNSET
    }
}
