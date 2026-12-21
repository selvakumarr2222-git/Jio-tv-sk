package com.omnijtv.app

import android.app.PictureInPictureParams
import android.app.UiModeManager
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.omnijtv.app.core.model.UiMode
import com.omnijtv.app.server.EmbeddedJioTvGoService
import com.omnijtv.app.ui.components.TouchNumberDialpadDialog
import com.omnijtv.app.ui.components.TvNumberDialerOsd
import com.omnijtv.app.ui.home.HomeScreen
import com.omnijtv.app.ui.onboarding.OnboardingWizardScreen
import com.omnijtv.app.ui.player.PlayerScreen
import com.omnijtv.app.ui.settings.SettingsScreen
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.OmniJtvTheme
import com.omnijtv.app.ui.theme.resolveUseDarkTheme
import com.omnijtv.app.ui.viewmodel.AppScreen
import com.omnijtv.app.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        val app = application as OmniJtvApplication
        MainViewModel.Factory(
            channelRepository = app.container.channelRepository,
            preferencesRepository = app.container.preferencesRepository,
            playerManager = app.container.createPlayerManager(app)
        )
    }

    @kotlin.OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )

        val isTvDevice = detectTelevisionMode()

        // Automatically start the bundled JioTV Go server on this device (no Termux/PC required)
        EmbeddedJioTvGoService.start(this)

        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            val isTablet = !isTvDevice && windowSizeClass.widthSizeClass >= WindowWidthSizeClass.Medium

            val preferences by viewModel.preferences.collectAsStateWithLifecycle()
            val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
            val homeState by viewModel.homeUiState.collectAsStateWithLifecycle()
            val activeChannel by viewModel.activeChannel.collectAsStateWithLifecycle()
            val previousChannel by viewModel.previousChannel.collectAsStateWithLifecycle()
            val audioFxStatus by viewModel.playerManager.audioEnhancer.status.collectAsStateWithLifecycle()
            val activeChannelWithEpg by viewModel.activeChannelWithEpg.collectAsStateWithLifecycle()
            val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
            val crossLanguageBadge by viewModel.crossLanguageBadge.collectAsStateWithLifecycle()
            val dialerState by viewModel.dialerState.collectAsStateWithLifecycle()
            val hudVisible by viewModel.playerHudVisible.collectAsStateWithLifecycle()
            val quickDrawerOpen by viewModel.quickChannelDrawerOpen.collectAsStateWithLifecycle()
            val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
            val isSourceBusy by viewModel.isSourceBusy.collectAsStateWithLifecycle()
            val otpSentForNumber by viewModel.otpSentForNumber.collectAsStateWithLifecycle()
            val embeddedServerState by EmbeddedJioTvGoService.state.collectAsStateWithLifecycle()
            val embeddedServerLog by EmbeddedJioTvGoService.logTail.collectAsStateWithLifecycle()
            val classicListState = rememberLazyListState()
            val omniGridState = rememberLazyGridState()

            BackHandler(
                enabled = dialerState.isTvOsdVisible ||
                    dialerState.isTouchDialpadOpen ||
                    quickDrawerOpen ||
                    currentScreen == AppScreen.PLAYER ||
                    currentScreen == AppScreen.SETTINGS
            ) {
                when {
                    dialerState.isTvOsdVisible || dialerState.isTouchDialpadOpen -> viewModel.dismissDialer()
                    quickDrawerOpen -> viewModel.setQuickChannelDrawerOpen(false)
                    currentScreen == AppScreen.PLAYER -> viewModel.exitPlayerToHome()
                    currentScreen == AppScreen.SETTINGS -> viewModel.navigateTo(AppScreen.HOME)
                }
            }

            val useDarkChrome = currentScreen == AppScreen.PLAYER || resolveUseDarkTheme(preferences.themeMode)
            LaunchedEffect(useDarkChrome) {
                val style = if (useDarkChrome) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            OmniJtvTheme(
                isTv = isTvDevice,
                isTablet = isTablet,
                accessibilityScale = preferences.accessibilityScale,
                themeMode = preferences.themeMode
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(OmniColors.Background)
                ) {
                    val safeAreaModifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()

                    when (currentScreen) {
                        AppScreen.ONBOARDING -> {
                            Box(modifier = safeAreaModifier) {
                                OnboardingWizardScreen(
                                    initialLanguage = preferences.appLanguage,
                                    initialQuality = preferences.defaultQuality,
                                    initialAudioPriority = preferences.audioPriorityOrder,
                                    onComplete = viewModel::completeOnboarding
                                )
                            }
                        }

                        AppScreen.HOME -> {
                            Box(modifier = safeAreaModifier) {
                                HomeScreen(
                                    homeState = homeState,
                                    preferences = preferences,
                                    activeChannel = activeChannel,
                                    embeddedServerState = embeddedServerState,
                                    onSelectChannel = { viewModel.tuneToChannel(it, openPlayer = true) },
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onSelectCategory = viewModel::selectCategory,
                                    onSearchQueryChange = viewModel::updateSearchQuery,
                                    onSearchFocusChange = viewModel::setTextInputFocused,
                                    onChangeLanguage = viewModel::setAppLanguage,
                                    onToggleUiMode = {
                                        val nextMode = if (preferences.uiMode == UiMode.OMNI) {
                                            UiMode.CLASSIC
                                        } else {
                                            UiMode.OMNI
                                        }
                                        viewModel.setUiMode(nextMode)
                                    },
                                    onOpenDialpad = viewModel::openTouchDialpad,
                                    onResumePlayer = { viewModel.navigateTo(AppScreen.PLAYER) },
                                    onOpenSettings = { viewModel.navigateTo(AppScreen.SETTINGS) },
                                    onMoveChannelDelta = viewModel::moveChannelByDelta,
                                    onMoveChannelToPosition = viewModel::moveChannelToPosition,
                                    onHideChannel = viewModel::hideChannel,
                                    classicListState = classicListState,
                                    omniGridState = omniGridState
                                )
                            }
                        }

                        AppScreen.PLAYER -> {
                            val exoPlayer = viewModel.playerManager.getOrCreatePlayer(preferences)
                            PlayerScreen(
                                exoPlayer = exoPlayer,
                                activeChannelWithEpg = activeChannelWithEpg,
                                allChannels = homeState.displayedChannels.ifEmpty {
                                    homeState.allChannels.map {
                                        com.omnijtv.app.core.model.ChannelWithEpg(it)
                                    }
                                },
                                playbackState = playbackState,
                                preferences = preferences,
                                crossLanguageBadge = crossLanguageBadge,
                                hudVisible = hudVisible,
                                quickChannelDrawerOpen = quickDrawerOpen,
                                onToggleHud = viewModel::togglePlayerHud,
                                onKeepHudAlive = viewModel::showHudTemporarily,
                                onStepChannel = viewModel::stepChannel,
                                onSelectChannel = { viewModel.tuneToChannel(it, openPlayer = true) },
                                onToggleFavorite = viewModel::toggleFavorite,
                                onTogglePlayPause = { viewModel.playerManager.togglePlayPause() },
                                onRetry = { viewModel.playerManager.retryCurrentChannel() },
                                onOpenDialpad = viewModel::openTouchDialpad,
                                onCloseQuickDrawer = { viewModel.setQuickChannelDrawerOpen(false) },
                                onOpenQuickDrawer = { viewModel.setQuickChannelDrawerOpen(true) },
                                onSelectAudioTrack = viewModel::selectAudioTrack,
                                onSelectSubtitleTrack = viewModel::selectSubtitleTrack,
                                onSelectQualityOverride = viewModel::setSessionQualityOverride,
                                onSelectAspectRatio = viewModel::setAspectRatioMode,
                                onBackToHome = viewModel::exitPlayerToHome,
                                previousChannel = previousChannel,
                                onRecallLastChannel = { viewModel.recallLastChannel() },
                                onToggleVoiceEnhancement = viewModel::setVoiceEnhancementEnabled,
                                onToggleVolumeLevelling = viewModel::setVolumeLevellingEnabled
                            )
                        }

                        AppScreen.SETTINGS -> {
                            Box(modifier = safeAreaModifier) {
                                SettingsScreen(
                                    preferences = preferences,
                                    statusMessage = statusMessage,
                                    isSourceBusy = isSourceBusy,
                                    otpSentForNumber = otpSentForNumber,
                                    embeddedServerState = embeddedServerState,
                                    embeddedServerLog = embeddedServerLog,
                                    onStartEmbeddedServer = { EmbeddedJioTvGoService.start(this@MainActivity) },
                                    onStopEmbeddedServer = { EmbeddedJioTvGoService.stop(this@MainActivity) },
                                    onDismissStatus = viewModel::clearStatusMessage,
                                    onSendJioOtp = viewModel::sendJioOtp,
                                    onVerifyJioOtp = viewModel::verifyJioOtpAndSync,
                                    onSyncJioTvGo = viewModel::syncJioTvGoPlaylist,
                                    onSyncCustomM3uUrl = viewModel::syncCustomM3uUrl,
                                    onSetUiMode = viewModel::setUiMode,
                                    onSetAccessibilityScale = viewModel::setAccessibilityScale,
                                    onSetAppLanguage = viewModel::setAppLanguage,
                                    onSetDefaultQuality = viewModel::setDefaultQuality,
                                    onSetAspectRatioMode = viewModel::setAspectRatioMode,
                                    onSetRemoteDpadMode = viewModel::setRemoteDpadMode,
                                    onSetInvertChannelDirection = viewModel::setInvertChannelDirection,
                                    onSetPreferHardwareDecoding = viewModel::setPreferHardwareDecoding,
                                    onSetShowEpg = viewModel::setShowEpg,
                                    onSetFreeToAirOnly = viewModel::setFreeToAirOnly,
                                    onSetGroupLanguagesTogether = viewModel::setGroupLanguagesTogether,
                                    onSetIncludeMultiAudioInFilter = viewModel::setIncludeMultiAudioInFilter,
                                    onSetAutoPlayLastChannel = viewModel::setAutoPlayLastChannel,
                                    onSetLaunchOnBoot = viewModel::setLaunchOnBoot,
                                    onSetThemeMode = viewModel::setThemeMode,
                                    onSetVoiceEnhancementEnabled = viewModel::setVoiceEnhancementEnabled,
                                    onSetVolumeLevellingEnabled = viewModel::setVolumeLevellingEnabled,
                                    audioFxStatus = audioFxStatus,
                                    allChannels = homeState.allChannels,
                                    onRestoreChannel = viewModel::restoreChannel,
                                    onRestoreAllHiddenChannels = viewModel::restoreAllHiddenChannels,
                                    onResetCustomOrder = viewModel::resetCustomChannelOrder,
                                    onSetBufferProfile = viewModel::setBufferProfile,
                                    onSetMaxRetryCount = viewModel::setMaxRetryCount,
                                    onSetAudioPriority = viewModel::setAudioPriority,
                                    onImportM3u = viewModel::importM3uPlaylist,
                                    onResetCatalog = viewModel::resetBundledCatalog,
                                    onBack = { viewModel.navigateTo(AppScreen.HOME) }
                                )
                            }
                        }
                    }

                    // Global TV Remote Top-Right Numeric Dialer OSD
                    TvNumberDialerOsd(
                        state = dialerState,
                        activeLanguageFilter = preferences.appLanguage,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .safeDrawingPadding()
                    )

                    // Phone / Tablet Elderly Touch Dialpad Modal
                    TouchNumberDialpadDialog(
                        state = dialerState,
                        activeLanguageFilter = preferences.appLanguage,
                        onDigit = { digit -> viewModel.onDialerDigit(digit, fromTvRemote = false) },
                        onBackspace = { viewModel.onDialerBackspace(fromTvRemote = false) },
                        onClear = {
                            viewModel.dismissDialer()
                            viewModel.openTouchDialpad()
                        },
                        onConfirm = viewModel::confirmDialer,
                        onSelectChannel = { channel ->
                            viewModel.dismissDialer()
                            viewModel.tuneToChannel(channel, openPlayer = true)
                        },
                        onDismiss = viewModel::dismissDialer
                    )
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (viewModel.handleKeyEvent(event.keyCode, event.action)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!detectTelevisionMode() &&
            viewModel.currentScreen.value == AppScreen.PLAYER &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        ) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    override fun onStop() {
        super.onStop()
        val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode
        if (!isChangingConfigurations && !inPip && viewModel.currentScreen.value == AppScreen.PLAYER) {
            viewModel.playerManager.stopPlayback()
        }
    }

    private fun detectTelevisionMode(): Boolean {
        val uiModeManager = getSystemService(UI_MODE_SERVICE) as? UiModeManager
        val isTvUiMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val hasLeanback = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        return isTvUiMode || hasLeanback
    }
}
