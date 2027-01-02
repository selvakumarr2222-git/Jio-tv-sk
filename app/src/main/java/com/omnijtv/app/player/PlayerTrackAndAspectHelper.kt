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
     * In AUTO mode:
     * - Legacy 4:3 PAL/NTSC SD streams (ratio <= 1.45) always use FIT so geometry never stretches.
     * - Widescreen 16:9 HD/4K streams use ZOOM ONLY when the container aspect ratio closely matches
     *   (within 15%, e.g., 16:9 Android TVs) so tiny edge bars disappear without cropping tickers.
     * - On portrait phones or ultra-wide 20:9+ displays where zooming would heavily crop the frame,
     *   AUTO cleanly uses FIT so the entire broadcast stays visible.
     */
    fun resolveResizeMode(
        mode: AspectRatioMode,
        videoWidth: Int,
        videoHeight: Int,
        pixelWidthHeightRatio: Float = 1f,
        containerWidth: Int = 0,
        containerHeight: Int = 0
    ): Int {
        return when (mode) {
            AspectRatioMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            AspectRatioMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            AspectRatioMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            AspectRatioMode.AUTO -> {
                if (videoWidth <= 0 || videoHeight <= 0) {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                } else {
                    val videoRatio = (videoWidth.toFloat() * pixelWidthHeightRatio) / videoHeight.toFloat()
                    when {
                        // Legacy PAL/NTSC 4:3 SD: preserve geometry without stretching
                        videoRatio <= 1.45f -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        // If container size is known, only zoom when ratios are closely matched (<= 15% crop)
                        containerWidth > 0 && containerHeight > 0 -> {
                            val containerRatio = containerWidth.toFloat() / containerHeight.toFloat()
                            val mismatch = maxOf(videoRatio / containerRatio, containerRatio / videoRatio)
                            if (videoRatio in 1.65f..1.90f && containerRatio >= 1.50f && mismatch <= 1.15f) {
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            } else {
                                AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                        }
                        // Fallback when container size isn't measured yet
                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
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

    /**
     * Exact scale factors (relative to a full-container video view) for FIT, FILL, and ZOOM.
     * Used directly for GPU TextureView.setTransform(Matrix) AND explicit SurfaceView LayoutParams
     * so older Android TVs (e.g., 32" Mi TV) obey aspect ratio even when hw-composer ignores
     * Media3 AspectRatioFrameLayout / videoScalingMode.
     */
    data class SurfaceScaleSpec(
        val scaleX: Float = 1f,
        val scaleY: Float = 1f,
        val widthPx: Int = 0,
        val heightPx: Int = 0
    )

    fun computeVideoSurfaceScale(
        mode: AspectRatioMode,
        videoWidth: Int,
        videoHeight: Int,
        pixelWidthHeightRatio: Float = 1f,
        containerWidth: Int,
        containerHeight: Int
    ): SurfaceScaleSpec {
        if (containerWidth <= 0 || containerHeight <= 0) return SurfaceScaleSpec()
        val resolvedMode = resolveResizeMode(
            mode = mode,
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            pixelWidthHeightRatio = pixelWidthHeightRatio,
            containerWidth = containerWidth,
            containerHeight = containerHeight
        )
        if (resolvedMode == AspectRatioFrameLayout.RESIZE_MODE_FILL || videoWidth <= 0 || videoHeight <= 0) {
            return SurfaceScaleSpec(1f, 1f, containerWidth, containerHeight)
        }
        val videoRatio = ((videoWidth.toFloat() * pixelWidthHeightRatio) / videoHeight.toFloat()).coerceAtLeast(0.1f)
        val containerRatio = (containerWidth.toFloat() / containerHeight.toFloat()).coerceAtLeast(0.1f)
        return when (resolvedMode) {
            AspectRatioFrameLayout.RESIZE_MODE_FIT -> {
                if (videoRatio > containerRatio) {
                    val h = (containerWidth / videoRatio).toInt().coerceAtLeast(1)
                    SurfaceScaleSpec(1f, h.toFloat() / containerHeight.toFloat(), containerWidth, h)
                } else {
                    val w = (containerHeight * videoRatio).toInt().coerceAtLeast(1)
                    SurfaceScaleSpec(w.toFloat() / containerWidth.toFloat(), 1f, w, containerHeight)
                }
            }
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> {
                if (videoRatio > containerRatio) {
                    val w = (containerHeight * videoRatio).toInt().coerceAtLeast(1)
                    SurfaceScaleSpec(w.toFloat() / containerWidth.toFloat(), 1f, w, containerHeight)
                } else {
                    val h = (containerWidth / videoRatio).toInt().coerceAtLeast(1)
                    SurfaceScaleSpec(1f, h.toFloat() / containerHeight.toFloat(), containerWidth, h)
                }
            }
            else -> SurfaceScaleSpec(1f, 1f, containerWidth, containerHeight)
        }
    }
}
