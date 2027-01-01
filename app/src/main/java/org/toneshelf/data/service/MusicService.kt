package org.toneshelf.data.service

import org.toneshelf.data.model.supportsTrackLikes
import android.app.BackgroundServiceStartNotAllowedException
import android.app.ForegroundServiceStartNotAllowedException
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import org.toneshelf.data.service.player.MomentLoop
import org.toneshelf.data.stats.personalSource
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import org.toneshelf.PixelPlayerApplication
import org.toneshelf.MainActivity
import org.toneshelf.R
import org.toneshelf.data.diagnostics.AdvancedPerformanceDiagnostics
import org.toneshelf.data.model.PlayerInfo
import org.toneshelf.data.navidrome.NavidromeSongUri
import org.toneshelf.data.model.PlaybackQueueItemSnapshot
import org.toneshelf.data.model.PlaybackQueueSnapshot
import org.toneshelf.data.model.occurrence
import org.toneshelf.data.model.restoreWindow
import org.toneshelf.data.model.Song
import org.toneshelf.connect.isLinkSource
import org.toneshelf.data.preferences.PreviousButtonBehavior
import org.toneshelf.data.preferences.ThemePreferencesRepository
import org.toneshelf.data.preferences.UserPreferencesRepository
import org.toneshelf.data.repository.MusicRepository
import org.toneshelf.data.service.player.AudioDecoderPolicy
import org.toneshelf.data.service.player.DualPlayerEngine
import org.toneshelf.data.service.player.FadingPlayer
import org.toneshelf.data.service.player.MappingPlayer
import org.toneshelf.data.service.player.ChapterPlayer
import org.toneshelf.data.service.player.PreviousButtonPlayer
import org.toneshelf.data.service.player.TransitionController
import org.toneshelf.data.service.player.selectCanonicalCloudPlaybackUri
import org.toneshelf.data.vkmusic.VkMusic
import org.toneshelf.ui.glancewidget.ControlWidget4x2
import org.toneshelf.ui.glancewidget.PixelPlayerGlanceWidget
import org.toneshelf.ui.glancewidget.PlayerActions
import org.toneshelf.ui.glancewidget.PlayerInfoStateDefinition
import org.toneshelf.utils.AlbumArtUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import org.toneshelf.data.equalizer.EqualizerManager
import org.toneshelf.data.equalizer.ExternalAudioEffectSession
import org.toneshelf.data.model.WidgetThemeColors
import org.toneshelf.data.preferences.AlbumArtColorAccuracy
import org.toneshelf.data.preferences.AlbumArtPaletteStyle
import org.toneshelf.presentation.viewmodel.ColorSchemeProcessor
import androidx.compose.ui.graphics.toArgb
import org.toneshelf.ui.glancewidget.BarWidget4x1
import org.toneshelf.ui.glancewidget.GridWidget2x2
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import org.toneshelf.data.preferences.ThemePreference
import org.toneshelf.presentation.viewmodel.ColorSchemePair
import org.toneshelf.utils.ArtworkTransportSanitizer
import org.toneshelf.utils.MediaItemBuilder
import org.toneshelf.data.navidrome.NavidromeRepository
import org.toneshelf.di.AppScope
import org.toneshelf.presentation.viewmodel.ListeningStatsTracker
import kotlin.math.abs
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision

import javax.inject.Inject
import androidx.core.net.toUri

/**
 * Task removal must never tear down active playback when the user has opted into
 * background playback; in every other case the service should shut down cleanly
 * instead of lingering half-alive until the system reclaims it.
 */
internal fun shouldContinuePlaybackAfterTaskRemoved(
    hasForegroundPlaybackIntent: Boolean,
    keepPlayingInBackground: Boolean
): Boolean {
    return hasForegroundPlaybackIntent && keepPlayingInBackground
}

/**
 * A start only needs the temporary foreground placeholder when Android demands one:
 * an explicit startForegroundService() fallback (forced extra or a marked pending
 * start), or a media-button start that onCreate has not already promoted while
 * playback is not foreground yet. Plain startService() widget actions never do, so
 * they neither flash the placeholder nor stop the service afterwards.
 */
internal fun requiresTemporaryForegroundForStart(
    forcedForegroundStart: Boolean,
    pendingTemporaryForegroundStart: Boolean,
    isMediaButtonIntent: Boolean,
    startedTemporaryForegroundInOnCreate: Boolean,
    serviceAlreadyForeground: Boolean
): Boolean {
    return forcedForegroundStart ||
        pendingTemporaryForegroundStart ||
        (isMediaButtonIntent &&
            !startedTemporaryForegroundInOnCreate &&
            !serviceAlreadyForeground)
}

suspend fun loadArtworkBytesViaCoil(context: Context, uri: Uri): ByteArray? {
    val appContext = context.applicationContext
    val request = ImageRequest.Builder(appContext)
        .data(uri)
        .size(
            ArtworkTransportSanitizer.WIDGET_CONFIG.maxDimensionPx,
            ArtworkTransportSanitizer.WIDGET_CONFIG.maxDimensionPx,
        )
        .precision(Precision.INEXACT)
        .allowHardware(false)
        .memoryCachePolicy(CachePolicy.ENABLED)
        .networkCachePolicy(CachePolicy.ENABLED)
        .build()

    return runCatching {
        val drawable = appContext.imageLoader.execute(request).drawable ?: return@runCatching null
        val fallbackSizePx = ArtworkTransportSanitizer.WIDGET_CONFIG.maxDimensionPx
        val bitmap = drawable.toBitmap(
            width = drawable.intrinsicWidth.takeIf { it > 0 } ?: fallbackSizePx,
            height = drawable.intrinsicHeight.takeIf { it > 0 } ?: fallbackSizePx,
            config = Bitmap.Config.ARGB_8888,
        )
        val encodedBytes = ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)
            output.toByteArray()
        }
        ArtworkTransportSanitizer.sanitizeEncodedBytes(
            data = encodedBytes,
            config = ArtworkTransportSanitizer.WIDGET_CONFIG,
        )
    }.getOrElse { error ->
        Timber.tag("MusicService_PixelPlayer").w(error, "Artwork read failed via Coil for uri=%s", uri)
        null
    }
}


@androidx.annotation.OptIn(UnstableApi::class)
@AndroidEntryPoint
class MusicService : MediaSessionService() {

    @Inject
    lateinit var engine: DualPlayerEngine
    @Inject lateinit var chapterController: org.toneshelf.data.chapters.ChapterController
    @Inject
    lateinit var vkMusic: VkMusic
    @Inject
    lateinit var controller: TransitionController
    @Inject
    lateinit var musicRepository: MusicRepository
    @Inject
    lateinit var userPreferencesRepository: UserPreferencesRepository
    @Inject
    lateinit var themePreferencesRepository: ThemePreferencesRepository
    @Inject
    lateinit var equalizerManager: EqualizerManager
    @Inject
    lateinit var externalAudioEffectSession: ExternalAudioEffectSession
    @Inject
    lateinit var colorSchemeProcessor: ColorSchemeProcessor
    @Inject
    lateinit var replayGainManager: org.toneshelf.data.media.ReplayGainManager
    @Inject
    lateinit var navidromeRepository: NavidromeRepository
    @Inject
    lateinit var listeningStatsTracker: ListeningStatsTracker
    @Inject
    lateinit var sleepTimerSession: SleepTimerSession
    @Inject
    @AppScope
    lateinit var appScope: CoroutineScope

    private var userPlaybackSpeed = 1f

    // VK stream URL prefetch: keep the ±2 queue neighbours resolved so a track
    // switch plays instantly instead of waiting for an al_audio round trip.
    private var vkPrefetchTargets: List<String> = emptyList()
    private var vkPrefetchJob: Job? = null

    // ReplayGain volume-normalization state + logic, extracted to a standalone
    // component. Lazily built so the Hilt-injected engine/replayGainManager and the
    // service scope are ready before first use (first playback event).
    private val replayGainProcessor by lazy {
        ReplayGainProcessor(
            engine = engine,
            replayGainManager = replayGainManager,
            scope = serviceScope,
            currentSessionMediaItem = { mediaSession?.player?.currentMediaItem },
        )
    }

