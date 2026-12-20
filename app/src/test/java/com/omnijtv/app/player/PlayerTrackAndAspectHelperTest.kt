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
    fun `AUTO aspect ratio keeps 4_3 PAL SD streams in FIT and fills 16_9 HD_4K streams`() {
        val palSdResize = PlayerTrackAndAspectHelper.resolveResizeMode(
            mode = AspectRatioMode.AUTO,
            videoWidth = 720,
            videoHeight = 576,
            pixelWidthHeightRatio = 1.066f
        )
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, palSdResize)

        val uhd4kResize = PlayerTrackAndAspectHelper.resolveResizeMode(
            mode = AspectRatioMode.AUTO,
            videoWidth = 3840,
            videoHeight = 2160,
            pixelWidthHeightRatio = 1.0f
        )
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, uhd4kResize)
    }

    @Test
    fun `audio priority picker selects highest ranked available language`() {
        val chosen = PlayerTrackAndAspectHelper.pickBestAudioLanguageIndex(
            availableLanguages = listOf("en", "hi", "ta"),
            priorityOrder = listOf("ta", "en", "hi", "orig")
        )
        assertEquals(2, chosen)
    }
}
