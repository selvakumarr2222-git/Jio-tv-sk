package com.omnijtv.app.player

import android.view.KeyEvent
import com.omnijtv.app.core.model.RemoteDpadMode
import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteKeyInterceptorTest {

    @Test
    fun `Mode A maps DPAD_UP and DPAD_DOWN to channel switching`() {
        val up = RemoteKeyInterceptor.mapKeyEvent(
            keyCode = KeyEvent.KEYCODE_DPAD_UP,
            action = KeyEvent.ACTION_DOWN,
            dpadMode = RemoteDpadMode.DPAD_ONLY,
            invertChannelDirection = false,
            isPlayerFullscreen = true,
            hasActiveDialerDigits = false
        )
        assertEquals(RemoteAction.ChannelStep(1), up)
    }

    @Test
    fun `Mode B maps DPAD_UP to mini EPG drawer while CHANNEL_UP switches channels`() {
        val dpadUp = RemoteKeyInterceptor.mapKeyEvent(
            keyCode = KeyEvent.KEYCODE_DPAD_UP,
            action = KeyEvent.ACTION_DOWN,
            dpadMode = RemoteDpadMode.CHANNEL_BUTTONS_ONLY,
            invertChannelDirection = false,
            isPlayerFullscreen = true,
            hasActiveDialerDigits = false
        )
        assertEquals(RemoteAction.OpenMiniEpgOrDrawer, dpadUp)

        val chUp = RemoteKeyInterceptor.mapKeyEvent(
            keyCode = KeyEvent.KEYCODE_CHANNEL_UP,
            action = KeyEvent.ACTION_DOWN,
            dpadMode = RemoteDpadMode.CHANNEL_BUTTONS_ONLY,
            invertChannelDirection = false,
            isPlayerFullscreen = true,
            hasActiveDialerDigits = false
        )
        assertEquals(RemoteAction.ChannelStep(1), chUp)
    }

    @Test
    fun `inverting channel direction flips delta`() {
        val invertedUp = RemoteKeyInterceptor.mapKeyEvent(
            keyCode = KeyEvent.KEYCODE_DPAD_UP,
            action = KeyEvent.ACTION_DOWN,
            dpadMode = RemoteDpadMode.BOTH,
            invertChannelDirection = true,
            isPlayerFullscreen = true,
            hasActiveDialerDigits = false
        )
        assertEquals(RemoteAction.ChannelStep(-1), invertedUp)
    }

    @Test
    fun `numeric keys are captured globally even when browsing home guide`() {
        val digit = RemoteKeyInterceptor.mapKeyEvent(
            keyCode = KeyEvent.KEYCODE_4,
            action = KeyEvent.ACTION_DOWN,
            dpadMode = RemoteDpadMode.BOTH,
            invertChannelDirection = false,
            isPlayerFullscreen = false,
            hasActiveDialerDigits = false
        )
        assertEquals(RemoteAction.DigitPressed(4), digit)
    }

    @Test
    fun `numeric keys pass through untouched when a text input field is focused`() {
        val digit = RemoteKeyInterceptor.mapKeyEvent(
            keyCode = KeyEvent.KEYCODE_4,
            action = KeyEvent.ACTION_DOWN,
            dpadMode = RemoteDpadMode.BOTH,
            invertChannelDirection = false,
            isPlayerFullscreen = false,
            hasActiveDialerDigits = false,
            isTextInputFocused = true
        )
        assertEquals(RemoteAction.None, digit)
    }

    @Test
    fun `yellow remote button triggers last channel recall in fullscreen player`() {
        val yellow = RemoteKeyInterceptor.mapKeyEvent(
            keyCode = KeyEvent.KEYCODE_PROG_YELLOW,
            action = KeyEvent.ACTION_DOWN,
            dpadMode = RemoteDpadMode.BOTH,
            invertChannelDirection = false,
            isPlayerFullscreen = true,
            hasActiveDialerDigits = false
        )
        assertEquals(RemoteAction.RecallLastChannel, yellow)
    }

    @Test
    fun `red opens quick channel list and green toggles favorite`() {
        val red = RemoteKeyInterceptor.mapKeyEvent(
            keyCode = KeyEvent.KEYCODE_PROG_RED,
            action = KeyEvent.ACTION_DOWN,
            dpadMode = RemoteDpadMode.BOTH,
            invertChannelDirection = false,
            isPlayerFullscreen = true,
            hasActiveDialerDigits = false
        )
        assertEquals(RemoteAction.OpenQuickChannelList, red)

        val green = RemoteKeyInterceptor.mapKeyEvent(
            keyCode = KeyEvent.KEYCODE_PROG_GREEN,
            action = KeyEvent.ACTION_DOWN,
            dpadMode = RemoteDpadMode.BOTH,
            invertChannelDirection = false,
            isPlayerFullscreen = false,
            hasActiveDialerDigits = false
        )
        assertEquals(RemoteAction.ToggleFavorite, green)
    }

    @Test
    fun `repeated ACTION_DOWN events are suppressed for digits and channel switches`() {
        val repeatedDigit = RemoteKeyInterceptor.mapKeyEvent(
            keyCode = KeyEvent.KEYCODE_5,
            action = KeyEvent.ACTION_DOWN,
            dpadMode = RemoteDpadMode.BOTH,
            invertChannelDirection = false,
            isPlayerFullscreen = false,
            hasActiveDialerDigits = false,
            repeatCount = 1
        )
        assertEquals(RemoteAction.None, repeatedDigit)

        val repeatedUp = RemoteKeyInterceptor.mapKeyEvent(
            keyCode = KeyEvent.KEYCODE_DPAD_UP,
            action = KeyEvent.ACTION_DOWN,
            dpadMode = RemoteDpadMode.BOTH,
            invertChannelDirection = false,
            isPlayerFullscreen = true,
            hasActiveDialerDigits = false,
            repeatCount = 2
        )
        assertEquals(RemoteAction.None, repeatedUp)
    }

    @Test
    fun `media rewind and fast forward remain repeatable while holding`() {
        val repeatedFf = RemoteKeyInterceptor.mapKeyEvent(
            keyCode = KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            action = KeyEvent.ACTION_DOWN,
            dpadMode = RemoteDpadMode.BOTH,
            invertChannelDirection = false,
            isPlayerFullscreen = true,
            hasActiveDialerDigits = false,
            repeatCount = 2
        )
        assertEquals(RemoteAction.SeekBy(10_000L), repeatedFf)
    }

    @Test
    fun `dpad left opens floating quick channel list in fullscreen when HUD is hidden`() {
        val leftHidden = RemoteKeyInterceptor.mapKeyEvent(
            keyCode = KeyEvent.KEYCODE_DPAD_LEFT,
            action = KeyEvent.ACTION_DOWN,
            dpadMode = RemoteDpadMode.BOTH,
            invertChannelDirection = false,
            isPlayerFullscreen = true,
            hasActiveDialerDigits = false,
            isPlayerHudVisible = false
        )
        assertEquals(RemoteAction.OpenQuickChannelList, leftHidden)

        val leftWithHud = RemoteKeyInterceptor.mapKeyEvent(
            keyCode = KeyEvent.KEYCODE_DPAD_LEFT,
            action = KeyEvent.ACTION_DOWN,
            dpadMode = RemoteDpadMode.BOTH,
            invertChannelDirection = false,
            isPlayerFullscreen = true,
            hasActiveDialerDigits = false,
            isPlayerHudVisible = true
        )
        assertEquals(RemoteAction.None, leftWithHud)
    }
}