    private var favoriteSongIds = emptySet<String>()
    private var mediaSession: MediaSession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var keepPlayingInBackground = true
    private var isManualShuffleEnabled = false
    private var persistentShuffleEnabled = false
    private var previousButtonBehavior = PreviousButtonBehavior.DEFAULT
    private var previousMainThreadExceptionHandler: Thread.UncaughtExceptionHandler? = null
    private val sleepTimerController by lazy {
        SleepTimerController(
            engine = engine,
            session = sleepTimerSession,
            scope = serviceScope,
            alarmScheduler = AlarmManagerSleepTimerScheduler(this),
            sessionPlayer = { mediaSession?.player ?: engine.masterPlayer },
        )
    }
    private var playbackSnapshotPersistJob: Job? = null
    private var playbackSnapshotUnloadWriteJob: Job? = null
    private val playbackSnapshotItemCache =
        PlaybackSnapshotItemCache<PlaybackQueueItemSnapshot>()
    private var restoringSnapshot: PlaybackQueueSnapshot? = null
    private val isRestoringPlaybackSnapshot get() = restoringSnapshot != null
    private var shelf = org.toneshelf.library.ShelfOptions(fadeIn = 500, fadeOut = 500)
    private var suggestionsJob: Job? = null
    private var isPlaybackUnloadInProgress = false
    private val audioManager by lazy {
        getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    private var headsetReconnectCallback: AudioDeviceCallback? = null
    private var shouldResumeAfterHeadsetReconnect = false
    private var lastNoisyPauseRealtimeMs = 0L
    private var resumeOnHeadsetReconnectEnabled = false
    private var temporaryForegroundStartedInOnCreate = false
    private var temporaryForegroundNotificationVisible = false

    companion object {
        private const val TAG = "MusicService_PixelPlayer"
        const val NOTIFICATION_ID = 101
        const val ACTION_SLEEP_TIMER_EXPIRED = "com.lostf1sh.pixelplayeross.ACTION_SLEEP_TIMER_EXPIRED"
        const val EXTRA_FORCE_FOREGROUND_ON_START =
            "com.lostf1sh.pixelplayeross.extra.FORCE_FOREGROUND_ON_START"
        private const val PLAYBACK_SNAPSHOT_DEBOUNCE_MS = 1500L
        private const val FORCED_WIDGET_STATE_DEBOUNCE_MS = 250L
        private const val MEDIA_SESSION_BUTTON_DEBOUNCE_MS = 250L
        private const val DEFERRED_SERVICE_STARTUP_WORK_DELAY_MS = 1_000L
        private const val PAUSED_RESTORE_PREPARE_QUEUE_LIMIT = 50
        private val pendingTemporaryForegroundStarts = AtomicInteger(0)

        private const val APP_PACKAGE_PREFIX = "com.lostf1sh.pixelplayeross"
        private const val DEFAULT_STREAM_BUFFER_SIZE = 8 * 1024
        private const val WIDGET_ART_FAILURE_RETRY_MS = 30_000L
        private const val WIDGET_QUEUE_PREVIEW_LIMIT = 4
        private const val HEADSET_RECONNECT_RESUME_WINDOW_MS = 15_000L

        fun markPendingTemporaryForegroundStart() {
            pendingTemporaryForegroundStarts.incrementAndGet()
        }

        fun unmarkPendingTemporaryForegroundStart() {
            while (true) {
                val currentCount = pendingTemporaryForegroundStarts.get()
                if (currentCount <= 0) return
                if (pendingTemporaryForegroundStarts.compareAndSet(currentCount, currentCount - 1)) {
                    return
                }
            }
        }

        private fun consumePendingTemporaryForegroundStart(): Boolean {
            while (true) {
                val currentCount = pendingTemporaryForegroundStarts.get()
                if (currentCount <= 0) return false
                if (pendingTemporaryForegroundStarts.compareAndSet(currentCount, currentCount - 1)) {
                    return true
                }
            }
        }
    }

    private val playerSwapListener: (Player) -> Unit = { newPlayer ->
        publishMediaSessionPlayer(newPlayer, "Swapped MediaSession player to new instance.")
        replayGainProcessor.prepareForTransition(newPlayer)
        engine.trackSpeed.transition(newPlayer.currentMediaItem?.mediaId)
        applyPlaybackSpeed(newPlayer)
    }

    private val transitionDisplayPlayerListener: (Player) -> Unit = { displayPlayer ->
        publishMediaSessionPlayer(
            displayPlayer,
            "Published incoming crossfade player to MediaSession."
        )
        replayGainProcessor.prepareForTransition(displayPlayer)
        engine.trackSpeed.transition(displayPlayer.currentMediaItem?.mediaId)
        applyPlaybackSpeed(displayPlayer)
    }

    private val transitionFinishedListener: () -> Unit = {
        replayGainProcessor.onTransitionFinished()
    }

    private fun Player.unwrapPreviousButtonPlayer(): Player {
        return (this as? PreviousButtonPlayer)?.innerPlayer ?: this
    }

    private fun Player.unwrapMappingPlayer(): Player {
        return (this as? MappingPlayer)?.innerPlayer ?: this
    }

    private fun Player.unwrapFadingPlayer(): Player {
        return (this as? FadingPlayer)?.innerPlayer ?: this
    }

    /** Wraps an engine player for the session; [unwrapSessionPlayer] is its inverse. */
    private fun wrapSessionPlayer(player: Player): ChapterPlayer {
        val fadingPlayer = FadingPlayer(
            innerPlayer = player,
            scope = appScope,
            fadeInMs = { shelf.fadeIn.toLong() },
            fadeOutMs = { shelf.fadeOut.toLong() }
        )
        val mappingPlayer = MappingPlayer(
            innerPlayer = fadingPlayer,
            context = this
        )
        val previous = PreviousButtonPlayer(
            innerPlayer = mappingPlayer,
            behaviorProvider = { previousButtonBehavior }
        )
        return ChapterPlayer(previous, chapterController, { previousButtonBehavior }) { index ->
            getString(R.string.shelf_chapter_numbered, index + 1)
        }
    }

    private fun Player.unwrapSessionPlayer(): Player =
        ((this as? ChapterPlayer)?.innerPlayer ?: this).unwrapPreviousButtonPlayer().unwrapMappingPlayer().unwrapFadingPlayer()

    private fun publishMediaSessionPlayer(player: Player, logMessage: String) {
        val session = mediaSession ?: return
        val oldPlayer = session.player
        val unwrappedOld = oldPlayer.unwrapSessionPlayer()
        if (unwrappedOld !== player) {
            oldPlayer.removeListener(playerListener)
            unwrappedOld.removeListener(playerListener)
            val wrappedPlayer = wrapSessionPlayer(player)
            session.player = wrappedPlayer
            wrappedPlayer.addListener(playerListener)
            wrappedPlayer.onChaptersChanged()
        }

        Timber.tag("MusicService").d(logMessage)
        syncLocalListeningStatsFromPlayer(player)
        requestWidgetFullUpdate(force = true)
        refreshMediaSessionUi(session)
    }

    private fun syncLocalListeningStatsFromPlayer(
        player: Player = engine.masterPlayer,
        forceNewSession: Boolean = false
    ) {
        val mediaItem = player.currentMediaItem
        val songId = mediaItem?.mediaId?.takeIf { it.isNotBlank() }
        if (songId == null) {
            if (
                player.mediaItemCount == 0 ||
                player.playbackState == Player.STATE_IDLE ||
                player.playbackState == Player.STATE_ENDED
            ) {
                listeningStatsTracker.onPlaybackStopped()
            }
            return
        }

        val positionMs = player.currentPosition.coerceAtLeast(0L)
        val durationMs = player.duration
        val fallbackDurationMs = mediaItem.mediaMetadata.extras
            ?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION, 0L)
            ?: 0L

        if (forceNewSession) {
            listeningStatsTracker.onTrackChanged(
                songId = songId,
                positionMs = positionMs,
                durationMs = durationMs,
                fallbackDurationMs = fallbackDurationMs,
                isPlaying = player.isPlaying
            )
        } else {
            listeningStatsTracker.ensureSession(
                songId = songId,
                positionMs = positionMs,
                durationMs = durationMs,
                fallbackDurationMs = fallbackDurationMs,
                isPlaying = player.isPlaying
            )
        }
        val extras = mediaItem.mediaMetadata.extras
        if (!personalSource(songId, extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_FILE_PATH),
                extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI))) {
            listeningStatsTracker.excludeCurrentFromHistory()
        }
    }

    override fun onCreate() {
        val existingHandler = Thread.currentThread().uncaughtExceptionHandler
        previousMainThreadExceptionHandler = existingHandler
        Thread.currentThread().setUncaughtExceptionHandler { thread, throwable ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                throwable is ForegroundServiceStartNotAllowedException
            ) {
                Timber.tag(TAG).w(throwable, "Suppressed ForegroundServiceStartNotAllowedException from Media3 internal path")
            } else {
                existingHandler?.uncaughtException(thread, throwable)
            }
        }

        // Marked foreground-service starts (media buttons, and the widget's
        // startForegroundService() fallback) are promoted here, before super.onCreate(),
        // so Hilt injection and MediaSession setup cannot use up Android's FGS deadline.
        // Plain binds and plain startService() starts are never marked, so opening the
        // app does not flash the temporary placeholder notification.
        temporaryForegroundStartedInOnCreate = consumePendingTemporaryForegroundStart()
        if (temporaryForegroundStartedInOnCreate) {
            startTemporaryForegroundForCommand()
        }

        super.onCreate()
        listeningStatsTracker.initialize(appScope)
        
        engine.initialize()
        serviceScope.launch { MomentLoop.run { engine.masterPlayer } }
        replayGainProcessor.captureUserVolume(engine.masterPlayer.volume)
        syncLocalListeningStatsFromPlayer(engine.masterPlayer)

        engine.setOnPlayerAboutToBeReleasedListener { oldPlayer ->
            oldPlayer.removeListener(playerListener)
        }
        engine.addPlayerSwapListener(playerSwapListener)
        engine.addTransitionDisplayPlayerListener(transitionDisplayPlayerListener)
        chapterController.attach(serviceScope)
        serviceScope.launch {
            chapterController.chapters.collect { (mediaSession?.player as? ChapterPlayer)?.onChaptersChanged() }
        }
        engine.addTransitionFinishedListener(transitionFinishedListener)

        controller.initialize()
        sleepTimerController.attach()
        registerHeadsetReconnectMonitor()

        serviceScope.launch { equalizerManager.restoreFromPreferences() }
        serviceScope.launch {
            userPreferencesRepository.shelfOptionsFlow.collect { next ->
                val changed = next.autoplay != shelf.autoplay
                shelf = next
                equalizerManager.playlistPreset.value = engine.masterPlayer.currentMediaItem
                    ?.let(MediaItemBuilder::playlistIdOf)?.let(next.playlistPresets::get)
                if (changed) {
                    engine.suggestionsDismissed = false
                    if (next.autoplay) scheduleSuggestions() else engine.removeSuggestions()
                }
            }
        }

        serviceScope.launch {
            engine.activeAudioSessionId.collect { sessionId ->
                externalAudioEffectSession.open(sessionId)
            }
        }

        serviceScope.launch {
            userPreferencesRepository.keepPlayingInBackgroundFlow.collect { enabled ->
                keepPlayingInBackground = enabled
            }
        }

        serviceScope.launch {
            userPreferencesRepository.audioOutputModeFlow.collect { mode ->
                engine.setAudioOutputMode(mode)
            }
        }

        serviceScope.launch {
            userPreferencesRepository.resumeOnHeadsetReconnectFlow.collect { enabled ->
                resumeOnHeadsetReconnectEnabled = enabled
                if (!enabled) {
                    clearHeadsetReconnectResume()
                }
            }
        }

        serviceScope.launch {
            userPreferencesRepository.persistentShuffleEnabledFlow.collect { enabled ->
                persistentShuffleEnabled = enabled
            }
        }

        serviceScope.launch {
            userPreferencesRepository.previousButtonBehaviorFlow.collect { behavior ->
                previousButtonBehavior = behavior
            }
        }

        serviceScope.launch {
            userPreferencesRepository.replayGainEnabledFlow.collect { enabled ->
                replayGainProcessor.setEnabled(enabled)
                replayGainProcessor.apply(mediaSession?.player?.currentMediaItem)
            }
        }
        serviceScope.launch {
            userPreferencesRepository.replayGainUseAlbumGainFlow.collect { useAlbum ->
                replayGainProcessor.setUseAlbumGain(useAlbum)
                replayGainProcessor.apply(mediaSession?.player?.currentMediaItem)
            }
        }

        serviceScope.launch {
            engine.trackSpeed.effective(userPreferencesRepository.playbackSpeedFlow).collect { speed ->
                userPlaybackSpeed = speed
                applyPlaybackSpeed(mediaSession?.player ?: engine.masterPlayer)
            }
        }

        serviceScope.launch {
            val persistent = userPreferencesRepository.persistentShuffleEnabledFlow.first()
            if (persistent) {
                isManualShuffleEnabled = userPreferencesRepository.isShuffleOnFlow.first()
                mediaSession?.let { refreshMediaSessionUi(it) }
            }
        }

        val callback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val controllerPackage = controller.packageName
                val hintKeys = controller.connectionHints.keySet().joinToString(",")
                Timber.tag(TAG).d(
                    "onConnect from package=%s uid=%s trusted=%s version=%s hints=[%s]",
                    controllerPackage,
                    controller.uid,
                    controller.isTrusted,
                    controller.controllerVersion,
                    hintKeys
                )
                val defaultResult = super.onConnect(session, controller)
                val sessionCommandsBuilder = SessionCommands.Builder()
                    .addSessionCommands(defaultResult.availableSessionCommands.commands)
                if (isPrivilegedController(controller)) {
                    val customCommands = listOf(
                        MusicNotificationProvider.CUSTOM_COMMAND_CLOSE_PLAYER,
                        MusicNotificationProvider.CUSTOM_COMMAND_LIKE,
                        MusicNotificationProvider.CUSTOM_COMMAND_SET_FAVORITE_STATE,
                        MusicNotificationProvider.CUSTOM_COMMAND_TOGGLE_SHUFFLE,
                        MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_ON,
                        MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_OFF,
                        MusicNotificationProvider.CUSTOM_COMMAND_SET_SHUFFLE_STATE,
                        MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE,
                        MusicNotificationProvider.CUSTOM_COMMAND_COUNTED_PLAY,
                        MusicNotificationProvider.CUSTOM_COMMAND_CANCEL_COUNTED_PLAY,
                        MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_DURATION,
                        MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_END_OF_TRACK,
                        MusicNotificationProvider.CUSTOM_COMMAND_CANCEL_SLEEP_TIMER,
                    ).map { SessionCommand(it, Bundle.EMPTY) }
                    customCommands.forEach { sessionCommandsBuilder.add(it) }
                }
                val currentItem = session.player.currentMediaItem
                if (currentItem != null && controller.packageName != packageName) {
                    val targetPkg = controller.packageName
                    serviceScope.launch(Dispatchers.IO) {
                        grantArtworkUriPermissions(targetPkg, listOf(currentItem))
                    }
                }

                // Only expose the full timeline to our own in-app MediaController. External/legacy
                // controllers (including Bluetooth AVRCP via MediaSessionLegacyStub) otherwise
                // trigger unbounded MediaSessionCompat.setQueue ParceledListSlice IPC storms on
                // every crossfade swap and large-queue attachment.
                val availablePlayerCommands = if (controller.packageName == packageName) {
                    defaultResult.availablePlayerCommands
                } else {
                    defaultResult.availablePlayerCommands.buildUpon()
                        .remove(Player.COMMAND_GET_TIMELINE)
                        .build()
                }

                return MediaSession.ConnectionResult.accept(
                    sessionCommandsBuilder.build(),
                    availablePlayerCommands
                )
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                Timber.tag("MusicService")
                    .d("onCustomCommand received: ${customCommand.customAction}")
                if (!isPrivilegedController(controller)) {
                    Timber.tag(TAG).w(
                        "Rejected custom command %s from untrusted package=%s",
                        customCommand.customAction,
                        controller.packageName
                    )
                    return Futures.immediateFuture(
                        SessionResult(SessionError.ERROR_PERMISSION_DENIED)
                    )
                }
                when (customCommand.customAction) {
                    MusicNotificationProvider.CUSTOM_COMMAND_CLOSE_PLAYER -> {
                        closeNotificationPlayer()
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_COUNTED_PLAY -> {
                        val count = args.getInt("count", 1)
                        sleepTimerController.startCountedPlay(count)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_CANCEL_COUNTED_PLAY -> {
                        sleepTimerController.stopCountedPlay()
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_DURATION -> {
                        val minutes = args.getInt(
                            MusicNotificationProvider.EXTRA_SLEEP_TIMER_MINUTES,
                            0
                        )
                        sleepTimerController.setDurationTimer(minutes)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_END_OF_TRACK -> {
                        val enabled = args.getBoolean(
                            MusicNotificationProvider.EXTRA_END_OF_TRACK_ENABLED,
                            true
                        )
                        sleepTimerController.setEndOfTrackTimer(enabled)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_CANCEL_SLEEP_TIMER -> {
                        sleepTimerController.cancelTimer()
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_TOGGLE_SHUFFLE -> {
                        val enabled = !isManualShuffleEnabled
                        updateManualShuffleState(session, enabled = enabled, broadcast = true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_ON -> {
                        Timber.tag("MusicService")
                            .d("Executing SHUFFLE_ON. Current shuffleMode: ${session.player.shuffleModeEnabled}")
                        updateManualShuffleState(session, enabled = true, broadcast = true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_OFF -> {
                        Timber.tag("MusicService")
                            .d("Executing SHUFFLE_OFF. Current shuffleMode: ${session.player.shuffleModeEnabled}")
                        updateManualShuffleState(session, enabled = false, broadcast = true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SHUFFLE_STATE -> {
                        val enabled = args.getBoolean(
                            MusicNotificationProvider.EXTRA_SHUFFLE_ENABLED,
                            false
                        )
                        updateManualShuffleState(session, enabled = enabled, broadcast = false)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE -> {
                        val currentMode = session.player.repeatMode
                        val newMode = when (currentMode) {
                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
                            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
                            else -> Player.REPEAT_MODE_OFF
                        }
                        session.player.repeatMode = newMode
                        refreshMediaSessionUi(session)
                        requestWidgetFullUpdate(force = true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_LIKE -> {
                        val songId = session.player.currentMediaItem?.mediaId
                            ?: return@onCustomCommand Futures.immediateFuture(
                                SessionResult(SessionError.ERROR_UNKNOWN)
                            )
                        val targetFavoriteState = !favoriteSongIds.contains(songId)
                        return setCurrentSongFavoriteState(
                            session = session,
                            targetFavoriteState = targetFavoriteState
                        )
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_FAVORITE_STATE -> {
                        val enabled = args.getBoolean(
                            MusicNotificationProvider.EXTRA_FAVORITE_ENABLED,
                            false
                        )
                        return setCurrentSongFavoriteState(
                            session = session,
                            targetFavoriteState = enabled
                        )
                    }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }

            override fun onAddMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>
            ): ListenableFuture<MutableList<MediaItem>> {
                return serviceScope.future {
                    resolveMediaItemsByIds(
                        requestedItems = mediaItems,
                        exposeInternalArtwork = controller.packageName == packageName
                    ).also { resolvedItems ->
                        grantArtworkUriPermissions(
                            controller.packageName,
                            resolvedItems.trustedArtworkGrantItems
                        )
                    }.mediaItems
                }
            }

            override fun onSetMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>,
                startIndex: Int,
                startPositionMs: Long
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                return serviceScope.future {
                    val resolvedItems = resolveMediaItemsByIds(
                        requestedItems = mediaItems,
                        exposeInternalArtwork = controller.packageName == packageName
                    )
                    grantArtworkUriPermissions(
                        controller.packageName,
                        resolvedItems.trustedArtworkGrantItems
                    )
                    val safeStartIndex = startIndex.coerceIn(
                        0,
                        (resolvedItems.mediaItems.size - 1).coerceAtLeast(0)
                    )
                    MediaSession.MediaItemsWithStartPosition(
                        resolvedItems.mediaItems,
                        safeStartIndex,
                        startPositionMs
                    )
                }
            }
        }

        val initialSessionPlayer = wrapSessionPlayer(engine.masterPlayer).also {
            it.addListener(playerListener)
        }
        mediaSession = MediaSession.Builder(this, initialSessionPlayer)
            .setCallback(callback)
            .setSessionActivity(getOpenAppPendingIntent())
            .setBitmapLoader(CoilBitmapLoader(this, serviceScope))
            .build()

        val localOnlyProvider = LocalOnlyMediaNotificationProvider(this).also {
            it.setSmallIcon(R.drawable.monochrome_player)
        }
        setMediaNotificationProvider(localOnlyProvider)
        if (temporaryForegroundStartedInOnCreate) {
            serviceScope.launch {
                delay(2_000L)
                if (mediaSession?.player?.hasForegroundPlaybackIntent() != true) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    clearTemporaryForegroundNotification()
                }
            }
        }
        serviceScope.launch {
            restorePlaybackQueueSnapshotIfNeeded()
            mediaSession?.let { refreshMediaSessionUi(it) }
            requestWidgetFullUpdate(force = true)
        }

        serviceScope.launch {
            musicRepository.getFavoriteSongIdsFlow().collect { ids ->
                Timber.tag("MusicService")
                    .d("favoriteSongIdsFlow(Room) collected. New ids size: ${ids.size}")
                val oldIds = favoriteSongIds
                favoriteSongIds = ids
                val currentSongId = mediaSession?.player?.currentMediaItem?.mediaId
                if (currentSongId != null) {
                    val wasFavorite = oldIds.contains(currentSongId)
                    val isFavorite = ids.contains(currentSongId)
                    if (wasFavorite != isFavorite) {
                        Timber.tag("MusicService")
                            .d("Favorite status changed for current song. Updating notification.")
                        mediaSession?.let { refreshMediaSessionUi(it) }
                        requestWidgetFullUpdate(force = true)
                    }
                }
            }
        }
    }

    private fun startTemporaryForegroundForCommand() {
        val notification = NotificationCompat.Builder(
            this,
            PixelPlayerApplication.NOTIFICATION_CHANNEL_ID
        )
            .setSmallIcon(R.drawable.monochrome_player)
            .setContentTitle(getString(R.string.app_name))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(getOpenAppPendingIntent())
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .build()
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
            temporaryForegroundNotificationVisible = true
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Failed to promote service to foreground for external command")
        }
    }

    /**
     * Media3's notification provider posts under its own id, so promoting the real
     * media notification does not replace the temporary placeholder — without an
     * explicit cancel the placeholder stays behind forever once the session
     * notification takes over the foreground.
     */
    private fun clearTemporaryForegroundNotification() {
        if (!temporaryForegroundNotificationVisible) return
        temporaryForegroundNotificationVisible = false
        runCatching {
            NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
        }.onFailure { e ->
            Timber.tag(TAG).w(e, "Failed to cancel temporary foreground notification")
        }
    }

    private fun isServiceAlreadyForeground(): Boolean {
        val player = mediaSession?.player ?: return false
        return player.hasForegroundPlaybackIntent()
    }

    private fun Player.hasForegroundPlaybackIntent(): Boolean {
        return playWhenReady &&
            mediaItemCount > 0 &&
            playbackState != Player.STATE_IDLE &&
            playbackState != Player.STATE_ENDED
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val startedTemporaryForegroundInOnCreate = temporaryForegroundStartedInOnCreate
        temporaryForegroundStartedInOnCreate = false
        val pendingTemporaryForegroundStart = consumePendingTemporaryForegroundStart()
        val forcedForegroundStart =
            intent?.getBooleanExtra(EXTRA_FORCE_FOREGROUND_ON_START, false) == true
        val isMediaButtonIntent = intent?.action == Intent.ACTION_MEDIA_BUTTON
        val needsTemporaryForeground = requiresTemporaryForegroundForStart(
            forcedForegroundStart = forcedForegroundStart,
            pendingTemporaryForegroundStart = pendingTemporaryForegroundStart,
            isMediaButtonIntent = isMediaButtonIntent,
            startedTemporaryForegroundInOnCreate = startedTemporaryForegroundInOnCreate,
            serviceAlreadyForeground = isServiceAlreadyForeground()
        )
        if (needsTemporaryForeground && !startedTemporaryForegroundInOnCreate) {
            startTemporaryForegroundForCommand()
        }

        intent?.action?.let { action ->
            Timber.tag(TAG).d("onStartCommand widget action: %s", action)
            val player = mediaSession?.player ?: engine.masterPlayer
            when (action) {
                PlayerActions.PLAY_PAUSE -> {
                    if (player.playbackState == Player.STATE_IDLE) {
                        player.prepare()
                    }
                    player.playWhenReady = !player.playWhenReady
                    requestWidgetFullUpdate(force = true)
                }
                PlayerActions.NEXT -> {
                    player.seekToNext()
                    requestWidgetFullUpdate(force = true)
                }
                PlayerActions.PREVIOUS -> {
                    player.seekToPrevious()
                    requestWidgetFullUpdate(force = true)
                }
                PlayerActions.FAVORITE -> {
                    val songId = player.currentMediaItem?.mediaId
                    if (!songId.isNullOrBlank() && supportsTrackLikes(songId)) {
                        serviceScope.launch {
                            val updatedFavorite = musicRepository.toggleFavoriteStatus(songId)
                            favoriteSongIds = if (updatedFavorite) {
                                favoriteSongIds + songId
                            } else {
                                favoriteSongIds - songId
                            }
                            mediaSession?.let { refreshMediaSessionUi(it) }
                            requestWidgetFullUpdate(force = true)
                        }
                    }
                }
                PlayerActions.PLAY_FROM_QUEUE -> {
                    val songId = intent.getLongExtra("song_id", -1L)
                    if (songId != -1L) {
                        val timeline = player.currentTimeline
                        if (!timeline.isEmpty) {
                            val window = Timeline.Window()
                            for (i in 0 until timeline.windowCount) {
                                timeline.getWindow(i, window)
                                if (window.mediaItem.mediaId.toLongOrNull() == songId) {
                                    player.seekTo(i, C.TIME_UNSET)
                                    player.prepare()
                                    player.play()
                                    break
                                }
                            }
                        }
                    }
                }
                PlayerActions.SHUFFLE -> {
                    val newState = !isManualShuffleEnabled
                    mediaSession?.let { session ->
                        updateManualShuffleState(session, enabled = newState, broadcast = true)
                    } ?: run {
                        isManualShuffleEnabled = newState
                        requestWidgetFullUpdate(force = true)
                    }
                }
                PlayerActions.REPEAT -> {
                    val newMode = when (player.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
                        Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
                        else -> Player.REPEAT_MODE_OFF
                    }
                    player.repeatMode = newMode
                    requestWidgetFullUpdate(force = true)
                }
                ACTION_SLEEP_TIMER_EXPIRED -> {
                    Timber.tag(TAG).d("Sleep timer backstop alarm received.")
                    sleepTimerController.onDurationExpired()
                }
            }
        }
        val startCommandResult = try {
            super.onStartCommand(intent, flags, startId)
        } catch (e: IllegalStateException) {
            // Media3 promotes to foreground before stopping itself on a stale self-start
            // intent (e.g. after the queue empties); Android may refuse that from background.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                e !is ForegroundServiceStartNotAllowedException
            ) throw e
            Timber.tag(TAG).w(e, "Media3 start command could not go foreground; stopping")
            clearTemporaryForegroundNotification()
            stopSelf()
            return START_NOT_STICKY
        }
        if (needsTemporaryForeground || startedTemporaryForegroundInOnCreate) {
            if (mediaSession?.player?.hasForegroundPlaybackIntent() != true) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                clearTemporaryForegroundNotification()
                if (needsTemporaryForeground) {
                    stopSelfResult(startId)
                }
            }
        }
        return startCommandResult
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val session = mediaSession
        val continuePlayback = shouldContinuePlaybackAfterTaskRemoved(
            hasForegroundPlaybackIntent = session?.player?.hasForegroundPlaybackIntent() == true,
            keepPlayingInBackground = keepPlayingInBackground
        )
        if (continuePlayback && session != null) {
            // Media3's default onTaskRemoved pauses all players and stops the service
            // whenever it is not in foreground state, and OEMs freeze cached processes
            // that have no foreground service — either way playback dies with the task.
            if (!isPlaybackOngoing()) {
                Timber.tag(TAG).w(
                    "Task removed while playing without foreground state; re-promoting."
                )
                onUpdateNotification(session, startInForegroundRequired = true)
            }
            return
        }
        stopPlaybackAndUnload(reason = "task_removed")
    }

    override fun onDestroy() {
        equalizerManager.playlistPreset.value = null
        equalizerManager.compareDry.value = false
        MomentLoop.active.value = null
        PlaybackActivityTracker.setPlaybackActive(false)
        org.toneshelf.data.provider.SharedArtworkContentProvider.clearPublishedSessionArtwork()
        listeningStatsTracker.finalizeCurrentSession(forceSynchronousPersistence = true)
        reportNavidromePlayback("stopped")
        stopNavidromePlaybackReporting()
        flushPendingPlaybackSnapshotOnDestroy()
        playbackSnapshotPersistJob?.cancel()
        mediaSessionButtonRefreshJob?.cancel()
        followUpMediaSessionUiRefreshJob?.cancel()
        debouncedWidgetUpdateJob?.cancel()
        unregisterHeadsetReconnectMonitor()
        replayGainProcessor.cancel()

        sleepTimerController.release()
        chapterController.detach()
        engine.removePlayerSwapListener(playerSwapListener)
        engine.removeTransitionDisplayPlayerListener(transitionDisplayPlayerListener)
        engine.removeTransitionFinishedListener(transitionFinishedListener)
        engine.setOnPlayerAboutToBeReleasedListener {}
        mediaSession?.player?.removeListener(playerListener)
        engine.masterPlayer.removeListener(playerListener)

        mediaSession?.run {
            release()
            mediaSession = null
        }
        externalAudioEffectSession.close()
        engine.release()
        controller.release()
        serviceScope.cancel()
        Thread.currentThread().setUncaughtExceptionHandler(previousMainThreadExceptionHandler)
        previousMainThreadExceptionHandler = null
        super.onDestroy()
    }

    private fun getNavidromeId(mediaItem: MediaItem?): String? {
        if (mediaItem == null) return null
        return mediaItem.mediaMetadata.extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_NAVIDROME_ID)
            ?: mediaItem.mediaId.let { if (it.startsWith("navidrome_")) it.substringAfter("navidrome_") else null }
            ?: mediaItem.mediaMetadata.extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI)?.let {
                NavidromeSongUri.parseId(it)
            }
    }

    private fun isNavidromeMediaItem(mediaItem: MediaItem?): Boolean {
        return getNavidromeId(mediaItem) != null
    }

    private fun reportNavidromePlayback(state: String, mediaItem: MediaItem? = engine.masterPlayer.currentMediaItem) {
        val player = engine.masterPlayer
        val targetItem = mediaItem ?: return
        val navidromeId = getNavidromeId(targetItem) ?: return

        val positionMs = if (targetItem === player.currentMediaItem) {
            player.currentPosition
        } else {
            targetItem.mediaMetadata.extras?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION) ?: 0L
        }
        val playbackRate = player.playbackParameters.speed

        appScope.launch(Dispatchers.IO) {
            navidromeRepository.reportPlayback(
                navidromeId = navidromeId,
                positionMs = positionMs,
                state = state,
                playbackRate = playbackRate
            )
        }
    }

    private var navidromePlaybackReportJob: Job? = null

    private fun startNavidromePlaybackReporting() {
        navidromePlaybackReportJob?.cancel()
        navidromePlaybackReportJob = serviceScope.launch {
            while (true) {
                delay(30_000)
                val player = engine.masterPlayer
                if (player.isPlaying && isNavidromeMediaItem(player.currentMediaItem)) {
                    reportNavidromePlayback("playing")
                }
            }
        }
    }

    private fun stopNavidromePlaybackReporting() {
        navidromePlaybackReportJob?.cancel()
        navidromePlaybackReportJob = null
    }

    private var consecutivePlaybackErrors = 0
    private val maxConsecutivePlaybackErrors = 5

    private val playerListener = object : Player.Listener {
        override fun onVolumeChanged(volume: Float) {
            replayGainProcessor.onPlayerVolumeChanged(volume)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = mediaSession?.player ?: engine.masterPlayer
            if (!isPlaying) saveProgress(player.currentMediaItem, player.currentPosition)
            Timber.tag(TAG).d("onIsPlayingChanged: $isPlaying. Duration: ${player.duration}, Seekable: ${player.isCurrentMediaItemSeekable}")
            PlaybackActivityTracker.setPlaybackActive(isPlaying)
            syncLocalListeningStatsFromPlayer(player)

            if (isPlaying) {
                reportNavidromePlayback("playing")
                startNavidromePlaybackReporting()
            } else {
                val state = if (player.playbackState == Player.STATE_ENDED) "stopped" else "paused"
                reportNavidromePlayback(state)
                stopNavidromePlaybackReporting()
            }

            if (isPlaying) {
                replayGainProcessor.reapplyLastAppliedVolume(player)
            }
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            when {
                playWhenReady -> clearHeadsetReconnectResume()
                !resumeOnHeadsetReconnectEnabled -> clearHeadsetReconnectResume()
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> {
                    shouldResumeAfterHeadsetReconnect = true
                    lastNoisyPauseRealtimeMs = SystemClock.elapsedRealtime()
                    Timber.tag(TAG).d("Marked playback for headset reconnect resume")
                }
                else -> clearHeadsetReconnectResume()
            }
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
            val canSeek = availableCommands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            val player = engine.masterPlayer
            Timber.tag(TAG).w("onAvailableCommandsChanged. Can Seek Command? $canSeek. IsSeekable? ${player.isCurrentMediaItemSeekable}. Duration: ${player.duration}")
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            Timber.tag(TAG).d("Playback state changed: $playbackState")
            if (playbackState == Player.STATE_READY) {
                consecutivePlaybackErrors = 0
            }
            if (playbackState == Player.STATE_ENDED) {
                listeningStatsTracker.finalizeCurrentSession()
                val mediaItem = (mediaSession?.player ?: engine.masterPlayer).currentMediaItem
                getNavidromeId(mediaItem)?.let { navidromeId ->
                    appScope.launch(Dispatchers.IO) {
                        navidromeRepository.scrobble(navidromeId, submission = true)
                    }
                }

                sleepTimerController.onPlaybackEnded()
                reportNavidromePlayback("stopped")
                stopNavidromePlaybackReporting()
            } else {
                syncLocalListeningStatsFromPlayer(mediaSession?.player ?: engine.masterPlayer)
            }
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist(immediate = playbackState == Player.STATE_IDLE)
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            // Source timeline updates (for example, a newly prepared next item) do not change
            // the queue metadata persisted here. Rebuilding hundreds of items for those updates
            // puts the same work back on the next/previous transition hot path.
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                playbackSnapshotItemCache.invalidate()
                scheduleSuggestions()
            }
            requestWidgetFullUpdate(force = true)
            schedulePlaybackSnapshotPersist(immediate = timeline.isEmpty)
            val player = engine.masterPlayer
            val nextIndex = player.nextMediaItemIndex
            if (nextIndex != androidx.media3.common.C.INDEX_UNSET) {
                runCatching { replayGainProcessor.prefetch(player.getMediaItemAt(nextIndex)) }
            }
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                prefetchVkNeighbors()
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (oldPosition.mediaItem?.mediaId != newPosition.mediaItem?.mediaId) {
                saveProgress(oldPosition.mediaItem, if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) 0 else oldPosition.positionMs)
            }
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                val oldId = oldPosition.mediaItem?.mediaId
                if (oldId != null && newPosition.mediaItem != null && oldPosition.mediaItemIndex != newPosition.mediaItemIndex) {
                    listeningStatsTracker.onManualSkip(oldId)
                }
                val state = if (engine.masterPlayer.isPlaying) "playing" else "paused"
                reportNavidromePlayback(state)
            }

            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                val finishedItem = oldPosition.mediaItem
                if (isNavidromeMediaItem(finishedItem)) {
                    val prevId = getNavidromeId(finishedItem)
                    reportNavidromePlayback("stopped", finishedItem)
                    if (prevId != null) {
                        appScope.launch(Dispatchers.IO) {
                            navidromeRepository.scrobble(prevId, submission = true)
                        }
                    }
                }
            }

            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION ||
                reason == Player.DISCONTINUITY_REASON_SEEK
            ) {
                val currentItem = mediaSession?.player?.currentMediaItem
                val oldMediaId = oldPosition.mediaItem?.mediaId
                val newMediaId = newPosition.mediaItem?.mediaId
                if (oldMediaId != null && oldMediaId == newMediaId) {
                    replayGainProcessor.reapplyLastAppliedVolume(engine.masterPlayer)
                } else {
                    replayGainProcessor.apply(currentItem)
                }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            engine.trackSpeed.transition(mediaItem?.mediaId)
            scheduleSuggestions()
            equalizerManager.playlistPreset.value = mediaItem?.let(MediaItemBuilder::playlistIdOf)?.let(shelf.playlistPresets::get)
            MomentLoop.active.value = null
            unsupportedFormatWarnedMediaId = null
            prefetchVkNeighbors()
            AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
                name = "media_item_transition",
            ) {
                mapOf("reason" to reason.toString())
            }
            mediaItem?.let(::grantArtworkUriPermissionsToConnectedControllers)
            syncLocalListeningStatsFromPlayer(mediaSession?.player ?: engine.masterPlayer, forceNewSession = true)
            if (isNavidromeMediaItem(mediaItem)) {
                reportNavidromePlayback("starting")
                if (engine.masterPlayer.isPlaying) {
                    startNavidromePlaybackReporting()
                }
            } else {
                stopNavidromePlaybackReporting()
            }

            sleepTimerController.onMediaItemTransition(mediaItem, reason)
            replayGainProcessor.apply(mediaSession?.player?.currentMediaItem)
            val player = engine.masterPlayer
            val nextIndex = player.nextMediaItemIndex
            if (nextIndex != androidx.media3.common.C.INDEX_UNSET) {
                runCatching { replayGainProcessor.prefetch(player.getMediaItemAt(nextIndex)) }
            }
            requestWidgetFullUpdate(force = false)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            val activePlayer = mediaSession?.player ?: engine.masterPlayer
            replayGainProcessor.onMediaMetadataChanged(activePlayer.currentMediaItem)
        }

        override fun onTracksChanged(tracks: Tracks) {
            warnIfNoDecodableAudioTrack(tracks)
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            Timber.tag("MusicService")
                .d("playerListener.onShuffleModeEnabledChanged: $shuffleModeEnabled")
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            scheduleSuggestions()
            sleepTimerController.onRepeatModeChanged(repeatMode)
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onPlayerError(error: PlaybackException) {
            val player = mediaSession?.player ?: engine.masterPlayer
            Timber.tag(TAG).e(
                error, "Player error on item %s at %d/%d ms (%s)",
                player.currentMediaItem?.mediaId, player.currentPosition, player.duration, error.errorCodeName
            )
            AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
                name = "player_error"
            ) {
                mapOf(
                    "code" to error.errorCodeName,
                    "message" to (error.message ?: error.javaClass.simpleName)
                )
            }
            if (player.currentMediaItem?.mediaId?.startsWith("vk:") == true) {
                val requested = player.playWhenReady
                player.pause()
                consecutivePlaybackErrors = 0
                if (requested) {
                    val message = if (error.cause is org.toneshelf.data.vkmusic.VkStreamUnavailable)
                        R.string.vk_stream_unavailable else R.string.vk_playback_failed
                    Toast.makeText(this@MusicService, message, Toast.LENGTH_SHORT).show()
                }
                return
            }
            if (player.hasNextMediaItem() && consecutivePlaybackErrors < maxConsecutivePlaybackErrors) {
                consecutivePlaybackErrors++
                player.seekToNextMediaItem()
                player.prepare()
            } else {
                consecutivePlaybackErrors = 0
            }
        }
    }

    /**
     * Resolves the ±2 queue neighbours' VK stream URLs in the background, mirroring
     * the Windows client's prefetchVkTracks. Cheap when nothing changed (target list
     * is compared), and each URL is resolved only once per TTL inside [VkMusic].
     */
    private fun prefetchVkNeighbors() {
        val player = mediaSession?.player ?: engine.masterPlayer
        val count = player.mediaItemCount
        val current = player.currentMediaItemIndex
        val paths = buildList {
            if (count > 0 && current != androidx.media3.common.C.INDEX_UNSET) {
                for (offset in -2..2) {
                    if (offset == 0) continue
                    val index = current + offset
                    if (index in 0 until count) {
                        player.getMediaItemAt(index).localConfiguration?.uri?.let { add(it.toString()) }
                    }
                }
            }
        }
        if (paths == vkPrefetchTargets) return
        vkPrefetchTargets = paths
        vkPrefetchJob?.cancel()
        val user = vkMusic.uid.value ?: return
        if (paths.isEmpty()) return
        vkPrefetchJob = serviceScope.launch {
            runCatching { vkMusic.prefetch(user, paths) }
        }
    }

    /** MediaId already reported by [warnIfNoDecodableAudioTrack], to avoid repeat toasts. */
    private var unsupportedFormatWarnedMediaId: String? = null

    /**
     * Tells the user when no renderer (platform or FFmpeg) can decode the current item's audio.
     * The engine's [org.toneshelf.data.service.player.UnsupportedAudioListener]
     * pauses the player so ExoPlayer does not advance a silent clock.
     */
    private fun warnIfNoDecodableAudioTrack(tracks: Tracks) {
        if (!AudioDecoderPolicy.hasUnsupportedAudio(tracks)) return
        val mediaItem = (mediaSession?.player ?: engine.masterPlayer).currentMediaItem ?: return
        // onTracksChanged fires repeatedly for the same item; warn once per track.
        if (unsupportedFormatWarnedMediaId == mediaItem.mediaId) return
        unsupportedFormatWarnedMediaId = mediaItem.mediaId

        val format = tracks.groups
            .filter { it.type == C.TRACK_TYPE_AUDIO }
            .firstNotNullOfOrNull { group ->
                (0 until group.length).firstNotNullOfOrNull { group.getTrackFormat(it).sampleMimeType }
            }
        val trackTitle = mediaItem.mediaMetadata.title?.toString()?.takeIf(String::isNotBlank)
            ?: getString(R.string.unknown_song_title)
        Timber.tag(TAG).e(
            "No renderer can decode the audio track of '%s' (format=%s); playback paused",
            trackTitle, format
        )
        Toast.makeText(
            this,
            getString(
                R.string.player_unsupported_format,
                trackTitle,
                format ?: getString(R.string.player_unsupported_format_unknown)
            ),
            Toast.LENGTH_LONG
        ).show()
    }

    /** Applies the user's playback speed to [player], preserving pitch (time-stretch). */
    private fun applyPlaybackSpeed(player: Player) {
        if (abs(player.playbackParameters.speed - userPlaybackSpeed) > 0.001f) {
            player.setPlaybackSpeed(userPlaybackSpeed)
        }
    }

    private fun registerHeadsetReconnectMonitor() {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                if (!addedDevices.any(::isReconnectableHeadsetOutput)) return
                maybeResumeAfterHeadsetReconnect()
            }
        }

        audioManager.registerAudioDeviceCallback(callback, null)
        headsetReconnectCallback = callback
    }

    private fun unregisterHeadsetReconnectMonitor() {
        headsetReconnectCallback?.let { callback ->
            runCatching { audioManager.unregisterAudioDeviceCallback(callback) }
        }
        headsetReconnectCallback = null
        clearHeadsetReconnectResume()
    }

    private fun maybeResumeAfterHeadsetReconnect() {
        if (!resumeOnHeadsetReconnectEnabled || !shouldResumeAfterHeadsetReconnect) return

        val elapsedSinceNoisyPause = SystemClock.elapsedRealtime() - lastNoisyPauseRealtimeMs
        if (elapsedSinceNoisyPause > HEADSET_RECONNECT_RESUME_WINDOW_MS) {
            clearHeadsetReconnectResume()
            return
        }

        if (!hasReconnectableHeadsetOutput()) {
            return
        }

        val player = engine.masterPlayer
        if (
            player.currentMediaItem == null ||
            player.playWhenReady ||
            player.playbackState == Player.STATE_IDLE ||
            player.playbackState == Player.STATE_ENDED
        ) {
            clearHeadsetReconnectResume()
            return
        }

        Timber.tag(TAG).d("Resuming playback after headset reconnect")
        clearHeadsetReconnectResume()
        player.play()
    }

    private fun hasReconnectableHeadsetOutput(): Boolean {
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .any(::isReconnectableHeadsetOutput)
    }

    private fun isReconnectableHeadsetOutput(device: AudioDeviceInfo): Boolean {
        return when (device.type) {
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER -> true
            else -> false
        }
    }

    private fun clearHeadsetReconnectResume() {
        shouldResumeAfterHeadsetReconnect = false
        lastNoisyPauseRealtimeMs = 0L
    }

    private fun saveProgress(item: MediaItem?, position: Long) {
        if (item == null || shelf.resume == "off") return
        val duration = item.mediaMetadata.extras?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION) ?: return
        if (duration < 900_000L || item.mediaId.toLongOrNull()?.let { it > 0 } != true) return
        val offset = org.toneshelf.library.resumablePosition(duration, position)
        val data = getSharedPreferences("long_recordings", MODE_PRIVATE)
        val editor = data.edit()
        if (offset == null) editor.remove(item.mediaId) else editor.putLong(item.mediaId, offset)
        editor.apply()
    }

    private fun scheduleSuggestions() {
        suggestionsJob?.cancel()
        if (!shelf.autoplay || engine.suggestionsDismissed || isRestoringPlaybackSnapshot) return
        suggestionsJob = serviceScope.launch {
            // Let the rest of a freshly selected album attach before inspecting the tail.
            delay(650)
            val player = engine.masterPlayer
            val index = player.currentMediaItemIndex
            val count = player.mediaItemCount
            val id = player.currentMediaItem?.mediaId ?: return@launch
            if (engine.isUsingWindowedQueue() || count - index > 3 || player.repeatMode != Player.REPEAT_MODE_OFF ||
                id.toLongOrNull()?.let { it > 0 } != true || MomentLoop.active.value != null) return@launch
            if ((index + 1 until count).any { MediaItemBuilder.queueSource(player.getMediaItemAt(it)) == MediaItemBuilder.AUTOMATIC }) return@launch
            val excluded = (0 until count).mapTo(hashSetOf()) { player.getMediaItemAt(it).mediaId }
            val picks = withContext(Dispatchers.IO) {
                val songs = musicRepository.getAllSongsOnce().filter { it.isLinkSource() }
                val seed = songs.firstOrNull { it.id == id } ?: return@withContext emptyList()
                org.toneshelf.library.similarTracks(seed, songs, excluded, Song::id, Song::artist, { it.genre.orEmpty() }, Song::album)
                    .map { MediaItemBuilder.withQueueSource(MediaItemBuilder.build(it), MediaItemBuilder.AUTOMATIC) }
            }
            if (picks.isNotEmpty() && player === engine.masterPlayer && !engine.suggestionsDismissed &&
                player.currentMediaItem?.mediaId == id && player.mediaItemCount == count) player.addMediaItems(picks)
        }
    }

    private fun schedulePlaybackSnapshotPersist(immediate: Boolean = false) {
        if (isPlaybackUnloadInProgress) {
            return
        }
        playbackSnapshotPersistJob?.cancel()
        playbackSnapshotPersistJob = serviceScope.launch {
            if (!immediate) {
                delay(PLAYBACK_SNAPSHOT_DEBOUNCE_MS)
            }
            persistPlaybackSnapshot()
        }
    }

    private suspend fun persistPlaybackSnapshot(playWhenReadyOverride: Boolean? = null) {
        if (isRestoringPlaybackSnapshot) return
        val snapshot = capturePlaybackSnapshot(playWhenReadyOverride)
        runCatching {
            userPreferencesRepository.setPlaybackQueueSnapshot(snapshot)
        }.onFailure { e ->
            Timber.tag(TAG).w(e, "Failed to persist playback snapshot")
        }
    }

    private suspend fun capturePlaybackSnapshot(playWhenReadyOverride: Boolean? = null): PlaybackQueueSnapshot? =
        withContext(Dispatchers.Main.immediate) {
            capturePlaybackSnapshotFromPlayer(playWhenReadyOverride)
        }

    private fun capturePlaybackSnapshotFromPlayer(
        playWhenReadyOverride: Boolean? = null
    ): PlaybackQueueSnapshot? {
        val player = engine.masterPlayer
        // A crossfade prepares the incoming player with only a window of the queue. If we
        // persist while that player is master, its timeline is not the queue; persisting it
        // would shrink the restored queue to the window. Use the engine's full queue instead.
        val isWindowed = engine.isUsingWindowedQueue()
        val fullQueue = if (isWindowed) engine.getFullQueue() else null
        val mediaItemCount = fullQueue?.size ?: player.mediaItemCount
        if (mediaItemCount <= 0) {
            return null
        }

        val snapshotItems = playbackSnapshotItemCache.getOrBuild {
            buildPlaybackSnapshotItems(mediaItemCount) { index ->
                fullQueue?.get(index) ?: player.getMediaItemAt(index)
            }
        }

        if (snapshotItems.isEmpty()) {
            return null
        }

        val currentMediaId = player.currentMediaItem?.mediaId
        val playerIndex = if (isWindowed) engine.getCurrentAbsoluteIndex() else player.currentMediaItemIndex
        val safeCurrentIndex = snapshotItems.occurrence(playerIndex, currentMediaId)

        val safeRepeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF,
            Player.REPEAT_MODE_ONE,
            Player.REPEAT_MODE_ALL -> player.repeatMode
            else -> Player.REPEAT_MODE_OFF
        }

        return PlaybackQueueSnapshot(
            items = snapshotItems,
            currentMediaId = currentMediaId,
            currentIndex = safeCurrentIndex,
            currentPositionMs = player.currentPosition.coerceAtLeast(0L),
            playWhenReady = playWhenReadyOverride ?: player.playWhenReady,
            repeatMode = safeRepeatMode,
            shuffleEnabled = isManualShuffleEnabled,
        )
    }

    private fun buildPlaybackSnapshotItems(
        mediaItemCount: Int,
        mediaItemAt: (Int) -> MediaItem,
    ): List<PlaybackQueueItemSnapshot> {
        val snapshotItems = ArrayList<PlaybackQueueItemSnapshot>(mediaItemCount)
        for (index in 0 until mediaItemCount) {
            val mediaItem = mediaItemAt(index)
            val metadata = mediaItem.mediaMetadata
            val playerUri = mediaItem.localConfiguration?.uri?.toString()
            val originalContentUri = metadata.extras
                ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI)
            // Persist the provider URI for cloud items. Proxy ports die with the process and an
            // app-private offline file can be removed while this item remains in the queue.
            val uri = originalContentUri?.takeIf { it.startsWith("toneshelf-cue:") }
                ?: selectCanonicalCloudPlaybackUri(playerUri, originalContentUri)
            if (mediaItem.mediaId.isBlank() || uri.isNullOrBlank()) continue

            snapshotItems += PlaybackQueueItemSnapshot(
                mediaId = mediaItem.mediaId,
                uri = uri,
                title = metadata.title?.toString(),
                artist = metadata.artist?.toString(),
                albumTitle = metadata.albumTitle?.toString(),
                artworkUri = resolveStoredArtworkUriString(metadata),
                durationMs = metadata.extras
                    ?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION)
                    ?.takeIf { it > 0L },
                playlistId = MediaItemBuilder.playlistIdOf(mediaItem),
                queueSource = MediaItemBuilder.queueSource(mediaItem),
            )
        }
        return snapshotItems
    }

    private suspend fun restorePlaybackQueueSnapshotIfNeeded() {
        val alreadyHasQueue = withContext(Dispatchers.Main.immediate) {
            engine.masterPlayer.mediaItemCount > 0
        }
        if (alreadyHasQueue) return

        val snapshot = runCatching {
            userPreferencesRepository.getPlaybackQueueSnapshotOnce()
        }.getOrNull() ?: return

        if (snapshot.items.isEmpty()) {
            return
        }

        val allowBackgroundPlayback = runCatching {
            userPreferencesRepository.keepPlayingInBackgroundFlow.first()
        }.getOrDefault(keepPlayingInBackground)
        val shouldRestorePlaying = snapshot.playWhenReady && allowBackgroundPlayback

        val items = withContext(Dispatchers.Default) {
            snapshot.items.filter { it.mediaId.isNotBlank() && it.uri.isNotBlank() }
        }
        if (items.isEmpty()) return
        val index = items.occurrence(snapshot.currentIndex, snapshot.currentMediaId)
        val window = restoreWindow(index, items.size)
        suspend fun prepare(indices: IntRange) = withContext(Dispatchers.Default) {
            val result = ArrayList<MediaItem>(indices.count())
            for (i in indices) {
                if (i % 256 == 0) kotlinx.coroutines.yield()
                buildMediaItemFromSnapshot(items[i])?.let(result::add)
            }
            result
        }
        val nearby = prepare(window)
        val current = index - window.first
        val item = nearby.getOrNull(current) ?: return
        runCatching { engine.resolveMediaItem(item) }.getOrNull()?.let { nearby[current] = it }
        val player = engine.masterPlayer
        if (player.mediaItemCount > 0 || isPlaybackUnloadInProgress) return
        restoringSnapshot = snapshot
        try {
            player.setMediaItems(nearby, current, snapshot.currentPositionMs.coerceAtLeast(0L))
            player.repeatMode = snapshot.repeatMode.takeIf { it in Player.REPEAT_MODE_OFF..Player.REPEAT_MODE_ALL }
                ?: Player.REPEAT_MODE_OFF
            player.shuffleModeEnabled = false
            isManualShuffleEnabled = snapshot.shuffleEnabled
            if (shouldRestorePlaying || items.size <= PAUSED_RESTORE_PREPARE_QUEUE_LIMIT) player.prepare()
            player.playWhenReady = shouldRestorePlaying
            if (window.count() != items.size) {
                // A new play request can replace this queue while the remaining items are being decoded.
                val uid = player.currentTimeline.getUidOfPeriod(current)
                fun stillHere() = !isPlaybackUnloadInProgress && player === engine.masterPlayer &&
                    player.currentTimeline.getIndexOfPeriod(uid) != androidx.media3.common.C.INDEX_UNSET
                val following = prepare(window.last + 1 until items.size)
                if (stillHere() && following.isNotEmpty()) {
                    var end = player.mediaItemCount
                    while (end > nearby.size && MediaItemBuilder.queueSource(player.getMediaItemAt(end - 1)) == MediaItemBuilder.LAST) end--
                    player.addMediaItems(end, following)
                }
                if (stillHere() && window.first > 0) {
                    val previous = prepare(0 until window.first)
                    if (stillHere()) player.addMediaItems(0, previous)
                }
            }
        } finally {
            restoringSnapshot = null
        }
        scheduleSuggestions()
        schedulePlaybackSnapshotPersist()
    }

    private fun buildMediaItemFromSnapshot(snapshotItem: PlaybackQueueItemSnapshot): MediaItem? {
        if (snapshotItem.mediaId.isBlank() || snapshotItem.uri.isBlank()) {
            return null
        }

        val metadataBuilder = MediaMetadata.Builder()
        snapshotItem.title?.takeIf { it.isNotBlank() }?.let { metadataBuilder.setTitle(it) }
        snapshotItem.artist?.takeIf { it.isNotBlank() }?.let { metadataBuilder.setArtist(it) }
        snapshotItem.albumTitle?.takeIf { it.isNotBlank() }?.let { metadataBuilder.setAlbumTitle(it) }
        val restoredArtworkUri = MediaItemBuilder.externalControllerArtworkUri(
            context = this,
            rawArtworkUri = snapshotItem.artworkUri
        )
        restoredArtworkUri?.let { metadataBuilder.setArtworkUri(it) }

        val extras = Bundle().apply {
            putBoolean(
                MediaItemBuilder.EXTERNAL_EXTRA_FLAG,
                snapshotItem.mediaId.startsWith("external:")
            )
            putString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI, snapshotItem.uri)
            snapshotItem.albumTitle?.takeIf { it.isNotBlank() }?.let {
                putString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM, it)
            }
            (restoredArtworkUri?.toString() ?: snapshotItem.artworkUri)
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    putString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART, it)
                }
            snapshotItem.durationMs?.takeIf { it > 0L }?.let {
                putLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION, it)
            }
            snapshotItem.queueSource?.let { putString(MediaItemBuilder.EXTRA_QUEUE_SOURCE, it) }
            snapshotItem.playlistId?.takeIf { it.isNotBlank() }?.let {
                putString(MediaItemBuilder.EXTRA_PLAYLIST_ID, it)
            }
        }
        metadataBuilder.setExtras(extras)

        return MediaItemBuilder.playbackItem(snapshotItem.mediaId, snapshotItem.uri)
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    private fun getOpenAppPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            setPackage(packageName)
            action = "com.lostf1sh.pixelplayeross.action.OPEN_PLAYER"
            addCategory(Intent.CATEGORY_DEFAULT)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("ACTION_SHOW_PLAYER", true)
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private var debouncedWidgetUpdateJob: Job? = null
    private var followUpMediaSessionUiRefreshJob: Job? = null
    private var mediaSessionButtonRefreshJob: Job? = null
    private var lastAppliedMediaButtonSignature: String? = null
    private val widgetStateDebounceMs = 300L

    private fun requestWidgetFullUpdate(force: Boolean = false) {
        debouncedWidgetUpdateJob?.cancel()
        debouncedWidgetUpdateJob = serviceScope.launch {
            val debounceMs = if (force) {
                FORCED_WIDGET_STATE_DEBOUNCE_MS
            } else {
                widgetStateDebounceMs
            }
            if (debounceMs > 0L) {
                delay(debounceMs)
            }
            processWidgetUpdateInternal()
        }
    }

    private var lastWidgetPlayerInfo: PlayerInfo? = null

    private fun shouldUpdateWidget(old: PlayerInfo, new: PlayerInfo): Boolean {
        if (old.songTitle != new.songTitle) return true
        if (old.artistName != new.artistName) return true
        if (old.isPlaying != new.isPlaying) return true
        if (old.albumArtUri != new.albumArtUri) return true
        if ((old.albumArtBitmapData == null) != (new.albumArtBitmapData == null)) return true
        if (old.isFavorite != new.isFavorite || old.canFavorite != new.canFavorite) return true
        if (old.queue != new.queue) return true
        if (old.themeColors != new.themeColors) return true
        if (old.isShuffleEnabled != new.isShuffleEnabled) return true
        if (old.repeatMode != new.repeatMode) return true
        if (old.totalDurationMs != new.totalDurationMs) return true

        val drift = kotlin.math.abs(old.currentPositionMs - new.currentPositionMs)
        return drift > 3000L
    }

    private suspend fun processWidgetUpdateInternal() {
        val playerInfo = buildPlayerInfo()
        val oldInfo = lastWidgetPlayerInfo

        val shouldUpdateWidgets = oldInfo == null || shouldUpdateWidget(oldInfo, playerInfo)
        if (shouldUpdateWidgets) {
            lastWidgetPlayerInfo = playerInfo
            updateGlanceWidgets(playerInfo)
        }
    }

    private suspend fun buildPlayerInfo(): PlayerInfo {
        val player = engine.masterPlayer
        var currentItem: MediaItem? = null
        var isPlaying = false
        var repeatMode = Player.REPEAT_MODE_OFF
        var currentPosition = 0L
        var totalDuration = 0L
        var snapshotTimeline: Timeline = Timeline.EMPTY
        var snapshotNextWindowIndex = C.INDEX_UNSET
        var snapshotShuffleModeEnabled = false
        withContext(Dispatchers.Main) {
            currentItem = player.currentMediaItem
            isPlaying = player.isPlaying
            repeatMode = player.repeatMode
            currentPosition = player.currentPosition
            totalDuration = player.duration.coerceAtLeast(0)
            snapshotTimeline = player.currentTimeline
            snapshotNextWindowIndex = player.nextMediaItemIndex
            snapshotShuffleModeEnabled = player.shuffleModeEnabled
        }

        var shuffleEnabled = isManualShuffleEnabled

        var title = currentItem?.mediaMetadata?.title?.toString().orEmpty()
        var artist = currentItem?.mediaMetadata?.artist?.toString().orEmpty()
        var mediaId = currentItem?.mediaId
        var artworkUri = resolveWidgetArtworkUriCandidates(currentItem?.mediaMetadata).firstOrNull()
        var artworkData = currentItem?.mediaMetadata?.artworkData

        val artworkCandidates = resolveWidgetArtworkUriCandidates(
            metadata = currentItem?.mediaMetadata,
            preferredArtworkUri = artworkUri,
        )
        val (artBytes, artUriString) = getAlbumArtForWidget(
            mediaId = mediaId,
            embeddedArt = artworkData,
            artUris = artworkCandidates,
        )

        val (playerTheme, paletteStyle, colorAccuracyLevel) = withContext(Dispatchers.IO) {
            Triple(
                themePreferencesRepository.playerThemePreferenceFlow.first(),
                AlbumArtPaletteStyle.fromStorageKey(themePreferencesRepository.albumArtPaletteStyleFlow.first().storageKey),
                AlbumArtColorAccuracy.clamp(themePreferencesRepository.albumArtColorAccuracyFlow.first())
            )
        }

        val schemePair: ColorSchemePair? = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && playerTheme == ThemePreference.DYNAMIC ->
                ColorSchemePair(
                    light = dynamicLightColorScheme(applicationContext),
                    dark = dynamicDarkColorScheme(applicationContext)
                )
            artUriString != null ->
                if (
                    artUriString == cachedSchemeArtUri &&
                    paletteStyle == cachedSchemePaletteStyle &&
                    colorAccuracyLevel == cachedSchemeColorAccuracy
                ) {
                    cachedColorSchemePair
                } else {
                    colorSchemeProcessor.getOrGenerateColorScheme(
                        albumArtUri = artUriString,
                        paletteStyle = paletteStyle,
                        colorAccuracyLevel = colorAccuracyLevel
                    ).also {
                        cachedSchemeArtUri = artUriString
                        cachedSchemePaletteStyle = paletteStyle
                        cachedSchemeColorAccuracy = colorAccuracyLevel
                        cachedColorSchemePair = it
                    }
                }
            else -> null
        }

        val widgetColors = schemePair?.let {
            WidgetThemeColors(
                lightSurfaceContainer = it.light.surfaceContainer.toArgb(),
                lightSurfaceContainerLowest = it.light.surfaceContainerLowest.toArgb(),
                lightSurfaceContainerLow = it.light.surfaceContainerLow.toArgb(),
                lightSurfaceContainerHigh = it.light.surfaceContainerHigh.toArgb(),
                lightSurfaceContainerHighest = it.light.surfaceContainerHighest.toArgb(),
                lightTitle = it.light.onSurface.toArgb(),
                lightArtist = it.light.onSurfaceVariant.toArgb(),
                lightPlayPauseBackground = it.light.primary.toArgb(),
                lightPlayPauseIcon = it.light.onPrimary.toArgb(),
                lightPrevNextBackground = it.light.onPrimary.toArgb(),
                lightPrevNextIcon = it.light.primary.toArgb(),
                
                darkSurfaceContainer = it.dark.surfaceContainer.toArgb(),
                darkSurfaceContainerLowest = it.dark.surfaceContainerLowest.toArgb(),
                darkSurfaceContainerLow = it.dark.surfaceContainerLow.toArgb(),
                darkSurfaceContainerHigh = it.dark.surfaceContainerHigh.toArgb(),
                darkSurfaceContainerHighest = it.dark.surfaceContainerHighest.toArgb(),
                darkTitle = it.dark.onSurface.toArgb(),
                darkArtist = it.dark.onSurfaceVariant.toArgb(),
                darkPlayPauseBackground = it.dark.primary.toArgb(),
                darkPlayPauseIcon = it.dark.onPrimary.toArgb(),
                darkPrevNextBackground = it.dark.onPrimary.toArgb(),
                darkPrevNextIcon = it.dark.primary.toArgb()
            )
        }
        val isFavorite = isSongFavorite(mediaId)
        val queueItems = mutableListOf<org.toneshelf.data.model.QueueItem>()
        // Follow the player's actual navigation order so shuffle and repeat-all previews match.
        if (!snapshotTimeline.isEmpty) {
            val window = Timeline.Window()
            val previewIndices = widgetQueuePreviewIndices(
                firstIndex = snapshotNextWindowIndex,
                limit = 4,
                nextIndex = { currentIndex ->
                    if (currentIndex !in 0 until snapshotTimeline.windowCount) {
                        C.INDEX_UNSET
                    } else {
                        snapshotTimeline.getNextWindowIndex(
                            currentIndex,
                            repeatMode,
                            snapshotShuffleModeEnabled,
                        )
                    }
                },
            )

            for (index in previewIndices) {
                if (index !in 0 until snapshotTimeline.windowCount) continue
                snapshotTimeline.getWindow(index, window)
                val mediaItem = window.mediaItem
                val metadataTitle = mediaItem.mediaMetadata.title?.toString()?.trim().orEmpty()
                val metadataArtist = mediaItem.mediaMetadata.artist?.toString()?.trim().orEmpty()
                val initialQueueArtworkUri = resolveWidgetArtworkUriCandidates(mediaItem.mediaMetadata)
                    .firstOrNull()
                val isProviderArtwork = initialQueueArtworkUri?.scheme?.lowercase() == "content" &&
                    initialQueueArtworkUri.authority == "$packageName.provider"
                val needsRepositoryFallback = metadataTitle.isBlank() ||
                    metadataArtist.isBlank() ||
                    initialQueueArtworkUri == null ||
                    isProviderArtwork
                val repositorySong = if (needsRepositoryFallback) {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            musicRepository.getSong(mediaItem.mediaId).first()
                        }
                    }.getOrNull()
                } else {
                    null
                }
                val queueArtworkUri = when {
                    initialQueueArtworkUri == null -> repositoryArtworkUri(repositorySong)
                    isProviderArtwork -> repositoryArtworkUri(repositorySong) ?: initialQueueArtworkUri
                    else -> initialQueueArtworkUri
                }

                mediaItem.toWidgetQueueItem(
                    fallbackTitle = repositorySong?.title
                        .orEmpty()
                        .ifBlank { getString(R.string.unknown_song_title) },
                    fallbackArtist = repositorySong?.displayArtist.orEmpty(),
                    fallbackArtworkUri = queueArtworkUri?.toString(),
                )?.let(queueItems::add)
            }
        }

        return PlayerInfo(
            songTitle = title,
            artistName = artist,
            isPlaying = isPlaying,
            albumArtUri = artUriString,
            albumArtBitmapData = artBytes,
            currentPositionMs = currentPosition,
            totalDurationMs = totalDuration,
            isFavorite = isFavorite,
            canFavorite = supportsTrackLikes(mediaId),
            queue = queueItems,
            themeColors = widgetColors,
            isShuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode,
        )
    }

    private var cachedSchemeArtUri: String? = null
    private var cachedSchemePaletteStyle: AlbumArtPaletteStyle? = null
    private var cachedSchemeColorAccuracy: Int = AlbumArtColorAccuracy.DEFAULT
    private var cachedColorSchemePair: ColorSchemePair? = null
    private var cachedWidgetArtSourceKey: String? = null
    private var cachedWidgetArtResolvedUri: String? = null
    private var cachedWidgetArtBytes: ByteArray? = null
    private var cachedWidgetArtLoadFailureKey: String? = null
    private var cachedWidgetArtLoadFailureAtMs: Long = 0L

    private suspend fun getAlbumArtForWidget(
        mediaId: String?,
        embeddedArt: ByteArray?,
        artUris: List<Uri>,
    ): Pair<ByteArray?, String?> = withContext(Dispatchers.IO) {
        val sanitizedFromEmbedded = embeddedArt?.takeIf { it.isNotEmpty() }?.let { bytes ->
            runCatching {
                ArtworkTransportSanitizer.sanitizeEncodedBytes(
                    data = bytes,
                    config = ArtworkTransportSanitizer.WIDGET_CONFIG,
                )
            }.getOrNull()
        }
        val candidateUriStrings = LinkedHashSet<String>().apply {
            artUris.forEach { candidate ->
                candidate.toString()
                    .takeIf { it.isNotBlank() }
                    ?.let(::add)
            }
        }.toList()
        val preferredUriString = candidateUriStrings.firstOrNull()
        val sourceKey = buildWidgetArtworkSourceKey(
            mediaId = mediaId,
            candidateUriStrings = candidateUriStrings,
        )

        if (sanitizedFromEmbedded != null) {
            cachedWidgetArtSourceKey = sourceKey
            cachedWidgetArtResolvedUri = preferredUriString
            cachedWidgetArtBytes = sanitizedFromEmbedded
            cachedWidgetArtLoadFailureKey = null
            cachedWidgetArtLoadFailureAtMs = 0L
            return@withContext sanitizedFromEmbedded to preferredUriString
        }

        if (sourceKey != null && sourceKey == cachedWidgetArtSourceKey && cachedWidgetArtBytes != null) {
            return@withContext cachedWidgetArtBytes to (cachedWidgetArtResolvedUri ?: preferredUriString)
        }
        if (sourceKey != null && sourceKey == cachedWidgetArtLoadFailureKey) {
            val failureAgeMs = SystemClock.elapsedRealtime() - cachedWidgetArtLoadFailureAtMs
            if (failureAgeMs < WIDGET_ART_FAILURE_RETRY_MS) {
                return@withContext null to preferredUriString
            }
        }

        val repositoryArtUriString = if (mediaId.isNullOrBlank()) {
            null
        } else {
            resolveRepositoryArtworkUri(mediaId)?.toString()
        }
        val resolvedUriStrings = LinkedHashSet<String>().apply {
            addAll(candidateUriStrings)
            repositoryArtUriString
                ?.takeIf { it.isNotBlank() }
                ?.let(::add)
        }

        for (candidateUriString in resolvedUriStrings) {
            val candidateUri = parseArtworkUriString(candidateUriString) ?: continue
            val loadedBytes = loadArtworkBytesForWidget(candidateUri)
            if (loadedBytes != null) {
                cachedWidgetArtSourceKey = sourceKey
                cachedWidgetArtResolvedUri = candidateUriString
                cachedWidgetArtBytes = loadedBytes
                cachedWidgetArtLoadFailureKey = null
                cachedWidgetArtLoadFailureAtMs = 0L
                return@withContext loadedBytes to candidateUriString
            }
        }

        cachedWidgetArtLoadFailureKey = sourceKey
        cachedWidgetArtLoadFailureAtMs = SystemClock.elapsedRealtime()
        return@withContext null to (repositoryArtUriString ?: preferredUriString)
    }

    private fun resolveStoredArtworkUriString(metadata: MediaMetadata?): String? {
        metadata ?: return null
        return metadata.extras
            ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART)
            ?.takeIf { it.isNotBlank() }
            ?: metadata.artworkUri
                ?.toString()
                ?.takeIf { it.isNotBlank() }
    }

    private fun resolveWidgetArtworkUriCandidates(
        metadata: MediaMetadata?,
        preferredArtworkUri: Uri? = null,
    ): List<Uri> {
        val candidates = LinkedHashSet<String>()
        preferredArtworkUri
            ?.toString()
            ?.takeIf { it.isNotBlank() }
            ?.let(candidates::add)
        resolveStoredArtworkUriString(metadata)?.let(candidates::add)
        metadata?.artworkUri
            ?.toString()
            ?.takeIf { it.isNotBlank() }
            ?.let(candidates::add)
        return candidates.mapNotNull(::parseArtworkUriString)
    }

    private fun parseArtworkUriString(rawArtworkUri: String?): Uri? {
        if (rawArtworkUri.isNullOrBlank()) {
            return null
        }

        return MediaItemBuilder.artworkUri(rawArtworkUri)
            ?: if (rawArtworkUri.startsWith("/")) {
                Uri.fromFile(java.io.File(rawArtworkUri))
            } else {
                runCatching { rawArtworkUri.toUri() }.getOrNull()
            }
    }

    private fun buildWidgetArtworkSourceKey(
        mediaId: String?,
        candidateUriStrings: List<String>,
    ): String? {
        val normalizedMediaId = mediaId?.takeIf { it.isNotBlank() }
        if (normalizedMediaId == null && candidateUriStrings.isEmpty()) {
            return null
        }
        return buildString {
            normalizedMediaId?.let {
                append("mediaId=")
                append(it)
            }
            if (candidateUriStrings.isNotEmpty()) {
                if (isNotEmpty()) append('|')
                append(candidateUriStrings.joinToString(separator = ","))
            }
        }
    }

    private fun resolveArtworkUri(metadata: MediaMetadata?): Uri? {
        metadata ?: return null
        metadata.artworkUri?.let { return it }
        val extrasUri = metadata.extras
            ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return parseArtworkUriString(extrasUri)
    }

    private suspend fun resolveRepositoryArtworkUri(mediaId: String?): Uri? {
        val songId = mediaId?.takeIf { it.isNotBlank() } ?: return null
        val song = withContext(Dispatchers.IO) {
            musicRepository.getSong(songId).first()
        }
        return repositoryArtworkUri(song)
    }

    private fun repositoryArtworkUri(song: Song?): Uri? {
        song ?: return null
        return MediaItemBuilder.artworkUri(song.albumArtUriString)
            ?: song.albumArtUriString
                ?.takeIf { it.isNotBlank() }
                ?.let { raw ->
                    if (raw.startsWith("/")) Uri.fromFile(java.io.File(raw))
                    else runCatching { Uri.parse(raw) }.getOrNull()
                }
    }

    public suspend fun loadArtworkBytesForWidget(uri: Uri): ByteArray? {
        val uriString = uri.toString()
        val scheme = uri.scheme?.lowercase()
        val isLocalArtworkUri = org.toneshelf.utils.LocalArtworkUri.isLocalArtworkUri(uriString)
        return when {
            isLocalArtworkUri || scheme == "content" || scheme == "file" || scheme == "android.resource" -> {
                runCatching {
                    AlbumArtUtils.openArtworkInputStream(applicationContext, uri)?.use { input ->
                        readBytesCapped(input, ArtworkTransportSanitizer.WIDGET_CONFIG.sourceBytesLimit)
                            ?.let { bytes ->
                                ArtworkTransportSanitizer.sanitizeEncodedBytes(
                                    data = bytes,
                                    config = ArtworkTransportSanitizer.WIDGET_CONFIG,
                                )
                            }
                    }
                }.getOrElse { error ->
                    Timber.tag(TAG).w(error, "Widget artwork read failed for local uri=%s", uri)
                    null
                }
            }
            scheme == "http" || scheme == "https" -> {
                var connection: HttpURLConnection? = null
                try {
                    connection = (URL(uriString).openConnection() as? HttpURLConnection)
                        ?: return null
                    connection.connectTimeout = 4_000
                    connection.readTimeout = 6_000
                    connection.instanceFollowRedirects = true
                    connection.doInput = true
                    connection.inputStream.use { input ->
                        readBytesCapped(input, ArtworkTransportSanitizer.WIDGET_CONFIG.sourceBytesLimit)
                            ?.let { bytes ->
                                ArtworkTransportSanitizer.sanitizeEncodedBytes(
                                    data = bytes,
                                    config = ArtworkTransportSanitizer.WIDGET_CONFIG,
                                )
                            }
                    }
                } catch (error: Exception) {
                    Timber.tag(TAG).w(error, "Widget artwork read failed for remote uri=%s", uri)
                    null
                } finally {
                    connection?.disconnect()
                }
            }
            else -> loadArtworkBytesViaCoil(applicationContext, uri)
        }
    }

    private fun readBytesCapped(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        val output = ByteArrayOutputStream(DEFAULT_STREAM_BUFFER_SIZE * 4)
        val buffer = ByteArray(DEFAULT_STREAM_BUFFER_SIZE)
        var totalRead = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            totalRead += read
            if (totalRead > maxBytes) return null
            output.write(buffer, 0, read)
        }
        return output.toByteArray().takeIf { it.isNotEmpty() }
    }

    private suspend fun updateGlanceWidgets(playerInfo: PlayerInfo) = withContext(Dispatchers.IO) {
        try {
            val glanceManager = GlanceAppWidgetManager(applicationContext)
            val widgetPlayerInfo = playerInfo.toWidgetTransportState()

            val glanceIds = glanceManager.getGlanceIds(PixelPlayerGlanceWidget::class.java)
            glanceIds.forEach { id ->
                updateAppWidgetState(applicationContext, PlayerInfoStateDefinition, id) { widgetPlayerInfo }
                PixelPlayerGlanceWidget().update(applicationContext, id)
            }

            val barGlanceIds = glanceManager.getGlanceIds(BarWidget4x1::class.java)
            barGlanceIds.forEach { id ->
                updateAppWidgetState(applicationContext, PlayerInfoStateDefinition, id) { widgetPlayerInfo }
                BarWidget4x1().update(applicationContext, id)
            }

            val controlGlanceIds = glanceManager.getGlanceIds(ControlWidget4x2::class.java)
            controlGlanceIds.forEach { id ->
                updateAppWidgetState(applicationContext, PlayerInfoStateDefinition, id) { widgetPlayerInfo }
                ControlWidget4x2().update(applicationContext, id)
            }

            val gridGlanceIds = glanceManager.getGlanceIds(GridWidget2x2::class.java)
            gridGlanceIds.forEach { id ->
                updateAppWidgetState(applicationContext, PlayerInfoStateDefinition, id) { widgetPlayerInfo }
                GridWidget2x2().update(applicationContext, id)
            }
            
            if (glanceIds.isNotEmpty() || barGlanceIds.isNotEmpty() || controlGlanceIds.isNotEmpty() || gridGlanceIds.isNotEmpty()) {
                Timber.tag(TAG)
                    .d("Widgets updated: ${playerInfo.songTitle} (Original: ${glanceIds.size}, Bar: ${barGlanceIds.size}, Control: ${controlGlanceIds.size})")
            } else {
                Timber.tag(TAG).w("No widgets found to update")
            }
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Error updating the widget")
        }
    }

    private fun PlayerInfo.toWidgetTransportState(): PlayerInfo {
        return copy(
            lyrics = null,
            isLoadingLyrics = false,
            queue = queue.take(WIDGET_QUEUE_PREVIEW_LIMIT),
        )
    }

    fun isSongFavorite(songId: String?): Boolean {
        return songId != null && favoriteSongIds.contains(songId)
    }

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        val hasPlaybackIntent = session.player.hasForegroundPlaybackIntent()

        val shouldStartInForeground = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            startInForegroundRequired || hasPlaybackIntent
        } else {
            startInForegroundRequired
        }

        try {
            super.onUpdateNotification(session, shouldStartInForeground)
            if (session.player.mediaItemCount > 0) {
                clearTemporaryForegroundNotification()
            }
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "onUpdateNotification suppressed: ${e.message}")
        }
    }

    override fun startForegroundService(serviceIntent: Intent?): ComponentName? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return try {
                super.startForegroundService(serviceIntent)
            } catch (e: ForegroundServiceStartNotAllowedException) {
                Timber.tag(TAG).w(
                    e,
                    "startForegroundService not allowed; ignoring redundant self-start request"
                )
                serviceIntent?.component ?: ComponentName(this, javaClass)
            } catch (e: BackgroundServiceStartNotAllowedException) {
                Timber.tag(TAG).w(
                    e,
                    "startForegroundService blocked (app in background); ignoring self-start request"
                )
                serviceIntent?.component ?: ComponentName(this, javaClass)
            }
        }
        return super.startForegroundService(serviceIntent)
    }

    private fun refreshMediaSessionUi(session: MediaSession, force: Boolean = false) {
        val pendingSignature = buildMediaButtonPreferencesSignature(session)
        if (!force && pendingSignature == lastAppliedMediaButtonSignature) {
            return
        }

        mediaSessionButtonRefreshJob?.cancel()
        mediaSessionButtonRefreshJob = serviceScope.launch {
            if (!force) {
                delay(MEDIA_SESSION_BUTTON_DEBOUNCE_MS)
            }
            if (mediaSession !== session) {
                return@launch
            }

            val latestSignature = buildMediaButtonPreferencesSignature(session)
            if (latestSignature == lastAppliedMediaButtonSignature) {
                return@launch
            }

            val buttons = buildMediaButtonPreferences(session)
            session.setMediaButtonPreferences(buttons)
            lastAppliedMediaButtonSignature = latestSignature
        }
    }

    private fun closeNotificationPlayer() {
        stopPlaybackAndUnload(
            reason = "notification_close_button",
            preservePlaybackSnapshot = false
        )
    }

    private fun stopPlaybackAndUnload(
        reason: String,
        preservePlaybackSnapshot: Boolean = true,
    ) {
        Timber.tag(TAG).d(
            "Stopping playback and unloading service. reason=%s",
            reason
        )
        isPlaybackUnloadInProgress = true
        followUpMediaSessionUiRefreshJob?.cancel()
        mediaSessionButtonRefreshJob?.cancel()
        debouncedWidgetUpdateJob?.cancel()
        playbackSnapshotPersistJob?.cancel()

        val sessionToRelease = mediaSession
        val player = sessionToRelease?.player ?: engine.masterPlayer

        clearHeadsetReconnectResume()
        sleepTimerController.cancelTimer()
        sleepTimerController.stopCountedPlay(restoreRepeatMode = false)

        if (preservePlaybackSnapshot) {
            persistPlaybackSnapshotOnUnload()
        } else {
            clearPlaybackSnapshotOnUnload()
        }

        listeningStatsTracker.finalizeCurrentSession(forceSynchronousPersistence = true)

        player.playWhenReady = false
        player.stop()
        player.clearMediaItems()

        requestWidgetFullUpdate(force = true)
        stopForeground(STOP_FOREGROUND_REMOVE)
        clearTemporaryForegroundNotification()

        stopSelf()
    }

    private fun persistPlaybackSnapshotOnUnload() {
        val snapshot = restoringSnapshot?.copy(playWhenReady = false)
            ?: capturePlaybackSnapshotFromPlayer(playWhenReadyOverride = false)
        writePlaybackSnapshotOnUnload(snapshot)
    }

    private fun clearPlaybackSnapshotOnUnload() {
        writePlaybackSnapshotOnUnload(null)
    }

    private fun writePlaybackSnapshotOnUnload(snapshot: PlaybackQueueSnapshot?) {
        playbackSnapshotUnloadWriteJob?.cancel()
        playbackSnapshotUnloadWriteJob = appScope.launch {
            runCatching {
                userPreferencesRepository.setPlaybackQueueSnapshot(snapshot)
            }.onFailure { e ->
                Timber.tag(TAG).w(e, "Failed to persist playback snapshot during unload")
            }
        }
    }

    /**
     * A debounced snapshot persist that is still pending at [onDestroy] would be
     * silently cancelled, leaving a stale "playing" snapshot behind — reopening the
     * app would then fake-resume playback that the system already tore down. Flush
     * it now, forced to a paused state, so the next restore comes back paused at
     * the correct position.
     */
    private fun flushPendingPlaybackSnapshotOnDestroy() {
        if (isPlaybackUnloadInProgress) return
        restoringSnapshot?.let {
            writePlaybackSnapshotOnUnload(it.copy(playWhenReady = false))
            return
        }
        if (playbackSnapshotPersistJob?.isActive != true) return
        playbackSnapshotPersistJob?.cancel()
        val snapshot = capturePlaybackSnapshotFromPlayer(playWhenReadyOverride = false)
            ?: return
        writePlaybackSnapshotOnUnload(snapshot)
    }

    private fun refreshMediaSessionUiWithFollowUp(
        session: MediaSession,
        delayMs: Long = 250L
    ) {
        refreshMediaSessionUi(session, force = true)
        followUpMediaSessionUiRefreshJob?.cancel()
        followUpMediaSessionUiRefreshJob = serviceScope.launch {
            delay(delayMs)
            if (mediaSession === session) {
                refreshMediaSessionUi(session)
            }
        }
    }

    private fun updateManualShuffleState(
        session: MediaSession,
        enabled: Boolean,
        broadcast: Boolean
    ) {
        val changed = isManualShuffleEnabled != enabled
        isManualShuffleEnabled = enabled
        session.player.shuffleModeEnabled = enabled
        
        if (persistentShuffleEnabled) {
            serviceScope.launch {
                userPreferencesRepository.setShuffleOn(enabled)
            }
        }

        if (broadcast && changed) {
            val args = Bundle().apply {
                putBoolean(MusicNotificationProvider.EXTRA_SHUFFLE_ENABLED, enabled)
            }
            session.broadcastCustomCommand(
                SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_SET_SHUFFLE_STATE, Bundle.EMPTY),
                args
            )
        }
        refreshMediaSessionUi(session)
        requestWidgetFullUpdate(force = true)
    }

    private fun setCurrentSongFavoriteState(
        session: MediaSession,
        targetFavoriteState: Boolean
    ): ListenableFuture<SessionResult> {
        val songId = session.player.currentMediaItem?.mediaId
            ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_UNKNOWN))

        if (!supportsTrackLikes(songId)) {
            return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
        }
        val isCurrentlyFavorite = favoriteSongIds.contains(songId)
        if (isCurrentlyFavorite == targetFavoriteState) {
            refreshMediaSessionUi(session)
            requestWidgetFullUpdate(force = true)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        favoriteSongIds = if (targetFavoriteState) {
            favoriteSongIds + songId
        } else {
            favoriteSongIds - songId
        }

        refreshMediaSessionUi(session)
        requestWidgetFullUpdate(force = true)

        serviceScope.launch {
            Timber.tag("MusicService")
                .d("Applying favorite=$targetFavoriteState for songId: $songId")
            musicRepository.setFavoriteStatus(songId, targetFavoriteState)
            refreshMediaSessionUi(session)
            requestWidgetFullUpdate(force = true)
        }

        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    /**
     * @param exposeInternalArtwork the request comes from this app's own controller. Its items
     *   also keep their playlist tag: the rebuilt items come from the library and would
     *   otherwise drop it, turning off the playlist's transitions. Only the app itself is
     *   trusted to set it.
     */
    private suspend fun resolveMediaItemsByIds(
        requestedItems: List<MediaItem>,
        exposeInternalArtwork: Boolean = false,
    ): TrustedMediaItemsResolution {
        val songIds = requestedItems.map { it.mediaId }
        val songs = musicRepository.getSongsByIds(songIds).first()
        val songMap = songs.associateBy { it.id }

        val resolution = resolveMediaItemsWithTrustedArtworkGrants(requestedItems) { mediaId ->
            songMap[mediaId]?.let { song ->
                if (exposeInternalArtwork) {
                    MediaItemBuilder.build(song)
                } else {
                    MediaItemBuilder.buildForExternalController(this, song)
                }
            }
        }
        if (!exposeInternalArtwork) return resolution
        // One resolved item per requested item, in order.
        return resolution.copy(
            mediaItems = resolution.mediaItems.mapIndexed { index, item ->
                val entry = requestedItems.getOrNull(index) ?: return@mapIndexed item
                MediaItemBuilder.withQueueSource(
                    MediaItemBuilder.withPlaylistId(item, MediaItemBuilder.playlistIdOf(entry)), MediaItemBuilder.queueSource(entry)
                )
            }.toMutableList()
        )
    }

    /**
     * Custom session commands mutate app state, so they are limited to our own controllers
     * (in-app UI, media notification) and controllers the system marks as trusted
     * (System UI and trusted notification listeners).
     */
    private fun isPrivilegedController(controller: MediaSession.ControllerInfo): Boolean {
        return controller.packageName == packageName || controller.isTrusted
    }

    /**
     * Controllers connected before the current item changed need a fresh, narrowly scoped read
     * grant for each new artwork URI. The provider enforces these grants when opening a file.
     */
    private fun grantArtworkUriPermissionsToConnectedControllers(mediaItem: MediaItem) {
        val session = mediaSession ?: return
        val externalPackages = session.connectedControllers
            .asSequence()
            .map { it.packageName }
            .distinct()
            .filter { it.isNotBlank() && it != packageName }
            .toList()
        if (externalPackages.isEmpty()) return
        serviceScope.launch(Dispatchers.IO) {
            externalPackages.forEach { grantArtworkUriPermissions(it, listOf(mediaItem)) }
        }
    }

    private fun grantArtworkUriPermissions(
        targetPackage: String,
        mediaItems: List<MediaItem>
    ) {
        if (targetPackage.isBlank()) return

        val providerAuthority = "$packageName.provider"
        val artworkAuthority = "$packageName.artwork"
        mediaItems.forEach { mediaItem ->
            val storedArtworkUri = resolveStoredArtworkUriString(mediaItem.mediaMetadata)
            val artworkUri = MediaItemBuilder.externalControllerArtworkUri(
                context = this,
                rawArtworkUri = storedArtworkUri
            ) ?: resolveArtworkUri(mediaItem.mediaMetadata) ?: return@forEach
            val authority = artworkUri.authority
            if (artworkUri.scheme?.lowercase() != "content" ||
                (authority != providerAuthority && authority != artworkAuthority)
            ) {
                return@forEach
            }

            runCatching {
                grantUriPermission(targetPackage, artworkUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.onFailure { error ->
                Timber.tag(TAG).w(
                    error,
                    "Failed to grant artwork URI permission to package=%s uri=%s",
                    targetPackage,
                    artworkUri
                )
            }
        }
    }

    private fun buildMediaButtonPreferencesSignature(session: MediaSession): String {
        val player = session.player
        return buildString {
            append(player.currentMediaItem?.mediaId.orEmpty())
            append('|')
            append(isSongFavorite(player.currentMediaItem?.mediaId))
            append('|')
            append(isManualShuffleEnabled)
            append('|')
            append(player.repeatMode)
        }
    }

    private fun buildMediaButtonPreferences(session: MediaSession): List<CommandButton> {
        val player = session.player
        val songId = player.currentMediaItem?.mediaId
        val isFavorite = isSongFavorite(songId)
        val likeButton = CommandButton.Builder(
            if (isFavorite) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED
        )
            .setDisplayName("Like")
            .setSessionCommand(SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_LIKE, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val shuffleOn = isManualShuffleEnabled
        val shuffleCommandAction = if (shuffleOn) {
            MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_OFF
        } else {
            MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_ON
        }
        val shuffleButton = CommandButton.Builder(
            if (shuffleOn) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF
        )
            .setDisplayName("Shuffle")
            .setSessionCommand(SessionCommand(shuffleCommandAction, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val repeatButton = CommandButton.Builder(
            when (player.repeatMode) {
                Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE
                Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
                else -> CommandButton.ICON_REPEAT_OFF
            }
        )
            .setDisplayName("Repeat")
            .setSessionCommand(SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val closeButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(R.drawable.rounded_close_24)
            .setDisplayName(getString(R.string.close_notification_player))
            .setSessionCommand(SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_CLOSE_PLAYER, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        return listOfNotNull(likeButton.takeIf { supportsTrackLikes(songId) }, closeButton, shuffleButton, repeatButton)
    }

    /**
     * Bridges a suspend block into a [ListenableFuture] for Media3 callback methods.
     */
    private fun <T> CoroutineScope.future(block: suspend () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        launch(Dispatchers.IO) {
            try {
                future.set(block())
            } catch (e: Exception) {
                future.setException(e)
            }
        }
        return future
    }
}
