package com.omnijtv.app.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DefaultDrmSessionManagerProvider
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.BufferProfile
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.UserPreferences
import com.omnijtv.app.core.model.VideoQuality
import com.omnijtv.app.core.util.OmniDiagnosticsLogger
import com.omnijtv.app.server.EmbeddedJioTvGoService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlaybackUiState(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val errorMessage: String? = null,
    val retryAttempt: Int = 0,
    val videoInfo: VideoStreamInfo = VideoStreamInfo(),
    val activeQualityOverride: VideoQuality? = null,
    val audioTracks: List<AudioTrackOption> = emptyList(),
    val subtitleTracks: List<SubtitleTrackOption> = emptyList(),
    val subtitlesDisabled: Boolean = true,
    val isSeekable: Boolean = false
)

/**
 * Wraps Media3 ExoPlayer with 4K UHD track selection, adaptive buffering,
 * hardware decoder fallback, multi-audio priority switching, and live stream auto-recovery.
 */
@OptIn(UnstableApi::class)
class OmniPlayerManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var trackSelector: DefaultTrackSelector? = null
    private var exoPlayer: ExoPlayer? = null
    private val _activePlayerFlow = MutableStateFlow<ExoPlayer?>(null)
    val activePlayerFlow: StateFlow<ExoPlayer?> = _activePlayerFlow.asStateFlow()
    private var currentPreferences: UserPreferences = UserPreferences()
    private var currentChannel: Channel? = null
    private var retryJob: Job? = null
    private var transitionJob: Job? = null
    private var stallWatchdogJob: Job? = null
    private var stallRecoveryCount = 0
    private var lastProgressPosMs = -1L
    private var lastProgressAtMs = 0L
    private var bufferingStartedAtMs = 0L
    private var useWidevineL3Fallback = false
    private var l1RebuildAttempted = false
    private var useHlsFallback = false
    private var skipForcedMimeFallback = false
    private var forceSoftwareVideoFallback = false
    private var lastChannelWasDrm: Boolean? = null
    private var isOffline = false
    @Volatile
    private var isPlayerViewAttached = false
    private var deferredColdStart: Pair<Channel, UserPreferences>? = null
    private var wasStoppedByLifecycle = false
    private var behindLiveRecoveries = 0
    private var lastBehindLiveAtMs = 0L
    private var live404Recoveries = 0
    private var lastLive404AtMs = 0L
    private val isLowRamOrAmlogic: Boolean by lazy {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        val mem = android.app.ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mem)
        val lowRam = am?.isLowRamDevice == true || (mem.totalMem in 1L..2_200_000_000L)
        val hw = android.os.Build.HARDWARE.orEmpty().lowercase()
        val board = android.os.Build.BOARD.orEmpty().lowercase()
        lowRam || hw.contains("amlogic") || board.contains("amlogic") || hw.contains("meson")
    }
    @Volatile
    private var activeStreamHeaders: Map<String, String> = emptyMap()
    val audioEnhancer = AudioEnhancerManager()
    val preloader = ChannelPreloader()

    private val internetWatch = InternetWatch(
        context = context,
        onConnectionLost = {
            isOffline = true
            retryJob?.cancel()
            transitionJob?.cancel()
            if (currentChannel != null) {
                _playbackState.update {
                    it.copy(
                        isBuffering = true,
                        errorMessage = "No internet connection — will resume automatically when Wi-Fi returns."
                    )
                }
            }
        },
        onConnectionRestored = {
            val wasOff = isOffline
            isOffline = false
            if (wasOff && currentChannel != null) {
                retryCurrentChannel()
            }
        }
    )

    private val _playbackState = MutableStateFlow(PlaybackUiState())
    val playbackState: StateFlow<PlaybackUiState> = _playbackState.asStateFlow()

    fun getOrCreatePlayer(preferences: UserPreferences): ExoPlayer {
        internetWatch.start()
        val existing = exoPlayer
        if (existing != null) {
            updatePreferences(preferences)
            return existing
        }
        currentPreferences = preferences
        return buildPlayer(preferences).also {
            exoPlayer = it
            _activePlayerFlow.value = it
        }
    }

    private fun buildPlayer(preferences: UserPreferences): ExoPlayer {
        // Fast HD ramp (3s), reluctant drop (20s), keep 15s buffered after discard, 90% bandwidth headroom
        val adaptiveFactory = AdaptiveTrackSelection.Factory(
            /* minDurationForQualityIncreaseMs = */ 3_000,
            /* maxDurationForQualityDecreaseMs = */ 20_000,
            /* minDurationToRetainAfterDiscardMs = */ 15_000,
            /* bandwidthFraction = */ 0.9f
        )
        val selector = DefaultTrackSelector(context, adaptiveFactory).apply {
            val baseParams = buildUponParameters()
                // Kill mid-program decoder re-init glitches/black flashes on MediaTek/Amlogic TVs (e.g. Mi TV)
                .setAllowVideoNonSeamlessAdaptiveness(false)
                .setAllowVideoMixedMimeTypeAdaptiveness(false)
                .build()
            setParameters(
                PlayerTrackAndAspectHelper.applyQualityAndAudioPreferences(
                    base = baseParams,
                    quality = _playbackState.value.activeQualityOverride ?: preferences.defaultQuality,
                    audioPriorityOrder = preferences.audioPriorityOrder
                )
            )
        }
        trackSelector = selector

        audioEnhancer.updateSettings(
            voiceBoost = preferences.voiceEnhancementEnabled,
            volumeLevelling = preferences.volumeLevellingEnabled
        )

        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(audioEnhancer.audioProcessor))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }.apply {
            setEnableDecoderFallback(true)
            setExtensionRendererMode(
                if (preferences.preferHardwareDecoding && !forceSoftwareVideoFallback) {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                } else {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                }
            )
        }

        val loadControl = buildLoadControl(preferences.bufferProfile)

        // Seed initial bitrate so channels start cleanly at HD instead of crawling up from 480p for 30s
        val initialBitrateBps = if (internetWatch.isUnmetered()) 6_000_000L else 2_500_000L
        val bandwidthMeter = DefaultBandwidthMeter.Builder(context)
            .setInitialBitrateEstimate(initialBitrateBps)
            .build()

        // Gentle live speed control stops 25 -> 24 -> 25 fps cadence judder / blinks on Android TV
        val livePlaybackSpeedControl = DefaultLivePlaybackSpeedControl.Builder()
            .setFallbackMinPlaybackSpeed(0.995f)
            .setFallbackMaxPlaybackSpeed(1.005f)
            .setMaxLiveOffsetErrorMsForUnitSpeed(1_000L)
            .setMinUpdateIntervalMs(5_000L)
            .setProportionalControlFactor(0.1f)
            .build()

        // Enable cross-protocol redirects (http://127.0.0.1:5001 -> https://cdn...) and per-channel headers.
        // Cache the underlying factory per header set to avoid reallocating on every HLS/DASH segment,
        // and use realistic timeouts (8s connect / 12s read) so brief CDN spikes don't abort segments & stutter.
        var cachedHeaderRef: Map<String, String>? = null
        var cachedHttpFactory: DefaultHttpDataSource.Factory? = null
        val dynamicHttpDataSourceFactory = DataSource.Factory {
            val headers = activeStreamHeaders
            val existing = cachedHttpFactory
            val factory = if (existing != null && cachedHeaderRef === headers) {
                existing
            } else {
                val ua = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
                val extraHeaders = headers.filterKeys { k -> !k.equals("User-Agent", true) }
                DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(8_000)
                    .setReadTimeoutMs(12_000)
                    .apply {
                        if (!ua.isNullOrBlank()) setUserAgent(ua)
                        if (extraHeaders.isNotEmpty()) setDefaultRequestProperties(extraHeaders)
                    }
                    .also {
                        cachedHeaderRef = headers
                        cachedHttpFactory = it
                    }
            }
            val httpSource = factory.createDataSource()
            WarmManifestDataSource(httpSource, preloader)
        }
        val drmHttpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(12_000)
        val mediaSourceFactory = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(dynamicHttpDataSourceFactory)
            .setLoadErrorHandlingPolicy(OmniLoadErrorHandlingPolicy())
            .setDrmSessionManagerProvider { mediaItem ->
                val drmConfig = mediaItem.localConfiguration?.drmConfiguration
                if (drmConfig == null) {
                    DefaultDrmSessionManagerProvider().get(mediaItem)
                } else {
                    val licenseUrl = drmConfig.licenseUri?.toString().orEmpty()
                    val drmCallback = HttpMediaDrmCallback(licenseUrl, drmHttpDataSourceFactory).apply {
                        drmConfig.licenseRequestHeaders.forEach { (k, v) ->
                            setKeyRequestProperty(k, v)
                        }
                    }
                    val forceL3 = useWidevineL3Fallback && drmConfig.scheme == C.WIDEVINE_UUID
                    DefaultDrmSessionManager.Builder()
                        .setUuidAndExoMediaDrmProvider(drmConfig.scheme) { uuid ->
                            val drm = FrameworkMediaDrm.newInstance(uuid)
                            if (forceL3) {
                                OmniDiagnosticsLogger.log("DRM", "Forcing Widevine L3 non-secure decoder")
                                runCatching { drm.setPropertyString("securityLevel", "L3") }
                            }
                            drm
                        }
                        .setMultiSession(drmConfig.multiSession)
                        .build(drmCallback)
                }
            }

        return ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setTrackSelector(selector)
            .setLoadControl(loadControl)
            .setBandwidthMeter(bandwidthMeter)
            .setLivePlaybackSpeedControl(livePlaybackSpeedControl)
            .setDetachSurfaceTimeoutMs(3_000L)
            .build()
            .apply {
                playWhenReady = true
                addListener(playerListener)
            }
    }

    private fun buildLoadControl(profile: BufferProfile): DefaultLoadControl {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        val mem = android.app.ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mem)
        val isExtremeLowRam = am?.isLowRamDevice == true || (mem.totalMem in 1L..1_300_000_000L)
        val isUltraLowRam = isExtremeLowRam || (mem.totalMem in 1L..1_600_000_000L)
        val isLowRam = isUltraLowRam || (mem.totalMem in 1L..2_200_000_000L)
        // Tighter memory & back-buffer caps on 1-2 GB TVs eliminate GC pauses & LMK kills
        val maxBufferBytes = when {
            isExtremeLowRam -> 10 * 1024 * 1024
            isUltraLowRam -> 16 * 1024 * 1024
            isLowRam -> 20 * 1024 * 1024
            else -> 48 * 1024 * 1024
        }
        val backBufferMs = when {
            isExtremeLowRam -> 2_000
            isUltraLowRam -> 4_000
            else -> 8_000
        }
        val effectiveMaxBufferMs = when {
            isExtremeLowRam -> profile.maxBufferMs.coerceAtMost(12_000)
            isUltraLowRam -> profile.maxBufferMs.coerceAtMost(20_000)
            else -> profile.maxBufferMs
        }
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                profile.minBufferMs.coerceAtMost(effectiveMaxBufferMs),
                effectiveMaxBufferMs,
                profile.playbackStartMs,
                profile.rebufferMs
            )
            .setBackBuffer(backBufferMs, true)
            .setTargetBufferBytes(maxBufferBytes)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
    }

    fun updatePreferences(preferences: UserPreferences) {
        val prev = currentPreferences
        val needsRebuild = (preferences.bufferProfile != prev.bufferProfile) ||
            (preferences.preferHardwareDecoding != prev.preferHardwareDecoding)
        val trackPrefsChanged = (preferences.defaultQuality != prev.defaultQuality) ||
            (preferences.audioPriorityOrder != prev.audioPriorityOrder)
        val audioFxChanged = (preferences.voiceEnhancementEnabled != prev.voiceEnhancementEnabled) ||
            (preferences.volumeLevellingEnabled != prev.volumeLevellingEnabled)
        val hlsPrefChanged = preferences.preferHlsForJioTv != prev.preferHlsForJioTv

        currentPreferences = preferences
        val player = exoPlayer ?: return

        if (needsRebuild) {
            val channelToResume = currentChannel
            releasePlayerOnly()
            val rebuilt = buildPlayer(preferences)
            exoPlayer = rebuilt
            _activePlayerFlow.value = rebuilt
            if (channelToResume != null) {
                playChannel(channelToResume, preferences)
            }
            return
        }

        if (hlsPrefChanged && currentChannel != null) {
            playChannel(currentChannel!!, preferences)
            return
        }

        if (trackPrefsChanged) {
            val effectiveQuality = _playbackState.value.activeQualityOverride ?: preferences.defaultQuality
            player.trackSelectionParameters = PlayerTrackAndAspectHelper.applyQualityAndAudioPreferences(
                base = player.trackSelectionParameters,
                quality = effectiveQuality,
                audioPriorityOrder = preferences.audioPriorityOrder
            )
        }
        if (audioFxChanged) {
            audioEnhancer.updateSettings(
                voiceBoost = preferences.voiceEnhancementEnabled,
                volumeLevelling = preferences.volumeLevellingEnabled
            )
        }
    }

    fun schedulePreload(activeChannel: Channel, neighbors: List<Channel>, enabled: Boolean) {
        preloader.scheduleNeighbors(activeChannel, neighbors, enabled, isLowRam = isLowRamOrAmlogic)
    }

    fun onPlayerViewAttached() {
        isPlayerViewAttached = true
        val pending = deferredColdStart ?: return
        deferredColdStart = null
        val (ch, prefs) = pending
        OmniDiagnosticsLogger.log("PLAYER", "Surface attached -> starting deferred cold-start #${ch.channelNumber} ${ch.name}")
        playChannel(ch, prefs, deferUntilViewAttached = false)
    }

    fun onPlayerViewDetached() {
        isPlayerViewAttached = false
    }

    fun hasStoppedForLifecycle(): Boolean = wasStoppedByLifecycle

    fun clearLifecycleStopFlag() {
        wasStoppedByLifecycle = false
    }

    fun playChannel(
        channel: Channel,
        preferences: UserPreferences,
        deferUntilViewAttached: Boolean = false
    ) {
        currentPreferences = preferences
        currentChannel = channel
        wasStoppedByLifecycle = false
        useWidevineL3Fallback = false
        l1RebuildAttempted = false
        // If user enabled "Prefer HLS (HD, no DRM)" and this JioTV MPD channel has an HLS stream,
        // play crisp non-DRM HLS directly to eliminate Widevine/L3 errors and zap faster!
        val hasHlsAlt = buildHlsFallbackUrl(channel.streamUrl) != null
        useHlsFallback = preferences.preferHlsForJioTv && hasHlsAlt
        skipForcedMimeFallback = false
        forceSoftwareVideoFallback = false
        behindLiveRecoveries = 0
        lastBehindLiveAtMs = 0L
        live404Recoveries = 0
        lastLive404AtMs = 0L
        retryJob?.cancel()
        transitionJob?.cancel()
        stallWatchdogJob?.cancel()
        stallRecoveryCount = 0
        lastProgressPosMs = -1L
        lastProgressAtMs = 0L
        bufferingStartedAtMs = 0L

        // Ensure ExoPlayer instance exists so PlayerScreen binds immediately on mount
        val player = getOrCreatePlayer(preferences)
        _playbackState.update {
            it.copy(
                isBuffering = true,
                errorMessage = null,
                retryAttempt = 0,
                activeQualityOverride = null,
                videoInfo = VideoStreamInfo(),
                audioTracks = emptyList(),
                subtitleTracks = emptyList()
            )
        }

        // On cold start ("play last channel on open"), wait until PlayerView's SurfaceView is
        // mounted before initializing Widevine L1 DRM — otherwise Android 9 / Amlogic TVs show a
        // permanent black screen until you back out and re-open the channel!
        if (deferUntilViewAttached && !isPlayerViewAttached) {
            deferredColdStart = channel to preferences
            OmniDiagnosticsLogger.log("PLAYER", "Deferring cold-start #${channel.channelNumber} ${channel.name} until Surface attaches")
            return
        }
        deferredColdStart = null

        val nextIsDrm = !useHlsFallback && (
            channel.drmLicenseUrl.isNotBlank() ||
                channel.mimeType == MimeTypes.APPLICATION_MPD ||
                channel.streamUrl.contains("/live/mpd/", ignoreCase = true)
            )
        val previousDrm = lastChannelWasDrm
        val isDrmTransition = previousDrm != null && previousDrm != nextIsDrm
        val isDrmToDrmOnLowRam = isLowRamOrAmlogic && previousDrm == true && nextIsDrm
        lastChannelWasDrm = nextIsDrm

        audioEnhancer.updateSettings(
            voiceBoost = preferences.voiceEnhancementEnabled,
            volumeLevelling = preferences.volumeLevellingEnabled
        )

        // Reset to global quality + audio priority on channel change
        player.trackSelectionParameters = PlayerTrackAndAspectHelper.applyQualityAndAudioPreferences(
            base = player.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .build(),
            quality = preferences.defaultQuality,
            audioPriorityOrder = preferences.audioPriorityOrder
        )

        val prepareAndPlay: (ExoPlayer) -> Unit = { p ->
            val mediaItem = buildMediaItem(channel)
            OmniDiagnosticsLogger.log(
                "PLAYER",
                "Tune #${channel.channelNumber} ${channel.name} (drm=$nextIsDrm, hlsPref=$useHlsFallback, l3=$useWidevineL3Fallback, mime=${mediaItem.localConfiguration?.mimeType ?: "auto"})"
            )
            p.setMediaItem(mediaItem)
            p.prepare()
            p.playWhenReady = true
            startStallWatchdog()
        }

        // On Amlogic/low-RAM TVs (e.g. Mi TV), switching between codecs or back-to-back Widevine L1
        // channels on the SAME frame exhausts the single `OMX.amlogic.avc.decoder.awesome.secure`
        // slot. Stopping cleanly and giving the HAL 180-220 ms prevents DECODER_INIT_FAILED!
        if (isDrmTransition || isDrmToDrmOnLowRam) {
            val releaseDelayMs = if (isDrmTransition) 220L else 180L
            OmniDiagnosticsLogger.log(
                "PLAYER",
                "Codec release (transition=$isDrmTransition, nextDrm=$nextIsDrm, wait=${releaseDelayMs}ms)"
            )
            player.stop()
            player.clearMediaItems()
            if (isLowRamOrAmlogic) {
                transitionJob = scope.launch {
                    delay(releaseDelayMs)
                    val livePlayer = exoPlayer ?: return@launch
                    if (currentChannel?.id != channel.id) return@launch
                    prepareAndPlay(livePlayer)
                }
                return
            }
        }

        prepareAndPlay(player)
    }

    private fun buildMediaItem(channel: Channel): MediaItem {
        val rawUrl = if (useHlsFallback) {
            buildHlsFallbackUrl(channel.streamUrl) ?: channel.streamUrl
        } else {
            channel.streamUrl
        }
        val (originalStreamUrl, streamHeaders) = splitUrlAndPipeHeaders(rawUrl)
        activeStreamHeaders = streamHeaders

        // Use fresh pre-resolved redirect URL when Fast Channel Switching warmed this neighbor
        val warmResolved = if (!useHlsFallback) preloader.getWarmResolvedUrl(originalStreamUrl) else null
        val cleanStreamUrl = warmResolved ?: originalStreamUrl
        if (warmResolved != null) {
            OmniDiagnosticsLogger.log("PRELOAD", "HIT redirect URL for #${channel.channelNumber} ${channel.name}")
        }

        val builder = MediaItem.Builder()
            .setUri(Uri.parse(cleanStreamUrl))
            .setMediaId(channel.id)

        val urlLower = cleanStreamUrl.lowercase()
        val origLower = originalStreamUrl.lowercase()
        val resolvedMime = when {
            skipForcedMimeFallback -> ""
            useHlsFallback && urlLower.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8
            channel.mimeType.isNotBlank() && !useHlsFallback -> channel.mimeType
            origLower.contains("/live/mpd/") || urlLower.contains(".mpd") -> MimeTypes.APPLICATION_MPD
            urlLower.contains(".m3u8") || origLower.contains("/live/") || urlLower.contains("/render.m3u8") ->
                MimeTypes.APPLICATION_M3U8
            else -> ""
        }
        if (resolvedMime.isNotBlank()) {
            builder.setMimeType(resolvedMime)
        }

        // IMPORTANT: NEVER force a 20s targetOffsetMs on arbitrary IPTV HLS streams — many only have
        // a 9–15s sliding window, causing `BEHIND_LIVE_WINDOW` errors every few seconds!
        // Only apply a deeper live offset on JioTV's known slow `/HLSPartner/` streams.
        if (origLower.contains("/hlspartner/") || urlLower.contains("/hlspartner/")) {
            builder.setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(30_000L)
                    .build()
            )
        }

        if (!useHlsFallback && channel.drmLicenseUrl.isNotBlank()) {
            val (cleanLicenseUrl, licenseHeaders) = splitUrlAndPipeHeaders(channel.drmLicenseUrl)
            val drmUuid = when {
                channel.drmLicenseType.contains("clearkey", ignoreCase = true) -> C.CLEARKEY_UUID
                channel.drmLicenseType.contains("widevine", ignoreCase = true) ||
                    resolvedMime == MimeTypes.APPLICATION_MPD -> C.WIDEVINE_UUID
                else -> null
            }
            if (drmUuid != null && cleanLicenseUrl.isNotBlank()) {
                val drmBuilder = MediaItem.DrmConfiguration.Builder(drmUuid)
                    .setLicenseUri(cleanLicenseUrl)
                    .setForceDefaultLicenseUri(true)
                    .setMultiSession(true)
                if (licenseHeaders.isNotEmpty()) {
                    drmBuilder.setLicenseRequestHeaders(licenseHeaders)
                }
                builder.setDrmConfiguration(drmBuilder.build())
            }
        }

        return builder.build()
    }

    private fun buildHlsFallbackUrl(streamUrl: String): String? {
        val mpdRegex = Regex("""^(https?://[^/]+)/live/mpd/([0-9]+)(?:\?.*)?$""", RegexOption.IGNORE_CASE)
        val match = mpdRegex.find(streamUrl.substringBefore('|')) ?: return null
        return "${match.groupValues[1]}/live/${match.groupValues[2]}.m3u8"
    }

    private fun splitUrlAndPipeHeaders(raw: String): Pair<String, Map<String, String>> {
        val idx = raw.indexOf('|')
        if (idx < 0) return raw.trim() to emptyMap()
        val url = raw.substring(0, idx).trim()
        val headerPart = raw.substring(idx + 1).trim()
        val headers = mutableMapOf<String, String>()
        headerPart.split('&').forEach { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = pair.substring(0, eq).trim()
                val v = runCatching {
                    java.net.URLDecoder.decode(pair.substring(eq + 1).trim(), "UTF-8")
                }.getOrDefault(pair.substring(eq + 1).trim())
                if (k.isNotEmpty() && v.isNotEmpty()) headers[k] = v
            }
        }
        return url to headers
    }

    fun setSessionQualityOverride(quality: VideoQuality?) {
        val player = exoPlayer ?: return
        _playbackState.update { it.copy(activeQualityOverride = quality) }
        val target = quality ?: currentPreferences.defaultQuality
        player.trackSelectionParameters = PlayerTrackAndAspectHelper.applyQualityAndAudioPreferences(
            base = player.trackSelectionParameters,
            quality = target,
            audioPriorityOrder = currentPreferences.audioPriorityOrder
        )
    }

    fun selectAudioTrack(option: AudioTrackOption) {
        val player = exoPlayer ?: return
        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val targetGroup = groups.getOrNull(option.groupIndex) ?: return

        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(TrackSelectionOverride(targetGroup.mediaTrackGroup, option.trackIndex))
            .build()
    }

    fun selectSubtitleTrack(option: SubtitleTrackOption?) {
        val player = exoPlayer ?: return
        if (option == null) {
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .build()
            _playbackState.update { it.copy(subtitlesDisabled = true) }
            return
        }

        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val targetGroup = groups.getOrNull(option.groupIndex) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(targetGroup.mediaTrackGroup, option.trackIndex))
            .build()
        _playbackState.update { it.copy(subtitlesDisabled = false) }
    }

    fun togglePlayPause() {
        val player = exoPlayer ?: return
        if (player.isPlaying) {
            player.pause()
        } else {
            player.play()
        }
    }

    fun seekBy(deltaMs: Long) {
        val player = exoPlayer ?: return
        if (!player.isCurrentMediaItemSeekable) return
        val dur = player.duration
        val maxPos = if (dur > 0 && dur != C.TIME_UNSET) dur else Long.MAX_VALUE
        val target = (player.currentPosition + deltaMs).coerceIn(0L, maxPos)
        player.seekTo(target)
    }

    fun retryCurrentChannel() {
        val channel = currentChannel ?: return
        playChannel(channel, currentPreferences)
    }

    fun stopPlayback(fromLifecycle: Boolean = false) {
        retryJob?.cancel()
        transitionJob?.cancel()
        stallWatchdogJob?.cancel()
        deferredColdStart = null
        wasStoppedByLifecycle = fromLifecycle && currentChannel != null
        currentChannel = null
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
    }

    fun trimMemory() {
        preloader.clear()
    }

    fun release() {
        retryJob?.cancel()
        transitionJob?.cancel()
        stallWatchdogJob?.cancel()
        preloader.clear()
        internetWatch.stop()
        currentChannel = null
        releasePlayerOnly()
    }

    /**
     * Lightweight 3s watchdog that catches silent mid-stream freezes on low-end Amlogic TVs
     * (e.g. Sun TV HD stuck in STATE_BUFFERING or frozen frame with no onPlayerError fired).
     * 1st recovery: silent seekToDefaultPosition() + prepare().
     * 2nd recovery (if still stuck on JioTV MPD): clean rebuild straight to crisp non-DRM HD HLS.
     */
    private fun startStallWatchdog() {
        stallWatchdogJob?.cancel()
        stallWatchdogJob = scope.launch {
            while (true) {
                delay(3_000L)
                val ch = currentChannel ?: break
                val p = exoPlayer ?: break
                if (isOffline || _playbackState.value.errorMessage != null) continue
                if (!p.playWhenReady) {
                    bufferingStartedAtMs = 0L
                    lastProgressAtMs = 0L
                    continue
                }

                val now = System.currentTimeMillis()
                val stalled = when (p.playbackState) {
                    Player.STATE_BUFFERING -> {
                        lastProgressAtMs = 0L
                        if (bufferingStartedAtMs == 0L) bufferingStartedAtMs = now
                        (now - bufferingStartedAtMs) >= 12_000L
                    }
                    Player.STATE_READY -> {
                        bufferingStartedAtMs = 0L
                        val pos = p.currentPosition
                        if (pos != lastProgressPosMs || lastProgressAtMs == 0L) {
                            lastProgressPosMs = pos
                            lastProgressAtMs = now
                            false
                        } else {
                            (now - lastProgressAtMs) >= 10_000L
                        }
                    }
                    else -> false
                }

                if (stalled) {
                    bufferingStartedAtMs = 0L
                    lastProgressAtMs = 0L
                    stallRecoveryCount++
                    val hasHlsAlt = !useHlsFallback && buildHlsFallbackUrl(ch.streamUrl) != null
                    if (stallRecoveryCount == 1) {
                        OmniDiagnosticsLogger.log("WATCHDOG", "Stall #1 on #${ch.channelNumber} ${ch.name} -> live edge re-sync")
                        p.seekToDefaultPosition()
                        p.prepare()
                        p.playWhenReady = true
                    } else if (hasHlsAlt) {
                        OmniDiagnosticsLogger.log("WATCHDOG", "Stall #$stallRecoveryCount on #${ch.channelNumber} ${ch.name} -> switching to HD HLS")
                        useHlsFallback = true
                        stallRecoveryCount = 0
                        releasePlayerOnly()
                        delay(if (isLowRamOrAmlogic) 450L else 150L)
                        if (currentChannel?.id != ch.id) break
                        val rebuilt = buildPlayer(currentPreferences).also {
                            exoPlayer = it
                            _activePlayerFlow.value = it
                        }
                        rebuilt.setMediaItem(buildMediaItem(ch))
                        rebuilt.prepare()
                        rebuilt.playWhenReady = true
                    } else if (stallRecoveryCount <= 3) {
                        OmniDiagnosticsLogger.log("WATCHDOG", "Stall #$stallRecoveryCount on #${ch.channelNumber} ${ch.name} -> re-preparing")
                        p.seekToDefaultPosition()
                        p.prepare()
                        p.playWhenReady = true
                    }
                }
            }
        }
    }

    private fun releasePlayerOnly() {
        audioEnhancer.release()
        exoPlayer?.removeListener(playerListener)
        exoPlayer?.release()
        exoPlayer = null
        _activePlayerFlow.value = null
        trackSelector = null
    }

    private val playerListener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            audioEnhancer.attachAudioSession(
                sessionId = audioSessionId,
                voiceBoost = currentPreferences.voiceEnhancementEnabled,
                volumeLevelling = currentPreferences.volumeLevellingEnabled
            )
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val p = exoPlayer
            val seekable = p != null && p.isCurrentMediaItemSeekable && p.duration > 5_000L
            _playbackState.update { state ->
                if (state.isPlaying == isPlaying && state.isSeekable == seekable) state
                else state.copy(isPlaying = isPlaying, isSeekable = seekable)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val p = exoPlayer
            val seekable = p != null && p.isCurrentMediaItemSeekable && p.duration > 5_000L
            val buffering = playbackState == Player.STATE_BUFFERING
            _playbackState.update { state ->
                val nextErr = if (playbackState == Player.STATE_READY) null else state.errorMessage
                val nextRetry = if (playbackState == Player.STATE_READY) 0 else state.retryAttempt
                if (state.isBuffering == buffering &&
                    state.isSeekable == seekable &&
                    state.errorMessage == nextErr &&
                    state.retryAttempt == nextRetry
                ) {
                    state
                } else {
                    state.copy(
                        isBuffering = buffering,
                        isSeekable = seekable,
                        errorMessage = nextErr,
                        retryAttempt = nextRetry
                    )
                }
            }
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            val p = exoPlayer
            val seekable = p != null && p.isCurrentMediaItemSeekable && p.duration > 5_000L
            _playbackState.update { state ->
                if (state.isSeekable == seekable) state else state.copy(isSeekable = seekable)
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            _playbackState.update { state ->
                val info = state.videoInfo
                if (info.width == videoSize.width &&
                    info.height == videoSize.height &&
                    info.pixelWidthHeightRatio == videoSize.pixelWidthHeightRatio
                ) {
                    state
                } else {
                    state.copy(
                        videoInfo = info.copy(
                            width = videoSize.width,
                            height = videoSize.height,
                            pixelWidthHeightRatio = videoSize.pixelWidthHeightRatio
                        )
                    )
                }
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val audioList = mutableListOf<AudioTrackOption>()
            val subtitleList = mutableListOf<SubtitleTrackOption>()

            val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
            audioGroups.forEachIndexed { gIdx, group ->
                for (tIdx in 0 until group.length) {
                    if (!group.isTrackSupported(tIdx)) continue
                    val format = group.getTrackFormat(tIdx)
                    val lang = format.language?.takeIf { it.isNotBlank() } ?: "und"
                    audioList += AudioTrackOption(
                        id = "aud_${gIdx}_${tIdx}",
                        groupIndex = gIdx,
                        trackIndex = tIdx,
                        label = formatAudioLabel(format, lang, tIdx),
                        languageCode = lang,
                        channelCount = format.channelCount.coerceAtLeast(2),
                        isSelected = group.isTrackSelected(tIdx)
                    )
                }
            }

            val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
            var anySubtitleSelected = false
            textGroups.forEachIndexed { gIdx, group ->
                for (tIdx in 0 until group.length) {
                    if (!group.isTrackSupported(tIdx)) continue
                    val format = group.getTrackFormat(tIdx)
                    val selected = group.isTrackSelected(tIdx)
                    if (selected) anySubtitleSelected = true
                    val lang = format.language?.takeIf { it.isNotBlank() } ?: "und"
                    subtitleList += SubtitleTrackOption(
                        id = "sub_${gIdx}_${tIdx}",
                        groupIndex = gIdx,
                        trackIndex = tIdx,
                        label = formatSubtitleLabel(format, lang, tIdx),
                        languageCode = lang,
                        isSelected = selected
                    )
                }
            }

            val activeVideoBitrate = tracks.groups
                .asSequence()
                .filter { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
                .flatMap { group ->
                    (0 until group.length).asSequence()
                        .filter { group.isTrackSelected(it) }
                        .map { group.getTrackFormat(it).bitrate }
                }
                .maxOrNull()
                ?.takeIf { it > 0 } ?: 0

            val subDisabled = !anySubtitleSelected
            _playbackState.update { state ->
                if (state.audioTracks == audioList &&
                    state.subtitleTracks == subtitleList &&
                    state.subtitlesDisabled == subDisabled &&
                    state.videoInfo.bitrateBps == activeVideoBitrate
                ) {
                    state
                } else {
                    state.copy(
                        audioTracks = audioList,
                        subtitleTracks = subtitleList,
                        subtitlesDisabled = subDisabled,
                        videoInfo = state.videoInfo.copy(bitrateBps = activeVideoBitrate)
                    )
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val channel = currentChannel
            if (channel == null && error.errorCode == PlaybackException.ERROR_CODE_TIMEOUT) {
                OmniDiagnosticsLogger.log("PLAYER", "Ignored detach timeout after stop (${error.message})")
                return
            }
            val errorDetail = buildErrorDetail(error)
            OmniDiagnosticsLogger.log(
                "PLAYER_ERR",
                "#${channel?.channelNumber ?: -1} ${channel?.name.orEmpty()} code=${error.errorCodeName} detail=$errorDetail"
            )

            // 1. Silent BEHIND_LIVE_WINDOW recovery (standard Media3 recommendation — fixes IPTV popups every few seconds!)
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && channel != null) {
                val now = System.currentTimeMillis()
                if (now - lastBehindLiveAtMs > 15_000L) {
                    behindLiveRecoveries = 0
                }
                lastBehindLiveAtMs = now
                behindLiveRecoveries++
                if (behindLiveRecoveries <= 5) {
                    OmniDiagnosticsLogger.log("PLAYER", "Silent BEHIND_LIVE_WINDOW recovery #$behindLiveRecoveries -> seekToDefaultPosition()")
                    val player = exoPlayer
                    if (player != null) {
                        player.seekToDefaultPosition()
                        player.prepare()
                        player.playWhenReady = true
                        return
                    }
                }
            }

            // 1b. Silent fresh-playlist recovery for expired live HLS segments (HTTP 404 on non-DRM IPTV streams)
            val errHttpStatus = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            val errIsMpd = channel != null && (
                channel.mimeType == MimeTypes.APPLICATION_MPD ||
                    channel.streamUrl.contains("/live/mpd/", ignoreCase = true) ||
                    channel.drmLicenseUrl.isNotBlank()
                )
            if (error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS &&
                errHttpStatus == 404 &&
                channel != null &&
                !errIsMpd
            ) {
                val now = System.currentTimeMillis()
                if (now - lastLive404AtMs > 20_000L) {
                    live404Recoveries = 0
                }
                lastLive404AtMs = now
                live404Recoveries++
                if (live404Recoveries <= 1) {
                    OmniDiagnosticsLogger.log("PLAYER", "Silent live HLS 404 recovery #$live404Recoveries -> seekToDefaultPosition()")
                    val player = exoPlayer
                    if (player != null) {
                        player.seekToDefaultPosition()
                        player.prepare()
                        player.playWhenReady = true
                        return
                    }
                }
            }

            if (isOffline || !internetWatch.isNetworkConnected()) {
                isOffline = true
                retryJob?.cancel()
                _playbackState.update {
                    it.copy(
                        isBuffering = true,
                        errorMessage = "No internet connection — will resume automatically when Wi-Fi returns."
                    )
                }
                return
            }

            val attempt = _playbackState.value.retryAttempt + 1
            val maxRetries = currentPreferences.maxRetryCount
            val isDrmError = error.errorCodeName.contains("DRM", ignoreCase = true)
            val isParsingError = error.errorCodeName.contains("PARSING", ignoreCase = true)
            val isDecoderInitError = error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                error.errorCodeName.contains("DECODER_INIT", ignoreCase = true) ||
                error.cause?.message?.contains("Decoder init failed", ignoreCase = true) == true
            val isSecureDecoderError = error.cause?.message?.contains(".secure", ignoreCase = true) == true
            val httpStatus = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            val isHttpServerFailure = httpStatus != null && (httpStatus >= 500 || httpStatus == 404)
            val isMpdChannel = channel != null &&
                (channel.mimeType == MimeTypes.APPLICATION_MPD ||
                    channel.streamUrl.contains("/live/mpd/", ignoreCase = true) ||
                    channel.drmLicenseUrl.isNotBlank())

            var rebuildPlayerBeforeRetry = false

            // Quality-preserving recovery order (never jump straight to blurry Widevine L3 SD!):
            // 1. Widevine L1 clean ExoPlayer rebuild (fixes Amlogic busy `.secure` slot at FULL 1080p HD!)
            // 2. Non-DRM HD HLS fallback (`/live/<id>.m3u8` — crisp 720p/1080p without Widevine L3 SD cap!)
            // 3. Widevine L3 non-secure decoder (LAST RESORT only if both L1 rebuild and HLS fail)
            // 4. Software/compatibility decoder fallback
            val recoveryNote = when {
                channel != null && isMpdChannel && (isSecureDecoderError || isDecoderInitError) &&
                    !l1RebuildAttempted && !useHlsFallback && !useWidevineL3Fallback -> {
                    l1RebuildAttempted = true
                    rebuildPlayerBeforeRetry = true
                    "Resetting HD decoder (Widevine L1)..."
                }
                channel != null && isMpdChannel && !useHlsFallback &&
                    (isHttpServerFailure || isDrmError || isDecoderInitError || attempt >= 2) &&
                    buildHlsFallbackUrl(channel.streamUrl) != null -> {
                    useHlsFallback = true
                    rebuildPlayerBeforeRetry = isDecoderInitError
                    "Switching to HD HLS stream..."
                }
                channel != null && isMpdChannel && (isSecureDecoderError || isDecoderInitError || isDrmError) &&
                    !useWidevineL3Fallback -> {
                    useWidevineL3Fallback = true
                    rebuildPlayerBeforeRetry = true
                    "Trying backup SD mode (L3) — try 'Prefer HLS' in Settings for HD..."
                }
                channel != null && isDecoderInitError && !forceSoftwareVideoFallback -> {
                    forceSoftwareVideoFallback = true
                    rebuildPlayerBeforeRetry = true
                    "Switching to compatibility decoder..."
                }
                channel != null && isParsingError && !skipForcedMimeFallback -> {
                    skipForcedMimeFallback = true
                    "Retrying with auto-detected stream format..."
                }
                else -> "Reconnecting ($attempt/$maxRetries)..."
            }

            if (attempt <= maxRetries && channel != null) {
                _playbackState.update {
                    it.copy(
                        isBuffering = true,
                        retryAttempt = attempt,
                        errorMessage = "$recoveryNote\n$errorDetail"
                    )
                }
                retryJob?.cancel()
                retryJob = scope.launch {
                    val isInstantFallback = rebuildPlayerBeforeRetry ||
                        (attempt == 1 && (useHlsFallback || l1RebuildAttempted || skipForcedMimeFallback))
                    val backoffMs = if (isInstantFallback) {
                        350L
                    } else {
                        (attempt * 1_200L).coerceAtMost(3_000L)
                    }
                    delay(backoffMs)
                    val ch = currentChannel ?: return@launch
                    val activePlayer = if (rebuildPlayerBeforeRetry) {
                        val halReleaseMs = if (isLowRamOrAmlogic) 450L else 150L
                        OmniDiagnosticsLogger.log("PLAYER", "Rebuilding ExoPlayer cleanly (l1Retry=$l1RebuildAttempted, hls=$useHlsFallback, l3=$useWidevineL3Fallback, halWait=${halReleaseMs}ms)")
                        releasePlayerOnly()
                        delay(halReleaseMs)
                        if (currentChannel?.id != ch.id) return@launch
                        buildPlayer(currentPreferences).also {
                            exoPlayer = it
                            _activePlayerFlow.value = it
                        }
                    } else {
                        exoPlayer ?: return@launch
                    }
                    activePlayer.setMediaItem(buildMediaItem(ch))
                    activePlayer.prepare()
                    activePlayer.playWhenReady = true
                }
            } else {
                _playbackState.update {
                    it.copy(
                        isBuffering = false,
                        errorMessage = "Stream unavailable.\n$errorDetail\nPress Retry or switch channels."
                    )
                }
            }
        }
    }

    private fun buildErrorDetail(error: PlaybackException): String {
        val cause = error.cause
        return if (cause is HttpDataSource.InvalidResponseCodeException) {
            val code = cause.responseCode
            val rawBody = runCatching {
                String(cause.responseBody, Charsets.UTF_8)
                    .replace(Regex("<[^>]*>"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
            }.getOrDefault("")
            val serverTail = if (rawBody.isBlank() && code >= 500) {
                EmbeddedJioTvGoService.logTail.value
                    .lines()
                    .lastOrNull {
                        it.contains("err", ignoreCase = true) ||
                            it.contains("500", ignoreCase = true) ||
                            it.contains("fail", ignoreCase = true) ||
                            it.contains("no mpd", ignoreCase = true)
                    }
                    ?.trim()
                    .orEmpty()
            } else {
                ""
            }
            val snippet = (rawBody.ifBlank { serverTail }).take(140)
            val hint = when (code) {
                403 -> " (try turning off VPN if geo-blocked)"
                500 -> " (server error — if using a VPN, try turning it off)"
                else -> ""
            }
            if (snippet.isNotBlank()) {
                "HTTP $code$hint\n$snippet"
            } else {
                "HTTP $code$hint"
            }
        } else {
            val msg = cause?.message?.take(120).orEmpty()
            val friendlyCode = error.errorCodeName.replace("ERROR_CODE_", "").replace('_', ' ')
            if (msg.isNotBlank()) "$friendlyCode\n$msg" else friendlyCode
        }
    }

    private fun formatAudioLabel(format: Format, lang: String, index: Int): String {
        val known = AppLanguage.entries.firstOrNull { it.isoCode.equals(lang, true) }
        val langName = known?.let { "${it.displayName} (${it.nativeName})" }
            ?: format.label
            ?: if (lang == "und") "Audio Track ${index + 1}" else lang.uppercase()
        val chSuffix = when (format.channelCount) {
            6 -> " • 5.1"
            8 -> " • 7.1"
            else -> ""
        }
        return "$langName$chSuffix"
    }

    private fun formatSubtitleLabel(format: Format, lang: String, index: Int): String {
        val known = AppLanguage.entries.firstOrNull { it.isoCode.equals(lang, true) }
        return known?.displayName
            ?: format.label
            ?: if (lang == "und") "Subtitles ${index + 1}" else lang.uppercase()
    }
}

/**
 * One-shot wrapper around [DefaultHttpDataSource] that immediately serves a pre-warmed
 * manifest from [ChannelPreloader] when available, then passes all subsequent reads
 * (segments and live playlist refreshes) directly through to the network.
 */
@OptIn(UnstableApi::class)
private class WarmManifestDataSource(
    private val upstream: DataSource,
    private val preloader: ChannelPreloader
) : DataSource {
    private var activeSource: DataSource? = null
    private val listeners = mutableListOf<TransferListener>()

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        if (dataSpec.position == 0L && dataSpec.length == C.LENGTH_UNSET.toLong()) {
            val warm = preloader.consumeWarmManifest(dataSpec.uri.toString())
            val bytes = warm?.manifestBytes
            if (bytes != null && bytes.isNotEmpty()) {
                val mem = ByteArrayDataSource(bytes)
                listeners.forEach { mem.addTransferListener(it) }
                activeSource = mem
                return mem.open(dataSpec.withUri(Uri.parse(warm.resolvedUrl)))
            }
        }
        activeSource = upstream
        return upstream.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        activeSource?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

    override fun getUri(): Uri? = activeSource?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        activeSource?.responseHeaders ?: emptyMap()

    override fun close() {
        activeSource?.close()
        activeSource = null
    }
}
