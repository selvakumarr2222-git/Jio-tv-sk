package com.omnijtv.app.ui.viewmodel

import android.view.KeyEvent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.omnijtv.app.core.model.AccessibilityScale
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.AppThemeMode
import com.omnijtv.app.core.model.AspectRatioMode
import com.omnijtv.app.core.model.BufferProfile
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelCategory
import com.omnijtv.app.core.model.ChannelSourceType
import com.omnijtv.app.core.model.ChannelWithEpg
import com.omnijtv.app.core.model.EpgProgram
import com.omnijtv.app.core.model.RemoteDpadMode
import com.omnijtv.app.core.model.UiMode
import com.omnijtv.app.core.model.UserPreferences
import com.omnijtv.app.core.model.VideoQuality
import com.omnijtv.app.data.local.PreferencesRepository
import com.omnijtv.app.data.local.SettingsBackupManager
import com.omnijtv.app.data.remote.ApiResult
import com.omnijtv.app.data.remote.EpgSyncManager
import com.omnijtv.app.data.remote.JioTvGoClient
import com.omnijtv.app.data.repository.ChannelRepository
import com.omnijtv.app.server.EmbeddedJioTvGoService
import com.omnijtv.app.server.EmbeddedServerState
import com.omnijtv.app.player.AudioTrackOption
import com.omnijtv.app.player.OmniPlayerManager
import com.omnijtv.app.player.PlaybackUiState
import com.omnijtv.app.player.RemoteAction
import com.omnijtv.app.player.RemoteKeyInterceptor
import com.omnijtv.app.player.SubtitleTrackOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

enum class AppScreen {
    SPLASH,
    ONBOARDING,
    HOME,
    GUIDE,
    PLAYER,
    SETTINGS
}

data class DialerUiState(
    val digits: String = "",
    val matchedChannel: Channel? = null,
    val prefixMatches: List<Channel> = emptyList(),
    val isTvOsdVisible: Boolean = false,
    val isTouchDialpadOpen: Boolean = false,
    val notFoundMessage: String? = null
)

data class HomeUiState(
    val allChannels: List<Channel> = emptyList(),
    val displayedChannels: List<ChannelWithEpg> = emptyList(),
    val categoryCounts: Map<ChannelCategory, Int> = emptyMap(),
    val selectedCategory: ChannelCategory = ChannelCategory.ALL,
    val searchQuery: String = "",
    val isInitialized: Boolean = false
)

