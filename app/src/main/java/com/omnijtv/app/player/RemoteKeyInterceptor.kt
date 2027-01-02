package com.omnijtv.app.player

import android.view.KeyEvent
import com.omnijtv.app.core.model.RemoteDpadMode

sealed interface RemoteAction {
    data object None : RemoteAction
    data class DigitPressed(val digit: Int) : RemoteAction
    data class ChannelStep(val delta: Int) : RemoteAction
    data object OpenMiniEpgOrDrawer : RemoteAction
    data object ConfirmDialerOrToggleHud : RemoteAction
    data object BackspaceDialer : RemoteAction
    data object CancelDialerOrBack : RemoteAction
    data object OpenQuickControls : RemoteAction
    data object TogglePlayPause : RemoteAction
    data object RecallLastChannel : RemoteAction
    data object OpenQuickChannelList : RemoteAction
    data object ToggleFavorite : RemoteAction
    data object OpenVoiceSearch : RemoteAction
    data class SeekBy(val deltaMs: Long) : RemoteAction
}

/**
 * Pure key-event mapper for Android TV / STB remotes across Mode A (D-Pad Only),
 * Mode B (Channel Buttons Only), and Mode C (Both).
 *
 * Digit keys (0-9) are intercepted globally so channel number dialing works across all
 * languages whether browsing the guide or watching fullscreen.
 */
object RemoteKeyInterceptor {

    fun mapKeyEvent(
        keyCode: Int,
        action: Int,
        dpadMode: RemoteDpadMode,
        invertChannelDirection: Boolean,
        isPlayerFullscreen: Boolean,
        hasActiveDialerDigits: Boolean,
        isTextInputFocused: Boolean = false,
        isPlayerHudVisible: Boolean = false,
        repeatCount: Int = 0
    ): RemoteAction {
        if (action != KeyEvent.ACTION_DOWN) return RemoteAction.None

        // Never intercept digits/keys while the user is typing into a text field (phone number, OTP, search, URL)
        if (isTextInputFocused) return RemoteAction.None

        val isRepeat = repeatCount > 0

        // Allow seeking to repeat while holding RW/FF
        if (isPlayerFullscreen && keyCode == KeyEvent.KEYCODE_MEDIA_REWIND) {
            return RemoteAction.SeekBy(-10_000L)
        }
        if (isPlayerFullscreen && keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
            return RemoteAction.SeekBy(10_000L)
        }

        // Suppress hardware key repeats for digits, channel steps, and toggle actions so a single
        // slightly-long remote press never enters double digits or toggles twice.
        if (isRepeat) return RemoteAction.None

        // 1. Global numeric input (works both while browsing and during fullscreen playback)
        val digit = keyCodeToDigit(keyCode)
        if (digit != null) {
            return RemoteAction.DigitPressed(digit)
        }

        if (hasActiveDialerDigits) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER -> return RemoteAction.ConfirmDialerOrToggleHud

                KeyEvent.KEYCODE_DEL -> return RemoteAction.BackspaceDialer
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> return RemoteAction.CancelDialerOrBack
            }
        }

        // 2. Color, Voice & Channel hotkeys work even outside D-pad navigation
        if (keyCode == KeyEvent.KEYCODE_PROG_RED) {
            return RemoteAction.OpenQuickChannelList
        }
        if (keyCode == KeyEvent.KEYCODE_PROG_GREEN) {
            return RemoteAction.ToggleFavorite
        }
        if (keyCode == KeyEvent.KEYCODE_VOICE_ASSIST) {
            return RemoteAction.OpenVoiceSearch
        }
        if (keyCode == KeyEvent.KEYCODE_CHANNEL_UP || keyCode == KeyEvent.KEYCODE_PAGE_UP) {
            if (dpadMode == RemoteDpadMode.CHANNEL_BUTTONS_ONLY || dpadMode == RemoteDpadMode.BOTH) {
                val delta = if (invertChannelDirection) -1 else 1
                return RemoteAction.ChannelStep(delta)
            }
        }
        if (keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN || keyCode == KeyEvent.KEYCODE_PAGE_DOWN) {
            if (dpadMode == RemoteDpadMode.CHANNEL_BUTTONS_ONLY || dpadMode == RemoteDpadMode.BOTH) {
                val delta = if (invertChannelDirection) 1 else -1
                return RemoteAction.ChannelStep(delta)
            }
        }

        // 3. Fullscreen player D-Pad & media keys
        if (!isPlayerFullscreen) {
            return RemoteAction.None
        }

        // While the OK/HUD overlay is open on screen, let D-pad Up/Down/Left/Right and OK
        // navigate freely to Play/Pause and the top-right Settings/Dial/Last buttons!
        if (isPlayerHudVisible) {
            return when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> RemoteAction.TogglePlayPause
                KeyEvent.KEYCODE_PROG_YELLOW,
                KeyEvent.KEYCODE_LAST_CHANNEL -> RemoteAction.RecallLastChannel
                else -> RemoteAction.None
            }
        }

        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> when (dpadMode) {
                RemoteDpadMode.DPAD_ONLY, RemoteDpadMode.BOTH -> {
                    val delta = if (invertChannelDirection) -1 else 1
                    RemoteAction.ChannelStep(delta)
                }
                RemoteDpadMode.CHANNEL_BUTTONS_ONLY -> RemoteAction.OpenMiniEpgOrDrawer
            }

            KeyEvent.KEYCODE_DPAD_DOWN -> when (dpadMode) {
                RemoteDpadMode.DPAD_ONLY, RemoteDpadMode.BOTH -> {
                    val delta = if (invertChannelDirection) 1 else -1
                    RemoteAction.ChannelStep(delta)
                }
                RemoteDpadMode.CHANNEL_BUTTONS_ONLY -> RemoteAction.OpenMiniEpgOrDrawer
            }

            KeyEvent.KEYCODE_DPAD_LEFT -> RemoteAction.OpenQuickChannelList

            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER -> RemoteAction.ConfirmDialerOrToggleHud

            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_INFO,
            KeyEvent.KEYCODE_GUIDE,
            KeyEvent.KEYCODE_CAPTIONS -> RemoteAction.OpenQuickControls

            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_SPACE -> RemoteAction.TogglePlayPause

            KeyEvent.KEYCODE_PROG_YELLOW,
            KeyEvent.KEYCODE_LAST_CHANNEL -> RemoteAction.RecallLastChannel

            else -> RemoteAction.None
        }
    }

    fun keyCodeToDigit(keyCode: Int): Int? = when (keyCode) {
        KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> 0
        KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> 1
        KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> 2
        KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> 3
        KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4 -> 4
        KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5 -> 5
        KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_NUMPAD_6 -> 6
        KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_NUMPAD_7 -> 7
        KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_NUMPAD_8 -> 8
        KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> 9
        else -> null
    }
}
