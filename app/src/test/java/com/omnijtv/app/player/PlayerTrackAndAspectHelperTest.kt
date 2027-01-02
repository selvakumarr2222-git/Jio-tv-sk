package com.omnijtv.app.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import com.omnijtv.app.core.model.AspectRatioMode
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(UnstableApi::class)
class PlayerTrackAndAspectHelperTest {

    @Test
    fun `AUTO aspect ratio handles TV 16_9, portrait phone, ultra-wide phone, and 4_3 PAL SD`() {
        val palSdOnTv = PlayerTrackAndAspectHelper.resolveResizeMode(
            mode = AspectRatioMode.AUTO,
            videoWidth = 720,
            videoHeight = 576,
            pixelWidthHeightRatio = 1.066f,
            containerWidth = 1920,
            containerHeight = 1080
        )
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, palSdOnTv)

        val uhd4kOn16x9Tv = PlayerTrackAndAspectHelper.resolveResizeMode(
            mode = AspectRatioMode.AUTO,
            videoWidth = 3840,
            videoHeight = 2160,
            pixelWidthHeightRatio = 1.0f,
            containerWidth = 1920,
            containerHeight = 1080
        )
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, uhd4kOn16x9Tv)

        val hdOnPortraitPhone = PlayerTrackAndAspectHelper.resolveResizeMode(
            mode = AspectRatioMode.AUTO,
            videoWidth = 1920,
            videoHeight = 1080,
            pixelWidthHeightRatio = 1.0f,
            containerWidth = 1080,
            containerHeight = 2400
        )
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, hdOnPortraitPhone)

        val hdOnUltraWidePhone = PlayerTrackAndAspectHelper.resolveResizeMode(
            mode = AspectRatioMode.AUTO,
            videoWidth = 1920,
            videoHeight = 1080,
            pixelWidthHeightRatio = 1.0f,
            containerWidth = 2400,
            containerHeight = 1080
        )
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, hdOnUltraWidePhone)
    }

    @Test
    fun `audio priority picker selects highest ranked available language`() {
        val chosen = PlayerTrackAndAspectHelper.pickBestAudioLanguageIndex(
            availableLanguages = listOf("en", "hi", "ta"),
            priorityOrder = listOf("ta", "en", "hi", "orig")
        )
        assertEquals(2, chosen)
    }

    @Test
    fun `computeVideoSurfaceScale calculates exact FIT, FILL, and ZOOM geometry for 4_3 video on 16_9 TV`() {
        val fit = PlayerTrackAndAspectHelper.computeVideoSurfaceScale(
            mode = AspectRatioMode.FIT,
            videoWidth = 640,
            videoHeight = 480,
            containerWidth = 1920,
            containerHeight = 1080
        )
        assertEquals(1440, fit.widthPx)
        assertEquals(1080, fit.heightPx)
        assertEquals(0.75f, fit.scaleX, 0.01f)
        assertEquals(1f, fit.scaleY, 0.01f)

        val fill = PlayerTrackAndAspectHelper.computeVideoSurfaceScale(
            mode = AspectRatioMode.FILL,
            videoWidth = 640,
            videoHeight = 480,
            containerWidth = 1920,
            containerHeight = 1080
        )
        assertEquals(1920, fill.widthPx)
        assertEquals(1080, fill.heightPx)
        assertEquals(1f, fill.scaleX, 0.01f)
        assertEquals(1f, fill.scaleY, 0.01f)

        val zoom = PlayerTrackAndAspectHelper.computeVideoSurfaceScale(
            mode = AspectRatioMode.ZOOM,
            videoWidth = 640,
            videoHeight = 480,
            containerWidth = 1920,
            containerHeight = 1080
        )
        assertEquals(1920, zoom.widthPx)
        assertEquals(1440, zoom.heightPx)
        assertEquals(1f, zoom.scaleX, 0.01f)
        assertEquals(1.333f, zoom.scaleY, 0.02f)
    }
}