class MainViewModel(
    private val channelRepository: ChannelRepository,
    private val preferencesRepository: PreferencesRepository,
    val playerManager: OmniPlayerManager
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = preferencesRepository.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = UserPreferences()
        )

    private val rawChannelsFlow: StateFlow<List<Channel>> = channelRepository.observeAllChannels()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

    private data class HomeFilterConfig(
        val appLanguage: AppLanguage,
        val freeToAirOnly: Boolean,
        val groupLanguagesTogether: Boolean,
        val includeMultiAudioInFilter: Boolean,
        val hiddenChannelIds: Set<String>,
        val customChannelOrder: List<String>,
        val customCategoryChannelIds: Set<String>,
        val preferredChannelSources: Map<String, String>
    )

    /**
     * Master channel pool with persistent user custom channel number overrides applied.
     * Only recalculates when raw channels or custom number overrides change (never on zap!).
     */
    private val allChannelsFlow: StateFlow<List<Channel>> = combine(
        rawChannelsFlow,
        preferences.map { it.customChannelNumbers }.distinctUntilChanged()
    ) { channels, overrides ->
        if (overrides.isEmpty()) {
            channels
        } else {
            channels
                .map { ch -> overrides[ch.id]?.let { ch.copy(channelNumber = it) } ?: ch }
                .sortedBy { it.channelNumber }
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

    /**
     * O(1) master lookup across ALL languages so channel dialing works regardless of UI filter.
     */
    val channelByNumber: StateFlow<Map<Int, Channel>> = allChannelsFlow
        .map { channels -> ChannelIndexEngine.buildNumberLookupMap(channels) }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyMap()
        )

    private val selectedCategory = MutableStateFlow(ChannelCategory.ALL)
    private val searchQuery = MutableStateFlow("")
    private val isInitialized = MutableStateFlow(false)

    private val filterConfigFlow = preferences.map { prefs ->
        HomeFilterConfig(
            appLanguage = prefs.appLanguage,
            freeToAirOnly = prefs.freeToAirOnly,
            groupLanguagesTogether = prefs.groupLanguagesTogether,
            includeMultiAudioInFilter = prefs.includeMultiAudioInFilter,
            hiddenChannelIds = prefs.hiddenChannelIds + prefs.deadIptvChannelIds,
            customChannelOrder = prefs.customChannelOrder,
            customCategoryChannelIds = prefs.customCategoryChannelIds,
            preferredChannelSources = prefs.preferredChannelSources
        )
    }.distinctUntilChanged()

    private val categoryCountsFlow: StateFlow<Map<ChannelCategory, Int>> = combine(
        allChannelsFlow,
        filterConfigFlow
    ) { allChannels, filterCfg ->
        ChannelIndexEngine.computeCategoryCounts(
            allChannels = allChannels,
            languageFilter = filterCfg.appLanguage,
            freeToAirOnly = filterCfg.freeToAirOnly,
            groupLanguagesTogether = filterCfg.groupLanguagesTogether,
            includeMultiAudio = filterCfg.includeMultiAudioInFilter,
            hiddenChannelIds = filterCfg.hiddenChannelIds,
            customCategoryChannelIds = filterCfg.customCategoryChannelIds
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyMap()
        )

    val homeUiState: StateFlow<HomeUiState> = combine(
        allChannelsFlow,
        channelRepository.observeAllEpg(),
        filterConfigFlow,
        categoryCountsFlow,
        combine(selectedCategory, searchQuery) { c, q -> c to q }
    ) { allChannels, epgMap, filterCfg, counts, (category, query) ->
        val displayed = ChannelIndexEngine.filterChannels(
            allChannels = allChannels,
            epgByChannel = epgMap,
            languageFilter = filterCfg.appLanguage,
            categoryFilter = category,
            freeToAirOnly = filterCfg.freeToAirOnly,
            searchQuery = query,
            groupLanguagesTogether = filterCfg.groupLanguagesTogether,
            includeMultiAudio = filterCfg.includeMultiAudioInFilter,
            hiddenChannelIds = filterCfg.hiddenChannelIds,
            customChannelOrder = filterCfg.customChannelOrder,
            customCategoryChannelIds = filterCfg.customCategoryChannelIds,
            preferredChannelSources = filterCfg.preferredChannelSources
        )
        HomeUiState(
            allChannels = allChannels,
            displayedChannels = displayed,
            categoryCounts = counts,
            selectedCategory = category,
            searchQuery = query,
            isInitialized = isInitialized.value
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = HomeUiState()
        )

    val playbackState: StateFlow<PlaybackUiState> = playerManager.playbackState

    private val _currentScreen = MutableStateFlow(AppScreen.SPLASH)
    val currentScreen: StateFlow<AppScreen> = _currentScreen.asStateFlow()

    private val _activeChannel = MutableStateFlow<Channel?>(null)
    val activeChannel: StateFlow<Channel?> = _activeChannel.asStateFlow()

    private val _previousChannel = MutableStateFlow<Channel?>(null)
    val previousChannel: StateFlow<Channel?> = _previousChannel.asStateFlow()

    private val _activeChannelWithEpg = MutableStateFlow<ChannelWithEpg?>(null)
    val activeChannelWithEpg: StateFlow<ChannelWithEpg?> = _activeChannelWithEpg.asStateFlow()

    private val _crossLanguageBadge = MutableStateFlow<AppLanguage?>(null)
    val crossLanguageBadge: StateFlow<AppLanguage?> = _crossLanguageBadge.asStateFlow()

    private val _dialerState = MutableStateFlow(DialerUiState())
    val dialerState: StateFlow<DialerUiState> = _dialerState.asStateFlow()

    private val _playerHudVisible = MutableStateFlow(false)
    val playerHudVisible: StateFlow<Boolean> = _playerHudVisible.asStateFlow()

    // Lightweight zapping info banner shown when changing channels (NEVER blocks D-pad channel switching!)
    private val _playerInfoBannerVisible = MutableStateFlow(false)
    val playerInfoBannerVisible: StateFlow<Boolean> = _playerInfoBannerVisible.asStateFlow()

    // Optional direct key consumer for TV-mode built-in keypads (e.g. Jio mobile # / OTP login)
    private var tvKeyConsumer: ((Int) -> Boolean)? = null

    private val _quickChannelDrawerOpen = MutableStateFlow(false)
    val quickChannelDrawerOpen: StateFlow<Boolean> = _quickChannelDrawerOpen.asStateFlow()

    // Tracks whether a player settings drawer/modal is open so HUD auto-hide & D-pad stay paused
    private val _isPlayerModalOpen = MutableStateFlow(false)
    val isPlayerModalOpen: StateFlow<Boolean> = _isPlayerModalOpen.asStateFlow()

    // Tracks whichever channel card currently has TV D-pad focus (for Green favorite hotkey)
    private val _focusedChannel = MutableStateFlow<Channel?>(null)

    // Incremented whenever Home should restore TV focus onto the active/last-played or post-delete channel card
    private val _homeFocusRestoreTrigger = MutableStateFlow(0)
    val homeFocusRestoreTrigger: StateFlow<Int> = _homeFocusRestoreTrigger.asStateFlow()

    // Optional one-shot focus target override (e.g. previous channel right after deleting a channel on Home)
    private val _pendingHomeFocusChannelId = MutableStateFlow<String?>(null)
    val pendingHomeFocusChannelId: StateFlow<String?> = _pendingHomeFocusChannelId.asStateFlow()

    // Triggered when the remote mic button opens Search and asks to immediately launch speech UI
    private val _autoStartVoiceSearch = MutableStateFlow(false)
    val autoStartVoiceSearch: StateFlow<Boolean> = _autoStartVoiceSearch.asStateFlow()

    // Short feedback pill for quick actions (e.g. Green button Favorite toggle)
    private val _quickToastMessage = MutableStateFlow<String?>(null)
    val quickToastMessage: StateFlow<String?> = _quickToastMessage.asStateFlow()
    private var quickToastJob: Job? = null

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isSourceBusy = MutableStateFlow(false)
    val isSourceBusy: StateFlow<Boolean> = _isSourceBusy.asStateFlow()

    private val _syncedChannelCount = MutableStateFlow(0)
    val syncedChannelCount: StateFlow<Int> = _syncedChannelCount.asStateFlow()

    private val _jioChannelsLoaded = MutableStateFlow(false)
    val jioChannelsLoaded: StateFlow<Boolean> = _jioChannelsLoaded.asStateFlow()

    private val _isEpgSyncing = MutableStateFlow(false)
    val isEpgSyncing: StateFlow<Boolean> = _isEpgSyncing.asStateFlow()

    private val _epgStatusMessage = MutableStateFlow<String?>(null)
    val epgStatusMessage: StateFlow<String?> = _epgStatusMessage.asStateFlow()

    private val _isSearchDialogOpen = MutableStateFlow(false)
    val isSearchDialogOpen: StateFlow<Boolean> = _isSearchDialogOpen.asStateFlow()

    private val _isJioLoginDialogOpen = MutableStateFlow(false)
    val isJioLoginDialogOpen: StateFlow<Boolean> = _isJioLoginDialogOpen.asStateFlow()

    private val _otpSentForNumber = MutableStateFlow<String?>(null)
    val otpSentForNumber: StateFlow<String?> = _otpSentForNumber.asStateFlow()

    private val _isTextInputFocused = MutableStateFlow(false)

    // Dedupes per-channel EPG fetches for 20 minutes and caps concurrency so scrolling stays snappy
    private val channelEpgFetchTimestamps = mutableMapOf<String, Long>()
    private val inFlightChannelEpg = mutableSetOf<String>()
    private val epgFetchSemaphore = Semaphore(4)
    private val pendingEpgMutex = Mutex()
    private val pendingEpgPrograms = mutableListOf<EpgProgram>()
    private var pendingEpgFlushJob: Job? = null
    private var lastAutoRecoveryAttemptMs = 0L
    private var lastSilentEpgSyncMs = 0L

    private var dialerTimeoutJob: Job? = null
    private var hudAutoHideJob: Job? = null
    private var infoBannerAutoHideJob: Job? = null
    private var didAttemptStartupAutoPlay = false
    private var didAttemptStartupEpgSync = false
    private val consumedKeyCodes = mutableSetOf<Int>()

    init {
        viewModelScope.launch {
            channelRepository.ensureInitialized()
            val initialPrefs = preferencesRepository.preferencesFlow.first()
            if (initialPrefs.includeIptvOrgTamil && !channelRepository.hasIptvOrgChannels()) {
                channelRepository.syncIptvOrgTamil()
            } else if (!initialPrefs.includeIptvOrgTamil && channelRepository.hasIptvOrgChannels()) {
                channelRepository.removeIptvOrgTamil()
            }
            isInitialized.value = true
        }

        // Sync onboarding gate & startup auto-play once REAL DataStore preferences and channels are ready
        // (avoids ever flashing HOME before ONBOARDING on cold start!)
        viewModelScope.launch {
            combine(preferencesRepository.preferencesFlow, channelByNumber, isInitialized) { prefs, map, ready ->
                Triple(prefs, map, ready)
            }.collect { (prefs, map, ready) ->
                if (!ready) return@collect

                playerManager.updatePreferences(prefs)

                if (!prefs.onboardingCompleted) {
                    _currentScreen.value = AppScreen.ONBOARDING
                } else if (!didAttemptStartupAutoPlay) {
                    didAttemptStartupAutoPlay = true
                    if (_currentScreen.value == AppScreen.SPLASH || _currentScreen.value == AppScreen.ONBOARDING) {
                        _currentScreen.value = AppScreen.HOME
                    }
                    val lastNum = prefs.lastWatchedChannelNumber
                    val prevNum = prefs.previousWatchedChannelNumber
                    if (prevNum != null) {
                        _previousChannel.value = map[prevNum]
                    }
                    val lastChannel = lastNum?.let { map[it] }
                    if (lastChannel != null && _activeChannel.value == null) {
                        // Seed activeChannel so Home highlights the last watched channel immediately on launch
                        _activeChannel.value = lastChannel
                        _homeFocusRestoreTrigger.update { it + 1 }
                    }
                    if (prefs.autoPlayLastChannel && lastChannel != null) {
                        tuneToChannel(lastChannel, openPlayer = true, deferUntilViewAttached = true)
                    }
                    if (!didAttemptStartupEpgSync && prefs.channelSourceType == ChannelSourceType.JIOTV_GO) {
                        didAttemptStartupEpgSync = true
                        syncAllEpg(silent = true)
                    }
                }
            }
        }

        // Auto-recover channel list whenever the built-in server becomes Running and user is already
        // logged in but Room still only holds the small bundled demo catalog.
        // Uses in-memory count + distinctUntilChanged + cooldown to avoid SQLite churn on every zap.
        viewModelScope.launch {
            combine(
                EmbeddedJioTvGoService.state.map { it is EmbeddedServerState.Running }.distinctUntilChanged(),
                preferences.map { Triple(it.isJioLoggedIn, it.channelSourceType, it.jiotvGoServerUrl) }.distinctUntilChanged(),
                allChannelsFlow.map { list ->
                    list.count { !it.id.startsWith("iptvorg_") && !it.id.startsWith("extra_") }
                }.distinctUntilChanged()
            ) { serverRunning, prefInfo, primaryCount ->
                Triple(serverRunning, prefInfo, primaryCount)
            }.collect { (serverRunning, prefInfo, primaryCount) ->
                val (isJioLoggedIn, sourceType, serverUrl) = prefInfo
                if (sourceType == ChannelSourceType.JIOTV_GO && primaryCount > 30) {
                    _syncedChannelCount.value = primaryCount
                    _jioChannelsLoaded.value = true
                }
                val now = System.currentTimeMillis()
                if (serverRunning &&
                    isJioLoggedIn &&
                    primaryCount <= 30 &&
                    !_isSourceBusy.value &&
                    (now - lastAutoRecoveryAttemptMs) >= 90_000L
                ) {
                    lastAutoRecoveryAttemptMs = now
                    syncJioTvGoPlaylist(
                        serverUrl.ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL }
                    )
                }
            }
        }

        // Keep diagnostics logger & fast-switch preloader flags aligned with user preferences
        viewModelScope.launch {
            preferences.collect { prefs ->
                com.omnijtv.app.core.util.OmniDiagnosticsLogger.enabled = prefs.captureLogsEnabled
                playerManager.preloader.enabled = prefs.fastChannelSwitchingEnabled
            }
        }

        // Keep activeChannelWithEpg synchronized when EPG, favorite state, or alternate sources change
        viewModelScope.launch {
            combine(_activeChannel, channelRepository.observeAllEpg(), allChannelsFlow) { ch, epgMap, all ->
                val latestChannel = ch?.let { c -> all.firstOrNull { it.id == c.id } ?: c }
                latestChannel?.let { channel ->
                    val hidden = preferences.value.hiddenChannelIds + preferences.value.deadIptvChannelIds
                    val groupKey = ChannelIndexEngine.normalizeGroupKey(channel)
                    val sources = all
                        .filter { (it.id !in hidden || it.id == channel.id) && ChannelIndexEngine.normalizeGroupKey(it) == groupKey }
                        .distinctBy { it.streamUrl.substringBefore('|').trim() }
                        .ifEmpty { listOf(channel) }
                    val now = System.currentTimeMillis()
                    val programs = epgMap[channel.id].orEmpty()
                        .ifEmpty { sources.firstNotNullOfOrNull { v -> epgMap[v.id]?.takeIf { it.isNotEmpty() } }.orEmpty() }
                        .sortedBy { it.startTimeMs }
                    ChannelWithEpg(
                        channel = channel,
                        currentProgram = programs.firstOrNull { it.isAiringAt(now) },
                        nextProgram = programs.firstOrNull { it.startTimeMs > now },
                        dayPrograms = programs,
                        alternateSources = sources
                    )
                }
            }
                .flowOn(Dispatchers.Default)
                .collect { updated ->
                    _activeChannelWithEpg.value = updated
                }
        }
    }

    fun completeOnboarding(
        language: AppLanguage,
        quality: VideoQuality,
        audioPriority: List<String>
    ) {
        viewModelScope.launch {
            preferencesRepository.completeOnboarding(language, quality, audioPriority)
            _currentScreen.value = AppScreen.HOME
            selectedCategory.value = ChannelCategory.ALL
            searchQuery.value = ""
            val prefs = preferences.value
            // Safety net: if user signed in on Step 1 but primary channels haven't loaded yet, fetch them now!
            if (prefs.isJioLoggedIn && channelRepository.countPrimaryChannels() <= 30 && !_isSourceBusy.value) {
                syncJioTvGoPlaylist(
                    prefs.jiotvGoServerUrl.ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL }
                )
            }
        }
    }

    fun navigateTo(screen: AppScreen) {
        val previousScreen = _currentScreen.value
        _currentScreen.value = screen
        if (screen == AppScreen.HOME || screen == AppScreen.GUIDE) {
            _quickChannelDrawerOpen.value = false
        }
        if (screen == AppScreen.HOME && (previousScreen == AppScreen.SETTINGS || previousScreen == AppScreen.PLAYER)) {
            _homeFocusRestoreTrigger.update { it + 1 }
        }
        if (screen == AppScreen.GUIDE && preferences.value.channelSourceType == ChannelSourceType.JIOTV_GO) {
            if (homeUiState.value.displayedChannels.none { it.currentProgram != null }) {
                syncAllEpg(silent = true)
            }
        }
    }

    fun openSearchDialog(startVoice: Boolean = false) {
        _autoStartVoiceSearch.value = startVoice
        _isSearchDialogOpen.value = true
    }

    fun consumeAutoStartVoiceSearch() {
        _autoStartVoiceSearch.value = false
    }

    fun dismissSearchDialog() {
        _autoStartVoiceSearch.value = false
        _isSearchDialogOpen.value = false
        _isTextInputFocused.value = false
    }

    fun openJioLoginDialog() {
        _isJioLoginDialogOpen.value = true
    }

    fun dismissJioLoginDialog() {
        _isJioLoginDialogOpen.value = false
        _isTextInputFocused.value = false
    }

    fun syncAllEpg(silent: Boolean = false) {
        val prefs = preferences.value
        if (prefs.channelSourceType != ChannelSourceType.JIOTV_GO) {
            if (!silent) {
                _epgStatusMessage.value = "Live EPG requires a JioTV Go login. Sign in with your Jio number to load schedules."
            }
            return
        }
        if (_isEpgSyncing.value) return
        val nowMs = System.currentTimeMillis()
        if (silent && (nowMs - lastSilentEpgSyncMs) in 1L..300_000L) {
            return
        }
        val serverUrl = prefs.jiotvGoServerUrl.ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL }
        viewModelScope.launch {
            _isEpgSyncing.value = true
            if (!silent) _epgStatusMessage.value = "Updating live TV program guide..."
            val idMap = buildChannelEpgAliasMap(allChannelsFlow.value)
            when (val res = EpgSyncManager.fetchBulkXmltvEpg(serverUrl, idMap)) {
                is ApiResult.Success -> {
                    if (res.data.isNotEmpty()) {
                        lastSilentEpgSyncMs = System.currentTimeMillis()
                        channelRepository.replaceAllEpg(res.data)
                        channelEpgFetchTimestamps.clear()
                        val msg = "Updated live TV guide (${res.data.size} programs)."
                        _epgStatusMessage.value = msg
                        if (!silent) _statusMessage.value = msg
                    } else {
                        if (!silent) {
                            _epgStatusMessage.value = "Bulk guide is still building. Fetching individual channel schedules as you browse."
                        }
                    }
                }
                is ApiResult.Error -> {
                    _epgStatusMessage.value = "Live guide will load per channel as you scroll."
                    if (!silent) _statusMessage.value = res.message
                }
            }
            _isEpgSyncing.value = false
        }
    }

    private suspend fun enqueueEpgProgramsForBatchWrite(programs: List<EpgProgram>) {
        if (programs.isEmpty()) return
        pendingEpgMutex.withLock {
            pendingEpgPrograms.addAll(programs)
            if (pendingEpgFlushJob?.isActive != true) {
                pendingEpgFlushJob = viewModelScope.launch {
                    delay(1_200L)
                    val batch = pendingEpgMutex.withLock {
                        val copy = pendingEpgPrograms.toList()
                        pendingEpgPrograms.clear()
                        copy
                    }
                    if (batch.isNotEmpty()) {
                        channelRepository.upsertChannelEpg(batch)
                    }
                }
            }
        }
    }

    fun requestChannelEpg(channel: Channel, dayOffset: Int = 0) {
        if (preferences.value.channelSourceType != ChannelSourceType.JIOTV_GO) return
        if (channel.id.startsWith("iptvorg_") || channel.id.startsWith("extra_")) return
        val safeOffset = dayOffset.coerceIn(0, 7)
        val cacheKey = "${channel.id}_d$safeOffset"
        val now = System.currentTimeMillis()
        val lastFetched = channelEpgFetchTimestamps[cacheKey] ?: 0L
        if (now - lastFetched < 20 * 60 * 1000L) return
        if (!inFlightChannelEpg.add(cacheKey)) return

        val serverUrl = preferences.value.jiotvGoServerUrl.ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL }
        viewModelScope.launch {
            try {
                epgFetchSemaphore.withPermit {
                    when (
                        val res = EpgSyncManager.fetchChannelJsonEpg(
                            serverUrl = serverUrl,
                            channelId = channel.id,
                            streamUrl = channel.streamUrl,
                            dayOffset = safeOffset
                        )
                    ) {
                        is ApiResult.Success -> {
                            if (res.data.isNotEmpty()) {
                                enqueueEpgProgramsForBatchWrite(res.data)
                                channelEpgFetchTimestamps[cacheKey] = System.currentTimeMillis()
                            } else {
                                // Backoff 5 min for channels that have no published schedule
                                channelEpgFetchTimestamps[cacheKey] = System.currentTimeMillis() - 15 * 60 * 1000L
                            }
                        }
                        is ApiResult.Error -> {
                            channelEpgFetchTimestamps[cacheKey] = System.currentTimeMillis() - 18 * 60 * 1000L
                        }
                    }
                }
            } finally {
                inFlightChannelEpg.remove(cacheKey)
            }
        }
    }

    private fun buildChannelEpgAliasMap(channels: List<Channel>): Map<String, String> {
        val map = mutableMapOf<String, String>()
        channels.forEach { ch ->
            map[ch.id] = ch.id
            val jioId = EpgSyncManager.extractJioChannelId(ch.id, ch.streamUrl)
            if (jioId.isNotEmpty()) {
                map[jioId] = ch.id
            }
        }
        return map
    }

    fun selectCategory(category: ChannelCategory) {
        selectedCategory.value = category
    }

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun showQuickToast(message: String) {
        _quickToastMessage.value = message
        quickToastJob?.cancel()
        quickToastJob = viewModelScope.launch {
            delay(2_400L)
            _quickToastMessage.value = null
        }
    }

    fun setFocusedChannel(channel: Channel?) {
        _focusedChannel.value = channel
    }

    fun setPlayerModalOpen(open: Boolean) {
        _isPlayerModalOpen.value = open
        if (open) {
            hudAutoHideJob?.cancel()
        } else if (_playerHudVisible.value) {
            showHudTemporarily()
        }
    }

    fun toggleFavorite(channel: Channel, showToast: Boolean = false) {
        viewModelScope.launch {
            val nowFav = !channel.isFavorite
            channelRepository.toggleFavorite(channel.id, channel.isFavorite)
            if (_activeChannel.value?.id == channel.id) {
                _activeChannel.value = channel.copy(isFavorite = nowFav)
            }
            if (_focusedChannel.value?.id == channel.id) {
                _focusedChannel.value = channel.copy(isFavorite = nowFav)
            }
            if (showToast) {
                showQuickToast(
                    if (nowFav) "★ Added ${channel.name} to Favorites"
                    else "Removed ${channel.name} from Favorites"
                )
            }
        }
    }

    fun toggleMyList(channel: Channel) {
        viewModelScope.launch {
            val current = preferences.value.customCategoryChannelIds
            val adding = channel.id !in current
            val updated = if (adding) current + channel.id else current - channel.id
            preferencesRepository.setCustomCategoryChannelIds(updated)
            showQuickToast(
                if (adding) "Added ${channel.name} to My List"
                else "Removed ${channel.name} from My List"
            )
        }
    }

    fun resumeActiveChannelIfStopped() {
        val ch = _activeChannel.value ?: return
        if (_currentScreen.value == AppScreen.PLAYER && playerManager.hasStoppedForLifecycle()) {
            playerManager.clearLifecycleStopFlag()
            playerManager.playChannel(ch, preferences.value, deferUntilViewAttached = true)
        }
    }

    /**
     * Tunes directly to [channel] (preserving user's browsing language filter) and displays
     * a subtle cross-language badge if the channel differs from the active browsing filter.
     */
    fun tuneToChannel(
        channel: Channel,
        openPlayer: Boolean = true,
        deferUntilViewAttached: Boolean = false
    ) {
        val prefs = preferences.value
        val outgoing = _activeChannel.value
        val outgoingNumber = if (outgoing != null && outgoing.id != channel.id) {
            _previousChannel.value = outgoing
            outgoing.channelNumber
        } else {
            null
        }
        _activeChannel.value = channel
        _crossLanguageBadge.value = if (
            ChannelIndexEngine.isCrossLanguageSwitch(channel, prefs.appLanguage, prefs.includeMultiAudioInFilter)
        ) {
            channel.language
        } else {
            null
        }
        if (openPlayer) {
            _currentScreen.value = AppScreen.PLAYER
        }
        _quickChannelDrawerOpen.value = false
        _isPlayerModalOpen.value = false
        // Close interactive OK menu if open and show only the lightweight zapping banner so
        // rapid D-pad Up/Down channel surfing is never blocked!
        _playerHudVisible.value = false
        hudAutoHideJob?.cancel()
        showInfoBannerTemporarily()
        playerManager.playChannel(channel, prefs, deferUntilViewAttached = deferUntilViewAttached)
        // While resting on this channel, quietly warm Next (+1) and Previous (-1) channels
        // when Settings -> Fast channel switching is enabled.
        val displayed = homeUiState.value.displayedChannels.map { it.channel }
        val neighbors = listOfNotNull(
            ChannelIndexEngine.resolveNextChannel(channel, displayed, allChannelsFlow.value, +1),
            ChannelIndexEngine.resolveNextChannel(channel, displayed, allChannelsFlow.value, -1)
        )
        playerManager.schedulePreload(channel, neighbors, prefs.fastChannelSwitchingEnabled)
        // Ensure current program name is loaded right away for the bottom zapping banner
        if (prefs.channelSourceType == ChannelSourceType.JIOTV_GO) {
            requestChannelEpg(channel, dayOffset = 0)
        }

        viewModelScope.launch {
            preferencesRepository.setLastAndPreviousChannelNumbers(
                last = channel.channelNumber,
                previous = outgoingNumber
            )
        }
    }

    /**
     * Switches a grouped channel (e.g., Kalaignar TV across JioTV Go / IPTV / CNCVerse)
     * to a specific source variant and remembers the choice permanently.
     */
    fun switchChannelSource(variant: Channel, openPlayer: Boolean = true) {
        val groupKey = ChannelIndexEngine.normalizeGroupKey(variant)
        val label = ChannelIndexEngine.resolveSourceLabel(variant, preferences.value.additionalM3uUrls)
        val anchorEntry = homeUiState.value.displayedChannels.firstOrNull { item ->
            ChannelIndexEngine.normalizeGroupKey(item.channel) == groupKey
        }?.alternateSources?.firstOrNull()
        val tunedVariant = if (anchorEntry != null) {
            variant.copy(
                channelNumber = anchorEntry.channelNumber,
                category = anchorEntry.category
            )
        } else {
            variant
        }
        viewModelScope.launch {
            val updated = preferences.value.preferredChannelSources.toMutableMap()
            updated[groupKey] = variant.id
            preferencesRepository.setPreferredChannelSources(updated)
        }
        com.omnijtv.app.core.util.OmniDiagnosticsLogger.log(
            "SOURCE",
            "Switched \"${variant.name}\" -> $label (${variant.id}, kept #${tunedVariant.channelNumber})"
        )
        showQuickToast("Source: $label")
        tuneToChannel(tunedVariant, openPlayer = openPlayer)
    }

    fun setFastChannelSwitchingEnabled(enabled: Boolean) {
        playerManager.preloader.enabled = enabled
        if (!enabled) playerManager.preloader.clear()
        viewModelScope.launch {
            preferencesRepository.setFastChannelSwitchingEnabled(enabled)
        }
    }

    fun setPreferHlsForJioTv(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setPreferHlsForJioTv(enabled)
        }
    }

    fun setCaptureLogsEnabled(enabled: Boolean) {
        com.omnijtv.app.core.util.OmniDiagnosticsLogger.enabled = enabled
        viewModelScope.launch {
            preferencesRepository.setCaptureLogsEnabled(enabled)
        }
    }

    fun clearDiagnosticsLogs() {
        com.omnijtv.app.core.util.OmniDiagnosticsLogger.clear()
        _statusMessage.value = "Diagnostics logs cleared."
    }

    fun buildDiagnosticsReport(context: android.content.Context): String =
        com.omnijtv.app.core.util.OmniDiagnosticsLogger.buildReport(
            context = context,
            preferences = preferences.value,
            includeLogcat = true
        )

    /**
     * Switches back and forth between the current and immediately previous viewed channels
     * (mapped to the Yellow button on TV remotes and the yellow Last button in the Player HUD).
     */
    fun recallLastChannel(): Boolean {
        val prev = _previousChannel.value
            ?: preferences.value.previousWatchedChannelNumber?.let { channelByNumber.value[it] }
        return if (prev != null && prev.id != _activeChannel.value?.id) {
            tuneToChannel(prev, openPlayer = true)
            true
        } else {
            false
        }
    }

    /**
     * O(1) global channel lookup by exact JioTV+ number across ALL languages.
     */
    fun tuneToChannelNumber(channelNumber: Int): Boolean {
        val channel = ChannelIndexEngine.findByChannelNumber(channelByNumber.value, channelNumber)
        return if (channel != null) {
            dismissDialer()
            tuneToChannel(channel, openPlayer = true)
            true
        } else {
            _dialerState.update { it.copy(notFoundMessage = "Channel #$channelNumber not found") }
            false
        }
    }

    fun stepChannel(delta: Int) {
        val displayed = homeUiState.value.displayedChannels.map { it.channel }
        val next = ChannelIndexEngine.resolveNextChannel(
            currentChannel = _activeChannel.value,
            displayed = displayed,
            allChannels = allChannelsFlow.value,
            delta = delta
        ) ?: return
        tuneToChannel(next, openPlayer = true)
    }

    // region Global Number Dialer (TV OSD + Touch Modal)

    fun openTouchDialpad() {
        dialerTimeoutJob?.cancel()
        _dialerState.value = DialerUiState(
            digits = "",
            matchedChannel = null,
            prefixMatches = emptyList(),
            isTvOsdVisible = false,
            isTouchDialpadOpen = true
        )
    }

    fun clearDialerDigits() {
        dialerTimeoutJob?.cancel()
        _dialerState.update {
            it.copy(
                digits = "",
                matchedChannel = null,
                prefixMatches = emptyList(),
                notFoundMessage = null
            )
        }
    }

    fun dismissDialer() {
        dialerTimeoutJob?.cancel()
        _dialerState.value = DialerUiState()
    }

    fun onDialerDigit(digit: Int, fromTvRemote: Boolean) {
        val current = _dialerState.value.digits
        if (current.length >= 4) return
        val updatedDigits = current + digit.toString()
        updateDialerMatches(updatedDigits, fromTvRemote)
    }

    fun onDialerBackspace(fromTvRemote: Boolean) {
        val current = _dialerState.value.digits
        if (current.isEmpty()) {
            dismissDialer()
            return
        }
        val updatedDigits = current.dropLast(1)
        if (updatedDigits.isEmpty() && fromTvRemote) {
            dismissDialer()
        } else {
            updateDialerMatches(updatedDigits, fromTvRemote)
        }
    }

    fun confirmDialer() {
        val number = _dialerState.value.digits.toIntOrNull() ?: return
        val matched = ChannelIndexEngine.findByChannelNumber(channelByNumber.value, number)
        if (matched != null) {
            dismissDialer()
            tuneToChannel(matched, openPlayer = true)
        } else {
            _dialerState.update { it.copy(notFoundMessage = "Channel #$number not found") }
            scheduleDialerAutoTune(fromTvRemote = true, clearOnly = true)
        }
    }

    private fun updateDialerMatches(digits: String, fromTvRemote: Boolean) {
        val number = digits.toIntOrNull()
        val exact = number?.let { ChannelIndexEngine.findByChannelNumber(channelByNumber.value, it) }
        val prefixes = ChannelIndexEngine.findPrefixMatches(allChannelsFlow.value, digits)

        _dialerState.update {
            it.copy(
                digits = digits,
                matchedChannel = exact,
                prefixMatches = prefixes,
                isTvOsdVisible = fromTvRemote,
                isTouchDialpadOpen = !fromTvRemote || it.isTouchDialpadOpen,
                notFoundMessage = null
            )
        }

        if (fromTvRemote) {
            scheduleDialerAutoTune(fromTvRemote = true, clearOnly = (exact == null))
        }
    }

    private fun scheduleDialerAutoTune(fromTvRemote: Boolean, clearOnly: Boolean) {
        dialerTimeoutJob?.cancel()
        if (!fromTvRemote) return
        dialerTimeoutJob = viewModelScope.launch {
            delay(1_500L)
            val number = _dialerState.value.digits.toIntOrNull()
            val exact = number?.let { ChannelIndexEngine.findByChannelNumber(channelByNumber.value, it) }
            if (!clearOnly && exact != null) {
                dismissDialer()
                tuneToChannel(exact, openPlayer = true)
            } else {
                _dialerState.update {
                    it.copy(notFoundMessage = number?.let { n -> "No channel #$n" })
                }
                delay(1_000L)
                dismissDialer()
            }
        }
    }

    // endregion

    // region Remote Control Key Interception

    fun setTextInputFocused(focused: Boolean) {
        _isTextInputFocused.value = focused
    }

    fun setTvKeyConsumer(consumer: ((Int) -> Boolean)?) {
        tvKeyConsumer = consumer
    }

    fun handleKeyEvent(keyCode: Int, action: Int, repeatCount: Int = 0): Boolean {
        if (action == KeyEvent.ACTION_UP && consumedKeyCodes.remove(keyCode)) {
            return true
        }

        // Let active TV built-in keypads consume remote digits directly (single press only)
        if (action == KeyEvent.ACTION_DOWN) {
            val consumer = tvKeyConsumer
            if (consumer != null) {
                if (repeatCount == 0 && consumer(keyCode)) {
                    consumedKeyCodes.add(keyCode)
                    return true
                } else if (repeatCount > 0 && keyCode in consumedKeyCodes) {
                    return true
                }
            }
        }

        // Never hijack soft/hardware keyboard keys during Onboarding, Settings, dialogs, or while typing in a text field
        val screen = _currentScreen.value
        if (screen == AppScreen.SPLASH ||
            screen == AppScreen.ONBOARDING ||
            screen == AppScreen.SETTINGS ||
            _isSearchDialogOpen.value ||
            _isJioLoginDialogOpen.value ||
            _dialerState.value.isTouchDialpadOpen ||
            _isTextInputFocused.value
        ) {
            return false
        }

        val prefs = preferences.value
        val hasPlaybackError = screen == AppScreen.PLAYER && playbackState.value.errorMessage != null
        val mapped = RemoteKeyInterceptor.mapKeyEvent(
            keyCode = keyCode,
            action = action,
            dpadMode = prefs.remoteDpadMode,
            invertChannelDirection = prefs.invertChannelDirection,
            isPlayerFullscreen = screen == AppScreen.PLAYER && !_quickChannelDrawerOpen.value && !_isPlayerModalOpen.value,
            hasActiveDialerDigits = _dialerState.value.digits.isNotEmpty(),
            isTextInputFocused = _isTextInputFocused.value,
            isPlayerHudVisible = screen == AppScreen.PLAYER && (_playerHudVisible.value || _isPlayerModalOpen.value || hasPlaybackError),
            repeatCount = repeatCount
        )

        val handled = when (mapped) {
            RemoteAction.None -> false
            is RemoteAction.DigitPressed -> {
                onDialerDigit(mapped.digit, fromTvRemote = true)
                true
            }
            is RemoteAction.ChannelStep -> {
                stepChannel(mapped.delta)
                true
            }
            RemoteAction.OpenMiniEpgOrDrawer -> {
                _quickChannelDrawerOpen.value = !_quickChannelDrawerOpen.value
                showHudTemporarily()
                true
            }
            RemoteAction.ConfirmDialerOrToggleHud -> {
                if (_dialerState.value.digits.isNotEmpty()) {
                    confirmDialer()
                } else {
                    togglePlayerHud()
                }
                true
            }
            RemoteAction.BackspaceDialer -> {
                onDialerBackspace(fromTvRemote = true)
                true
            }
            RemoteAction.CancelDialerOrBack -> {
                dismissDialer()
                true
            }
            RemoteAction.OpenQuickControls -> {
                _playerHudVisible.value = true
                hudAutoHideJob?.cancel()
                true
            }
            RemoteAction.TogglePlayPause -> {
                playerManager.togglePlayPause()
                showHudTemporarily()
                true
            }
            RemoteAction.RecallLastChannel -> {
                recallLastChannel()
            }
            RemoteAction.OpenQuickChannelList -> {
                if (_currentScreen.value == AppScreen.PLAYER) {
                    val next = !_quickChannelDrawerOpen.value
                    _quickChannelDrawerOpen.value = next
                    if (next) {
                        hudAutoHideJob?.cancel()
                        _playerHudVisible.value = false
                    }
                } else {
                    _playerHudVisible.value = false
                    hudAutoHideJob?.cancel()
                    navigateTo(AppScreen.HOME)
                    _homeFocusRestoreTrigger.update { it + 1 }
                }
                true
            }
            RemoteAction.ToggleFavorite -> {
                val target = if (_currentScreen.value == AppScreen.PLAYER) {
                    _activeChannel.value
                } else {
                    _focusedChannel.value ?: _activeChannel.value
                }
                if (target != null) {
                    // Fetch freshest favorite flag from allChannelsFlow so repeated presses stay accurate
                    val latest = allChannelsFlow.value.firstOrNull { it.id == target.id } ?: target
                    toggleFavorite(latest, showToast = true)
                    true
                } else {
                    false
                }
            }
            RemoteAction.OpenVoiceSearch -> {
                openSearchDialog(startVoice = true)
                true
            }
            is RemoteAction.SeekBy -> {
                playerManager.seekBy(mapped.deltaMs)
                showHudTemporarily()
                true
            }
        }
        if (handled && action == KeyEvent.ACTION_DOWN) {
            consumedKeyCodes.add(keyCode)
        }
        return handled
    }

    // endregion

    // region Player Controls & HUD

    fun togglePlayerHud() {
        val next = !_playerHudVisible.value
        _playerHudVisible.value = next
        if (next) {
            showHudTemporarily()
        } else {
            hudAutoHideJob?.cancel()
        }
    }

    fun hidePlayerHud() {
        hudAutoHideJob?.cancel()
        _playerHudVisible.value = false
    }

    fun showHudTemporarily() {
        _playerInfoBannerVisible.value = false
        infoBannerAutoHideJob?.cancel()
        _playerHudVisible.value = true
        hudAutoHideJob?.cancel()
        hudAutoHideJob = viewModelScope.launch {
            delay(8_000L)
            _playerHudVisible.value = false
        }
    }

    fun showInfoBannerTemporarily() {
        _playerInfoBannerVisible.value = true
        infoBannerAutoHideJob?.cancel()
        infoBannerAutoHideJob = viewModelScope.launch {
            delay(3_500L)
            _playerInfoBannerVisible.value = false
        }
    }

    fun setQuickChannelDrawerOpen(open: Boolean) {
        _quickChannelDrawerOpen.value = open
    }

    fun setSessionQualityOverride(quality: VideoQuality?) {
        playerManager.setSessionQualityOverride(quality)
    }

    fun selectAudioTrack(option: AudioTrackOption) {
        playerManager.selectAudioTrack(option)
    }

    fun selectSubtitleTrack(option: SubtitleTrackOption?) {
        playerManager.selectSubtitleTrack(option)
    }

    fun exitPlayerToHome() {
        playerManager.stopPlayback()
        _quickChannelDrawerOpen.value = false
        _isPlayerModalOpen.value = false
        _currentScreen.value = AppScreen.HOME
        _homeFocusRestoreTrigger.update { it + 1 }
    }

    // endregion

    // region Settings Actions

    fun setAppLanguage(language: AppLanguage) = viewModelScope.launch {
        preferencesRepository.setAppLanguage(language)
    }

    fun setUiMode(mode: UiMode) = viewModelScope.launch {
        preferencesRepository.setUiMode(mode)
    }

    fun setDefaultQuality(quality: VideoQuality) = viewModelScope.launch {
        preferencesRepository.setDefaultQuality(quality)
    }

    fun setAudioPriority(order: List<String>) = viewModelScope.launch {
        preferencesRepository.setAudioPriority(order)
    }

    fun setAspectRatioMode(mode: AspectRatioMode) = viewModelScope.launch {
        preferencesRepository.setAspectRatioMode(mode)
    }

    fun setUseCompatibilityVideoView(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.setUseCompatibilityVideoView(enabled)
        _statusMessage.value = if (enabled) {
            "TV Aspect Ratio Compatibility enabled (TextureView). Turn off if DRM channels show black."
        } else {
            "Standard video surface enabled (best for Widevine DRM & 4K)."
        }
    }

    fun setChannelAspectRatio(channelId: String, mode: AspectRatioMode?) = viewModelScope.launch {
        val updated = preferences.value.customAspectRatios.toMutableMap()
        if (mode == null) updated.remove(channelId) else updated[channelId] = mode
        preferencesRepository.setCustomAspectRatios(updated)
    }

    fun setRemoteDpadMode(mode: RemoteDpadMode) = viewModelScope.launch {
        preferencesRepository.setRemoteDpadMode(mode)
    }

    fun setInvertChannelDirection(invert: Boolean) = viewModelScope.launch {
        preferencesRepository.setInvertChannelDirection(invert)
    }

    fun setPreferHardwareDecoding(preferHw: Boolean) = viewModelScope.launch {
        preferencesRepository.setPreferHardwareDecoding(preferHw)
    }

    fun setShowEpg(show: Boolean) = viewModelScope.launch {
        preferencesRepository.setShowEpg(show)
    }

    fun setFreeToAirOnly(ftaOnly: Boolean) = viewModelScope.launch {
        preferencesRepository.setFreeToAirOnly(ftaOnly)
    }

    fun setAutoPlayLastChannel(autoPlay: Boolean) = viewModelScope.launch {
        preferencesRepository.setAutoPlayLastChannel(autoPlay)
    }

    fun setGroupLanguagesTogether(group: Boolean) = viewModelScope.launch {
        preferencesRepository.setGroupLanguagesTogether(group)
    }

    fun setIncludeMultiAudioInFilter(include: Boolean) = viewModelScope.launch {
        preferencesRepository.setIncludeMultiAudioInFilter(include)
    }

    fun setLaunchOnBoot(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.setLaunchOnBoot(enabled)
    }

    fun setThemeMode(mode: AppThemeMode) = viewModelScope.launch {
        preferencesRepository.setThemeMode(mode)
    }

    fun setVoiceEnhancementEnabled(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.setVoiceEnhancementEnabled(enabled)
    }

    fun setVolumeLevellingEnabled(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.setVolumeLevellingEnabled(enabled)
    }

    fun consumePendingHomeFocus() {
        _pendingHomeFocusChannelId.value = null
    }

    fun hideChannel(channel: Channel) = viewModelScope.launch {
        val currentList = homeUiState.value.displayedChannels.map { it.channel }
        val removedIdx = currentList.indexOfFirst { it.id == channel.id }
        val updated = preferences.value.hiddenChannelIds + channel.id
        preferencesRepository.setHiddenChannelIds(updated)
        val msg = "Removed \"${channel.name}\" from channel list. Restore anytime in Settings → Channels."
        _statusMessage.value = msg
        showQuickToast("Removed ${channel.name}")
        if (_currentScreen.value == AppScreen.PLAYER && _activeChannel.value?.id == channel.id) {
            val next = ChannelIndexEngine.pickNextAfterRemoval(
                displayed = currentList,
                removedId = channel.id,
                hiddenIds = updated
            )
            if (next != null) {
                tuneToChannel(next, openPlayer = true)
            } else {
                exitPlayerToHome()
            }
        } else if (_currentScreen.value == AppScreen.HOME || _currentScreen.value == AppScreen.GUIDE) {
            // Prefer the PREVIOUS visible channel (falling back to next if deleting the very first item)
            val prevOrNext = if (removedIdx > 0) {
                (removedIdx - 1 downTo 0).firstNotNullOfOrNull { idx ->
                    currentList[idx].takeIf { it.id !in updated }
                } ?: (removedIdx + 1 until currentList.size).firstNotNullOfOrNull { idx ->
                    currentList[idx].takeIf { it.id !in updated }
                }
            } else {
                currentList.firstOrNull { it.id != channel.id && it.id !in updated }
            }
            _pendingHomeFocusChannelId.value = prevOrNext?.id
            _homeFocusRestoreTrigger.update { it + 1 }
        }
    }

    fun restoreChannel(channelId: String) = viewModelScope.launch {
        val updated = preferences.value.hiddenChannelIds - channelId
        preferencesRepository.setHiddenChannelIds(updated)
    }

    fun restoreAllHiddenChannels() = viewModelScope.launch {
        preferencesRepository.setHiddenChannelIds(emptySet())
        _statusMessage.value = "Restored all removed channels."
    }

    private fun ensureFullOrderList(): List<String> {
        val merged = LinkedHashSet<String>()
        merged.addAll(preferences.value.customChannelOrder)
        homeUiState.value.displayedChannels.forEach { merged.add(it.channel.id) }
        allChannelsFlow.value.forEach { merged.add(it.id) }
        return merged.toList()
    }

    fun moveChannelByDelta(channel: Channel, delta: Int) = viewModelScope.launch {
        val visibleIds = homeUiState.value.displayedChannels.map { it.channel.id }
        val visibleIdx = visibleIds.indexOf(channel.id)
        if (visibleIdx < 0) return@launch
        val targetVisibleIdx = (visibleIdx + delta).coerceIn(0, visibleIds.lastIndex)
        if (targetVisibleIdx == visibleIdx) return@launch

        val mutableVisible = visibleIds.toMutableList()
        val moved = mutableVisible.removeAt(visibleIdx)
        mutableVisible.add(targetVisibleIdx, moved)

        val visibleSet = mutableVisible.toHashSet()
        val remaining = ensureFullOrderList().filterNot { it in visibleSet }
        preferencesRepository.setCustomChannelOrder(mutableVisible + remaining)
    }

    fun moveChannelToPosition(channel: Channel, oneBasedPosition: Int) = viewModelScope.launch {
        val visibleIds = homeUiState.value.displayedChannels.map { it.channel.id }
        if (visibleIds.isEmpty()) return@launch
        val currentIdx = visibleIds.indexOf(channel.id)
        if (currentIdx < 0) return@launch
        val targetIdx = (oneBasedPosition - 1).coerceIn(0, visibleIds.lastIndex)
        if (targetIdx == currentIdx) return@launch

        val mutableVisible = visibleIds.toMutableList()
        val moved = mutableVisible.removeAt(currentIdx)
        mutableVisible.add(targetIdx, moved)

        val visibleSet = mutableVisible.toHashSet()
        val remaining = ensureFullOrderList().filterNot { it in visibleSet }
        preferencesRepository.setCustomChannelOrder(mutableVisible + remaining)
        _statusMessage.value = "Moved \"${channel.name}\" to position #${targetIdx + 1}."
    }

    fun resetCustomChannelOrder() = viewModelScope.launch {
        preferencesRepository.setCustomChannelOrder(emptyList())
        _statusMessage.value = "Reset channel list to default JioTV+ numbering order."
    }

    fun setCustomChannelNumber(channel: Channel, newNumber: Int) = viewModelScope.launch {
        val safeNumber = newNumber.coerceIn(1, 9999)
        val updated = preferences.value.customChannelNumbers.toMutableMap()
        updated[channel.id] = safeNumber
        preferencesRepository.setCustomChannelNumbers(updated)
        if (_activeChannel.value?.id == channel.id) {
            _activeChannel.value = channel.copy(channelNumber = safeNumber)
        }
        _statusMessage.value = "Changed \"${channel.name}\" to channel #$safeNumber."
    }

    fun swapChannelNumbers(channelA: Channel, channelB: Channel) = viewModelScope.launch {
        val numA = channelA.channelNumber
        val numB = channelB.channelNumber
        val updated = preferences.value.customChannelNumbers.toMutableMap()
        updated[channelA.id] = numB
        updated[channelB.id] = numA
        preferencesRepository.setCustomChannelNumbers(updated)
        if (_activeChannel.value?.id == channelA.id) {
            _activeChannel.value = channelA.copy(channelNumber = numB)
        } else if (_activeChannel.value?.id == channelB.id) {
            _activeChannel.value = channelB.copy(channelNumber = numA)
        }
        _statusMessage.value = "Swapped numbers: \"${channelA.name}\" is now #$numB and \"${channelB.name}\" is now #$numA."
    }

    fun resetChannelNumber(channelId: String) = viewModelScope.launch {
        val updated = preferences.value.customChannelNumbers.toMutableMap()
        updated.remove(channelId)
        preferencesRepository.setCustomChannelNumbers(updated)
        if (_activeChannel.value?.id == channelId) {
            rawChannelsFlow.value.firstOrNull { it.id == channelId }?.let { _activeChannel.value = it }
        }
        _statusMessage.value = "Restored default JioTV+ channel number."
    }

    fun resetAllCustomChannelNumbers() = viewModelScope.launch {
        preferencesRepository.setCustomChannelNumbers(emptyMap())
        val activeId = _activeChannel.value?.id
        if (activeId != null) {
            rawChannelsFlow.value.firstOrNull { it.id == activeId }?.let { _activeChannel.value = it }
        }
        _statusMessage.value = "Reset all channels to default JioTV+ numbers."
    }

    fun setBufferProfile(profile: BufferProfile) = viewModelScope.launch {
        preferencesRepository.setBufferProfile(profile)
    }

    fun setMaxRetryCount(count: Int) = viewModelScope.launch {
        preferencesRepository.setMaxRetryCount(count)
    }

    fun setAccessibilityScale(scale: AccessibilityScale) = viewModelScope.launch {
        preferencesRepository.setAccessibilityScale(scale)
    }

    fun sendJioOtp(serverUrl: String, mobileNumber: String) {
        if (_isSourceBusy.value) return
        viewModelScope.launch {
            _isSourceBusy.value = true
            val effectiveUrl = serverUrl.trim().ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL }
            when (val result = JioTvGoClient.sendOtp(effectiveUrl, mobileNumber)) {
                is ApiResult.Success -> {
                    val clean = mobileNumber.filter { it.isDigit() }
                    _otpSentForNumber.value = clean
                    preferencesRepository.setJioTvGoConfig(
                        serverUrl = JioTvGoClient.normalizeServerUrl(effectiveUrl),
                        loggedIn = false
                    )
                    _statusMessage.value = "OTP sent to Jio number ending in ${clean.takeLast(4)}. Enter it below to complete sign-in."
                }
                is ApiResult.Error -> {
                    _statusMessage.value = "Could not send OTP: ${result.message}"
                }
            }
            _isSourceBusy.value = false
        }
    }

    private suspend fun fetchAndImportJioPlaylistWithRetry(
        normalizedUrl: String,
        attempts: Int = 3
    ): Pair<Int, String?> {
        var lastError: String? = null
        val delays = listOf(600L, 1_100L, 1_600L)
        repeat(attempts) { idx ->
            if (idx > 0) delay(delays.getOrElse(idx - 1) { 1_500L })
            else delay(500L)
            when (val playlist = JioTvGoClient.fetchJioTvGoPlaylist(normalizedUrl)) {
                is ApiResult.Success -> {
                    val count = channelRepository.importM3uPlaylist(playlist.data)
                    if (count > 0) return count to null
                    lastError = "Playlist returned no valid channels yet."
                }
                is ApiResult.Error -> {
                    lastError = playlist.message
                }
            }
        }
        return 0 to lastError
    }

    fun verifyJioOtpAndSync(serverUrl: String, mobileNumber: String, otp: String) {
        if (_isSourceBusy.value) return
        viewModelScope.launch {
            _isSourceBusy.value = true
            _statusMessage.value = "Verifying OTP & loading live channels..."
            val effectiveUrl = serverUrl.trim().ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL }
            val normalizedUrl = JioTvGoClient.normalizeServerUrl(effectiveUrl)
            when (val verify = JioTvGoClient.verifyOtp(normalizedUrl, mobileNumber, otp)) {
                is ApiResult.Success -> {
                    val last4 = mobileNumber.filter { it.isDigit() }.takeLast(4)
                    _otpSentForNumber.value = null
                    preferencesRepository.setJioTvGoConfig(
                        serverUrl = normalizedUrl,
                        loggedIn = true,
                        phoneLast4 = last4
                    )
                    val (count, err) = fetchAndImportJioPlaylistWithRetry(normalizedUrl, attempts = 3)
                    if (count > 0) {
                        _syncedChannelCount.value = count
                        _jioChannelsLoaded.value = true
                        selectedCategory.value = ChannelCategory.ALL
                        searchQuery.value = ""
                        channelRepository.clearEpg()
                        channelEpgFetchTimestamps.clear()
                        _isJioLoginDialogOpen.value = false
                        _statusMessage.value = "Signed in! Loaded $count live channels from JioTV Go."
                        syncAllEpg(silent = true)
                    } else {
                        _jioChannelsLoaded.value = false
                        _statusMessage.value = "Signed in, but channels could not load yet (${err ?: "server busy"}). Tap Sync Existing Login to retry."
                    }
                }
                is ApiResult.Error -> {
                    _statusMessage.value = "OTP verification failed: ${verify.message}"
                }
            }
            _isSourceBusy.value = false
        }
    }

    fun syncJioTvGoPlaylist(serverUrl: String) {
        if (_isSourceBusy.value) return
        viewModelScope.launch {
            _isSourceBusy.value = true
            val effectiveUrl = serverUrl.trim().ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL }
            val normalizedUrl = JioTvGoClient.normalizeServerUrl(effectiveUrl)
            val (count, err) = fetchAndImportJioPlaylistWithRetry(normalizedUrl, attempts = 2)
            if (count > 0) {
                preferencesRepository.setJioTvGoConfig(
                    serverUrl = normalizedUrl,
                    loggedIn = true
                )
                _syncedChannelCount.value = count
                _jioChannelsLoaded.value = true
                selectedCategory.value = ChannelCategory.ALL
                searchQuery.value = ""
                channelRepository.clearEpg()
                channelEpgFetchTimestamps.clear()
                _isJioLoginDialogOpen.value = false
                _statusMessage.value = "Synced $count live channels from JioTV Go!"
                syncAllEpg(silent = true)
            } else {
                _statusMessage.value = "JioTV Go sync failed: ${err ?: "Please sign in with OTP first."}"
            }
            _isSourceBusy.value = false
        }
    }

    fun syncCustomM3uUrl(m3uUrl: String) {
        if (_isSourceBusy.value) return
        viewModelScope.launch {
            _isSourceBusy.value = true
            val normalizedUrl = JioTvGoClient.normalizeServerUrl(m3uUrl)
            when (val result = JioTvGoClient.fetchUrlText(normalizedUrl)) {
                is ApiResult.Success -> {
                    val count = channelRepository.importM3uPlaylist(result.data)
                    if (count > 0) {
                        preferencesRepository.setCustomM3uSource(normalizedUrl)
                        _statusMessage.value = "Loaded $count channels from M3U URL (JioTV+ numbers preserved)."
                    } else {
                        _statusMessage.value = "URL loaded, but no valid #EXTINF channels were found."
                    }
                }
                is ApiResult.Error -> {
                    _statusMessage.value = "M3U URL sync failed: ${result.message}"
                }
            }
            _isSourceBusy.value = false
        }
    }

    fun importM3uPlaylist(m3uContent: String) {
        viewModelScope.launch {
            val imported = channelRepository.importM3uPlaylist(m3uContent)
            if (imported > 0) {
                preferencesRepository.setChannelSourceType(ChannelSourceType.CUSTOM_M3U)
                _statusMessage.value = "Imported $imported channels with exact JioTV+ numbers preserved."
            } else {
                _statusMessage.value = "No valid #EXTINF channels found in playlist."
            }
        }
    }

    fun resetBundledCatalog() {
        viewModelScope.launch {
            channelRepository.resetToBundledCatalog(keepIptvOrg = preferences.value.includeIptvOrgTamil)
            preferencesRepository.setChannelSourceType(ChannelSourceType.DEMO)
            _statusMessage.value = "Restored bundled demo test channels."
        }
    }

    fun setIncludeIptvOrgTamil(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setIncludeIptvOrgTamil(enabled)
            if (enabled) {
                val added = channelRepository.syncIptvOrgTamil()
                _statusMessage.value = "Included $added Tamil channels from IPTV-org."
            } else {
                channelRepository.removeIptvOrgTamil()
                _statusMessage.value = "Removed IPTV-org Tamil channels."
            }
        }
    }

    fun syncIptvOrgTamilLive() {
        if (_isSourceBusy.value) return
        viewModelScope.launch {
            _isSourceBusy.value = true
            when (val res = JioTvGoClient.fetchUrlText(IPTV_ORG_TAMIL_M3U_URL)) {
                is ApiResult.Success -> {
                    val count = if (res.data.contains("#EXTINF", ignoreCase = true)) {
                        preferencesRepository.setIncludeIptvOrgTamil(true)
                        channelRepository.syncIptvOrgTamil(res.data)
                    } else {
                        0
                    }
                    _statusMessage.value = if (count > 0) {
                        "Updated $count Tamil channels from iptv-org/iptv!"
                    } else {
                        "IPTV-org playlist returned no channels; keeping current list."
                    }
                }
                is ApiResult.Error -> {
                    val count = channelRepository.syncIptvOrgTamil()
                    _statusMessage.value = "Loaded $count bundled IPTV-org Tamil channels (offline fallback: ${res.message})."
                }
            }
            _isSourceBusy.value = false
        }
    }

    private val _isCheckingIptvHealth = MutableStateFlow(false)
    val isCheckingIptvHealth: StateFlow<Boolean> = _isCheckingIptvHealth.asStateFlow()

    private val _iptvHealthStatus = MutableStateFlow<String?>(null)
    val iptvHealthStatus: StateFlow<String?> = _iptvHealthStatus.asStateFlow()

    fun addAdditionalM3uUrl(
        rawUrl: String,
        customName: String? = null,
        defaultLanguage: AppLanguage = AppLanguage.TAMIL
    ) {
        val cleaned = rawUrl.trim()
        if (cleaned.isEmpty()) {
            _statusMessage.value = "Enter a valid M3U, .m3u8, or Live TV addon link first."
            return
        }
        val normalized = com.omnijtv.app.data.remote.ExtraIptvImporter.normalizeLink(cleaned)
        val noPipe = normalized.substringBefore('|')
        if (!noPipe.startsWith("http://", ignoreCase = true) &&
            !noPipe.startsWith("https://", ignoreCase = true)
        ) {
            _statusMessage.value = "Link must start with http://, https://, or stremio://"
            return
        }
        if (_isSourceBusy.value) return
        viewModelScope.launch {
            _isSourceBusy.value = true
            when (
                val res = channelRepository.syncAdditionalSource(
                    rawUrl = normalized,
                    customName = customName,
                    defaultLanguage = defaultLanguage
                )
            ) {
                is ApiResult.Success -> {
                    val count = res.data.channels.size
                    val updatedUrls = (preferences.value.additionalM3uUrls + res.data.normalizedUrl).distinct()
                    preferencesRepository.setAdditionalM3uUrls(updatedUrls)
                    // Clear any stale dead flags for newly refreshed prefix so recovered streams return immediately
                    val prefix = ChannelRepository.additionalPlaylistPrefix(res.data.normalizedUrl)
                    val cleanedDead = preferences.value.deadIptvChannelIds.filterNot { it.startsWith(prefix) }.toSet()
                    if (cleanedDead.size != preferences.value.deadIptvChannelIds.size) {
                        preferencesRepository.setDeadIptvChannelIds(cleanedDead)
                    }
                    _statusMessage.value = "Added $count channel(s) [${res.data.kind.badge}] (auto-sorted by language)."
                }
                is ApiResult.Error -> {
                    _statusMessage.value = "Could not load link: ${res.message}"
                }
            }
            _isSourceBusy.value = false
        }
    }

    fun syncAdditionalM3uUrl(url: String) {
        addAdditionalM3uUrl(url)
    }

    fun removeAdditionalM3uUrl(url: String) {
        viewModelScope.launch {
            val prefix = ChannelRepository.additionalPlaylistPrefix(url)
            channelRepository.removeAdditionalM3uPlaylist(url)
            val updatedUrls = preferences.value.additionalM3uUrls.filterNot { it.equals(url, ignoreCase = true) }
            preferencesRepository.setAdditionalM3uUrls(updatedUrls)
            val cleanedDead = preferences.value.deadIptvChannelIds.filterNot { it.startsWith(prefix) }.toSet()
            if (cleanedDead.size != preferences.value.deadIptvChannelIds.size) {
                preferencesRepository.setDeadIptvChannelIds(cleanedDead)
            }
            _statusMessage.value = "Removed extra link and its channels."
        }
    }

    fun checkAllIptvHealth() {
        if (_isCheckingIptvHealth.value) return
        val iptvChannels = allChannelsFlow.value.filter {
            it.id.startsWith("iptvorg_") || it.id.startsWith("extra_")
        }
        if (iptvChannels.isEmpty()) {
            _statusMessage.value = "No IPTV channels found to check."
            return
        }
        viewModelScope.launch {
            _isCheckingIptvHealth.value = true
            _iptvHealthStatus.value = "Checking 0 / ${iptvChannels.size} IPTV channels..."
            val summary = com.omnijtv.app.data.remote.IptvHealthChecker.probeChannels(
                channels = iptvChannels,
                concurrency = 6
            ) { p ->
                _iptvHealthStatus.value = "Checked ${p.checked}/${p.total} • Working: ${p.working} • Offline: ${p.dead}"
            }
            preferencesRepository.setDeadIptvChannelIds(summary.deadIds)
            val msg = "IPTV check complete: ${summary.workingIds.size} working, ${summary.deadIds.size} disabled (re-check anytime to re-enable)."
            _iptvHealthStatus.value = msg
            _statusMessage.value = msg
            _isCheckingIptvHealth.value = false
        }
    }

    fun recheckDisabledIptvChannels() {
        if (_isCheckingIptvHealth.value) return
        val deadSet = preferences.value.deadIptvChannelIds
        val toProbe = allChannelsFlow.value.filter { it.id in deadSet }
        if (toProbe.isEmpty()) {
            _statusMessage.value = "No disabled IPTV channels to re-check."
            return
        }
        viewModelScope.launch {
            _isCheckingIptvHealth.value = true
            _iptvHealthStatus.value = "Re-checking 0 / ${toProbe.size} disabled channels..."
            val summary = com.omnijtv.app.data.remote.IptvHealthChecker.probeChannels(
                channels = toProbe,
                concurrency = 6
            ) { p ->
                _iptvHealthStatus.value = "Re-checked ${p.checked}/${p.total} • Restored: ${p.working}"
            }
            val updatedDead = deadSet - summary.workingIds
            preferencesRepository.setDeadIptvChannelIds(updatedDead)
            val msg = if (summary.workingIds.isNotEmpty()) {
                "Re-enabled ${summary.workingIds.size} recovered IPTV channel(s)! (${updatedDead.size} still offline)."
            } else {
                "None of the ${toProbe.size} disabled IPTV channels responded yet."
            }
            _iptvHealthStatus.value = msg
            _statusMessage.value = msg
            _isCheckingIptvHealth.value = false
        }
    }

    fun enableDeadIptvChannel(channelId: String) = viewModelScope.launch {
        val updated = preferences.value.deadIptvChannelIds - channelId
        preferencesRepository.setDeadIptvChannelIds(updated)
        showQuickToast("Channel re-enabled")
    }

    fun disableDeadIptvChannel(channel: Channel) = viewModelScope.launch {
        val currentList = homeUiState.value.displayedChannels.map { it.channel }
        val updated = preferences.value.deadIptvChannelIds + channel.id
        preferencesRepository.setDeadIptvChannelIds(updated)
        showQuickToast("Disabled offline channel: ${channel.name}")
        _statusMessage.value = "Disabled \"${channel.name}\" as offline. Re-check or re-enable in Settings → Channels."
        if (_currentScreen.value == AppScreen.PLAYER && _activeChannel.value?.id == channel.id) {
            val next = ChannelIndexEngine.pickNextAfterRemoval(
                displayed = currentList,
                removedId = channel.id,
                hiddenIds = preferences.value.hiddenChannelIds + updated
            )
            if (next != null) {
                tuneToChannel(next, openPlayer = true)
            } else {
                exitPlayerToHome()
            }
        }
    }

    companion object {
        const val IPTV_ORG_TAMIL_M3U_URL = "https://iptv-org.github.io/iptv/languages/tam.m3u"
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun exportSettingsJson(): String = SettingsBackupManager.exportToJson(preferences.value)

    fun importSettingsJson(
        rawJson: String,
        onComplete: ((Result<String>) -> Unit)? = null
    ) {
        viewModelScope.launch {
            SettingsBackupManager.parseBackupJson(rawJson)
                .onSuccess { payload ->
                    runCatching {
                        preferencesRepository.applyBackup(payload)
                    }.onSuccess {
                        val urlsToSync = payload.additionalM3uUrls
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .distinct()
                        val customUrl = payload.customM3uUrl.trim()
                        val syncSummary = when {
                            urlsToSync.isNotEmpty() ->
                                "Settings imported! Auto-syncing ${urlsToSync.size} IPTV/addon link(s)..."
                            customUrl.isNotBlank() && preferences.value.channelSourceType != ChannelSourceType.JIOTV_GO ->
                                "Settings imported! Auto-syncing custom M3U URL..."
                            else -> "Settings imported successfully!"
                        }
                        _statusMessage.value = syncSummary
                        onComplete?.invoke(Result.success(syncSummary))
                        autoSyncRestoredSources(
                            additionalUrls = urlsToSync,
                            customM3uUrl = customUrl,
                            includeIptvOrgTamil = payload.includeIptvOrgTamil
                        )
                    }.onFailure { err ->
                        val msg = "Could not save settings: ${err.message ?: "storage error"}"
                        _statusMessage.value = msg
                        onComplete?.invoke(Result.failure(err))
                    }
                }
                .onFailure { err ->
                    val msg = "Invalid JSON: ${err.message ?: "invalid file"}"
                    _statusMessage.value = msg
                    onComplete?.invoke(Result.failure(err))
                }
        }
    }

    /**
     * Synchronous wrapper intended ONLY for [com.omnijtv.app.server.TvTransferServer]'s
     * background worker thread so the HTTP response is sent only after DataStore commits.
     */
    fun importSettingsJsonBlocking(rawJson: String): String {
        val result = kotlinx.coroutines.CompletableDeferred<String>()
        importSettingsJson(rawJson) { res ->
            res.onSuccess { msg -> result.complete(msg) }
                .onFailure { err ->
                    result.complete(err.message?.let { "Invalid JSON: $it" } ?: "Invalid JSON")
                }
        }
        return runCatching {
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeout(10_000L) { result.await() }
            }
        }.getOrElse { "Could not finish saving settings in time — please retry." }
    }

    private fun autoSyncRestoredSources(
        additionalUrls: List<String>,
        customM3uUrl: String,
        includeIptvOrgTamil: Boolean
    ) {
        if (additionalUrls.isEmpty() && customM3uUrl.isBlank() && !includeIptvOrgTamil) return
        viewModelScope.launch {
            var totalChannels = 0
            var syncedSources = 0
            var failedSources = 0
            if (additionalUrls.isNotEmpty()) {
                for (rawUrl in additionalUrls) {
                    val normalized = com.omnijtv.app.data.remote.ExtraIptvImporter.normalizeLink(rawUrl)
                    when (
                        val res = channelRepository.syncAdditionalSource(
                            rawUrl = normalized,
                            customName = null,
                            defaultLanguage = preferences.value.appLanguage.takeIf { it != AppLanguage.ALL }
                                ?: AppLanguage.TAMIL
                        )
                    ) {
                        is ApiResult.Success -> {
                            totalChannels += res.data.channels.size
                            syncedSources++
                        }
                        is ApiResult.Error -> failedSources++
                    }
                }
            }
            if (customM3uUrl.isNotBlank() && preferences.value.channelSourceType != ChannelSourceType.JIOTV_GO) {
                val normalized = JioTvGoClient.normalizeServerUrl(customM3uUrl)
                when (val res = JioTvGoClient.fetchUrlText(normalized)) {
                    is ApiResult.Success -> {
                        val c = channelRepository.importM3uPlaylist(res.data)
                        if (c > 0) {
                            totalChannels += c
                            syncedSources++
                            preferencesRepository.setCustomM3uSource(normalized)
                        }
                    }
                    is ApiResult.Error -> failedSources++
                }
            }
            if (includeIptvOrgTamil && !channelRepository.hasIptvOrgChannels()) {
                val c = channelRepository.syncIptvOrgTamil()
                if (c > 0) totalChannels += c
            }
            if (additionalUrls.isNotEmpty() || customM3uUrl.isNotBlank()) {
                val failNote = if (failedSources > 0) " ($failedSources offline)" else ""
                _statusMessage.value = "Restored & synced $totalChannels channel(s) from $syncedSources link(s)$failNote."
            }
        }
    }

    fun notifyStatus(message: String) {
        _statusMessage.value = message
    }

    // endregion

    override fun onCleared() {
        super.onCleared()
        playerManager.release()
    }

    class Factory(
        private val channelRepository: ChannelRepository,
        private val preferencesRepository: PreferencesRepository,
        private val playerManager: OmniPlayerManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(
                channelRepository = channelRepository,
                preferencesRepository = preferencesRepository,
                playerManager = playerManager
            ) as T
        }
    }
}
