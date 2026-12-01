package com.mitansh.sidea.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.mitansh.sidea.core.Track
import com.mitansh.sidea.data.history.HistoryPolicy
import com.mitansh.sidea.data.history.ListeningSession
import com.mitansh.sidea.data.library.LibraryRepository
import com.mitansh.sidea.data.library.ListeningStatsRepository
import com.mitansh.sidea.data.library.SideADatabase
import com.mitansh.sidea.data.offline.OfflineRepository
import com.mitansh.sidea.data.similar.MusicBrainzRepository
import com.mitansh.sidea.data.similar.NeighbourhoodRadio
import com.mitansh.sidea.data.similar.SimilarityRepository
import com.mitansh.sidea.data.youtube.YouTubeCatalog
import com.mitansh.sidea.data.youtube.SongRadioRepository
import com.mitansh.sidea.data.youtube.SongRadioMixer
import com.mitansh.sidea.data.youtube.TasteProfile
import com.mitansh.sidea.playback.sabr.SabrRoutingDataSourceFactory
import com.mitansh.sidea.playback.feedback.ArtistFeedbackStore
import com.mitansh.sidea.playback.feedback.PlaybackFeedbackPolicy
import com.mitansh.sidea.playback.feedback.SharedPreferencesFeedbackStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import android.net.Uri
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.SettableFuture
import com.mitansh.sidea.MainActivity
import com.mitansh.sidea.R

