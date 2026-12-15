package com.nuvio.tv.ui.screens.player

import android.app.Activity
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import com.nuvio.tv.core.player.BitrateAwareLoadControl
import com.nuvio.tv.core.player.LastPlaybackDiagnostics
import com.nuvio.tv.core.debrid.DirectDebridResolver
import com.nuvio.tv.core.debrid.DirectDebridStreamPreparer
import com.nuvio.tv.core.cloud.CloudLibraryPlaybackContext
import com.nuvio.tv.core.cloud.CloudLibraryPlaybackProgressStore
import com.nuvio.tv.core.cloud.CloudLibraryPlaybackSessionStore
import com.nuvio.tv.core.cloud.CloudLibraryRepository
import com.nuvio.tv.core.plugin.PluginManager
import com.nuvio.tv.core.tracking.TrackingMediaReference
import com.nuvio.tv.core.tracking.TrackingScrobbleCoordinator
import com.nuvio.tv.core.torrent.TorrentService
import com.nuvio.tv.data.local.AutoSkipSegmentType
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.data.local.MpvHardwareDecodeMode
import com.nuvio.tv.data.local.NextEpisodeThresholdMode
import com.nuvio.tv.data.local.AudioDelayRouteDataStore
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import com.nuvio.tv.data.local.DeviceLocalPlayerPreferences
import com.nuvio.tv.data.local.StreamLinkCacheDataStore
import com.nuvio.tv.core.streams.StreamBadgeMatcher
import com.nuvio.tv.data.local.StreamBadgeSettingsDataStore
import com.nuvio.tv.data.local.BingeGroupCacheDataStore
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.data.mediaserver.ServerPlayback
import com.nuvio.tv.data.mediaserver.ServerStreams
import com.nuvio.tv.data.repository.ParentalGuideRepository
import com.nuvio.tv.data.repository.PlaybackIssueErrorInput
import com.nuvio.tv.data.repository.PlaybackIssueReportRepository
import com.nuvio.tv.data.repository.SkipIntroRepository
import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.data.repository.EpisodeMappingEntry
import com.nuvio.tv.data.repository.TraktEpisodeMappingService
import com.nuvio.tv.domain.model.Subtitle
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.MetaRepository
import com.nuvio.tv.domain.repository.StreamRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import androidx.media3.session.MediaSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.nuvio.tv.core.util.withAppLocale
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class PlayerRuntimeController(
    context: Context,
    internal val watchProgressRepository: WatchProgressRepository,
    internal val metaRepository: MetaRepository,
    internal val streamRepository: StreamRepository,
    internal val addonRepository: AddonRepository,
    internal val pluginManager: PluginManager,
    internal val subtitleRepository: com.nuvio.tv.domain.repository.SubtitleRepository,
    internal val parentalGuideRepository: ParentalGuideRepository,
    internal val trackingScrobbleCoordinator: TrackingScrobbleCoordinator,
    internal val traktEpisodeMappingService: TraktEpisodeMappingService,
    internal val skipIntroRepository: SkipIntroRepository,
    internal val playerSettingsDataStore: PlayerSettingsDataStore,
    internal val deviceLocalPlayerPreferences: DeviceLocalPlayerPreferences,
    internal val streamLinkCacheDataStore: StreamLinkCacheDataStore,
    internal val streamBadgeSettingsDataStore: StreamBadgeSettingsDataStore,
    internal val bingeGroupCacheDataStore: BingeGroupCacheDataStore,
    internal val layoutPreferenceDataStore: com.nuvio.tv.data.local.LayoutPreferenceDataStore,
    internal val episodeShufflePlayback: com.nuvio.tv.core.player.EpisodeShufflePlayback,
    internal val watchedItemsPreferences: com.nuvio.tv.data.local.WatchedItemsPreferences,
    internal val trackPreferenceDataStore: com.nuvio.tv.data.local.TrackPreferenceDataStore,
    internal val audioDelayRouteDataStore: AudioDelayRouteDataStore,
    internal val torrentService: TorrentService,
    internal val torrentSettings: com.nuvio.tv.core.torrent.TorrentSettings,
    internal val tmdbService: com.nuvio.tv.core.tmdb.TmdbService,
    internal val tmdbMetadataService: com.nuvio.tv.core.tmdb.TmdbMetadataService,
    internal val tmdbSettingsDataStore: com.nuvio.tv.data.local.TmdbSettingsDataStore,
    internal val directDebridResolver: DirectDebridResolver,
    internal val youTubeStreamResolver: com.nuvio.tv.core.streams.YouTubeStreamResolver,
    internal val directDebridStreamPreparer: DirectDebridStreamPreparer,
    internal val cloudLibraryRepository: CloudLibraryRepository,
    internal val cloudPlaybackProgressStore: CloudLibraryPlaybackProgressStore,
    internal val cloudPlaybackSessionStore: CloudLibraryPlaybackSessionStore,
    internal val streamBadgePresentation: com.nuvio.tv.core.streams.StreamBadgePresentation,
    internal val playbackIssueReportRepository: PlaybackIssueReportRepository,
    internal val tvRecommendationManager: com.nuvio.tv.core.recommendations.TvRecommendationManager,
    internal val serverPlayback: ServerPlayback,
    internal val serverStreams: ServerStreams,
    internal val party: com.nuvio.tv.core.party.PartyRepository,
    internal val profileId: Int,
    savedStateHandle: SavedStateHandle,
    internal val scope: CoroutineScope
) {

    /** Resolved once so every `context.getString(...)` here follows the app language. */
    internal val context: Context = context.withAppLocale()

    companion object {
        private val CONVERTIBLE_DV_PROFILES = setOf("5", "7")
        internal const val TAG = "PlayerViewModel"
        internal const val SWITCH_TRACE_TAG = "SwitchTrace"
        internal const val SWITCH_TRACE_ENABLED = false
        internal const val TRACK_FRAME_RATE_GRACE_MS = 1500L
        internal const val FIRST_FRAME_TIMEOUT_MS = 12_000L
        // Stall watchdog: re-seeks past the buffered edge if bufferedPosition stops
        // advancing during STATE_BUFFERING. Fires before OkHttp's readTimeout.
        internal const val STALL_WATCHDOG_THRESHOLD_MS = 15_000L
        internal const val STALL_WATCHDOG_POLL_INTERVAL_MS = 1_000L
        internal const val MAX_TIMEOUT_RECOVERY_ATTEMPTS = 2
        internal const val ADDON_SUBTITLE_TRACK_ID_PREFIX = "nuvio-addon-sub:"
    }

    internal data class PendingAudioSelection(
        val language: String?,
        val name: String?,
        val streamUrl: String
    )

    internal data class RememberedTrackSelection(
        val language: String?,
        val name: String?,
        val trackId: String? = null,
        val indexHint: Int? = null,
        val languageIndexHint: Int? = null,
        val isForcedHint: Boolean? = null
    )

    internal sealed class RememberedSubtitleSelection {
        data object Disabled : RememberedSubtitleSelection()
        data class Internal(
            val track: RememberedTrackSelection
        ) : RememberedSubtitleSelection()
        data class Addon(
            val id: String,
            val url: String,
            val language: String,
            val addonName: String
        ) : RememberedSubtitleSelection()
    }

    internal data class TrackPreference(
        val audio: RememberedTrackSelection? = null,
        val subtitle: RememberedSubtitleSelection? = null
    )

    internal data class PendingEngineSwitchTrackPreference(
        val streamUrl: String,
        val preference: TrackPreference,
        val sourceEngine: InternalPlayerEngine
    )

    internal data class ExplicitSubtitleSelectionForEngineSwitch(
        val streamUrl: String,
        val selection: RememberedSubtitleSelection
    )

    internal val navigationArgs = PlayerNavigationArgs.from(savedStateHandle)
    internal var autoSourceRecovery: PlayerAutoSourceRecovery? = null
    internal var sourceRecoveryPickerError: String? = null
    internal var playerInitializationJob: Job? = null
    internal val initialStreamUrl: String = navigationArgs.streamUrl
    internal val title: String = navigationArgs.title
    internal val streamName: String? = navigationArgs.streamName
    internal val year: String? = navigationArgs.year
    internal val headersJson: String? = navigationArgs.headersJson
    internal val contentId: String? = navigationArgs.contentId
    internal val contentType: String? = navigationArgs.contentType
    internal val contentName: String? = navigationArgs.contentName
    internal val poster: String? = navigationArgs.poster
    internal val backdrop: String? = navigationArgs.backdrop
    internal val logo: String? = navigationArgs.logo
    internal val videoId: String? = navigationArgs.videoId
    internal val initialSeason: Int? = navigationArgs.initialSeason
    internal val initialEpisode: Int? = navigationArgs.initialEpisode
    internal val initialEpisodeTitle: String? = navigationArgs.initialEpisodeTitle
    internal val launchStartedAtElapsedMs: Long? = navigationArgs.launchStartedAtMs
    internal val rememberedAudioLanguage: String? = navigationArgs.rememberedAudioLanguage
    internal val rememberedAudioName: String? = navigationArgs.rememberedAudioName
    internal val cloudSessionToken: String? = navigationArgs.cloudSessionToken
    internal val mediaSourceFactory = PlayerMediaSourceFactory(context.applicationContext).apply {
        onStreamRedirected = { requestedUrl, resolvedUrl -> handleStreamRedirect(requestedUrl, resolvedUrl) }
    }

    // The file rate is the only one every container reports, so the playhead is placed in the
    // file by how far through it is rather than by any declared bitrate.
    private val vodCachePlayheadBytesProvider: () -> Long = {
        val timeline = playbackTimeline.value
        val sizeBytes = currentVideoSize ?: 0L
        if (timeline.duration > 0L && sizeBytes > 0L && timeline.currentPosition > 0L) {
            (sizeBytes.toDouble() * timeline.currentPosition / timeline.duration).toLong()
        } else {
            0L
        }
    }

    init {
        PlayerMediaSourceFactory.vodCachePlayheadBytesProvider = vodCachePlayheadBytesProvider
    }

    // Closed on exit (stopAndRelease) or when the ViewModel is cleared, whichever comes first.
    private val playerSession = com.nuvio.tv.core.player.PlayerSessionTracker.open()

    internal var currentVideoHash: String? = navigationArgs.videoHash
    internal var currentVideoSize: Long? = navigationArgs.videoSize
    internal var currentFilename: String? = navigationArgs.filename
        ?: streamFilenameFromUrl(initialStreamUrl)
    internal var currentAddonName: String? = navigationArgs.addonName
    internal var currentAddonLogo: String? = navigationArgs.addonLogo
    internal var currentStreamDescription: String? = navigationArgs.streamDescription
    internal var contentLanguage: String? = navigationArgs.contentLanguage
    internal var currentVideoCodec: String? = null
    internal var currentVideoWidth: Int? = null
    internal var currentVideoHeight: Int? = null
    internal var currentVideoBitrate: Int? = null
    internal var currentStreamUrl: String
    internal var reportedServerUrl: String? = null
    internal var serverAudioChosenByUser = false
    internal var currentStreamResponseHeaders: Map<String, String> = emptyMap()
    internal var currentStreamCacheKey: String? = null
    internal var currentStreamMimeType: String?
    internal var currentHeaders: Map<String, String>
    internal var streamSubtitles: List<Subtitle> = emptyList()

    init {
        val initialPlaybackRequest = PlayerMediaSourceFactory.normalizePlaybackRequest(
            initialStreamUrl,
            PlayerMediaSourceFactory.parseHeaders(headersJson)
        )
        currentStreamUrl = initialPlaybackRequest.url
        currentStreamMimeType = PlayerMediaSourceFactory.inferMimeType(
            url = initialPlaybackRequest.url,
            filename = currentFilename,
            responseHeaders = currentStreamResponseHeaders
        )
        currentHeaders = initialPlaybackRequest.headers
        streamSubtitles = StreamSidecarSubtitles.forUrl(initialStreamUrl)
            .ifEmpty { StreamSidecarSubtitles.forUrl(currentStreamUrl) }
    }

    fun getCurrentStreamUrl(): String = currentStreamUrl
    fun getCurrentHeaders(): Map<String, String> = currentHeaders

    fun stopAndRelease() {
        leavePartyPlayback()
        // NuvioTv-Clean: an answer still waiting on the scene card's "Undo" is sent now
        runCatching { commitPendingCleanStreamAnswer() }
        // Cache counters only reach the card on a natural finish, so capture them when the user exits too.
        val diagnostics = lastPlaybackDiagnosticsForReport
        if (diagnostics.timestampMs > 0L) {
            // Only a profile 5 or 7 source that actually converted counts; every other playback
            // still runs the bridge self-test and would otherwise stamp a conversion that never ran.
            val converted = diagnostics.dv7DoviSuccess > 0 &&
                diagnostics.dvSourceProfile in CONVERTIBLE_DV_PROFILES
            val updated = diagnostics.copy(
                vodCacheStats = mediaSourceFactory.vodCacheStatsLabel(context),
                dvConvertEndedAtMs = if (converted) {
                    System.currentTimeMillis()
                } else {
                    diagnostics.dvConvertEndedAtMs
                }
            )
            lastPlaybackDiagnosticsForReport = updated
            scope.launch {
                runCatching { playerSettingsDataStore.setLastPlaybackDiagnostics(updated) }
            }
        }
        mediaSourceFactory.logVodCacheStats()
        releaseProcessWideReferences()
        mediaSourceFactory.evictCachedSession()
        releasePlayer()
        playerSession.close()
    }

    // These are process wide, so without this the exited player stays reachable until the next one
    // replaces them; the identity checks keep a player that has already started from losing its own.
    private fun releaseProcessWideReferences() {
        if (PlayerMediaSourceFactory.vodCachePlayheadBytesProvider === vodCachePlayheadBytesProvider) {
            PlayerMediaSourceFactory.vodCachePlayheadBytesProvider = null
        }
        val ownAllocator = _loadControl?.allocator
        if (ownAllocator != null && NuvioExoPlayerPerformanceHelper.liveAllocator === ownAllocator) {
            NuvioExoPlayerPerformanceHelper.liveAllocator = null
        }
    }

    internal var currentVideoId: String? = videoId
    internal var currentSeason: Int? = initialSeason
    internal var currentEpisode: Int? = initialEpisode
    internal var currentEpisodeTitle: String? = initialEpisodeTitle

    internal val _uiState = MutableStateFlow(
        PlayerUiState(
            title = title,
            contentName = contentName,
            currentStreamName = streamName,
            currentStreamUrl = currentStreamUrl,
            currentStreamInfoHash = navigationArgs.infoHash,
            currentStreamFileIdx = navigationArgs.fileIdx,
            currentStreamAddonName = navigationArgs.addonName,
            currentStreamDescription = navigationArgs.streamDescription,
            releaseYear = year,
            contentType = contentType,
            backdrop = backdrop,
            logo = logo,
            showLoadingOverlay = true,
            currentSeason = currentSeason,
            currentEpisode = currentEpisode,
            currentVideoId = currentVideoId,
            currentEpisodeTitle = currentEpisodeTitle
        )
    )
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            _uiState
                .map { it.isPlaying }
                .distinctUntilChanged()
                .collect { isPlaying ->
                    com.nuvio.tv.core.recommendations.TvRecommendationManager.isPlaybackActive.value = isPlaying
                }
        }
    }

    internal fun consumePendingExitReason() {
        _uiState.update { it.copy(pendingExitReason = null) }
    }

    internal val _playbackTimeline = MutableStateFlow(PlaybackTimelineState())
    val playbackTimeline: StateFlow<PlaybackTimelineState> = _playbackTimeline.asStateFlow()

    internal val liveWatchClock = LivePlaybackWatchClock()
    internal var livePlaybackLatched: Boolean = false
    internal var mpvDurationGrowth = LivePlaybackUiPolicy.DurationGrowth()

    internal fun updatePlaybackTimeline(
        currentPosition: Long = _playbackTimeline.value.currentPosition,
        duration: Long = _playbackTimeline.value.duration,
        bufferedPosition: Long = _playbackTimeline.value.bufferedPosition,
        isLive: Boolean = _playbackTimeline.value.isLive,
        watchedDurationMs: Long = _playbackTimeline.value.watchedDurationMs
    ) {
        if (_uiState.value.isLive != isLive) {
            _uiState.update { it.copy(isLive = isLive) }
        }
        _playbackTimeline.update {
            it.copy(
                currentPosition = currentPosition.coerceAtLeast(0L),
                duration = duration.coerceAtLeast(0L),
                bufferedPosition = bufferedPosition.coerceAtLeast(0L),
                isLive = isLive,
                watchedDurationMs = watchedDurationMs.coerceAtLeast(0L)
            )
        }
    }

    internal fun publishPlaybackTimeline(
        currentPosition: Long,
        duration: Long,
        bufferedPosition: Long,
        playerReportsLive: Boolean,
        isPlaying: Boolean
    ) {
        livePlaybackLatched = LivePlaybackUiPolicy.nextLiveLatch(
            playerReportsLive = playerReportsLive,
            previouslyLatched = livePlaybackLatched
        )
        val isLive = LivePlaybackUiPolicy.isLivePlayback(
            playerReportsLive = playerReportsLive,
            contentType = contentType.takeUnless { com.nuvio.tv.reshaped.livetv.LiveTvPlaybackRegistry.isCatchup(currentStreamUrl) }, // Nuvio RS hook: Live TV catch-up seeks like a film
            latchedLive = livePlaybackLatched
        )
        val watched = liveWatchClock.watchedDurationMs(
            isLive = isLive,
            isPlaying = isPlaying,
            nowElapsedMs = android.os.SystemClock.elapsedRealtime()
        )
        updatePlaybackTimeline(
            currentPosition = currentPosition,
            duration = duration,
            bufferedPosition = bufferedPosition,
            isLive = isLive,
            watchedDurationMs = watched
        )
    }

    internal fun resetPlaybackTimeline() {
        livePlaybackLatched = false
        mpvDurationGrowth = LivePlaybackUiPolicy.DurationGrowth()
        liveWatchClock.reset()
        pendingPreviewSeekPosition = null
        if (_uiState.value.isLive) {
            _uiState.update { it.copy(isLive = false) }
        }
        _playbackTimeline.value = PlaybackTimelineState()
    }

    internal var _exoPlayer: ExoPlayer? = null
    val exoPlayer: ExoPlayer?
        get() = _exoPlayer
    @Volatile var videoAspectRatio: Float = 0f
    @Volatile var exoPlayerView: androidx.media3.ui.PlayerView? = null
    internal var _loadControl: DefaultLoadControl? = null
    internal var playbackSpeedAwareAudioSink: PlaybackSpeedAwareAudioSink? = null
    // Nuvio RS hook: Arc sound/picture format handling state (see PlayerFormatsHooks.kt).
    internal var formatsActiveForCurrentPlayback: Boolean = false
    internal val playbackRecoveryGate = PlaybackRecoveryGate()
    internal var playbackRecoveryJob: Job? = null
    internal var formatsRecoveryBudgetUrl: String = ""
    internal var formatsRecoveryCountForCurrentStream: Int = 0
    internal var currentAudioPassthroughPolicy: com.nuvio.tv.core.player.AudioPassthroughPolicy? = null
    internal var surroundResolveInputs: SurroundResolveInputs? = null
    internal var lastAppliedSurroundResolve: SurroundResolveResult? = null
    internal var lastAppliedSurroundHdmi: AudioChainProbe.HdmiPlugSnapshot? = null
    internal val preferFfmpegAudioStreamUrls: MutableSet<String> = mutableSetOf()
    internal val iecFailureStrikes: MutableMap<String, Int> = mutableMapOf()
    internal val iecOffStreamUrls: MutableSet<String> = mutableSetOf()
    internal var lastBitstreamOutputReading: Pair<androidx.media3.common.PlaybackException, BitstreamOutputReading?>? = null
    internal var knownAudioOutputDeviceIds: Set<Int> = emptySet()
    internal var passthroughReturnCheckJob: Job? = null
    internal val passthroughReturnRebuilds: MutableMap<String, Int> = mutableMapOf()
    internal var busyOutputCheckJob: Job? = null
    internal var busyOutputCheckStreamUrl: String? = null
    internal val busyOutputReturnRebuilds: MutableMap<String, Int> = mutableMapOf()
    internal var tunnelDeadClockSignature: String? = null
    internal val tunnelingDisabledStreamUrls: MutableSet<String> = mutableSetOf()
    internal var tunnelStallStrike: PlayerTunnelAvSyncPolicy.StallStrike? = null
    internal var isTunnelingActiveForCurrentPlayback: Boolean = false
    internal var tunnelAvSyncWatchdogJob: Job? = null
    internal var lastOutputChangeForTunnelMs: Long = 0L
    internal var formatsVideoDecoderName: String? = null
    internal var currentAudioPathDescription: String? = null
    internal var isAudioOutputBypassing: Boolean = false
    internal var losslessAudioDefaultAppliedForStream: Boolean = false
    internal var persistedAudioPreferenceSeenForStream: Boolean = false

    internal var progressJob: Job? = null
    internal var vodTelemetryJob: Job? = null
    internal var firstFrameWatchdogJob: Job? = null
    internal var stallWatchdogJob: Job? = null
    internal var seekSourceLogJob: Job? = null
    internal var hideControlsJob: Job? = null
    internal var hideSeekOverlayJob: Job? = null
    internal var watchProgressSaveJob: Job? = null
    internal var seekProgressSyncJob: Job? = null
    internal var frameRateProbeJob: Job? = null
    internal var frameRateProbeToken: Long = 0L
    internal val afrPreflightGate = AfrPreflightGate()
    internal var hideAspectRatioIndicatorJob: Job? = null
    internal var hideStreamSourceIndicatorJob: Job? = null
    internal var partyRateNudge: Float? = null
    internal var partyPreviousKey: String? = null
    internal var hidePlayerEngineSwitchInfoJob: Job? = null
    internal var hideSubtitleDelayOverlayJob: Job? = null
    internal var subtitleAutoSyncLoadJob: Job? = null
    internal var automaticSubtitleSyncJob: Job? = null // AutoSync hook
    /** mpv: the add-on subtitle download and sub-add in flight, which AutoSync lets land first. */
    internal var mpvAddonSubtitleSelectionJob: Job? = null // AutoSync hook
    /** ExoPlayer sidecar path: external addon cues without setMediaSource (preserves buffer). */
    internal var sidecarSubtitleJob: Job? = null
    internal var sidecarGenerationCounter: Long = 0L // AutoSync hook
    internal var activeSidecarGeneration: Long = 0L // AutoSync hook
    internal var activeSidecarSubtitleKey: String? = null
    internal var sidecarTimedCues: List<androidx.media3.extractor.text.CuesWithTiming> = emptyList()
        set(value) {
            field = value
            subtitleCueTracker.setPrescannedTexts(
                value.flatMap { it.cues }.mapNotNull { it.text?.toString()?.takeIf(String::isNotBlank) }
            )
        }
    internal var lastSidecarCueSignature: Long? = null
    internal var exoSubtitleViewRef: WeakReference<androidx.media3.ui.SubtitleView>? = null
    /** Cancels previous TEXT-track bounce jobs when subtitle delay is adjusted repeatedly. */
    internal var subtitleTimingRefreshJob: Job? = null
    internal var nextEpisodeAutoPlayJob: Job? = null
    internal var debridResolveJob: Job? = null
    internal var stillWatchingPromptJob: Job? = null
    internal var startupLoadingReportJob: Job? = null
    internal var sourceStreamsJob: Job? = null
    internal var sourceBadgeJob: Job? = null
    internal var sourceFilterFullList: List<com.nuvio.tv.domain.model.Stream> = emptyList()
    internal var sourceBadgedAddonNames: Set<String> = emptySet()
    internal var sourceStreamsScope: kotlinx.coroutines.CoroutineScope? = null
    internal var episodeStreamsScope: kotlinx.coroutines.CoroutineScope? = null
    internal var episodeBadgeJob: Job? = null
    internal var sourceChipErrorDismissJob: Job? = null
    internal var sourceStreamsCacheRequestKey: String? = null
    internal var sourceStreamsFetchCompleted: Boolean = false
    internal var hostActivityRef: WeakReference<Activity>? = null
    internal var initialPlaybackStarted: Boolean = false
    internal var lastPlaybackDiagnosticsForReport: LastPlaybackDiagnostics =
        LastPlaybackDiagnostics.EMPTY
    internal var lastPlaybackIssueError: PlaybackIssueErrorInput? = null
    internal val playbackIssueReportRequestVersion = AtomicLong(0L)
    internal val playbackAnalyticsDiagnostics = PlayerPlaybackAnalyticsDiagnostics()
    internal val loadingDiagnosticEvents: ArrayDeque<PlayerLoadingDiagnosticEvent> = ArrayDeque()
    internal val loadingDiagnosticRawEventLines: ArrayDeque<String> = ArrayDeque()
    internal val pendingPlaybackRawEventLines: ArrayDeque<String> = ArrayDeque()
    internal var loadingDiagnosticsStartedAtMs: Long = 0L
    internal var currentLoadingPhase: String = "idle"
    internal var currentLoadingPhaseStartedAtMs: Long = 0L
    internal var currentLoadingMessageForReport: String? = null
    internal var currentLoadingProgressForReport: Float? = null
    internal var lastLoadingDiagnosticSignature: String = ""
    internal var startupPhaseSequence: Int = 0

    internal var lastSavedPosition: Long = 0L
    internal val saveThresholdMs = 5000L
    internal var hasMarkedCurrentEpisodeCompleted: Boolean = false
    internal var lastKnownDuration: Long = 0L

    internal var playbackStartedForParentalGuide = false
    internal var hasRenderedFirstFrame = false
    // Prevent the previous stream's end from completing the new stream.
    internal var endDetectionArmed = false
    // Ignore EOF until MPV has reported a non-EOF state for this stream.
    internal var mpvEofSeenClear = false
    internal var shouldEnforceAutoplayOnFirstReady = true

    internal var rebufferCount: Int = 0
    internal var rebufferTotalMs: Long = 0L
    internal var rebufferStartedAtMs: Long = 0L
    /** Back buffer (ms) currently in force, after the first-frame DV7/low-RAM resolution. */
    internal var effectiveBackBufferDurationMs: Int = 0
    /** Custom LoadControl for this playback (null when using stock); used to resolve the back buffer at first frame. */
    internal var currentBitrateAwareLoadControl: BitrateAwareLoadControl? = null
    /** Parallel chunk buffer overhead (MB) currently deducted from the target buffer size. */
    internal var currentParallelChunkOverheadMb: Int = 0
    /** Back buffer (ms) the user configured, captured at build to restore once DV7 status is known. */
    internal var configuredBackBufferMs: Int = 0
    internal var metaVideos: List<Video> = emptyList()
    internal var playbackShuffleState: com.nuvio.tv.core.player.PlaybackShuffleState? = null
    internal var cloudPlaybackContext: CloudLibraryPlaybackContext? =
        cloudPlaybackSessionStore.load(cloudSessionToken)
    internal var metaGenres: List<String> = emptyList()
    internal var metaCountry: String? = null
    internal var metaFetchJob: Job? = null
    internal var nextEpisodeVideo: Video? = null
    internal var nextEpisodePreloadJob: Job? = null
    internal var nextEpisodePreloadTriggered: Boolean = false
    internal var userPausedManually = false

    internal var isInBackground: Boolean = false
    internal var pendingBackgroundCrashRecovery: Boolean = false
    internal var backgroundCrashSavedPositionMs: Long = 0L

    internal var skipIntervals: List<SkipInterval> = emptyList()
    internal var chapterSkipIntervals: List<SkipInterval> = emptyList()
    internal var apiSkipIntervals: List<SkipInterval> = emptyList()
    internal var skipDetectionChapters: List<PlayerChapter> = emptyList()
    internal var skipChaptersComputedForDuration: Long = 0L
    internal var skipIntroEnabled: Boolean = true
    internal var parentalGuideEnabled: Boolean = false
    internal var autoSkipSegmentTypes: Set<AutoSkipSegmentType> = emptySet()
    internal var playerSettingsInitialized: Boolean = false
    internal var skipIntroFetchedKey: String? = null
    internal val autoSkippedIntervalKeys: MutableSet<String> = mutableSetOf()

    // NuvioTv-Clean: CleanStream scene skipping (see PlayerRuntimeControllerCleanStream.kt)
    internal var cleanSkips: List<com.nuvio.tv.core.cleanstream.CleanSkip> = emptyList()
    internal var cleanSkipsKey: String? = null
    internal var cleanMutedKey: String? = null
    internal var cleanLastSeekAt: Long = 0L
    internal var cleanPending: List<com.nuvio.tv.core.cleanstream.CleanSkip> = emptyList()
    internal var cleanContentKey: String? = null
    /** Loads (and, after a failure, reloads) the current title's skips. */
    internal var cleanSkipsFetchJob: kotlinx.coroutines.Job? = null
    /** Where the current title's skips came from (server, saved on the TV, or nowhere). */
    internal var cleanSkipsSource: com.nuvio.tv.core.cleanstream.SkipsSource = com.nuvio.tv.core.cleanstream.SkipsSource.SERVER
    /** A children's profile is paused on the next tick: the skips could not be loaded. */
    internal var cleanMissingSkipsPausePending: Boolean = false
    /** This profile was paused because the skips were missing (tell when they arrive). */
    internal var cleanPausedForMissingSkips: Boolean = false
    internal var cleanMarkStartMs: Long? = null
    internal var cleanShareJob: kotlinx.coroutines.Job? = null
    // The scene just marked, waiting for its kind to be chosen (start, end on the reference copy)
    internal var cleanPendingMark: Pair<Long, Long>? = null
    // AI muting: swear words the speech sync heard in the audio, as short mutes
    @Volatile internal var cleanAiMutes: List<com.nuvio.tv.core.cleanstream.CleanSkip> = emptyList()
    internal val cleanAiMuteSeen: MutableSet<String> = mutableSetOf()
    internal var cleanAiMuteStream: String? = null
    internal var cleanAiMutePolledAt: Long = 0L
    // Playback health for the sync report: loading pauses so far
    internal var cleanBufferingSince: Long = 0L
    internal var cleanBufferingCount: Int = 0
    // NuvioTv-Clean: where long loading pauses happened (a copy that stops at the same spot)
    internal val cleanStallPositions = mutableListOf<Long>()
    internal var cleanStallCounted: Boolean = false
    internal var cleanStallOffered: Boolean = false
    internal var cleanBufferingTotalMs: Long = 0L
    // Editor hints from hearing-impaired subtitles: looked for once per playback
    internal var cleanHintsStarted: Boolean = false
    // Subtitle language check: the shown "Arabic" subtitle must be in Arabic script
    internal var subLangGuardKey: String? = null
    internal var subLangGuardDone: Boolean = false
    internal val subLangGuardTried: MutableSet<String> = mutableSetOf()
    internal var subLangGuardArabic: Int = 0
    internal var subLangGuardLatin: Int = 0
    internal var subLangGuardVersion: Long = -1L
    // "Resumed from ... · Continue / Start over" (hides by itself after a few seconds)
    internal var cleanResumeOfferJob: kotlinx.coroutines.Job? = null
    // Editors: "Finished marking this film?" at 90 %, finished by itself at 95 %
    internal var cleanFinishAskJob: kotlinx.coroutines.Job? = null
    internal var cleanFinishLoadedKey: String? = null
    internal var cleanFinishAskedKey: String? = null
    internal var cleanFinishDeclinedKey: String? = null
    internal var cleanFinishDoneKey: String? = null
    // Editors: AI scene hints (PlayerRuntimeControllerCleanStreamAiHints.kt)
    internal var cleanAiKey: String? = null
    // NuvioTv-Clean: built-in subtitle switched back on after the player dropped it (per stream)
    internal var cleanSubtitleReselectStream: String? = null
    internal var cleanSubtitleReselectCount: Int = 0
    internal val cleanAiFrames: MutableList<com.nuvio.tv.core.cleanstream.AiFrame> = java.util.Collections.synchronizedList(mutableListOf())
    @Volatile internal var cleanAiBusy: Boolean = false
    // NuvioTv-Clean: a big-model look running on the side
    @Volatile internal var cleanAiBigBusy: Boolean = false
    @Volatile internal var cleanAiCheckMsTotal: Long = 0L
    @Volatile internal var cleanAiModelRuns: Int = 0
    @Volatile internal var cleanAiBlackFrames: Int = 0
    @Volatile internal var cleanAiFirstCheckAt: Long = 0L
    @Volatile internal var cleanAiDisabled: Boolean = false
    internal var cleanAiLastFrameAt: Long = 0L
    internal var cleanAiLastSentAt: Long = 0L
    internal var cleanAiLastSentSignature: String? = null
    @Volatile internal var cleanAiChecks: Int = 0
    @Volatile internal var cleanAiGrabFails: Int = 0
    // NuvioTv-Clean: what the AI saw, for the sync report (so "nothing found" can be told
    // apart from "couldn't see"): best exposed-part score, frames with faces, dark frames
    @Volatile internal var cleanAiBestExposed: Float = 0f
    @Volatile internal var cleanAiBestExposedLabel: String? = null
    @Volatile internal var cleanAiBestExposedAtMs: Long = 0L
    @Volatile internal var cleanAiFaceFrames: Int = 0
    @Volatile internal var cleanAiDarkFrames: Int = 0
    @Volatile internal var cleanAiExposedFrames: Int = 0
    internal val cleanAiColourSum = LongArray(3)
    // NuvioTv-Clean: the big model's second looks, for the sync report
    @Volatile internal var cleanAiBigLooks: Int = 0
    @Volatile internal var cleanAiBrightened: Int = 0
    @Volatile internal var cleanAiBigMsTotal: Long = 0L
    @Volatile internal var cleanAiBigBest: Float = 0f
    @Volatile internal var cleanAiBigBestLabel: String? = null
    @Volatile internal var cleanAiBigBestAtMs: Long = 0L
    @Volatile internal var cleanAiColourFrames: Int = 0
    /** A closer look: the next check comes sooner after a frame that looked suspicious. */
    @Volatile internal var cleanAiNextStepMs: Long = 3_000L
    // Subtitles tried after AutoSync failures for this video (PlayerRuntimeControllerSubtitleBestMatch.kt)
    internal var cleanSubTriesStream: String? = null
    internal val cleanSubTried: MutableSet<String> = mutableSetOf()
    // The editor's AI card (PlayerRuntimeControllerCleanStreamAiHints.kt)
    internal var cleanMarkDefaultKind: CleanStreamMarkKind = CleanStreamMarkKind.KISSING
    internal var cleanAiCardJob: kotlinx.coroutines.Job? = null
    internal var cleanAiCardQuietUntilMs: Long = 0L
    internal val cleanAiDismissed: MutableList<Pair<Long, Long>> = java.util.Collections.synchronizedList(mutableListOf())
    @Volatile internal var cleanAiWarned: Boolean = false
    // AI scenes other TVs found, placed on this copy (PlayerRuntimeControllerCleanStreamAiShared.kt)
    @Volatile internal var cleanSharedAiRaw: List<com.nuvio.tv.core.cleanstream.SharedAiScene> = emptyList()
    /** Placed on this copy, each with the shared scene it came from (to report it wrong). */
    @Volatile internal var cleanSharedAi: List<Pair<com.nuvio.tv.core.cleanstream.AiScene, com.nuvio.tv.core.cleanstream.SharedAiScene>> = emptyList()
    internal var cleanSharedAiJob: kotlinx.coroutines.Job? = null
    /** Shared scenes the viewer said were wrong in this playback (keys of the placed scenes). */
    internal val cleanSharedAiWrong: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())
    /** How the shared scenes were placed, for the sync report. */
    @Volatile internal var cleanSharedAiHow: String? = null
    // AI scenes found ahead of playback (PlayerRuntimeControllerCleanStreamAiScenes.kt)
    internal var cleanAiScanStream: String? = null
    internal var cleanAiScanJob: kotlinx.coroutines.Job? = null
    @Volatile internal var cleanAiScanPositionMs: Long = 0L
    @Volatile internal var cleanAiScenes: List<com.nuvio.tv.core.cleanstream.AiScene> = emptyList()
    internal val cleanAiSceneFrames: MutableList<com.nuvio.tv.core.cleanstream.AiSceneFrame> = java.util.Collections.synchronizedList(mutableListOf())
    @Volatile internal var cleanAiScanBufferedMs: Long = 0L
    @Volatile internal var cleanAiScanPlaying: Boolean = false
    /** From the screen (fallback): flagged kinds are blurred, nothing is skipped. */
    @Volatile internal var cleanAiScreenMode: Boolean = false
    /** NuvioTv-Clean: AI scenes the viewer said were not nudity (on-screen start/end), not blurred again. */
    internal val cleanAiNotScenes: MutableList<Pair<Long, Long>> = java.util.Collections.synchronizedList(mutableListOf())
    /** AI nudity scenes an adult chose "Hide it" for on the scene card (on-screen times): blurred. */
    internal val cleanAiHideScenes: MutableList<Pair<Long, Long>> = java.util.Collections.synchronizedList(mutableListOf())
    internal var cleanAiBlurStartedAt: Long? = null
    /** Which way the AI filter reads this film, for the sync report ("from the disk cache" / "from the screen"). */
    @Volatile internal var cleanAiFilterWay: String? = null
    @Volatile internal var cleanAiAvgReadMs: Long = 0L
    @Volatile internal var cleanAiSceneBrightened: Int = 0
    /** Body check (NudeNet) of pictures flagged as nudity or sex: looked at / cleared, for the report. */
    @Volatile internal var cleanAiBodyChecks: Int = 0
    @Volatile internal var cleanAiBodyCleared: Int = 0
    // NuvioTv-Clean: teaching the AI (editors' TVs; PlayerRuntimeControllerCleanStreamTeach.kt)
    internal val cleanTeachFrames: ArrayDeque<com.nuvio.tv.core.cleanstream.TeachFrame> = ArrayDeque()
    internal val cleanTeachWaiting: MutableList<com.nuvio.tv.core.cleanstream.TeachBag> = mutableListOf()
    internal val cleanTeachDone: MutableSet<String> = mutableSetOf()
    internal var cleanTeachLastBackgroundMs: Long = -1L
    @Volatile internal var cleanTeachSentCount: Int = 0
    // Until when an important Nuvio Clean message must not be replaced by a minor one
    internal var cleanImportantNoticeUntil: Long = 0L
    internal var cleanSubtitleMutes: List<com.nuvio.tv.core.cleanstream.CleanSkip> = emptyList()
    internal var cleanSubtitleSourceKey: String? = null
    /** NuvioTv-Clean: the subtitle-mute run in progress (a newer one cancels it). */
    internal var cleanMuteJob: kotlinx.coroutines.Job? = null
    // NuvioTv-Clean: mutes from the video's own English/Arabic subtitle text (CleanStreamEmbeddedMutes)
    @Volatile internal var cleanEmbeddedMutes: List<com.nuvio.tv.core.cleanstream.CleanSkip> = emptyList()
    internal var cleanEmbeddedMutesStream: String? = null
    internal val cleanEmbeddedSeen: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    internal var cleanEmbeddedTracks: String = ""
    internal var cleanEmbeddedWords: String? = null
    internal var cleanEmbeddedCheckedAt: Long = 0L
    @Volatile internal var cleanEmbeddedBusy: Boolean = false
    internal var cleanAiHintsPausedNoted: Boolean = false
    // Pictures the look-ahead reader got twice (the previous picture again), skipped as unknown
    @Volatile internal var cleanAiSamePictures: Int = 0
    /** NuvioTv-Clean: the newest screen picture the AI checked, 32 px wide, for the blur overlay. */
    @Volatile internal var cleanAiScreenSmall: android.graphics.Bitmap? = null
    @Volatile internal var cleanAiScreenSmallAt: Long = 0L
    /** NuvioTv-Clean: the AI's pictures remembered per film and copy (PlayerRuntimeControllerCleanStreamAiSaved). */
    @Volatile internal var cleanAiSavedKey: String? = null
    internal val cleanAiSavedPositions: MutableSet<Long> = java.util.Collections.synchronizedSet(HashSet())
    @Volatile internal var cleanAiSavedCount: Int = 0
    @Volatile internal var cleanAiSavedLastAt: Long = 0L
    @Volatile internal var cleanAiSentHintsSignature: String? = null
    // The AI reader is using the TV's video decoder now / the film dropped too many pictures meanwhile
    @Volatile internal var cleanAiReaderOnHardware: Boolean = false
    @Volatile internal var cleanAiHardwareDrops: Boolean = false
    /** NuvioTv-Clean: the AI filter stopped for this film because the film stuttered. */
    @Volatile internal var cleanAiStutterStopped: Boolean = false
    /** NuvioTv-Clean: the editors' AI hint checks run for this film / stopped because it stuttered. */
    @Volatile internal var cleanAiHintsActive: Boolean = false
    @Volatile internal var cleanAiHintsStutterStopped: Boolean = false
    internal var cleanDropWindowAt: Long = 0L
    internal var cleanDropWindowStart: Int = 0
    // Skips as the server sent them, before lining them up with this copy of the film
    internal var cleanSkipsRaw: List<com.nuvio.tv.core.cleanstream.CleanSkip> = emptyList()
    internal var cleanPendingRaw: List<com.nuvio.tv.core.cleanstream.CleanSkip> = emptyList()
    internal var cleanAlignKey: String? = null
    internal var cleanAlignJob: kotlinx.coroutines.Job? = null
    internal var cleanLocalRef: com.nuvio.tv.core.cleanstream.TimingRef? = null
    internal var cleanLocalRefKey: String? = null
    // Skips the viewer reported as wrong during this playback, and the "Wrong skip?" offer
    internal val cleanDisabledIds: MutableSet<String> = mutableSetOf()
    internal var cleanUndo: CleanStreamUndo? = null
    internal var cleanUndoJob: kotlinx.coroutines.Job? = null
    // Timing corrections for skips without a fingerprint, and the one that matched this copy
    internal var cleanCorrections: List<com.nuvio.tv.core.cleanstream.TimingCorrection> = emptyList()
    internal var cleanMatchedCorrectionMs: Long? = null
    // Typical automatic shift of the scenes without a fingerprint on this copy (see maybeAlignCleanStreamSkips)
    @Volatile internal var cleanAutoShiftMs: Long? = null
    // Dialogue quoted by skips without a fingerprint, and the English subtitle lines matched against it
    // The title the start-of-playback notice was last shown for
    internal var cleanStartNoticeKey: String? = null
    // Every subtitle the add-ons returned (also languages hidden from the list), and an English
    // subtitle fetched in the background when none of them is English (for timing and muting only)
    @Volatile internal var cleanAllAddonSubtitles: List<com.nuvio.tv.domain.model.Subtitle> = emptyList()
    @Volatile internal var cleanFallbackEnglish: com.nuvio.tv.domain.model.Subtitle? = null
    internal var cleanFallbackEnglishKey: String? = null
    // What Nuvio Clean did with this film's timing, for the "Send sync report" button
    internal val cleanDiagLines: java.util.ArrayDeque<String> = java.util.ArrayDeque()
    // "Review unconfirmed scenes": how long each was watched, which were asked about
    internal val cleanReviewWatched: MutableMap<String, Long> = mutableMapOf()
    internal val cleanReviewed: MutableSet<String> = mutableSetOf()
    // Unconfirmed scenes whose "Skip / Not a scene" question was answered or closed
    internal val cleanAskDone: MutableSet<String> = mutableSetOf()
    internal val cleanAskAnswered: MutableSet<String> = mutableSetOf()
    internal var cleanReviewLastPos: Long? = null
    internal var cleanReviewJob: kotlinx.coroutines.Job? = null
    internal var cleanAiBlurTimer: kotlinx.coroutines.Job? = null
    internal var cleanAiBlurTimerAt: Long = -1L
    /** An answer waiting on the scene card's "↩ Undo" (sent after a few seconds). */
    internal var cleanPendingAnswer: Pair<CleanStreamReviewPrompt, CleanStreamAnswer>? = null
    internal var cleanAnchors: List<com.nuvio.tv.core.cleanstream.DialogueAnchor> = emptyList()
    internal var cleanAnchorCuesKey: String? = null
    internal var cleanAnchorCues: List<com.nuvio.tv.core.cleanstream.SubtitleProfanity.Cue> = emptyList()
    internal var cleanTimingAtOpen: Long? = null
    // The AutoSync correction applied to a subtitle (stream URL, subtitle URL, timeline),
    // so strong-language muting follows the retimed subtitle, not the file's own times
    internal var cleanAutoSyncTimeline: Triple<String, String, com.nuvio.tv.ui.screens.player.autosync.AutoSyncTimelineRetimeResult>? = null
    internal var cleanPassthroughNoticeShown: Boolean = false
    internal var cleanMuteNoticeShown: Boolean = false
    // The speech-based subtitle sync's current model (stream URL, subtitle URL, model)
    @Volatile internal var cleanAudioSync: Triple<String, String, com.nuvio.tv.ui.screens.player.audiosync.SubtitleSyncModel>? = null
    // Downloaded once per subtitle and words, then re-timed whenever the sync changes
    internal var cleanSubtitleMutesRaw: List<com.nuvio.tv.core.cleanstream.CleanSkip> = emptyList()
    internal var cleanSubtitleMutesRawKey: String? = null
    internal var cleanRawCues: List<Pair<Long, Long>> = emptyList()
    internal var cleanRawCuesKey: String? = null
    internal var cleanLastAlignAt: Long = 0L
    internal var cleanAlignBaseKey: String? = null
    internal var lastActiveSkipType: String? = null
    internal var autoSubtitleSelected: Boolean = false
    internal var isUserExplicitSubtitleSelection: Boolean = false
    internal var lastSubtitlePreferredLanguage: String? = null
    internal var lastSubtitleSecondaryLanguage: String? = null
    internal var lastUseForcedSubtitles: Boolean? = null
    internal var pendingAddonSubtitleLanguage: String? = null
    internal var pendingAddonSubtitleTrackId: String? = null
    internal var pendingAudioSelectionAfterSubtitleRefresh: PendingAudioSelection? = null
    internal var rememberedTrackPreference: TrackPreference? = null
    internal var persistedTrackPreference: TrackPreference? = null
    internal var pendingEngineSwitchTrackPreference: PendingEngineSwitchTrackPreference? = null
    internal var explicitSubtitleSelectionForEngineSwitch: ExplicitSubtitleSelectionForEngineSwitch? = null
    internal var effectiveSubtitleSelectionForEngineSwitch: ExplicitSubtitleSelectionForEngineSwitch? = null
    internal var switchTraceSessionId: Long = 0L
    internal var switchTraceSequence: Long = 0L
    internal var subtitleDisabledByPersistedPreference: Boolean = false
    internal var subtitleAddonRestoredByPersistedPreference: Boolean = false
    internal var pendingRestoredAddonSubtitle: com.nuvio.tv.domain.model.Subtitle? = null
    internal var attachedAddonSubtitleKeys: Set<String> = emptySet()
    internal var hasScannedTextTracksOnce: Boolean = false
    internal var streamReuseLastLinkEnabled: Boolean = false
    internal var autoSwitchInternalPlayerOnErrorEnabled: Boolean = false
    internal var startupEngineFailoverTriggered: Boolean = false
    internal var runtimeInternalPlayerEngineOverride: InternalPlayerEngine? = null
    internal var resolvedAutoPlayerEngine: InternalPlayerEngine? = null
    internal var currentInternalPlayerEngine: InternalPlayerEngine = InternalPlayerEngine.EXOPLAYER
    internal var streamAutoPlayModeSetting: StreamAutoPlayMode = StreamAutoPlayMode.MANUAL
    internal var streamAutoPlayNextEpisodeEnabledSetting: Boolean = false
    internal var streamAutoPlayPreferBingeGroupForNextEpisodeSetting: Boolean = false
    internal var streamAutoPlayTimeoutSecondsSetting: Int = 10
    internal var preloadNextEpisodeSourcesSetting: Boolean = false
    internal var nextEpisodeThresholdModeSetting: NextEpisodeThresholdMode = NextEpisodeThresholdMode.PERCENTAGE
    internal var nextEpisodeThresholdPercentSetting: Float = 98f
    internal var nextEpisodeThresholdMinutesBeforeEndSetting: Float = 2f
    internal var stillWatchingEnabledSetting: Boolean = false
    internal var stillWatchingEpisodeThresholdSetting: Int =
        PlayerSettings.DEFAULT_STILL_WATCHING_EPISODE_THRESHOLD
    internal var mpvHi10pGnextSoftwareFallbackEnabledSetting: Boolean = false
    internal var mpvHardwareDecodeModeSetting: MpvHardwareDecodeMode = MpvHardwareDecodeMode.AUTO_SAFE
    internal var mpvPreferredAudioLanguages: List<String> = emptyList()
    internal var currentStreamBingeGroup: String? = navigationArgs.bingeGroup
    internal var recordedPluginPlayIdentity: String? = null
    // Per-device delay + current stream's behaviorHints.audioDelayMs + the user's tweak on that stream.
    internal var audioDelayParts: AudioDelayParts = AudioDelayParts().withStream(navigationArgs.audioDelayMs ?: 0, navigationArgs.audioDelayLanguage)
    internal var hasAppliedRememberedAudioSelection: Boolean = false
    internal var hasInitializedAudioAmplificationForSession: Boolean = false
    internal var hasInitializedCenterMixForSession: Boolean = false
    internal var rememberAudioDelayPerDeviceEnabled: Boolean = false
    internal var currentAudioOutputRoute: AudioOutputRoute? = null
    /** USB audio has no hardware A/V sync output, so tunneled playback is skipped while it plays. */
    internal var tunnelingBlockedByUsbAudio: Boolean = false
    internal var audioOutputRouteCallback: AudioDeviceCallback? = null
    internal var audioRouteChangeJob: Job? = null

    internal var lastBufferLogTimeMs: Long = 0L
    internal var pendingSeekFlush: Boolean = false
    internal var suppressBufferingUiForSeek: Boolean = false
    internal var isScrubbingModeActive: Boolean = false
    internal var seekBufferingUiJob: Job? = null
    internal var seekBufferingUiDeferred: Boolean = false
    internal val seekBufferingUiDelayMs = 1000L

    internal var lastVodTelemetryRefreshTimeMs: Long = 0L
    internal var cachedVodCacheLogState: String = "vod=warming"
    internal var bufferLogsEnabled: Boolean = false
    internal var lastProgressUiUpdateUptimeMs: Long = 0L
    internal var lastSkipIntervalEvaluationUptimeMs: Long = 0L
    internal var lastNextEpisodeEvaluationUptimeMs: Long = 0L
    internal var bufferLogJob: Job? = null
    internal val gainAudioProcessor = GainAudioProcessor()
    internal val nightModeAudioProcessor = NightModeAudioProcessor()
    internal var loudnessEnhancer: LoudnessEnhancer? = null
    internal var trackSelector: DefaultTrackSelector? = null
    internal var currentMediaSession: MediaSession? = null
    internal var mpvMediaSessionPlayer: MpvMediaSessionPlayer? = null
    internal var ffmpegAudioRenderer: FfmpegAudioRenderer? = null
    internal var mpvView: NuvioMpvSurfaceView? = null
    internal val subtitleCueTracker = SubtitleCueTracker()
    internal var mpvInitializationInProgress: Boolean = false
    internal var mpvMediaLoadPrepared: Boolean = false
    internal var mpvTrackRefreshJob: Job? = null
    internal var mpvTrackRefreshInProgress: Boolean = false
    /** The stream whose chapters [PlayerUiState.chapters] holds. */
    internal var mpvChaptersStreamUrl: String? = null
    internal var exoChapterLoadJob: Job? = null
    internal val mpvTrackRefreshGate = MpvTrackRefreshGate()
    internal var pendingMpvHardRestartOnNextAttach: Boolean = false
    internal var mpvEventRelay: MpvEventRelay? = null
    internal var mpvEventRelayEpoch: Long = 0
    internal var mpvSurfaceWaitTicks: Int = 0
    internal var mpvIdleActiveTicks: Int = 0
    internal var mpvStartupStallTicks: Int = 0
    internal var mpvStartupAbsoluteTicks: Int = 0
    internal var mpvLastDemuxerCacheSec: Double = 0.0
    internal var mpvActivePlaylistEntryId: Long? = null
    internal var mpvLastFileError: String? = null
    internal var mpvErrorRecoveryArmed: Boolean = false
    internal var mpvStableProgressResetJob: Job? = null
    @Volatile internal var mpvLastErrorLogLine: String? = null
    internal val mpvErrorHandlingInProgress = AtomicBoolean(false)
    internal var delayMpvResumeSeekUntilVideoTrack: Boolean = false
    internal var mpvDelayStartAfterAfrSwitch: Boolean = false
    internal var pauseOverlayJob: Job? = null
    internal val pauseOverlayDelayMs = 5000L
    internal val seekProgressSyncDebounceMs = 700L
    internal val audioDelayUs = AtomicLong(0L)
    internal val subtitleDelayUs = AtomicLong(0L)
    // Offset for embedded subtitles from the stream's audio source; never persisted.
    internal val streamSubtitleDelayUs = AtomicLong(0L)
    internal var pendingPreviewSeekPosition: Long?
        get() = _uiState.value.pendingPreviewSeekPosition
        set(value) {
            _uiState.update { state ->
                if (state.pendingPreviewSeekPosition == value) {
                    state
                } else {
                    state.copy(pendingPreviewSeekPosition = value)
                }
            }
        }
    internal var pendingResumeProgress: WatchProgress? = null
    internal var hasRetriedCurrentStreamAfter416: Boolean = false
    internal var isReleasingPlayer: Boolean = false
    internal var cachedDecoderPriority: Int = 1
    internal var hasTriedAudioPcmFallback: Boolean = false
    internal var pendingAudioPcmFallbackRebuild: Boolean = false
    internal var hasTriedDv7HevcFallback: Boolean = false
    internal var forceDv7ToHevc: Boolean = false
    internal var startupRetryCount: Int = 0
    internal var parsingErrorProbeAttempted: Boolean = false
    internal var hasRetriedCurrentStreamAfterUnexpectedNpe: Boolean = false
    internal var hasRetriedCurrentStreamAfterMediaPeriodHolderCrash: Boolean = false
    internal var timeoutRecoveryAttempts: Int = 0
    internal var errorRetryCount: Int = 0
    internal var consecutiveAutoPlayCount: Int = 0
    internal var errorRetryJob: Job? = null
    internal var stableProgressResetJob: Job? = null
    @Volatile internal var currentPlayerSettingsForReport: PlayerSettings = PlayerSettings()
    @Volatile internal var hasObservedPlayerSettings: Boolean = false

    internal val dv7ToHevcForcedStreamUrls: MutableSet<String> = mutableSetOf()
    // Streams where manual Convert-to-DV8.1 mode 2 failed to play, so the next
    // attempt is forced to libdovi mode 1 before falling back to HDR10 base layer.
    internal val dv7Mode1ForcedStreamUrls: MutableSet<String> = mutableSetOf()
    internal val vc1TrackSelectionBypassStreamUrls: MutableSet<String> = mutableSetOf()
    internal val safeAudioForcedStreamUrls: MutableSet<String> = mutableSetOf()
    internal val audioDisabledForcedStreamUrls: MutableSet<String> = mutableSetOf()
    internal var isMapDv7ToHevcActiveForCurrentPlayback: Boolean = false
    internal var isManualDv81Mode2ActiveForCurrentPlayback: Boolean = false
    internal var isExperimentalDv7ToDv81ActiveForCurrentPlayback: Boolean = false
    internal var isVc1TrackSelectionBypassActiveForCurrentPlayback: Boolean = false
    internal var isSafeAudioModeActiveForCurrentPlayback: Boolean = false
    internal var isAudioDisabledForCurrentPlayback: Boolean = false
    internal var hasAttemptedDv7ToDv81ForCurrentPlayback: Boolean = false
    internal var dv7ToDv81BridgeVersionForCurrentPlayback: String? = null
    internal var dv7ToDv81LastProbeReasonForCurrentPlayback: String? = null

    internal var playerInitializationStartedAtMs: Long = 0L
    internal var pendingSeekTelemetryRequestedAtMs: Long = 0L
    internal var pendingSeekTelemetryTargetMs: Long = -1L
    internal var pendingSeekTelemetryReadyAtMs: Long = 0L
    internal var pendingSeekTelemetryReadyLatencyMs: Long = -1L
    internal var pendingSeekTelemetryAwaitingFirstFrame: Boolean = false
    internal var pendingSeekTelemetryReadyAssumed: Boolean = false

    internal var currentScrobbleItem: TrackingMediaReference? = null
    internal var currentTraktEpisodeMapping: EpisodeMappingEntry? = null
    internal var currentTraktEpisodeMappingKey: String? = null
    internal var hasSentScrobbleStartForCurrentItem: Boolean = false
    internal var hasRequestedScrobbleStartForCurrentItem: Boolean = false
    internal var scrobbleStartRequestGeneration: Long = 0L
    internal var playbackPreparationJob: Job? = null
    internal var traktMappingJob: Job? = null
    internal var hasSentCompletionScrobbleForCurrentItem: Boolean = false

    internal var requestedUseLibassByUser: Boolean = false
    internal var libassPipelineOverrideForCurrentStream: Boolean? = null
    internal var activePlayerUsesLibass: Boolean = false
    internal var activeAssVideoEffect: com.nuvio.tv.libass.media.effect.AssVideoEffectAsync? = null
    internal var libassPipelineSwitchInFlight: Boolean = false
    internal var hasDetectedAssSsaTrackForCurrentStream: Boolean = false
    internal var libassPipelineDecisionStreamUrl: String? = null
    internal var torrentStreamJob: Job? = null
    internal var torrentStateObserverJob: Job? = null
    internal var isTorrentStream: Boolean = navigationArgs.infoHash != null && !initialStreamUrl.startsWith("http")
    internal var currentInfoHash: String? = navigationArgs.infoHash
    internal var currentFileIdx: Int? = navigationArgs.fileIdx
    internal var currentTorrentSources: List<String>? =
        navigationArgs.sourcesJson?.let { raw ->
            runCatching {
                val arr = org.json.JSONArray(raw)
                (0 until arr.length()).mapNotNull { i ->
                    arr.optString(i).takeIf { s -> s.isNotEmpty() }
                }
            }.getOrNull()?.takeIf { it.isNotEmpty() }
        }

    internal var currentStreamHasVideoTrack: Boolean = false
    internal var currentVideoTrackIsLikelyVc1: Boolean = false
    internal var currentVideoTrackMimeType: String? = null
    internal var currentVideoTrackCodecs: String? = null
    internal var currentVideoTrackWidth: Int = 0
    internal var currentVideoTrackHeight: Int = 0
    internal var currentVideoTrackBitrate: Int = -1
    internal var currentVideoTrackColorTransfer: Int? = null
    internal var currentVideoTrackSelected: Boolean = false
    internal var currentVideoTrackBestSupport: Int = C.FORMAT_UNSUPPORTED_TYPE
    internal var lastLoggedVideoTrackSignature: String? = null

    internal var episodeStreamsJob: Job? = null
    internal var episodeStreamsCacheRequestKey: String? = null
    internal val streamCacheKey: String?
        get() {
            val type = contentType?.lowercase()
            val vid = currentVideoId
            return if (type.isNullOrBlank() || vid.isNullOrBlank()) null else "$type|$vid"
        }

    init {
        // NOTE: Saved watch progress is loaded inside preparePlaybackBeforeStart()
        // via loadSavedProgressSuspend() — NOT here.  Loading it in the init block
        // was a fire-and-forget coroutine that raced against initializePlayer(),
        // causing the resume seek to be silently lost when ExoPlayer's STATE_READY
        // fired before the DB read completed.
        observeSubtitleSettings()
        if (contentType.equals("cloud", ignoreCase = true)) {
            initializeCloudPlaybackSequence()
        } else {
            fetchMetaDetails(contentId, contentType)
        }
        observeBlurUnwatchedEpisodes()
        observeEpisodeOptionsOverlayStyle()
        observeEpisodeWatchProgress()
        observeTorrentSettings()
        observeStreamBadgeSettings()
        observeDeviceLocalAspectMode()
        observeDeviceLocalTransparentLetterbox()
        observeDeviceLocalTunneledSurfaceFill()
        observePlayerStatsHud()
        observeStreamDelayTrackSelection()
    }

    // The stream delay hint can be scoped to a language: re-apply it whenever the selected tracks change.
    private fun observeStreamDelayTrackSelection() {
        scope.launch {
            _uiState
                .map { state ->
                    val audio = state.audioTracks.getOrNull(state.selectedAudioTrackIndex)
                    val subtitle = state.subtitleTracks.getOrNull(state.selectedSubtitleTrackIndex)
                    listOf(
                        audio != null, audio?.language,
                        subtitle != null, subtitle?.language,
                        state.selectedAddonSubtitle != null
                    )
                }
                .distinctUntilChanged()
                .collect { syncStreamDelayWithSelectedTracks() }
        }
    }

    private fun observeTorrentSettings() {
        scope.launch {
            torrentSettings.settings.collect { settings ->
                _uiState.update { it.copy(hideTorrentStats = settings.hideTorrentStats) }
            }
        }
    }

    private fun observeStreamBadgeSettings() {
        scope.launch {
            streamBadgeSettingsDataStore.settings.collect { settings ->
                _uiState.update {
                    it.copy(
                        showFileSizeBadges = settings.showFileSizeBadges,
                        showAddonLogo = settings.showAddonLogo,
                        streamBadgePlacement = settings.badgePlacement,
                        playerBadgeFilters = if (settings.showInPlayer) {
                            StreamBadgeMatcher.compile(settings.rules.forPlayer(settings.playerBadgeSource))
                        } else {
                            emptyList()
                        }
                    )
                }
            }
        }
    }

    fun onCleared() {
        autoSourceRecovery?.cancel()
        playerInitializationJob?.cancel()
        playerSession.close()
        stopServerPlayback()
        releasePlayer()
        stopTorrentStream()
        torrentService.shutdown()
        startupLoadingReportJob?.cancel()
        vodTelemetryJob?.cancel()
        mediaSourceFactory.shutdown()
        sourceChipErrorDismissJob?.cancel()
        sourceStreamsScope?.cancel()
        sourceStreamsScope = null
        episodeStreamsScope?.cancel()
        episodeStreamsScope = null
    }

}

internal fun PlayerRuntimeController.beginSwitchTraceSession(
    reason: String,
    targetEngine: InternalPlayerEngine?
) {
    switchTraceSessionId = System.currentTimeMillis()
    switchTraceSequence = 0L
    logSwitchTrace(
        stage = "session-begin",
        message = "reason=$reason sourceEngine=$currentInternalPlayerEngine targetEngine=$targetEngine"
    )
}

internal fun PlayerRuntimeController.logSwitchTrace(
    stage: String,
    message: String
) {
    if (!PlayerRuntimeController.SWITCH_TRACE_ENABLED) return
    if (switchTraceSessionId == 0L) {
        switchTraceSessionId = System.currentTimeMillis()
        switchTraceSequence = 0L
    }
    val sequence = ++switchTraceSequence
    val streamToken = currentStreamUrl.hashCode().toUInt().toString(16)
    Log.w(
        PlayerRuntimeController.SWITCH_TRACE_TAG,
        "sid=$switchTraceSessionId seq=$sequence stage=$stage engine=$currentInternalPlayerEngine streamToken=$streamToken $message"
    )
}
