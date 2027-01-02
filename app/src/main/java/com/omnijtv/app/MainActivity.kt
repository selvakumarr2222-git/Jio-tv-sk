package com.omnijtv.app

import android.app.PictureInPictureParams
import android.app.UiModeManager
import android.content.Intent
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.Color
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
import com.omnijtv.app.ui.components.ChannelSearchDialog
import com.omnijtv.app.ui.components.DockTab
import com.omnijtv.app.ui.components.JioLoginDialog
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
        val isLowRamTv = isTvDevice && run {
            val am = getSystemService(ACTIVITY_SERVICE) as? android.app.ActivityManager
            val mem = android.app.ActivityManager.MemoryInfo()
            am?.getMemoryInfo(mem)
            am?.isLowRamDevice == true || (mem.totalMem in 1L..2_200_000_000L)
        }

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
            val infoBannerVisible by viewModel.playerInfoBannerVisible.collectAsStateWithLifecycle()
            val quickDrawerOpen by viewModel.quickChannelDrawerOpen.collectAsStateWithLifecycle()
            val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
            val isSourceBusy by viewModel.isSourceBusy.collectAsStateWithLifecycle()
            val syncedChannelCount by viewModel.syncedChannelCount.collectAsStateWithLifecycle()
            val jioChannelsLoaded by viewModel.jioChannelsLoaded.collectAsStateWithLifecycle()
            val isEpgSyncing by viewModel.isEpgSyncing.collectAsStateWithLifecycle()
            val epgStatusMessage by viewModel.epgStatusMessage.collectAsStateWithLifecycle()
            val isSearchDialogOpen by viewModel.isSearchDialogOpen.collectAsStateWithLifecycle()
            val autoStartVoiceSearch by viewModel.autoStartVoiceSearch.collectAsStateWithLifecycle()
            val isJioLoginDialogOpen by viewModel.isJioLoginDialogOpen.collectAsStateWithLifecycle()
            val otpSentForNumber by viewModel.otpSentForNumber.collectAsStateWithLifecycle()
            val homeFocusRestoreTrigger by viewModel.homeFocusRestoreTrigger.collectAsStateWithLifecycle()
            val pendingHomeFocusChannelId by viewModel.pendingHomeFocusChannelId.collectAsStateWithLifecycle()
            val quickToastMessage by viewModel.quickToastMessage.collectAsStateWithLifecycle()
            val isPlayerModalOpen by viewModel.isPlayerModalOpen.collectAsStateWithLifecycle()
            val embeddedServerState by EmbeddedJioTvGoService.state.collectAsStateWithLifecycle()
            val classicListState = rememberLazyListState()
            val omniGridState = rememberLazyGridState()
            val guideListState = rememberLazyListState()

            val saveBackupLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/json")
            ) { uri ->
                if (uri != null) {
                    runCatching {
                        val jsonText = viewModel.exportSettingsJson()
                        contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(jsonText.toByteArray(Charsets.UTF_8))
                            out.flush()
                        }
                    }.onSuccess {
                        viewModel.notifyStatus("Settings backup saved!")
                    }.onFailure { err ->
                        viewModel.notifyStatus("Could not save settings: ${err.message ?: "storage error"}")
                    }
                }
            }

            val importBackupLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    runCatching {
                        contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    }.onSuccess { raw ->
                        viewModel.importSettingsJson(raw)
                    }.onFailure { err ->
                        viewModel.notifyStatus("Could not read file: ${err.message ?: "storage error"}")
                    }
                }
            }

            BackHandler(
                enabled = !isPlayerModalOpen && (
                    isSearchDialogOpen ||
                        isJioLoginDialogOpen ||
                        dialerState.isTvOsdVisible ||
                        dialerState.isTouchDialpadOpen ||
                        quickDrawerOpen ||
                        currentScreen == AppScreen.PLAYER ||
                        currentScreen == AppScreen.GUIDE ||
                        currentScreen == AppScreen.SETTINGS
                    )
            ) {
                when {
                    isSearchDialogOpen -> viewModel.dismissSearchDialog()
                    isJioLoginDialogOpen -> viewModel.dismissJioLoginDialog()
                    dialerState.isTvOsdVisible || dialerState.isTouchDialpadOpen -> viewModel.dismissDialer()
                    quickDrawerOpen -> viewModel.setQuickChannelDrawerOpen(false)
                    currentScreen == AppScreen.PLAYER && hudVisible && isTvDevice -> viewModel.hidePlayerHud()
                    currentScreen == AppScreen.PLAYER -> viewModel.exitPlayerToHome()
                    currentScreen == AppScreen.GUIDE -> viewModel.navigateTo(AppScreen.HOME)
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
                themeMode = preferences.themeMode,
                isLowRamTv = isLowRamTv
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(OmniColors.Background)
                ) {
                    val safeAreaModifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()

                    val screenKey = if (currentScreen == AppScreen.GUIDE) AppScreen.HOME else currentScreen
                    AnimatedContent(
                        targetState = screenKey,
                        transitionSpec = {
                            when {
                                isLowRamTv -> androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                                isTvDevice -> fadeIn(tween(90)) togetherWith fadeOut(tween(70))
                                targetState == AppScreen.SETTINGS -> {
                                    (slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 5 } +
                                        fadeIn(tween(220))) togetherWith
                                        (slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { -it / 10 } +
                                            fadeOut(tween(180)))
                                }
                                initialState == AppScreen.SETTINGS -> {
                                    (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { -it / 10 } +
                                        fadeIn(tween(200))) togetherWith
                                        (slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 5 } +
                                            fadeOut(tween(180)))
                                }
                                else -> fadeIn(tween(200)) togetherWith fadeOut(tween(160))
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        label = "rootScreenTransition"
                    ) { targetScreen ->
                    when (targetScreen) {
                        AppScreen.SPLASH -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(OmniColors.Background),
                                contentAlignment = Alignment.Center
                            ) {
                                androidx.compose.foundation.layout.Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)
                                ) {
                                    androidx.compose.foundation.Image(
                                        painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_app_logo),
                                        contentDescription = "Omni JTV",
                                        modifier = Modifier.padding(4.dp)
                                    )
                                    Text(
                                        text = "Omni JTV",
                                        color = OmniColors.PrimaryGold,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = com.omnijtv.app.ui.theme.scaledSp(26f)
                                    )
                                    androidx.compose.material3.CircularProgressIndicator(
                                        color = OmniColors.PrimaryGold,
                                        strokeWidth = 3.dp
                                    )
                                }
                            }
                        }

                        AppScreen.ONBOARDING -> {
                            Box(modifier = safeAreaModifier) {
                                OnboardingWizardScreen(
                                    initialLanguage = preferences.appLanguage,
                                    initialQuality = preferences.defaultQuality,
                                    initialAudioPriority = preferences.audioPriorityOrder,
                                    serverUrl = preferences.jiotvGoServerUrl.ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL },
                                    isJioLoggedIn = preferences.isJioLoggedIn,
                                    jioPhoneLast4 = preferences.jioPhoneLast4,
                                    jioChannelsLoaded = jioChannelsLoaded,
                                    syncedChannelCount = syncedChannelCount,
                                    embeddedServerState = embeddedServerState,
                                    isSourceBusy = isSourceBusy,
                                    otpSentForNumber = otpSentForNumber,
                                    statusMessage = statusMessage,
                                    onStartEmbeddedServer = { EmbeddedJioTvGoService.start(this@MainActivity) },
                                    onSendJioOtp = viewModel::sendJioOtp,
                                    onVerifyJioOtp = viewModel::verifyJioOtpAndSync,
                                    onSyncJioTvGo = viewModel::syncJioTvGoPlaylist,
                                    onInputFocusChange = viewModel::setTextInputFocused,
                                    onRegisterTvKeyConsumer = viewModel::setTvKeyConsumer,
                                    onComplete = viewModel::completeOnboarding
                                )
                            }
                        }

                        AppScreen.HOME, AppScreen.GUIDE -> {
                            val activeTab = when {
                                isSearchDialogOpen -> DockTab.SEARCH
                                currentScreen == AppScreen.GUIDE -> DockTab.GUIDE
                                else -> DockTab.LIVE_TV
                            }
                            Box(modifier = safeAreaModifier) {
                                HomeScreen(
                                    homeState = homeState,
                                    activeTab = activeTab,
                                    preferences = preferences,
                                    activeChannel = activeChannel,
                                    embeddedServerState = embeddedServerState,
                                    isEpgSyncing = isEpgSyncing,
                                    epgStatusMessage = epgStatusMessage,
                                    focusRestoreTrigger = homeFocusRestoreTrigger,
                                    focusTargetOverrideId = pendingHomeFocusChannelId,
                                    onFocusRestoreConsumed = viewModel::consumePendingHomeFocus,
                                    onSelectLiveTv = { viewModel.navigateTo(AppScreen.HOME) },
                                    onSelectGuide = { viewModel.navigateTo(AppScreen.GUIDE) },
                                    onOpenSearch = { viewModel.openSearchDialog(startVoice = false) },
                                    onOpenSettings = { viewModel.navigateTo(AppScreen.SETTINGS) },
                                    onOpenJioLogin = viewModel::openJioLoginDialog,
                                    onSelectChannel = { viewModel.tuneToChannel(it, openPlayer = true) },
                                    onToggleFavorite = { viewModel.toggleFavorite(it, showToast = false) },
                                    onToggleMyList = viewModel::toggleMyList,
                                    onFocusedChannel = viewModel::setFocusedChannel,
                                    onSelectCategory = viewModel::selectCategory,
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
                                    onRefreshEpg = { viewModel.syncAllEpg(silent = false) },
                                    onRequestChannelEpg = viewModel::requestChannelEpg,
                                    onMoveChannelDelta = viewModel::moveChannelByDelta,
                                    onMoveChannelToPosition = viewModel::moveChannelToPosition,
                                    onSetChannelNumber = viewModel::setCustomChannelNumber,
                                    onSwapChannelNumbers = viewModel::swapChannelNumbers,
                                    onResetChannelNumber = viewModel::resetChannelNumber,
                                    onInputFocusChange = viewModel::setTextInputFocused,
                                    onHideChannel = viewModel::hideChannel,
                                    onSelectChannelSource = { viewModel.switchChannelSource(it, openPlayer = true) },
                                    classicListState = classicListState,
                                    omniGridState = omniGridState,
                                    guideListState = guideListState
                                )
                            }
                        }

                        AppScreen.PLAYER -> {
                            val activePlayer by viewModel.playerManager.activePlayerFlow.collectAsStateWithLifecycle()
                            val exoPlayer = activePlayer ?: viewModel.playerManager.getOrCreatePlayer(preferences)
                            PlayerScreen(
                                exoPlayer = exoPlayer,
                                activeChannelWithEpg = activeChannelWithEpg,
                                allChannels = homeState.displayedChannels.ifEmpty {
                                    homeState.allChannels.map {
                                        com.omnijtv.app.core.model.ChannelWithEpg(it)
                                    }
                                },
                                masterChannels = homeState.allChannels,
                                playbackState = playbackState,
                                preferences = preferences,
                                crossLanguageBadge = crossLanguageBadge,
                                hudVisible = hudVisible,
                                infoBannerVisible = infoBannerVisible,
                                quickChannelDrawerOpen = quickDrawerOpen,
                                onToggleHud = viewModel::togglePlayerHud,
                                onKeepHudAlive = viewModel::showHudTemporarily,
                                onStepChannel = viewModel::stepChannel,
                                onSelectChannel = { viewModel.tuneToChannel(it, openPlayer = true) },
                                onSelectChannelSource = { viewModel.switchChannelSource(it, openPlayer = true) },
                                onToggleFavorite = { viewModel.toggleFavorite(it, showToast = true) },
                                onTogglePlayPause = { viewModel.playerManager.togglePlayPause() },
                                onRetry = { viewModel.playerManager.retryCurrentChannel() },
                                onOpenDialpad = viewModel::openTouchDialpad,
                                onCloseQuickDrawer = { viewModel.setQuickChannelDrawerOpen(false) },
                                onOpenQuickDrawer = { viewModel.setQuickChannelDrawerOpen(true) },
                                onSelectAudioTrack = viewModel::selectAudioTrack,
                                onSelectSubtitleTrack = viewModel::selectSubtitleTrack,
                                onSelectQualityOverride = viewModel::setSessionQualityOverride,
                                onSelectAspectRatio = viewModel::setAspectRatioMode,
                                onSelectChannelAspectRatio = viewModel::setChannelAspectRatio,
                                onToggleCompatibilityVideoView = viewModel::setUseCompatibilityVideoView,
                                onDisableDeadIptvChannel = viewModel::disableDeadIptvChannel,
                                onSeekBy = { deltaMs -> viewModel.playerManager.seekBy(deltaMs) },
                                onBackToHome = viewModel::exitPlayerToHome,
                                previousChannel = previousChannel,
                                onRecallLastChannel = { viewModel.recallLastChannel() },
                                onToggleVoiceEnhancement = viewModel::setVoiceEnhancementEnabled,
                                onToggleVolumeLevelling = viewModel::setVolumeLevellingEnabled,
                                onToggleMyList = viewModel::toggleMyList,
                                onHideChannel = viewModel::hideChannel,
                                onSetChannelNumber = viewModel::setCustomChannelNumber,
                                onSwapChannelNumbers = viewModel::swapChannelNumbers,
                                onResetChannelNumber = viewModel::resetChannelNumber,
                                onModalOpenChange = viewModel::setPlayerModalOpen,
                                onInputFocusChange = viewModel::setTextInputFocused,
                                onPlayerViewAttached = { viewModel.playerManager.onPlayerViewAttached() },
                                onPlayerViewDetached = { viewModel.playerManager.onPlayerViewDetached() }
                            )
                        }

                        AppScreen.SETTINGS -> {
                            val isCheckingIptvHealth by viewModel.isCheckingIptvHealth.collectAsStateWithLifecycle()
                            val iptvHealthStatus by viewModel.iptvHealthStatus.collectAsStateWithLifecycle()
                            Box(modifier = safeAreaModifier) {
                                SettingsScreen(
                                    preferences = preferences,
                                    statusMessage = statusMessage,
                                    isSourceBusy = isSourceBusy,
                                    isEpgSyncing = isEpgSyncing,
                                    isCheckingIptvHealth = isCheckingIptvHealth,
                                    iptvHealthStatus = iptvHealthStatus,
                                    embeddedServerState = embeddedServerState,
                                    onStartEmbeddedServer = { EmbeddedJioTvGoService.start(this@MainActivity) },
                                    onStopEmbeddedServer = { EmbeddedJioTvGoService.stop(this@MainActivity) },
                                    onDismissStatus = viewModel::clearStatusMessage,
                                    onOpenJioLoginDialog = viewModel::openJioLoginDialog,
                                    onSyncJioTvGo = viewModel::syncJioTvGoPlaylist,
                                    onSyncEpg = { viewModel.syncAllEpg(silent = false) },
                                    onSyncCustomM3uUrl = viewModel::syncCustomM3uUrl,
                                    onSetUiMode = viewModel::setUiMode,
                                    onSetAccessibilityScale = viewModel::setAccessibilityScale,
                                    onSetAppLanguage = viewModel::setAppLanguage,
                                    onSetDefaultQuality = viewModel::setDefaultQuality,
                                    onSetAspectRatioMode = viewModel::setAspectRatioMode,
                                    onSetUseCompatibilityVideoView = viewModel::setUseCompatibilityVideoView,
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
                                    onHideChannel = viewModel::hideChannel,
                                    onRestoreChannel = viewModel::restoreChannel,
                                    onRestoreAllHiddenChannels = viewModel::restoreAllHiddenChannels,
                                    onResetCustomOrder = viewModel::resetCustomChannelOrder,
                                    onResetAllCustomNumbers = viewModel::resetAllCustomChannelNumbers,
                                    onExportSettingsJson = viewModel::exportSettingsJson,
                                    onSaveSettingsBackup = {
                                        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                                            addCategory(Intent.CATEGORY_OPENABLE)
                                            type = "application/json"
                                            putExtra(Intent.EXTRA_TITLE, "omni_jtv_settings.json")
                                        }
                                        if (intent.resolveActivity(packageManager) != null) {
                                            runCatching { saveBackupLauncher.launch("omni_jtv_settings.json") }
                                                .onFailure { viewModel.notifyStatus("Use Phone Browser (Wi-Fi) or Share on TV.") }
                                        } else {
                                            val saved = runCatching {
                                                val file = java.io.File(getExternalFilesDir(null) ?: filesDir, "omni_jtv_settings.json")
                                                file.writeText(viewModel.exportSettingsJson(), Charsets.UTF_8)
                                                file.absolutePath
                                            }.getOrNull()
                                            viewModel.notifyStatus(
                                                if (saved != null) "No file picker on TV — saved to app folder:\n$saved"
                                                else "No file picker on TV. Use Phone Browser (Wi-Fi) or Share instead."
                                            )
                                        }
                                    },
                                    onShareSettingsBackup = {
                                        val jsonText = viewModel.exportSettingsJson()
                                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, "Omni JTV Settings Backup")
                                            putExtra(Intent.EXTRA_TEXT, jsonText)
                                        }
                                        runCatching {
                                            startActivity(Intent.createChooser(sendIntent, "Share Omni JTV Settings"))
                                        }.onFailure {
                                            viewModel.notifyStatus("No share app available. Use Phone Browser (Wi-Fi) instead.")
                                        }
                                    },
                                    onImportSettingsBackupFile = {
                                        val probe = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                            addCategory(Intent.CATEGORY_OPENABLE)
                                            type = "application/json"
                                        }
                                        if (probe.resolveActivity(packageManager) != null) {
                                            runCatching { importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                                                .onFailure { viewModel.notifyStatus("No file picker on TV. Use Phone Browser (Wi-Fi) or Paste JSON.") }
                                        } else {
                                            val fallbackFile = java.io.File(getExternalFilesDir(null) ?: filesDir, "omni_jtv_settings.json")
                                            if (fallbackFile.exists()) {
                                                viewModel.importSettingsJson(fallbackFile.readText(Charsets.UTF_8))
                                            } else {
                                                viewModel.notifyStatus("No file picker app on this TV. Tap 'Phone Browser (Wi-Fi)' above to upload your JSON from your phone!")
                                            }
                                        }
                                    },
                                    onImportSettingsBackupJson = viewModel::importSettingsJson,
                                    onImportSettingsJsonSync = viewModel::importSettingsJsonBlocking,
                                    onSetBufferProfile = viewModel::setBufferProfile,
                                    onSetMaxRetryCount = viewModel::setMaxRetryCount,
                                    onSetAudioPriority = viewModel::setAudioPriority,
                                    onImportM3u = viewModel::importM3uPlaylist,
                                    onResetCatalog = viewModel::resetBundledCatalog,
                                    onSetIncludeIptvOrgTamil = viewModel::setIncludeIptvOrgTamil,
                                    onSyncIptvOrgTamil = viewModel::syncIptvOrgTamilLive,
                                    onAddAdditionalM3uUrl = { url, name, lang ->
                                        viewModel.addAdditionalM3uUrl(url, name, lang)
                                    },
                                    onSyncAdditionalM3uUrl = viewModel::syncAdditionalM3uUrl,
                                    onRemoveAdditionalM3uUrl = viewModel::removeAdditionalM3uUrl,
                                    onCheckIptvHealth = viewModel::checkAllIptvHealth,
                                    onRecheckDisabledIptv = viewModel::recheckDisabledIptvChannels,
                                    onEnableDeadIptvChannel = viewModel::enableDeadIptvChannel,
                                    onSetFastChannelSwitchingEnabled = viewModel::setFastChannelSwitchingEnabled,
                                    onSetPreferHlsForJioTv = viewModel::setPreferHlsForJioTv,
                                    onSetCaptureLogsEnabled = viewModel::setCaptureLogsEnabled,
                                    onClearLogs = viewModel::clearDiagnosticsLogs,
                                    onBuildLogsReport = { viewModel.buildDiagnosticsReport(this@MainActivity) },
                                    onShareLogs = {
                                        val report = viewModel.buildDiagnosticsReport(this@MainActivity)
                                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, "Omni JTV Diagnostics Logs")
                                            putExtra(Intent.EXTRA_TEXT, report)
                                        }
                                        runCatching {
                                            startActivity(Intent.createChooser(sendIntent, "Share Omni JTV Logs"))
                                        }.onFailure {
                                            viewModel.notifyStatus("No share app on this TV. Tap 'Download via Wi-Fi' instead!")
                                        }
                                    },
                                    onBack = { viewModel.navigateTo(AppScreen.HOME) }
                                )
                            }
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
                        onClear = viewModel::clearDialerDigits,
                        onConfirm = viewModel::confirmDialer,
                        onSelectChannel = { channel ->
                            viewModel.dismissDialer()
                            viewModel.tuneToChannel(channel, openPlayer = true)
                        },
                        onDismiss = viewModel::dismissDialer
                    )

                    if (isSearchDialogOpen) {
                        ChannelSearchDialog(
                            allChannels = homeState.allChannels,
                            activeLanguageFilter = preferences.appLanguage,
                            myListChannelIds = preferences.customCategoryChannelIds,
                            autoStartVoice = autoStartVoiceSearch,
                            onConsumeAutoStartVoice = viewModel::consumeAutoStartVoiceSearch,
                            onToggleMyList = viewModel::toggleMyList,
                            onInputFocusChange = viewModel::setTextInputFocused,
                            onSelectChannel = { channel -> viewModel.tuneToChannel(channel, openPlayer = true) },
                            onDismiss = viewModel::dismissSearchDialog
                        )
                    }

                    // Transient quick-action pill (e.g., Green Favorite / My List confirmation)
                    AnimatedVisibility(
                        visible = quickToastMessage != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .safeDrawingPadding()
                            .padding(top = 18.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.Black.copy(alpha = 0.88f),
                            border = BorderStroke(1.5.dp, OmniColors.PrimaryGold),
                            shadowElevation = 10.dp
                        ) {
                            Text(
                                text = quickToastMessage.orEmpty(),
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                            )
                        }
                    }

                    if (isJioLoginDialogOpen) {
                        JioLoginDialog(
                            serverUrl = preferences.jiotvGoServerUrl.ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL },
                            embeddedServerState = embeddedServerState,
                            isSourceBusy = isSourceBusy,
                            otpSentForNumber = otpSentForNumber,
                            statusMessage = statusMessage,
                            onStartEmbeddedServer = { EmbeddedJioTvGoService.start(this@MainActivity) },
                            onSendJioOtp = viewModel::sendJioOtp,
                            onVerifyJioOtp = viewModel::verifyJioOtpAndSync,
                            onSyncJioTvGo = viewModel::syncJioTvGoPlaylist,
                            onInputFocusChange = viewModel::setTextInputFocused,
                            onRegisterTvKeyConsumer = viewModel::setTvKeyConsumer,
                            onDismiss = viewModel::dismissJioLoginDialog
                        )
                    }
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (viewModel.handleKeyEvent(event.keyCode, event.action, event.repeatCount)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!detectTelevisionMode() &&
            !isFinishing &&
            viewModel.currentScreen.value == AppScreen.PLAYER &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            runCatching { enterPictureInPictureMode(params) }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.resumeActiveChannelIfStopped()
    }

    override fun onStop() {
        super.onStop()
        val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode
        if (!isChangingConfigurations && !inPip && viewModel.currentScreen.value == AppScreen.PLAYER) {
            viewModel.playerManager.stopPlayback(fromLifecycle = true)
        }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW || level >= TRIM_MEMORY_BACKGROUND) {
            viewModel.playerManager.trimMemory()
        }
    }

    private fun detectTelevisionMode(): Boolean {
        val uiModeManager = getSystemService(UI_MODE_SERVICE) as? UiModeManager
        val isTvUiMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val hasLeanback = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        return isTvUiMode || hasLeanback
    }
}