@UnstableApi
class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private lateinit var crossfade: PlaybackCrossfade
    private lateinit var library: LibraryRepository
    private lateinit var feedback: ArtistFeedbackStore
    private lateinit var stats: ListeningStatsRepository
    private var activeItem: MediaItem? = null
    private var activeIndex = -1
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val listening = ListeningSession()
    private var listenedDay = Long.MIN_VALUE
    private var pendingListenedMs = 0L
    private var recorded = false
    private val tracksById = TrackMetadataRegistry()
    private val queue = PlaybackQueueCoordinator()
    private val radio = SongRadioRepository()
    private val catalog = YouTubeCatalog()
    private val neighbourhood = NeighbourhoodRadio(MusicBrainzRepository(), SimilarityRepository())
    // The preferences and the snapshot need a context, and a service's base context is not
    // available while the fields are initialised. They are therefore built in onCreate.
    private lateinit var spokenAudio: com.mitansh.sidea.data.library.SpokenAudio
    private lateinit var deviceAudio: com.mitansh.sidea.data.library.DeviceAudio
    private lateinit var listeningPreferences: com.mitansh.sidea.data.radio.ListeningPreferences
    private var privateTrack = false
    private var gapJob: Job? = null
    private var smartJob: Job? = null
    private var smartRetryAt = 0L
    private var beatAnalysis: Job? = null
    private val beatGrids = linkedMapOf<String, LocalBeatGrid?>()
    private var recentUids = emptySet<String>()
    private var broadcastState: Pair<String?, Boolean>? = null
    private lateinit var radioPreferences: com.mitansh.sidea.data.radio.RadioPreferences
    private lateinit var queueSnapshots: QueueSnapshotStore
    private var restoringQueue = false
    private val neighbourhoodCache = java.util.concurrent.ConcurrentHashMap<String, List<Track>>()
    private val earlySkips = mutableMapOf<String, Int>()
    private var radioJob: Job? = null
    private var radioRetryAt = 0L
    private var radioFailures = 0
    private val snapshotWriteMutex = kotlinx.coroutines.sync.Mutex()
    private var snapshotRevision = 0L
    private var writtenSnapshotRevision = 0L
    private val recovery = PlaybackRecovery()
    private var recoveryJob: Job? = null
    private var waitingForNetwork: Pair<PlaybackRecovery.Ticket, androidx.media3.common.PlaybackException>? = null
    private var networkCallback: android.net.ConnectivityManager.NetworkCallback? = null
    private lateinit var quietNotifications: QuietPlaybackNotifications
    private var likedUids = emptySet<String>()
    private var savingFromNotification = false
    private val saveCommand = SessionCommand("com.mitansh.sidea.SAVE_LIKED_SONG", Bundle.EMPTY)
    private lateinit var sleepTimer: SleepTimerController
    private lateinit var sleepTimerCommands: SleepTimerCommandDispatcher
    private val queueOrder = QueueOrderPolicy()
    private val queueCommand = SessionCommand(QueueRequest.ACTION, Bundle.EMPTY)
    private var editingQueue = false
    private val queueCommands by lazy { QueueCommandDispatcher(object : QueueMutationPort {
        override val occurrences get() = queueOccurrences()
        override val currentIndex get() = player.currentMediaItemIndex
        override fun insert(index: Int, track: Track, occurrence: QueueOccurrence) {
            if (player.mediaItemCount == 0) {
                radioJob?.cancel(); radioJob = null
                radioRetryAt = 0L; radioFailures = 0; earlySkips.clear()
                queue.begin(track)
            }
            player.addMediaItem(index, prepareItem(withOccurrence(mediaItemFor(track), occurrence)))
        }
        override fun remove(index: Int) = player.removeMediaItem(index)
        override fun move(from: Int, to: Int) = player.moveMediaItem(from, to)
        override fun synchronizeOrder() {
            player.setShuffleOrder(queueShuffleOrder(player.mediaItemCount))
        }
    }, queueOrder) }

    override fun onCreate() {
        super.onCreate()
        // The base context is only available from here on.
        radioPreferences = com.mitansh.sidea.data.radio.RadioPreferences.of(this)
        listeningPreferences = com.mitansh.sidea.data.radio.ListeningPreferences.of(this)
        queueSnapshots = QueueSnapshotStore(this)
        deviceAudio = com.mitansh.sidea.data.library.DeviceAudio(this)
        spokenAudio = com.mitansh.sidea.data.library.SpokenAudio(this)
        val db = SideADatabase.get(this)
        library = LibraryRepository(db.historyDao(), db.favoritesDao())
        feedback = ArtistFeedbackStore(SharedPreferencesFeedbackStorage(this))
        stats = ListeningStatsRepository(db.listeningStatsDao())
        quietNotifications = QuietPlaybackNotifications.get(this)
        player = createAudioPlayer(handleFocus = true)
        crossfade = PlaybackCrossfade(player) { createAudioPlayer(handleFocus = false) }
        player.setShuffleOrder(queueShuffleOrder(0))
        sleepTimer = SleepTimerController(SystemClock::elapsedRealtime, { player.pause() }, { state ->
            // Existing WAKE_LOCK permission. Only an armed timer changes the default wake mode;
            // ExoPlayer releases the lock while paused, and elapsedRealtime still advances.
            player.setWakeMode(if (state.mode == SleepTimerCommands.MODE_OFF) C.WAKE_MODE_NONE else C.WAKE_MODE_LOCAL)
            player.pauseAtEndOfMediaItems = !listeningPreferences.gapless || state.mode == SleepTimerCommands.MODE_END_OF_TRACK
            publishSleepTimer()
        })
        sleepTimerCommands = SleepTimerCommandDispatcher(sleepTimer)
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                quietNotifications.setPlaybackActive(PlaybackQuietPolicy.isActive(player.playWhenReady,
                    player.mediaItemCount, player.playbackState, player.playbackSuppressionReason))
                broadcastPlaybackStatus()
            }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                sleepTimer.onTrackTransition(reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
                clearRecovery()
                if (!privateTrack && !listeningPreferences.isPrivate && PlaybackFeedbackPolicy.isNegativeFeedback(
                        PlaybackFeedbackPolicy.changeFor(reason),
                        listening.accumulatedMs,
                        PlaybackFeedbackPolicy.directionFor(activeIndex, player.currentMediaItemIndex))) {
                    activeItem?.let { previous ->
                        if (tasteExcluded(previous)) return@let
                        val artist = previous.mediaMetadata.artist?.toString().orEmpty()
                        feedback.recordSkip(artist)
                        earlySkips[previous.mediaId] = ((earlySkips[previous.mediaId] ?: 0) + 1).coerceAtMost(10)
                        val skipped = trackOf(previous)
                        scope.launch { stats.recordSkip(skipped) }
                    }
                }
                flushListenedTime()
                activeItem = item
                privateTrack = listeningPreferences.isPrivate
                activeIndex = player.currentMediaItemIndex
                listening.startTrack(player.currentPosition); recorded = false
                refreshMediaButtons()
            }
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (!restoringQueue) {
                    if (!shuffleModeEnabled) clearSmartShuffle()
                    val entries = queueOccurrences()
                    applyQueueOrder(queueOrder.planned(entries, player.currentMediaItemIndex, shuffleModeEnabled,
                        preferLater = recentOccurrences(entries, playerTimeline())))
                }
                saveQueueSnapshot()
                refreshMediaButtons()
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) { recordIfQualified(); listening.onPaused(); flushListenedTime() }
                saveQueueSnapshot()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady) {
                    crossfade.cancel()
                    cancelPendingRecovery()
                }
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                    val timerEnding = sleepTimer.state.mode == SleepTimerCommands.MODE_END_OF_TRACK
                    sleepTimer.onTrackEnded()
                    if (!timerEnding && !listeningPreferences.gapless && player.hasNextMediaItem()) {
                        val oldItem = player.currentMediaItem
                        gapJob?.cancel()
                        gapJob = scope.launch {
                            delay(250)
                            if (!player.playWhenReady && player.currentMediaItem == oldItem &&
                                sleepTimer.state.mode != SleepTimerCommands.MODE_END_OF_TRACK) player.play()
                        }
                    }
                } else {
                    gapJob?.cancel()
                    gapJob = null
                }
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    if (!crossfade.handingOff) crossfade.cancel()
                    gapJob?.cancel()
                    gapJob = null
                    if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex) {
                        sleepTimer.onTrackTransition(automatic = false)
                    } else if (player.duration > 0L && newPosition.positionMs >= player.duration) {
                        // A paused seek to the known end need not emit STATE_ENDED immediately.
                        sleepTimer.onTrackEnded()
                    }
                }
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION ||
                    reason == Player.DISCONTINUITY_REASON_SEEK && oldPosition.mediaItemIndex != newPosition.mediaItemIndex) {
                    flushPrevious(oldPosition)
                    // A song that reached its end was listened to, even though the play itself was
                    // already recorded when it qualified.
                    if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION || crossfade.handingOff) {
                        oldPosition.mediaItem?.let { recordCompletion(it) }
                    }
                }
                if (reason == Player.DISCONTINUITY_REASON_SEEK) listening.onSeek(newPosition.positionMs)
                saveQueueSnapshot()
            }
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                val ids = (0 until player.mediaItemCount).mapTo(mutableSetOf()) { player.getMediaItemAt(it).mediaId }
                tracksById.retain(ids)
                saveQueueSnapshot()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    sleepTimer.onTrackEnded()
                    recordIfQualified(true)
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                recoverFromPlaybackError(error)
            }
        })
        val openPlayer = PendingIntent.getActivity(this, 40,
            Intent(this, MainActivity::class.java).putExtra("open_player", true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.ic_status) })
        session = MediaSession.Builder(this, player).setSessionActivity(openPlayer).setCallback(object : MediaSession.Callback {
            override fun onConnectAsync(mediaSession: MediaSession, controller: MediaSession.ControllerInfo): ListenableFuture<MediaSession.ConnectionResult> {
                val base = MediaSession.ConnectionResult.AcceptedResultBuilder(mediaSession, controller).build()
                val commands = base.availableSessionCommands.buildUpon()
                if (controller.isTrusted || controller.packageName == packageName) {
                    commands.add(saveCommand)
                    commands.add(SleepTimerCommands.SET)
                    commands.add(SleepTimerCommands.GET)
                    commands.add(queueCommand)
                }
                return Futures.immediateFuture(MediaSession.ConnectionResult.AcceptedResultBuilder(mediaSession, controller)
                    .setAvailableSessionCommands(commands.build()).build())
            }
            override fun onCustomCommand(mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
                 command: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                if (command.customAction == QueueRequest.ACTION)
                    return Futures.immediateFuture(handleQueueCommand(controller, args))
                if (command.customAction == SleepTimerCommands.ACTION_SET || command.customAction == SleepTimerCommands.ACTION_GET)
                    return Futures.immediateFuture(handleSleepTimerCommand(controller, command, args))
                if (command.customAction != saveCommand.customAction) return super.onCustomCommand(mediaSession, controller, command, args)
                val track = player.currentMediaItem?.let(::trackOf)
                    ?: return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_INVALID_STATE))
                if (savingFromNotification) return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_INVALID_STATE))
                savingFromNotification = true
                refreshMediaButtons()
                val result = SettableFuture.create<SessionResult>()
                scope.launch {
                    try {
                        library.toggleFavorite(track)
                        result.set(SessionResult(SessionResult.RESULT_SUCCESS))
                    } catch (cancel: kotlinx.coroutines.CancellationException) { result.cancel(false); throw cancel
                    } catch (_: Exception) { result.set(SessionResult(SessionResult.RESULT_ERROR_UNKNOWN))
                    } finally { savingFromNotification = false; refreshMediaButtons() }
                }
                return result
            }
            override fun onPlayerInteractionFinished(mediaSession: MediaSession, controllerInfo: MediaSession.ControllerInfo,
                                                     playerCommands: Player.Commands) {
                if (playerCommands.contains(Player.COMMAND_PREPARE)) clearRecovery()
                if (playerCommands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) ||
                    playerCommands.contains(Player.COMMAND_SEEK_TO_MEDIA_ITEM)) crossfade.cancel()
                if (playerCommands.contains(Player.COMMAND_PLAY_PAUSE)) {
                    gapJob?.cancel()
                    gapJob = null
                }
                if (playerCommands.contains(Player.COMMAND_PLAY_PAUSE) && player.playWhenReady && player.playerError != null) {
                    clearRecovery()
                    player.prepare()
                }
            }
            override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
                                         mediaItems: List<MediaItem>): ListenableFuture<List<MediaItem>> {
                return Futures.immediateFuture(mediaItems.map { prepareItem(it, fresh = true) })
            }
            override fun onSetMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
                                         mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long)
                : ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                recordIfQualified()
                crossfade.cancel()
                clearRecovery()
                radioJob?.cancel(); radioJob = null
                radioRetryAt = 0L; radioFailures = 0; earlySkips.clear()
                clearSmartShuffle()
                activeItem = null; activeIndex = -1
                queue.begin(mediaItems.map(::trackOf), startIndex)
                val prepared = mediaItems.map { prepareItem(it, fresh = true) }
                queueOrder.restore(prepared.map { it.mediaMetadata.extras!!.getString(QueueRequest.ID)!! })
                val ordered = if (player.shuffleModeEnabled) {
                    val entries = prepared.map { item -> QueueOccurrence(item.mediaMetadata.extras!!.getString(QueueRequest.ID)!!) }
                    val byId = prepared.associateBy { it.mediaMetadata.extras!!.getString(QueueRequest.ID)!! }
                    queueOrder.planned(entries, startIndex, true, preferLater = recentOccurrences(entries, prepared.map(::trackOf))).map { byId.getValue(it) }
                } else prepared
                return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(
                    ordered, startIndex, startPositionMs))
            }
        }).build()
        publishSleepTimer()
        scope.launch {
            // Service-owned, not tied to playback progress, Activity collectors, or wall-clock time.
            // Each wake reads the current state, so a replaced/cancelled deadline cannot fire later.
            while (true) {
                sleepTimer.tick()
                publishSleepTimer()
                val remaining = sleepTimer.remainingMs()
                delay(if (remaining > 0L) remaining.coerceAtMost(1_000L) else 1_000L)
            }
        }
        refreshMediaButtons()
        scope.launch {
            while (true) {
                val fadeSeconds = listeningPreferences.crossfadeSeconds
                val automix = listeningPreferences.automix
                val enabled = sleepTimer.state.mode == SleepTimerCommands.MODE_OFF &&
                    player.repeatMode != Player.REPEAT_MODE_ONE && player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                    player.currentMediaItem?.let(::trackOf)?.source != com.mitansh.sidea.core.SOURCE_SPOKEN_AUDIO
                val beat = if (enabled && automix && player.playWhenReady) upcomingBeatTransition() else null
                crossfade.tick(fadeSeconds * 1_000L, enabled, beat)
                delay(if ((fadeSeconds > 0 || automix) && player.playWhenReady) 55L else 500L)
            }
        }
        scope.launch {
            library.observeFavorites().collect { favorites ->
                likedUids = favorites.mapTo(mutableSetOf()) { it.uid }
                refreshMediaButtons()
            }
        }
        scope.launch {
            while (true) {
                quietNotifications.heartbeat()
                if (player.isPlaying) {
                    recordIfQualified()
                    maybeFetchSmartShuffle()
                    maybeFetchRadio()
                    saveQueueSnapshot()
                }
                delay(1_000)
            }
        }
        scope.launch { library.observeHistory().collect { recentUids = it.take(40).mapTo(hashSetOf()) { track -> track.uid } } }
        var wasOfflineOnly = listeningPreferences.offlineOnly
        var smartWasEnabled = listeningPreferences.smartShuffle
        scope.launch {
            listeningPreferences.revision.collect {
                player.pauseAtEndOfMediaItems = !listeningPreferences.gapless ||
                    sleepTimer.state.mode == SleepTimerCommands.MODE_END_OF_TRACK
                if (smartWasEnabled && !listeningPreferences.smartShuffle) clearSmartShuffle()
                smartWasEnabled = listeningPreferences.smartShuffle
                if (listeningPreferences.isPrivate && !privateTrack) {
                    flushListenedTime()
                    privateTrack = true
                }
                val offlineOnly = listeningPreferences.offlineOnly
                if (offlineOnly != wasOfflineOnly) {
                    wasOfflineOnly = offlineOnly
                    radioJob?.cancel()
                    if (offlineOnly) {
                        val track = player.currentMediaItem?.let(::trackOf)
                        if (track != null && track.source != com.mitansh.sidea.core.SOURCE_DEVICE_AUDIO &&
                            !OfflineRepository.get(this@PlaybackService).isReadyForOffline(track.id)) player.stop()
                    } else {
                        resumeAfterNetworkRecovery()
                        radioFailures = 0
                        radioRetryAt = 0
                    }
                }
                broadcastPlaybackStatus()
            }
        }
        registerNetworkCallback()
        restoreQueueSnapshot()
        // Songs that qualified earlier may still be waiting for an allowed network.
        scope.launch { OfflineRepository.get(this@PlaybackService).flushPendingAutomatic() }
    }

    private fun upcomingBeatTransition(): BeatTransition? {
        val current = player.currentMediaItem ?: return null
        val nextIndex = player.nextMediaItemIndex
        if (nextIndex < 0 || current.mediaMetadata.extras?.getString("playlist_id") == null) return null
        val next = player.getMediaItemAt(nextIndex)
        val tracks = listOf(trackOf(current), trackOf(next))
        if (tracks.any { it.source != com.mitansh.sidea.core.SOURCE_DEVICE_AUDIO }) return null
        if (beatAnalysis?.isActive != true) {
            val pending = tracks.map { it.id }.distinct().filterNot(beatGrids::containsKey)
            if (pending.isNotEmpty()) beatAnalysis = scope.launch {
                val analyzed = withContext(Dispatchers.IO) {
                    pending.associateWith { id -> deviceAudio.uri(id)?.let { localWaveBeatGrid(this@PlaybackService, it) } }
                }
                beatGrids.putAll(analyzed)
                while (beatGrids.size > 48) beatGrids.remove(beatGrids.keys.first())
            }
        }
        val outgoing = beatGrids[current.mediaId] ?: return null
        val incoming = beatGrids[next.mediaId] ?: return null
        return beatTransition(outgoing, incoming, player.duration)
    }

    private fun createAudioPlayer(handleFocus: Boolean): ExoPlayer {
        val result = ExoPlayer.Builder(this, playbackRenderers(this) { listeningPreferences.monoAudio })
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), handleFocus)
            .setHandleAudioBecomingNoisy(handleFocus)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(
                OfflineRepository.get(this).playbackDataSourceFactory(
                    ResolvingDataSourceFactory(SabrRoutingDataSourceFactory(this)) { id ->
                        val track = tracksById[id] ?: throw IllegalStateException("Track metadata unavailable")
                        if (track.source == com.mitansh.sidea.core.SOURCE_SPOKEN_AUDIO)
                            spokenAudio.uri(id) ?: throw java.io.IOException("Audio episode link unavailable")
                        else Uri.parse(kotlinx.coroutines.runBlocking(Dispatchers.IO) { catalog.resolveAudio(track).uri })
                    })))
            .build()
        result.trackSelectionParameters = result.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
        return result
    }

    @Suppress("DEPRECATION") // Bundle.get preserves types, unlike getters that coerce wrong types to defaults.
    private fun handleSleepTimerCommand(controller: MediaSession.ControllerInfo,
                                         command: SessionCommand, args: Bundle): SessionResult {
        val trusted = controller.isTrusted || controller.packageName == packageName
        if (!trusted) return SessionResult(SessionResult.RESULT_ERROR_PERMISSION_DENIED)
        val values = try {
            if (command.customAction == SleepTimerCommands.ACTION_SET)
                args.get(SleepTimerCommands.KEY_MODE) to args.get(SleepTimerCommands.KEY_DURATION_MS)
            else null to null
        } catch (_: RuntimeException) { return SessionResult(SessionResult.RESULT_ERROR_BAD_VALUE) }
        val result = sleepTimerCommands.dispatch(command.customAction, trusted, values.first, values.second,
            player.currentMediaItem != null)
        if (result == SleepTimerCommandDispatcher.Result.SUCCESS &&
            sleepTimer.state.mode == SleepTimerCommands.MODE_END_OF_TRACK &&
            (player.playbackState == Player.STATE_ENDED || player.duration > 0L && player.currentPosition >= player.duration)) {
            sleepTimer.onTrackEnded()
        }
        val code = when (result) {
            SleepTimerCommandDispatcher.Result.SUCCESS -> SessionResult.RESULT_SUCCESS
            SleepTimerCommandDispatcher.Result.BAD_VALUE -> SessionResult.RESULT_ERROR_BAD_VALUE
            SleepTimerCommandDispatcher.Result.PERMISSION_DENIED -> SessionResult.RESULT_ERROR_PERMISSION_DENIED
            SleepTimerCommandDispatcher.Result.INVALID_STATE -> SessionResult.RESULT_ERROR_INVALID_STATE
            SleepTimerCommandDispatcher.Result.NOT_SUPPORTED -> SessionResult.RESULT_ERROR_NOT_SUPPORTED
        }
        publishSleepTimer()
        return SessionResult(code, sleepTimerExtras())
    }

    private fun sleepTimerExtras() = Bundle().apply {
        putString(SleepTimerCommands.KEY_MODE, sleepTimer.state.mode)
        putLong(SleepTimerCommands.KEY_DEADLINE_MS, sleepTimer.state.deadlineElapsedRealtimeMs)
        putLong(SleepTimerCommands.KEY_REMAINING_MS, sleepTimer.remainingMs())
        putBoolean(SleepTimerCommands.KEY_END_OF_TRACK, sleepTimer.state.mode == SleepTimerCommands.MODE_END_OF_TRACK)
    }

    private fun publishSleepTimer() {
        if (!::session.isInitialized) return
        session.setSessionExtras(Bundle(session.sessionExtras).apply { putAll(sleepTimerExtras()) })
    }

    private fun refreshMediaButtons() {
        if (!::session.isInitialized) return
        val liked = player.currentMediaItem?.let(::trackOf)?.uid in likedUids
        session.setMediaButtonPreferences(listOf(
            CommandButton.Builder(if (player.shuffleModeEnabled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF)
                .setPlayerCommand(Player.COMMAND_SET_SHUFFLE_MODE)
                .setDisplayName(if (player.shuffleModeEnabled) "Turn shuffle off" else "Turn shuffle on")
                // Platform/legacy controllers may not support secondary slots.
                .setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW).build(),
            CommandButton.Builder(if (liked) CommandButton.ICON_CHECK_CIRCLE_FILLED else CommandButton.ICON_PLUS_CIRCLE_UNFILLED)
                .setSessionCommand(saveCommand)
                .setDisplayName(if (liked) "Remove from Liked Songs" else "Add to Liked Songs")
                .setEnabled(player.currentMediaItem != null && !savingFromNotification)
                .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW).build(),
        ))
    }

    private fun broadcastPlaybackStatus() {
        if (!listeningPreferences.broadcastPlayback || listeningPreferences.isPrivate || privateTrack) {
            broadcastState = null
            return
        }
        val item = player.currentMediaItem
        val next = item?.mediaId to player.isPlaying
        if (next == broadcastState) return
        val action = if (next.first != broadcastState?.first) "com.android.music.metachanged" else "com.android.music.playstatechanged"
        broadcastState = next
        sendBroadcast(Intent(action).putExtra("track", item?.mediaMetadata?.title?.toString())
            .putExtra("artist", item?.mediaMetadata?.artist?.toString()).putExtra("playing", next.second))
    }

    private fun tasteExcluded(item: MediaItem): Boolean =
        listeningPreferences.excludesTrack(trackOf(item)) ||
            item.mediaMetadata.extras?.getString("playlist_id")?.let { listeningPreferences.isTasteExcluded("playlist:"+it) } == true

    private fun recordIfQualified(completed: Boolean = false) {
        val item = player.currentMediaItem ?: return
        sampleListenedTime(player.currentPosition)
        recordTrack(item, player.duration, completed)
    }

    private fun sampleListenedTime(positionMs: Long) {
        val before = listening.accumulatedMs
        listening.onPlayingPosition(positionMs)
        val delta = listening.accumulatedMs - before
        if (delta <= 0 || privateTrack || listeningPreferences.isPrivate) return
        val day = java.time.LocalDate.now().toEpochDay()
        if (day != listenedDay) {
            flushListenedTime()
            listenedDay = day
        }
        pendingListenedMs += delta
        if (pendingListenedMs >= 10_000L) flushListenedTime()
    }

    private fun flushListenedTime() {
        val ms = pendingListenedMs
        if (ms <= 0) return
        val day = listenedDay
        pendingListenedMs = 0
        val metadata = activeItem?.mediaMetadata
        val album = metadata?.albumTitle?.toString()
        val artist = metadata?.artist?.toString().orEmpty()
        scope.launch { stats.recordDuration(day, ms, album, artist) }
    }

    /** Refresh failed sources while online; only an actual offline connection waits for a network. */
    private fun recoverFromPlaybackError(error: androidx.media3.common.PlaybackException) {
        val failedId = player.currentMediaItem?.mediaId ?: return
        recoveryJob?.cancel()
        waitingForNetwork = null
        val kind = PlaybackFailurePolicy.kind(error)
        android.util.Log.w("SpokifyPlayback", "Playback failure code=${error.errorCode} kind=$kind http=${PlaybackFailurePolicy.httpStatus(error)} recording=$failedId")
        tracksById[failedId]?.let(catalog::invalidate)
        if (!player.playWhenReady) return
        val ticket = when (val action = recovery.plan(kind,
            com.mitansh.sidea.core.Connectivity.isOnline(this), failedId, player.currentMediaItemIndex)) {
            is PlaybackRecovery.Action.WaitForNetwork -> { waitingForNetwork = action.ticket to error; return }
            is PlaybackRecovery.Action.Retry -> action.ticket
            PlaybackRecovery.Action.Stop -> return
        }
        recoveryJob = scope.launch {
            delay(ticket.delayMs)
            if (!recovery.isCurrent(ticket, player.currentMediaItem?.mediaId, player.currentMediaItemIndex) ||
                !player.playWhenReady || player.playerError !== error) return@launch
            // prepare retains the current item/position. Never replace the timeline or force play after a pause.
            player.prepare()
        }
    }

    private fun cancelPendingRecovery() {
        recoveryJob?.cancel(); recoveryJob = null
        waitingForNetwork = null
        recovery.cancel()
    }

    private fun clearRecovery() {
        cancelPendingRecovery()
        recovery.reset()
    }

    private fun resumeAfterNetworkRecovery() {
        val (ticket, error) = waitingForNetwork ?: return
        if (!com.mitansh.sidea.core.Connectivity.isOnline(this)) return
        waitingForNetwork = null
        if (recovery.isCurrent(ticket, player.currentMediaItem?.mediaId, player.currentMediaItemIndex) &&
            player.playWhenReady && player.playerError === error) recoverFromPlaybackError(error)
    }

    /**
     * Resumes the current track once the network is back.
     *
     * Registered as a connectivity callback rather than a poll, so a dropped connection costs
     * nothing while it lasts and playback restarts as soon as it returns.
     */
    private fun registerNetworkCallback() {
        val manager = getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
            as? android.net.ConnectivityManager ?: return
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                scope.launch {
                    resumeAfterNetworkRecovery()
                    // The radio stops asking after three failures, so a recovered connection has
                    // to clear that count before the radio can continue.
                    radioFailures = 0
                    radioRetryAt = 0L
                    // Songs that qualified earlier on a metered network are saved now.
                    OfflineRepository.get(this@PlaybackService).flushPendingAutomatic()
                }
            }
            override fun onCapabilitiesChanged(network: android.net.Network, capabilities: android.net.NetworkCapabilities) {
                scope.launch { resumeAfterNetworkRecovery() }
            }
        }
        networkCallback = callback
        manager.registerDefaultNetworkCallback(callback)
    }

    private fun flushPrevious(position: Player.PositionInfo) {
        val item = position.mediaItem ?: return
        if (player.isPlaying) sampleListenedTime(position.positionMs)
        flushListenedTime()
        recordTrack(item, item.mediaMetadata.durationMs ?: 0L, completed = false)
    }

    private fun recordTrack(item: MediaItem, durationMs: Long, completed: Boolean) {
        val duration = durationMs.coerceAtLeast(0)
        if (recorded || privateTrack || listeningPreferences.isPrivate || !HistoryPolicy.shouldRecord(listening.accumulatedMs, duration, completed)) return
        recorded = true
        val track = trackOf(item).copy(durationMs = duration)
        val excluded = tasteExcluded(item) || track.source == com.mitansh.sidea.core.SOURCE_SPOKEN_AUDIO
        scope.launch {
            library.recordPlayed(track)
            if (!excluded) feedback.recordQualified(track.artist)
            stats.recordPlay(track, completed, item.mediaMetadata.extras?.getString("queue_title"), excluded,
                item.mediaMetadata.extras?.getString("playlist_id")?.let { "playlist:"+it }
                    ?: item.mediaMetadata.extras?.getString("chart_key"))
            val offline = OfflineRepository.get(this@PlaybackService)
            // Only listens inside the recent window count towards automatic saving, so a song
            // that was played a lot months ago is not treated as frequently played now.
            val recentPlays = stats.recentPlayCount(track, OfflineRepository.RECENT_WINDOW_MS)
            offline.onQualifiedPlay(track, recentPlays)
            // A song that qualified earlier may still be waiting for an allowed network.
            offline.flushPendingAutomatic()
        }
    }

    /**
     * Records that a track was listened to from start to finish.
     *
     * The play itself is already recorded by the time a song ends, so the completion is counted
     * separately. Without this the ranking never learns that a song was actually finished, because
     * the natural transition flushes the previous track as incomplete.
     */
    private fun recordCompletion(item: MediaItem) {
        if (privateTrack || listeningPreferences.isPrivate || tasteExcluded(item)) return
        val track = trackOf(item)
        scope.launch { stats.recordCompletion(track) }
    }

    /**
     * Saves the queue and the position.
     *
     * The snapshot is written off the main thread, and only when the queue is not being restored,
     * so a restore cannot overwrite the state it is reading.
     */
    private fun saveQueueSnapshot() {
        if (restoringQueue || editingQueue) return
        val items = playerTimeline()
        if (items.isEmpty()) return
        val current = player.currentMediaItemIndex
        if (current < 0) return
        val position = player.currentPosition
        val seed = queue.seedTrack()
        val occurrences = queueOccurrences()
        val shuffled = player.shuffleModeEnabled
        val canonicalOrder = queueOrder.canonicalOrder(occurrences)
        val revision = ++snapshotRevision
        scope.launch(Dispatchers.IO) {
            snapshotWriteMutex.lock()
            try {
                if (revision > writtenSnapshotRevision) {
                    queueSnapshots.save(QueueSnapshotStore.Snapshot(items, current, position, seed, occurrences, shuffled, canonicalOrder))
                    writtenSnapshotRevision = revision
                }
            } finally {
                snapshotWriteMutex.unlock()
            }
        }
    }

    /**
     * Restores the queue that was playing when the app was last used.
     *
     * The queue is put back without starting playback, so the app opens where it left off rather
     * than making noise by itself. The radio session is restarted from the same seed, so the
     * recommendations continue where they stopped.
     */
    private fun restoreQueueSnapshot() {
        val snapshot = queueSnapshots.load() ?: return
        if (snapshot.items.isEmpty()) return
        restoringQueue = true
        try {
            snapshot.items.forEach { tracksById.put(it) }
            val items = snapshot.items.mapIndexed { index, track ->
                prepareItem(withOccurrence(mediaItemFor(track), snapshot.occurrences.getOrNull(index) ?: QueueOccurrence()))
            }
            queueOrder.restore(snapshot.canonicalOrder)
            player.setMediaItems(items, snapshot.currentIndex, snapshot.positionMs)
            player.shuffleModeEnabled = snapshot.shuffled
            player.setShuffleOrder(queueShuffleOrder(items.size))
            player.prepare()
            queue.begin(snapshot.items, snapshot.currentIndex)
            snapshot.seed?.let { queue.setSeed(it) }
        } finally {
            restoringQueue = false
        }
    }

    /**
     * Builds the preference profile the mixer ranks with.
     *
     * Counts come from real listening, so a track the user has finished or replayed is promoted
     * and the queue keeps the variety of what was played most recently.
     */
    private suspend fun tasteProfile(): TasteProfile {
        val rows = stats.tasteStats(listeningPreferences::isTasteExcluded)
        return TasteProfile(
            playCounts = rows.associate { it.uid to it.playCount },
            completedCounts = rows.associate { it.uid to it.completedCount },
            artistPlayCounts = rows.groupingBy { it.artistKey }.fold(0) { total, row -> total + row.playCount },
            recentArtists = rows.sortedByDescending { it.lastPlayedAtEpochMs }
                .take(RECENT_ARTIST_WINDOW)
                .map { it.artistKey }
                .filter { it.isNotEmpty() },
        )
    }

    /**
     * The songs that listeners pair with the seed, resolved to playable tracks.
     *
     * The official app's radio model is server-side and cannot be copied, so the neighbourhood
     * comes from a public collaborative-filtering dataset instead. The lookup happens off the
     * playback path and its result is cached, so a slow or unreachable service never delays
     * playback. A failure here simply means fewer candidates; the ordinary feed still fills the
     * queue.
     */
    private suspend fun neighbourhoodTracks(seed: Track): List<Track> {
        val cached = neighbourhoodCache[seed.uid]
        if (cached != null) return cached
        val candidates = withContext(Dispatchers.IO) {
            runCatching { neighbourhood.candidatesFor(seed) }.getOrElse { emptyList() }
        }
        if (candidates.isEmpty()) return emptyList()
        val resolved = candidates.mapNotNull { candidate ->
            when (candidate.reason) {
                NeighbourhoodRadio.Reason.SIMILAR_TRACK -> {
                    if (candidate.title.isBlank()) return@mapNotNull null
                    val track = searchPlayable(candidate.artist, candidate.title) ?: return@mapNotNull null
                    track
                }
                NeighbourhoodRadio.Reason.SIMILAR_ARTIST -> {
                    // An artist neighbour has no title of its own, so its popular tracks are used.
                    searchPlayable(candidate.artist, "") ?: return@mapNotNull null
                }
            }
        }
        // The cache is bounded, so a long session cannot grow it without limit.
        if (neighbourhoodCache.size >= NEIGHBOURHOOD_CACHE_LIMIT) {
            neighbourhoodCache.keys.take(NEIGHBOURHOOD_CACHE_LIMIT / 4).forEach { neighbourhoodCache.remove(it) }
        }
        neighbourhoodCache[seed.uid] = resolved
        return resolved
    }

    /** Searches for one playable track, preferring an exact title and artist match. */
    private suspend fun searchPlayable(artist: String, title: String): Track? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null
        val results = runCatching { catalog.search(query) }.getOrElse { emptyList() }
        if (results.isEmpty()) return null
        if (title.isBlank()) return results.first()
        val normalizedTitle = title.lowercase()
        return results.firstOrNull { it.title.lowercase() == normalizedTitle } ?: results.first()
    }

    private suspend fun maybeFetchRadio() {
        if (!radioPreferences.autoplayEnabled || listeningPreferences.offlineOnly ||
            player.currentMediaItem?.let(::trackOf)?.source != com.mitansh.sidea.core.SOURCE_YOUTUBE) return
        if (player.repeatMode != Player.REPEAT_MODE_OFF || player.mediaItemCount == 0 ||
            player.mediaItemCount - player.currentMediaItemIndex > 3 || radioJob?.isActive == true ||
            radioFailures >= MAX_RADIO_FAILURES || System.currentTimeMillis() < radioRetryAt) return
        val timeline = playerTimeline()
        val request = queue.request(timeline) ?: return
        val job = scope.launch {
            try {
                val page = radio.fetch(request.seed, request.continuation)
                val favourites = library.observeFavorites().first().flatMapTo(mutableSetOf()) { listOf(it.id, it.uid) }
                // A song the user hid never comes back.
                val hidden = radioPreferences.hiddenTracks()
                val taste = tasteProfile()
                val artistWeights = feedback.weights()
                fun mix(tracks: List<Track>) = SongRadioMixer.mix(tracks.filter { it.id !in hidden }, request.seed, favourites, earlySkips,
                    artistWeights = artistWeights,
                    excludedIds = request.excluded, excludedTracks = timeline, limit = 30, taste = taste)
                var candidates = mix(page.tracks)
                // A usable provider mix should not wait for secondary metadata and search calls.
                if (candidates.size < 8 || candidates.map { SongRadioMixer.normalizeArtist(it.artist) }.distinct().size < 3) {
                    candidates = mix(page.tracks + neighbourhoodTracks(request.seed))
                }
                queue.completeAndAppend(request, candidates, playerTimeline(),
                    repeatOff = player.repeatMode == Player.REPEAT_MODE_OFF, continuation = page.continuation) { fresh ->
                    fresh.forEach(tracksById::put)
                    val items = fresh.map { withOccurrence(mediaItemFor(it), QueueOccurrence(origin = QueueOrigin.RADIO,
                        context = player.currentMediaItem?.mediaMetadata?.extras?.getString("queue_title"))) }
                    val ended = player.playbackState == Player.STATE_ENDED && player.playWhenReady
                    player.addMediaItems(items)
                    if (ended && items.isNotEmpty()) {
                        player.seekToNextMediaItem()
                        player.play()
                    }
                }
                radioFailures = 0; radioRetryAt = 0L
            } catch (error: kotlinx.coroutines.CancellationException) {
                queue.failed(request)
                throw error
            } catch (_: Exception) {
                queue.failed(request)
                radioFailures++
                radioRetryAt = System.currentTimeMillis() + 30_000L
            }
        }
        radioJob = job
        job.invokeOnCompletion { if (radioJob === job) radioJob = null }
    }

    private fun recentOccurrences(entries: List<QueueOccurrence>, tracks: List<Track>): Set<String> =
        if (!listeningPreferences.fewerRepeats) emptySet() else entries.zip(tracks)
            .filter { (_, track) -> track.uid in recentUids }.mapTo(hashSetOf()) { (entry, _) -> entry.id }

    private fun clearSmartShuffle() {
        smartJob?.cancel()
        smartJob = null
        smartRetryAt = 0L
        val current = player.currentMediaItemIndex
        queueOccurrences().indices.reversed().filter { it > current }.forEach { index ->
            if (player.getMediaItemAt(index).mediaMetadata.extras?.getString(QueueRequest.ORIGIN) == QueueOrigin.SMART.name)
                player.removeMediaItem(index)
        }
    }

    private fun maybeFetchSmartShuffle() {
        if (!listeningPreferences.smartShuffle || !player.shuffleModeEnabled || listeningPreferences.offlineOnly ||
            smartJob?.isActive == true || SystemClock.elapsedRealtime() < smartRetryAt) return
        val seedItem = player.currentMediaItem ?: return
        val seed = trackOf(seedItem)
        if (seed.source != com.mitansh.sidea.core.SOURCE_YOUTUBE) return
        val pending = queueOccurrences().drop(player.currentMediaItemIndex + 1)
        if (pending.count { it.origin == QueueOrigin.CONTEXT } < 3 || pending.any { it.origin == QueueOrigin.SMART }) return
        smartRetryAt = SystemClock.elapsedRealtime() + 30_000L
        smartJob = scope.launch {
            val tracks = com.mitansh.sidea.data.youtube.catalogOr(emptyList()) { radio.fetch(seed).tracks }
            if (!player.shuffleModeEnabled || !listeningPreferences.smartShuffle || player.currentMediaItem != seedItem) return@launch
            val existing = playerTimeline().mapTo(hashSetOf()) { it.uid }
            val choices = tracks.filter { it.uid !in existing && !listeningPreferences.excludesTrack(it) && !radioPreferences.isHidden(it.id) }
                .distinctBy { it.uid }.take(6)
            val positions = queueOccurrences().mapIndexedNotNull { index, entry ->
                index.takeIf { index > player.currentMediaItemIndex && entry.origin == QueueOrigin.CONTEXT }
            }.chunked(3).filter { it.size == 3 }.map { it.last() + 1 }
            positions.zip(choices).asReversed().forEach { (position, track) ->
                val occurrence = QueueOccurrence(origin = QueueOrigin.SMART, context = seedItem.mediaMetadata.extras?.getString("queue_title"))
                player.addMediaItem(position, prepareItem(withOccurrence(mediaItemFor(track), occurrence)))
            }
            player.setShuffleOrder(queueShuffleOrder(player.mediaItemCount))
            saveQueueSnapshot()
        }
    }

    private fun playerTimeline(): List<Track> = (0 until player.mediaItemCount).map { index ->
        trackOf(player.getMediaItemAt(index))
    }

    private fun trackOf(item: MediaItem): Track {
        val metadata = item.mediaMetadata
        return Track(item.mediaId, metadata.title?.toString().orEmpty(), metadata.artist?.toString().orEmpty(),
            metadata.durationMs ?: 0L, metadata.artworkUri?.toString(),
            metadata.extras?.getString("track_source") ?: com.mitansh.sidea.core.SOURCE_YOUTUBE, metadata.albumTitle?.toString())
    }

    private fun prepareItem(item: MediaItem, fresh: Boolean = false): MediaItem {
        tracksById.put(trackOf(item))
        val track = trackOf(item)
        val uri = if (track.source == com.mitansh.sidea.core.SOURCE_DEVICE_AUDIO) deviceAudio.uri(track.id) else null
        val prepared = item.buildUpon().setUri(uri ?: Uri.Builder().scheme("sidea-track").appendPath(item.mediaId).build())
            .setMediaMetadata(item.mediaMetadata.buildUpon().setArtworkUri(
                com.mitansh.sidea.core.ArtworkUrl.forDisplay(item.mediaMetadata.artworkUri?.toString())?.let(Uri::parse)).build()).build()
        return if (fresh || item.mediaMetadata.extras?.getString(QueueRequest.ID) == null)
            withOccurrence(prepared, QueueOccurrence(context = item.mediaMetadata.extras?.getString("queue_title"),
                playlistId = item.mediaMetadata.extras?.getString("playlist_id"))) else prepared
    }

    private fun withOccurrence(item: MediaItem, occurrence: QueueOccurrence): MediaItem = item.buildUpon()
        .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(Bundle(item.mediaMetadata.extras ?: Bundle.EMPTY).apply {
            putString(QueueRequest.ID, occurrence.id)
            putString(QueueRequest.ORIGIN, occurrence.origin.name)
            occurrence.context?.let { putString("queue_title", it) }
            occurrence.playlistId?.let { putString("playlist_id", it) }
        }).build()).build()

    private fun queueOccurrences(): List<QueueOccurrence> = (0 until player.mediaItemCount).map {
        val extras = player.getMediaItemAt(it).mediaMetadata.extras
        QueueOccurrence(extras?.getString(QueueRequest.ID).orEmpty(),
            runCatching { QueueOrigin.valueOf(extras?.getString(QueueRequest.ORIGIN).orEmpty()) }.getOrDefault(QueueOrigin.CONTEXT),
            extras?.getString("queue_title"), extras?.getString("playlist_id"))
    }

    private fun applyQueueOrder(ids: List<String>) {
        editingQueue = true
        try {
            ids.forEachIndexed { target, id ->
                val from = queueOccurrences().indexOfFirst { it.id == id }
                if (from >= 0 && from != target) player.moveMediaItem(from, target)
            }
            player.setShuffleOrder(queueShuffleOrder(player.mediaItemCount))
        } finally { editingQueue = false }
        saveQueueSnapshot()
    }

    @Suppress("DEPRECATION")
    private fun handleQueueCommand(controller: MediaSession.ControllerInfo, args: Bundle): SessionResult {
        val trusted = controller.isTrusted || controller.packageName == packageName
        if (!trusted) return SessionResult(SessionResult.RESULT_ERROR_PERMISSION_DENIED)
        editingQueue = true
        val code = try {
            when (queueCommands.dispatch(trusted, args.keySet().associateWith { args.get(it) })) {
                QueueCommandDispatcher.Result.SUCCESS -> SessionResult.RESULT_SUCCESS
                QueueCommandDispatcher.Result.PERMISSION_DENIED -> SessionResult.RESULT_ERROR_PERMISSION_DENIED
                QueueCommandDispatcher.Result.BAD_VALUE -> SessionResult.RESULT_ERROR_BAD_VALUE
                QueueCommandDispatcher.Result.STALE -> SessionResult.RESULT_ERROR_INVALID_STATE
            }
        } catch (_: RuntimeException) {
            SessionResult.RESULT_ERROR_BAD_VALUE
        } finally { editingQueue = false }
        saveQueueSnapshot()
        return SessionResult(code)
    }

    private fun mediaItemFor(track: Track): MediaItem = MediaItem.Builder().setMediaId(track.id)
        .setUri(Uri.Builder().scheme("sidea-track").appendPath(track.id).build())
        .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist).setAlbumTitle(track.album)
            .setDurationMs(track.durationMs).setArtworkUri(com.mitansh.sidea.core.ArtworkUrl.forDisplay(track.artworkUrl)?.let(Uri::parse))
            .setExtras(Bundle().apply { putString("track_source", track.source) }).build()).build()

    private companion object {

        const val MAX_RADIO_FAILURES = 3

        /** How many recently played artists inform the queue's variety. */
        const val RECENT_ARTIST_WINDOW = 10

        /** How many seeds keep their neighbourhood cached. */
        const val NEIGHBOURHOOD_CACHE_LIMIT = 40
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        if (!player.isPlaying) stopSelf()
    }

    override fun onDestroy() {
        crossfade.cancel()
        if (::sleepTimer.isInitialized) sleepTimer.close()
        cancelPendingRecovery()
        if (::quietNotifications.isInitialized) quietNotifications.setPlaybackActive(false)
        val callback = networkCallback
        networkCallback = null
        if (callback != null) {
            val manager = getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
                as? android.net.ConnectivityManager
            runCatching { manager?.unregisterNetworkCallback(callback) }
        }
        scope.cancel()
        session.release(); player.release()
        super.onDestroy()
    }
}
