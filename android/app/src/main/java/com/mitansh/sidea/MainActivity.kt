package com.mitansh.sidea

import androidx.activity.compose.BackHandler
import com.mitansh.sidea.core.Connectivity
import com.mitansh.sidea.data.radio.ListeningPreferences
import com.mitansh.sidea.ui.PreferencePage
import com.mitansh.sidea.ui.AppLanguage
import com.mitansh.sidea.ui.ListeningSwitch
import com.mitansh.sidea.ui.StorageBreakdown
import com.mitansh.sidea.ui.DeviceAudioScreen
import com.mitansh.sidea.ui.SpokenAudioScreen
import com.mitansh.sidea.ui.LocalSongEnvironment
import com.mitansh.sidea.ui.SongEnvironment
import com.mitansh.sidea.ui.OfflineReadyScreen
import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.content.ContextCompat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import com.mitansh.sidea.ui.LocalBottomContentPadding
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.common.Player
import com.google.common.util.concurrent.ListenableFuture
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.mitansh.sidea.ui.DownloadUiState
import com.mitansh.sidea.core.Track
import com.mitansh.sidea.data.library.LibraryRepository
import com.mitansh.sidea.data.library.PlaylistRepository
import com.mitansh.sidea.data.library.SideADatabase
import com.mitansh.sidea.data.youtube.YouTubeCatalog
import com.mitansh.sidea.data.youtube.CatalogCard
import com.mitansh.sidea.data.youtube.CatalogKind
import com.mitansh.sidea.data.youtube.CatalogLibrary
import com.mitansh.sidea.data.youtube.PersonalMix
import com.mitansh.sidea.data.youtube.PersonalMixes
import com.mitansh.sidea.data.youtube.recommendationLanguages
import com.mitansh.sidea.ui.CatalogScreen
import com.mitansh.sidea.ui.RecordingDetailsScreen
import com.mitansh.sidea.playback.PlaybackService
import com.mitansh.sidea.ui.formatPlaybackTime
import com.mitansh.sidea.ui.HomeScreen
import com.mitansh.sidea.ui.SearchScreen
import com.mitansh.sidea.ui.ChartScreen
import com.mitansh.sidea.ui.ChartBrowseScreen
import com.mitansh.sidea.data.jiosaavn.ChartCard
import com.mitansh.sidea.data.jiosaavn.JioSaavnCharts
import com.mitansh.sidea.data.youtube.YouTubeCharts
import com.mitansh.sidea.core.SOURCE_YOUTUBE
import com.mitansh.sidea.ui.LibraryScreen
import com.mitansh.sidea.ui.PlaylistCard
import com.mitansh.sidea.ui.PlaylistScreen
import com.mitansh.sidea.ui.PlaylistAddScreen
import com.mitansh.sidea.ui.PlaylistDetailsDialog
import com.mitansh.sidea.ui.ProfilePhotoStore
import com.mitansh.sidea.ui.PlaylistChoiceDialog
import com.mitansh.sidea.ui.PlaylistQrDialog
import com.mitansh.sidea.ui.sharePlaylist
import com.mitansh.sidea.ui.CollectionScreen
import com.mitansh.sidea.ui.OnRepeatScreen
import com.mitansh.sidea.data.library.ListeningStatsRepository
import com.mitansh.sidea.ui.MotionPreference
import com.mitansh.sidea.ui.MotionAppFrame
import com.mitansh.sidea.ui.MotionMiniPlayer
import com.mitansh.sidea.ui.MotionScreens
import com.mitansh.sidea.ui.MotionDestination
import com.mitansh.sidea.ui.MiniPlayer
import com.mitansh.sidea.ui.NowPlayingScreen
import com.mitansh.sidea.ui.QueueEntry
import com.mitansh.sidea.ui.QueueSnapshot
import com.mitansh.sidea.ui.queuePlaybackIndices
import com.mitansh.sidea.ui.RadioSettingsScreen
import com.mitansh.sidea.ui.SpokifyNavigationBar
import com.mitansh.sidea.ui.SpokifyTab
import com.mitansh.sidea.ui.SpokifyTheme
import com.mitansh.sidea.ui.SpokifyInk
import com.mitansh.sidea.ui.DownloadsScreen
import com.mitansh.sidea.ui.ImportScreen
import com.mitansh.sidea.ui.SearchCoordinator
import com.mitansh.sidea.ui.SearchViewModel
import com.mitansh.sidea.ui.SearchViewModelFactory

import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import androidx.room.withTransaction
import com.mitansh.sidea.ui.SaveToPlaylistSheet
import com.mitansh.sidea.ui.rememberSleepTimer

private const val POSITION_TICK_MS = 500L


private data class CatalogDestination(val kind: CatalogKind, val card: CatalogCard? = null, val track: Track? = null)

private data class PlayerUiSnapshot(
    val current: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val error: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val queue: List<MediaItem> = emptyList(),
    val currentIndex: Int = -1,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffleEnabled: Boolean = false,
    val queueSnapshot: QueueSnapshot = QueueSnapshot(),
)

class MainActivity : ComponentActivity() {
    private var notificationOpen by mutableLongStateOf(0L)
    private var controller by mutableStateOf<MediaController?>(null)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val catalog = YouTubeCatalog()
    private lateinit var library: LibraryRepository
    private lateinit var playlists: PlaylistRepository
    private lateinit var offline: com.mitansh.sidea.data.offline.OfflineRepository
    private lateinit var updates: com.mitansh.sidea.updates.AppUpdateViewModel

    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(AppLanguage.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.getBooleanExtra("open_player", false) == true) notificationOpen++
        val db = SideADatabase.get(this)
        library = LibraryRepository(db.historyDao(), db.favoritesDao())
        playlists = PlaylistRepository(db.playlistDao())
        offline = com.mitansh.sidea.data.offline.OfflineRepository.get(this)
        val searchViewModel = ViewModelProvider(this, SearchViewModelFactory(catalog, com.mitansh.sidea.ui.SearchHistory.persistent(applicationContext)))[SearchViewModel::class.java]
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync().apply {
            val future = this
            addListener({
                if (!isDestroyed && !future.isCancelled) {
                    try { controller = future.get() } catch (_: Exception) { }
                }
            }, ContextCompat.getMainExecutor(this@MainActivity))
        }
        updates = ViewModelProvider(this)[com.mitansh.sidea.updates.AppUpdateViewModel::class.java]
        setContent { SpokifyApp(library, playlists, searchViewModel.searches, controller, offline, catalog, applicationContext, notificationOpen, updates) }
    }

    override fun onStart() {
        super.onStart()
        updates.checkDaily()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("open_player", false)) notificationOpen++
    }

    override fun onDestroy() {
        controllerFuture?.let(MediaController::releaseFuture)
        controllerFuture = null
        controller = null
        super.onDestroy()
    }
}

@Composable
private fun SpokifyApp(
    library: LibraryRepository,
    playlists: PlaylistRepository,
    searches: SearchCoordinator,
    controller: MediaController?,
    offline: com.mitansh.sidea.data.offline.OfflineRepository,
    catalog: YouTubeCatalog,
    context: android.content.Context,
    notificationOpen: Long,
    updates: com.mitansh.sidea.updates.AppUpdateViewModel,
) {
    val listeningPreferences = remember(context) { ListeningPreferences.of(context) }
    val preferenceRevision by listeningPreferences.revision.collectAsStateWithLifecycle()
    val offlineOnly = remember(preferenceRevision) { listeningPreferences.offlineOnly }
    val hideCreate = remember(preferenceRevision) { listeningPreferences.hideCreate }
    val reduceMotion = remember(preferenceRevision) { listeningPreferences.reduceAnimations }
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    val activityWindow = activity?.window
    val uiMode = androidx.compose.ui.platform.LocalConfiguration.current.uiMode
    val keepScreenAwake = remember(preferenceRevision, uiMode) {
        listeningPreferences.keepAwakeInCar &&
            uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK == android.content.res.Configuration.UI_MODE_TYPE_CAR
    }
    DisposableEffect(activityWindow, keepScreenAwake) {
        if (keepScreenAwake) activityWindow?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            if (keepScreenAwake) activityWindow?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    var showSpeed by rememberSaveable { mutableStateOf(false) }
    var detailTrack by remember { mutableStateOf<Track?>(null) }
    val catalogTrail = remember { mutableStateListOf<CatalogDestination>() }
    val spokenAudio = remember(context) { com.mitansh.sidea.data.library.SpokenAudio(context) }
    val deviceAudio = remember(context) { com.mitansh.sidea.data.library.DeviceAudio(context) }
    val catalogLibrary = remember(context) { CatalogLibrary(context) }
    val savedCollections by catalogLibrary.saved.collectAsStateWithLifecycle()
    val savedReleaseTracks by catalogLibrary.savedReleaseTracks.collectAsStateWithLifecycle()
    val musicBrainz = remember { com.mitansh.sidea.data.similar.MusicBrainzRepository() }
    var detailAttempt by remember { mutableIntStateOf(0) }
    var selectedMix by rememberSaveable { mutableStateOf(PersonalMix.DAILY) }
    var artistStation by rememberSaveable { mutableStateOf(false) }
    val songRadio = remember { com.mitansh.sidea.data.youtube.SongRadioRepository() }
    var tab by rememberSaveable { mutableStateOf(SpokifyTab.HOME) }
    var searchFocusRequested by remember { mutableStateOf(false) }
    var section by rememberSaveable { mutableStateOf<String?>(if (Connectivity.isOnline(context)) null else "offline") }
    var sectionParent by rememberSaveable { mutableStateOf<String?>(null) }
    fun backSection() {
        if (section == "catalog" && catalogTrail.size > 1) {
            catalogTrail.removeAt(catalogTrail.lastIndex)
            return
        }
        if (section == "catalog") catalogTrail.clear()
        section = sectionParent
        sectionParent = if (section == "stats-week") "capsule" else null
    }
    fun settingsChild(target: String) { sectionParent = "settings"; section = target }
    fun showCatalog(destination: CatalogDestination) {
        if (section != "catalog") {
            catalogTrail.clear()
            sectionParent = section
        }
        if (catalogTrail.lastOrNull() != destination) catalogTrail += destination
        section = "catalog"
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var selectedPlaylist by rememberSaveable { mutableStateOf<String?>(null) }
    var playlistName by rememberSaveable { mutableStateOf("") }
    var renameName by rememberSaveable { mutableStateOf("") }
    var playlistOptionsId by rememberSaveable { mutableStateOf<String?>(null) }
    var playlistOptions by rememberSaveable { mutableStateOf<String?>(null) }
    val covers = remember(context) { ProfilePhotoStore(context, "playlist-covers") }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var addTrack by remember { mutableStateOf<Track?>(null) }
    var showCreate by rememberSaveable { mutableStateOf(false) }
    var jioChartCards by remember { mutableStateOf<Result<List<ChartCard>>?>(null) }
    var chartBrowseAttempt by remember { mutableIntStateOf(0) }
    var chartSource by rememberSaveable { mutableStateOf<String?>(null) }
    var chartId by rememberSaveable { mutableStateOf("") }
    var chartTitle by rememberSaveable { mutableStateOf("") }
    var chartResult by remember { mutableStateOf<Result<List<Track>>?>(null) }
    var chartAttempt by remember { mutableIntStateOf(0) }
    var duplicatingChart by remember { mutableStateOf(false) }

    val search by searches.state.collectAsStateWithLifecycle()
    var playerSnapshot by remember(controller) { mutableStateOf(controller.toUiSnapshot()) }
    val currentQueueTitle = playerSnapshot.queue.getOrNull(playerSnapshot.currentIndex)?.mediaMetadata?.extras?.getString("queue_title")
    val sleepTimer = rememberSleepTimer(controller)
    var handledNotificationOpen by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(notificationOpen, playerSnapshot.current?.uid) {
        if (notificationOpen > handledNotificationOpen && playerSnapshot.current != null) {
            expanded = true
            handledNotificationOpen = notificationOpen
        }
    }
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val history by remember(library) { library.observeHistory() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val favorites by remember(library) { library.observeFavorites() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val listeningStats = remember(context) { ListeningStatsRepository(SideADatabase.get(context).listeningStatsDao()) }
    val personalMixes = remember(catalog, songRadio, musicBrainz, listeningStats, listeningPreferences) {
        PersonalMixes(catalog, songRadio, musicBrainz, listeningStats, listeningPreferences)
    }
    val followedArtists = remember(savedCollections) { savedCollections.filter { it.kind == CatalogKind.ARTIST } }
    val stationSeeds = remember(favorites, history, preferenceRevision) {
        (favorites + history).filter { it.source == SOURCE_YOUTUBE && it.artist.isNotBlank() && !listeningPreferences.excludesTrack(it) }
            .distinctBy { it.artist.lowercase() }.take(4)
    }
    val weeks by remember(listeningStats) { listeningStats.observeWeeks() }.collectAsStateWithLifecycle(initialValue = emptyList())
    var statsWeekDay by rememberSaveable { mutableStateOf<Long?>(null) }
    val statsWeek = weeks.firstOrNull { it.start.toEpochDay() == statsWeekDay } ?: weeks.firstOrNull()
    val onRepeat by remember(listeningStats) { listeningStats.observeOnRepeat() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val folders by remember(playlists) { playlists.observeFolders() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val playlistRows by remember(playlists) { playlists.observePlaylists() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val playlistSummaries by remember(playlists) { playlists.observeSummaries() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val playlistCounts = remember(playlistSummaries) { playlistSummaries.associate { it.playlistId to it.songCount } }
    val playlistArtwork = remember(playlistSummaries) { playlistSummaries.associate { it.playlistId to it.artworkUrl } }
    val memberships by remember(playlists) { playlists.observeMemberships() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val playlistCards = remember(playlistRows, playlistCounts, playlistArtwork) {
        playlistRows.map {
            val cover = covers.file(it.coverFile)?.toURI()?.toString() ?: playlistArtwork[it.id]
            PlaylistCard(it.id, it.name, playlistCounts[it.id] ?: 0, cover, it.createdAtEpochMs, it.pinned, it.folder)
        }
    }
    val savedUids = remember(favorites, memberships) { favorites.map { it.uid }.toSet() + memberships.map { it.uid } }
    val savingSongs = remember { mutableStateMapOf<String, Boolean>() }
    val snackbar = remember { SnackbarHostState() }
    val playlistEntries by remember(playlists, selectedPlaylist) {
        selectedPlaylist?.let(playlists::observeEntries) ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val downloads = remember(offline) { DownloadUiState() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(offline, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { offline.state.collect(downloads::update) }
    }
    val completedDownloads = downloads.completedItems
    val completeUids = remember(completedDownloads) { completedDownloads.mapTo(hashSetOf()) { it.track.uid } }
    val downloadedReleases = remember(savedReleaseTracks, completeUids) {
        savedReleaseTracks.filterValues { tracks -> tracks.isNotEmpty() && tracks.all { it.uid in completeUids } }.keys
    }
    val downloadedPlaylists = remember(memberships, completeUids) {
        memberships.groupBy { it.playlistId }.filterValues { songs -> songs.all { it.uid in completeUids } }.keys
    }
    fun showPlaylistOptions(action: String, id: String? = selectedPlaylist) {
        playlistOptionsId = id
        playlistOptions = action
    }
    val online by remember(context) { Connectivity.observe(context) }.collectAsState(initial = Connectivity.isOnline(context))
    val lookupAlbums: (suspend (List<Track>) -> Map<String, String>)? = if (online) ({ tracks ->
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { musicBrainz.albumsFor(tracks) }
    }) else null
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun manageSongSave(track: Track) {
        focusManager.clearFocus()
        keyboard?.hide()
        addTrack = track
    }
    fun saveSong(track: Track) {
        if (track.uid in savingSongs) return
        if (track.uid in savedUids) {
            manageSongSave(track)
            return
        }
        savingSongs[track.uid] = true
        scope.launch {
            val saved = try {
                library.addFavorite(track)
                true
            } catch (cancel: CancellationException) { throw cancel
            } catch (_: Exception) { false
            } finally { savingSongs.remove(track.uid) }
            snackbar.currentSnackbarData?.dismiss()
            if (saved) {
                if (snackbar.showSnackbar("Added to Liked Songs", actionLabel = "Change", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                    manageSongSave(track)
                }
            } else snackbar.showSnackbar("Couldn't save song. Try again.")
        }
    }
    val saveAction by rememberUpdatedState<(Track) -> Unit>(::saveSong)
    val manageSaveAction by rememberUpdatedState<(Track) -> Unit>(::manageSongSave)
    val savingUids = savingSongs.keys.toSet()
    var queueMessage by remember { mutableStateOf<String?>(null) }
    var queueOpenSequence by rememberSaveable { mutableLongStateOf(0L) }
    var queueOpenRequest by rememberSaveable { mutableLongStateOf(0L) }
    val queueConnection = remember(controller) { com.mitansh.sidea.ui.QueueConnection(controller) { notice ->
        queueMessage = notice.message
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(notice.message, actionLabel = if (notice.openQueue) "Open" else null,
                duration = if (notice.openQueue) SnackbarDuration.Long else SnackbarDuration.Short)
            if (notice.openQueue && result == SnackbarResult.ActionPerformed) {
                queueOpenRequest = ++queueOpenSequence
                expanded = true
            }
        }
    } }
    val openTrackDetails by rememberUpdatedState<(Track, String) -> Unit>({ track, target ->
        detailTrack = track
        detailAttempt = 0
        expanded = false
        when (target) {
            "station" -> { artistStation = false; sectionParent = section; section = target }
            "artist" -> showCatalog(CatalogDestination(CatalogKind.ARTIST, track = track))
            "album" -> showCatalog(CatalogDestination(CatalogKind.RELEASE, track = track))
            else -> {
                if (section != target) sectionParent = section
                section = target
            }
        }
    })
    val canOpenQueue = playerSnapshot.current != null
    val songEnvironment = remember(playerSnapshot.current?.uid, downloads, offline, savedUids, savingUids, queueConnection,
        canOpenQueue, preferenceRevision) {
        SongEnvironment(playerSnapshot.current?.uid, downloads, offline::remove, offline::retry,
            savedUids, savingUids, { saveAction(it) }, { manageSaveAction(it) },
            { queueConnection.enqueue(it, true) }, { queueConnection.enqueue(it, false) },
            onOpenQueue = if (canOpenQueue) ({
                queueOpenRequest = ++queueOpenSequence
                expanded = true
            }) else null,
            onTrackDetails = { track, target -> openTrackDetails(track, target) },
            onTrackSpeed = { showSpeed = true },
            tasteExcluded = { listeningPreferences.isTasteExcluded(it.uid) },
            onToggleTaste = { listeningPreferences.setTasteExcluded(it.uid, !listeningPreferences.isTasteExcluded(it.uid)) },
        )
    }

    fun selectSong(tracks: List<Track>, track: Track) {
        focusManager.clearFocus()
        keyboard?.hide()
        if (controller?.currentMediaItem?.mediaId == track.id && controller.mediaItemCount > 0) {
            expanded = true
        } else {
            val queueTitle = when (section) {
                "on-repeat" -> "On Repeat"
                "playlist" -> playlistRows.firstOrNull { it.id == selectedPlaylist }?.name ?: "Playlist"
                "favorites" -> "Liked Songs"
                "history", "recents" -> "Recently played"
                "offline" -> "Offline Backup"
                "capsule", "stats-week", "top-songs" -> "Your top songs"
                "chart" -> chartTitle
                else -> if (tab == SpokifyTab.SEARCH) "Search" else "Your music"
            }
            playList(controller, tracks, track, queueTitle)
        }
    }
    LaunchedEffect(online) {
        if (!online && tab == SpokifyTab.HOME && section == null) section = "offline"
    }
    val inChartBrowse = section == "charts" || section == "chart"
    LaunchedEffect(online, inChartBrowse, chartBrowseAttempt) {
        if (online && inChartBrowse && jioChartCards?.isSuccess != true) {
            jioChartCards = try {
                Result.success(JioSaavnCharts.charts())
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }
    LaunchedEffect(section, chartSource, chartId, chartAttempt) {
        if (section != "chart") return@LaunchedEffect
        val source = chartSource ?: return@LaunchedEffect
        chartResult = try {
            Result.success(if (source == SOURCE_YOUTUBE) YouTubeCharts.playlist(chartId) else JioSaavnCharts.playlist(chartId))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
    val radioPreferences = remember { com.mitansh.sidea.data.radio.RadioPreferences.of(context) }
    var autoplayEnabled by remember { mutableStateOf(radioPreferences.autoplayEnabled) }
    var hiddenCount by remember { mutableStateOf(radioPreferences.hiddenTracks().size) }
    var importJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val importCoordinator = remember {
        com.mitansh.sidea.data.imports.ImportCoordinator(
            context = context,
            playlists = playlists,
            provenance = SideADatabase.get(context).importProvenanceDao(),
            search = { query -> catalog.search(query) },
        )
    }

    /** Hides a song from the radio, so it is never suggested again. */
    fun hideFromRadio(track: Track) {
        radioPreferences.hide(track.id)
        hiddenCount = radioPreferences.hiddenTracks().size
    }

    val importDraft = remember(importCoordinator) { com.mitansh.sidea.ui.ImportReviewDraftState(importCoordinator) }
    LaunchedEffect(section) {
        if (section == "import") importDraft.refreshPending()
        else { importDraft.cancelReading(); importJob?.cancel(); importJob = null }
    }

    /** Feedback belongs to the destination, not to the review screen that just unmounted. */
    suspend fun saveImport() {
        importDraft.save { result ->
            com.mitansh.sidea.ui.showImportSaveFeedback(
                result = result,
                onLibrary = { sectionParent = null; section = null; tab = SpokifyTab.LIBRARY },
                showMessage = { message, action ->
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar(message, actionLabel = action, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed
                },
                onOpenPlaylist = { playlistId ->
                    selectedPlaylist = playlistId
                    sectionParent = null
                    tab = SpokifyTab.LIBRARY
                    section = "playlist"
                },
            )
        }
    }

    fun leaveImport() {
        importDraft.cancelReading()
        importJob?.cancel()
        importJob = null
        backSection()
    }

    BackHandler(enabled = section != null || expanded) {
        if (expanded) expanded = false
        else if (section == "import") leaveImport()
        else backSection()
    }

    DisposableEffect(controller) {
        val listener = object : androidx.media3.common.Player.Listener {
            private fun update() {
                playerSnapshot = controller.toUiSnapshot()
            }
            override fun onEvents(player: androidx.media3.common.Player, events: androidx.media3.common.Player.Events) = update()
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                playerSnapshot = controller.toUiSnapshot()
            }
        }
        controller?.addListener(listener)
        playerSnapshot = controller.toUiSnapshot()
        onDispose { controller?.removeListener(listener) }
    }

    CompositionLocalProvider(LocalSongEnvironment provides songEnvironment) {
    SpokifyTheme {
        MotionPreference(reduceMotion) {
        com.mitansh.sidea.ui.ProfileNavigation(drawerState,
            onRecents = { sectionParent = null; section = "recents" }, onCapsule = { statsWeekDay = null; sectionParent = null; section = "capsule" },
            onSettings = { sectionParent = null; section = "settings" }, updates = updates,
            onUpdates = { sectionParent = null; section = "updates" },
            onActivityUpdates = { sectionParent = null; section = "listener-updates" }) {
        Box(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val keyboardVisible = WindowInsets.ime.getBottom(density) > 0
            var chromeHeight by remember { mutableStateOf(160.dp) }
        MotionAppFrame(expanded = expanded && playerSnapshot.current != null, onDismissPlayer = { expanded = false }, player = {
            playerSnapshot.current?.let { currentTrack ->
            PlayerPosition(controller, playerSnapshot.positionMs) { position ->
            val displayedQueue = playerSnapshot.queueSnapshot
            NowPlayingScreen(
                title = currentTrack.title,
                artist = currentTrack.artist,
                artworkUrl = currentTrack.artworkUrl,
                queueTitle = currentQueueTitle ?: "Your music",
                isPlaying = playerSnapshot.isPlaying,
                isBuffering = playerSnapshot.isBuffering,
                sleepTimerState = sleepTimer.state,
                onSleepTimerMinutes = sleepTimer::setMinutes,
                onSleepTimerEndOfSong = sleepTimer::endOfSong,
                onSleepTimerCancel = sleepTimer::cancel,
                onSleepTimerRefresh = sleepTimer::refresh,
                isFavorite = favorites.any { it.uid == currentTrack.uid },
                positionMs = position,
                durationMs = playerSnapshot.durationMs,
                queueSize = playerSnapshot.queue.size,
                queue = displayedQueue.order,
                queueMessage = queueMessage,
                queueOpenRequest = queueOpenRequest,
                onQueueOpenHandled = { request -> if (queueOpenRequest == request) queueOpenRequest = 0L },
                currentQueueIndex = playerSnapshot.currentIndex,
                shuffleEnabled = playerSnapshot.shuffleEnabled,
                repeatMode = playerSnapshot.repeatMode,
                onSeek = { controller?.seekTo(it) },
                onPlayPause = { togglePlayback(controller) },
                onNext = { playNextTrack(controller) },
                onPrevious = { playPreviousTrack(controller) },
                onToggleFavorite = { saveSong(currentTrack) },
                onDownload = { offline.enqueue(currentTrack) },
                onToggleShuffle = { controller?.shuffleModeEnabled = !playerSnapshot.shuffleEnabled },
                onCycleRepeat = {
                    controller?.repeatMode = when (playerSnapshot.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                },
                onShowQueue = { },
                onQueueAction = { action ->
                    queueConnection.edit(displayedQueue, action)
                },
                onClose = { expanded = false },
                trackId = currentTrack.id,
                source = currentTrack.source,
                onAddToPlaylist = { manageSongSave(currentTrack) },
                error = playerSnapshot.error,
                onRetry = { controller?.let { it.prepare(); it.play() } },
            )
            }
            }
        }, chrome = {
            Box(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            if (!keyboardVisible) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(0f to Color.Transparent, .45f to Color.Black.copy(alpha = .65f), 1f to Color.Black))
                .onSizeChanged { chromeHeight = with(density) { it.height.toDp() } }.navigationBarsPadding()) {
            MotionMiniPlayer {
            playerSnapshot.current?.let { track ->
                PlayerPosition(controller, playerSnapshot.positionMs) { position ->
                MiniPlayer(
                    song = track,
                    trackId = track.id,
                    title = track.title,
                    artist = track.artist,
                    artworkUrl = track.artworkUrl,
                    isPlaying = playerSnapshot.isPlaying,
                    progress = if (playerSnapshot.durationMs > 0) {
                        position.toFloat() / playerSnapshot.durationMs
                    } else {
                        0f
                    },
                    onPlayPause = { togglePlayback(controller) },
                    onOpen = { expanded = true },
                    onNext = { playNextTrack(controller) },
                    onPrevious = { playPreviousTrack(controller) },
                )
                }
            }

            }
            SpokifyNavigationBar(current = tab, onSelect = {
                searchFocusRequested = it == SpokifyTab.SEARCH && tab == it && section == null
                sectionParent = null; tab = it
                section = if (it == SpokifyTab.HOME && !online) "offline" else null
            }, showCreate = !hideCreate, onCreate = { showCreate = true })
            if (!online) Box(Modifier.fillMaxWidth().background(Color.Black).heightIn(min = 28.dp), contentAlignment = Alignment.Center) {
                Text("You're offline", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(6.dp))
            }
            }
            }
        }) {
        Box(Modifier.fillMaxSize().background(SpokifyInk).statusBarsPadding().imePadding()) {
            CompositionLocalProvider(LocalBottomContentPadding provides if (keyboardVisible) 0.dp else chromeHeight) {
            MotionScreens(MotionDestination(tab, section, if (section == "playlist") selectedPlaylist else null), Modifier.fillMaxSize()) { destination ->
                when (destination.section) {
                    "settings" -> com.mitansh.sidea.ui.SettingsScreen(
                        playerVisible = expanded && playerSnapshot.current != null,
                        onBack = ::backSection, onPlayback = { settingsChild("radio") }, onDownloads = { settingsChild("downloads") },
                        onOffline = { settingsChild("offline") }, onImport = { settingsChild("import") }, onUpdates = { settingsChild("updates") },
                        historyCount = search.recent.size, onClearHistory = searches::clearHistory,
                        onPreferences = { settingsChild("preferences") }, onDisplay = { settingsChild("display") },
                        onCar = { settingsChild("car") }, onLocalAudio = { settingsChild("local-audio") })
                    "local-audio" -> DeviceAudioScreen(deviceAudio, favorites, ::backSection,
                        { tracks, track -> playList(controller, tracks, track, "Local audio") }, ::saveSong)
                    "car" -> PreferencePage(stringResource(R.string.settings_car), ::backSection) {
                        ListeningSwitch("Keep screen awake in car", "Keep Spokify visible while Android is in car mode.",
                            remember(preferenceRevision) { listeningPreferences.keepAwakeInCar }) {
                            listeningPreferences.keepAwakeInCar = it
                        }
                    }
                    "display" -> PreferencePage(stringResource(R.string.settings_display), ::backSection) {
                        var showLanguages by remember { mutableStateOf(false) }
                        if (activity != null) {
                            val languages = listOf("" to stringResource(R.string.settings_device_language), "en" to "English", "hi" to "हिन्दी")
                            val selected = AppLanguage.selected(activity)
                            val label = stringResource(R.string.settings_language)
                            com.mitansh.sidea.ui.SettingsRow(label, languages.firstOrNull { it.first == selected }?.second.orEmpty(),
                                R.drawable.ic_settings) { showLanguages = true }
                            if (showLanguages) PlaylistChoiceDialog(label, languages, { showLanguages = false }, "") { tag ->
                                if (tag != null) AppLanguage.change(activity, tag)
                            }
                        }
                        ListeningSwitch(stringResource(R.string.settings_create), stringResource(R.string.settings_create_detail), !hideCreate) {
                            listeningPreferences.hideCreate = !it
                        }
                        ListeningSwitch(stringResource(R.string.settings_motion), stringResource(R.string.settings_motion_detail), reduceMotion) {
                            listeningPreferences.reduceAnimations = it
                        }
                    }
                    "preferences" -> PreferencePage(stringResource(R.string.settings_privacy), ::backSection) {
                        val privateSession by produceState(listeningPreferences.isPrivate, preferenceRevision) {
                            while (true) {
                                value = listeningPreferences.isPrivate
                                kotlinx.coroutines.delay(1_000)
                            }
                        }
                        ListeningSwitch("Private session", "Keep this listening out of history and stats for up to six hours.", privateSession,
                            listeningPreferences::setPrivate)
                        ListeningSwitch("Exclude kids & family music", "Keep recognized kids' music out of recommendations.",
                            remember(preferenceRevision) { listeningPreferences.excludeFamilyMusic }) {
                            listeningPreferences.excludeFamilyMusic = it
                        }
                        Text("Recommendation languages", color = Color.White, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                        val selected = remember(preferenceRevision) { listeningPreferences.recommendationLanguages }
                        recommendationLanguages.forEach { (code, label) ->
                            ListeningSwitch(label, "Use for personalized music discovery.", code in selected) { enabled ->
                                listeningPreferences.recommendationLanguages = if (enabled) selected + code else selected - code
                            }
                        }
                    }
                    "catalog" -> {
                        val item = catalogTrail.lastOrNull()
                        if (item == null) PreferencePage("Music", ::backSection) {}
                        else key(item) {
                            if (item.kind.spoken) SpokenAudioScreen(spokenAudio, item.kind, item.card, online,
                                savedCollections, catalogLibrary::toggle, favorites, { showCatalog(CatalogDestination(it.kind, it)) },
                                ::backSection, { tracks, index, title -> playList(controller, tracks, index, title) }, ::saveSong)
                            else CatalogScreen(item.card, item.track, item.kind, online, favorites, catalog, musicBrainz,
                                savedCollections, catalogLibrary::toggle, { showCatalog(CatalogDestination(it.kind, it)) },
                                ::backSection, { tracks, index, title -> playList(controller, tracks, index, title) },
                                ::saveSong, { offline.enqueue(it) },
                                cachedReleases = if (online) savedReleaseTracks else savedReleaseTracks.mapValues { (_, tracks) ->
                                    tracks.filter { it.uid in completeUids }
                                },
                                onCacheRelease = catalogLibrary::cacheRelease,
                                onDownloadRelease = { card, tracks ->
                                    if (savedCollections.none { it.url == card.url }) catalogLibrary.toggle(card)
                                    catalogLibrary.cacheRelease(card, tracks)
                                    offline.enqueueAll(tracks)
                                })
                        }
                    }
                    "credits", "connections" -> {
                        val track = detailTrack
                        if (track != null) RecordingDetailsScreen(track, destination.section == "connections", online, musicBrainz, ::backSection)
                        else PreferencePage("Song details", ::backSection) {}
                    }
                    "station" -> detailTrack?.let { seed ->
                        val loaded by produceState<Result<List<Track>>?>(null, seed, artistStation, online, detailAttempt) {
                            value = null
                            if (online) try {
                                val tracks = if (artistStation || seed.source != SOURCE_YOUTUBE) catalog.search(seed.artist)
                                else songRadio.fetch(seed).tracks
                                value = Result.success((listOf(seed) + tracks).distinctBy { it.uid })
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (error: Exception) {
                                value = Result.failure(error)
                            }
                        }
                        val title = (if (artistStation) seed.artist else seed.title) + " radio"
                        val tracks = loaded?.getOrNull()
                        if (tracks != null) CollectionScreen(title, ::backSection, tracks, favorites,
                            onPlay = { playList(controller, tracks, it, title) }, onFavorite = ::saveSong,
                            onDownload = { offline.enqueue(it) }, onPlayAll = { playList(controller, tracks, 0, title) })
                        else PreferencePage(title, ::backSection) {
                            when {
                                !online -> Text("Connect to load this station.", Modifier.padding(16.dp))
                                loaded == null -> CircularProgressIndicator(Modifier.padding(16.dp).size(28.dp))
                                else -> TextButton(onClick = { detailAttempt++ }) { Text("Try again") }
                            }
                        }
                    }
                    "mix", "listener-updates" -> {
                        val updatesFeed = destination.section == "listener-updates"
                        val mix = if (updatesFeed) PersonalMix.RELEASES else selectedMix
                        val now by produceState(java.time.LocalDateTime.now()) {
                            while (true) {
                                value = java.time.LocalDateTime.now()
                                kotlinx.coroutines.delay(20_000)
                            }
                        }
                        val window = mix.window(now)
                        val result by produceState<Result<List<Track>>?>(null, mix, window, followedArtists, online, preferenceRevision, detailAttempt) {
                            value = null
                            if (online) try {
                                value = Result.success(personalMixes.load(mix, now, favorites, followedArtists))
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (failure: Exception) {
                                value = Result.failure(failure)
                            }
                        }
                        val title = if (updatesFeed) "Your Updates" else mix.titleAt(now)
                        val tracks = result?.getOrNull()
                        if (updatesFeed) com.mitansh.sidea.ui.ListenerUpdatesScreen(
                            playlists = playlistCards.sortedByDescending { it.createdAtEpochMs }.take(8),
                            releases = result, online = online, onBack = ::backSection,
                            onOpenPlaylist = { card -> selectedPlaylist = card.id; sectionParent = "listener-updates"; section = "playlist" },
                            onPlay = { songs, track -> playList(controller, songs, track, "New for You") },
                            onRefresh = { detailAttempt++ },
                        )
                        else if (!tracks.isNullOrEmpty()) CollectionScreen(title, ::backSection, tracks, favorites,
                            onPlay = { playList(controller, tracks, it, title) }, onFavorite = ::saveSong,
                            onDownload = { offline.enqueue(it) }, onPlayAll = { playList(controller, tracks, 0, title) },
                            description = "Refreshes " + window.second.format(java.time.format.DateTimeFormatter.ofPattern("EEE, HH:mm")))
                        else PreferencePage(title, ::backSection) {
                            when {
                                !online -> Text("Connect to load this mix.", Modifier.padding(16.dp))
                                result == null -> CircularProgressIndicator(Modifier.padding(16.dp).size(24.dp))
                                result?.isFailure == true -> TextButton(onClick = { detailAttempt++ }) { Text("Couldn't load. Try again") }
                                else -> {
                                    Text(if (mix == PersonalMix.RELEASES) "No recent releases found. Follow artists to get their new music."
                                        else "No recommendations found.", Modifier.padding(16.dp))
                                    TextButton(onClick = { detailAttempt++ }) { Text("Refresh") }
                                }
                            }
                        }
                    }
                    "updates" -> com.mitansh.sidea.ui.AppUpdatesScreen(updates, ::backSection)
                    "capsule", "stats-week", "top-songs", "top-artists" -> com.mitansh.sidea.ui.WeeklyStatsScreen(
                        week = if (destination.section == "capsule") weeks.firstOrNull() else statsWeek,
                        past = weeks.drop(1), isCurrent = destination.section == "capsule",
                        detail = destination.section?.takeIf { it == "top-songs" || it == "top-artists" }, favorites = favorites,
                        onBack = ::backSection,
                        onPlay = { song -> selectSong(statsWeek?.rankings?.songs.orEmpty().take(10).map { it.track }, song) },
                        onFavorite = ::saveSong, onDownload = { offline.enqueue(it) },
                        onOpenDetail = { detail ->
                            if (destination.section == "capsule") statsWeekDay = null
                            sectionParent = destination.section; section = detail
                        },
                        onOpenWeek = { date -> statsWeekDay = date.toEpochDay(); sectionParent = "capsule"; section = "stats-week" },
                    )
                    "offline" -> OfflineReadyScreen(
                        items = completedDownloads,
                        favorites = favorites,
                        onPlay = { track -> selectSong(completedDownloads.map { it.track }, track) },
                        onPlayAll = { tracks -> if (tracks.isNotEmpty()) playList(controller, tracks, 0, "Offline Backup") },
                        onFavorite = ::saveSong,
                        onRemove = offline::remove,
                        onBack = ::backSection,
                        onSettings = { section = "downloads" },
                        offline = !online,
                    )
                    "on-repeat" -> OnRepeatScreen(
                        songs = onRepeat, favorites = favorites, onBack = ::backSection,
                        onPlay = { selectSong(onRepeat, it) },
                        onPlayAll = { if (onRepeat.isNotEmpty()) playList(controller, onRepeat, 0, "On Repeat") },
                        onShuffle = { if (onRepeat.isNotEmpty()) playList(controller, onRepeat, onRepeat.indices.random(), "On Repeat", shuffle = true) },
                        onFavorite = ::saveSong,
                        onDownload = { offline.enqueue(it) }, onDownloadAll = { offline.enqueueAll(onRepeat) },
                        onAddToPlaylist = ::manageSongSave,
                    )
                    "playlist" -> {
                        val playlist = playlistRows.firstOrNull { it.id == destination.playlistId }
                        if (playlist != null) key(playlist.id) {
                            PlaylistScreen(
                                name = playlist.name,
                                entries = playlistEntries,
                                favorites = favorites,
                                description = playlist.description,
                                artworkUrl = playlistCards.firstOrNull { it.id == playlist.id }?.artworkUrl,
                                isPinned = playlist.pinned,
                                onBack = ::backSection,
                                onPlay = { tracks, index -> playList(controller, tracks, index, playlist.name, playlistId = playlist.id) },
                                onFavorite = ::saveSong,
                                onDownload = { offline.enqueue(it) },
                                onRemove = { entry -> scope.launch { playlists.removeEntry(entry.entryId) } },
                                onRemoveSelected = { ids -> scope.launch { playlists.removeEntries(playlist.id, ids) } },
                                onMove = { entry, up ->
                                    val index = playlistEntries.indexOfFirst { it.entryId == entry.entryId }
                                    scope.launch { playlists.moveEntry(playlist.id, entry.entryId, index + if (up) -1 else 1) }
                                },
                                onDownloadAll = { tracks -> offline.enqueueAll(tracks) },
                                onPlayAll = { tracks, shuffle ->
                                    if (tracks.isNotEmpty()) playList(controller, tracks, if (shuffle) tracks.indices.random() else 0, playlist.name, shuffle, playlistId = playlist.id)
                                },
                                onEditDetails = { showPlaylistOptions("details", playlist.id) },
                                onAddSongs = { sectionParent = "playlist"; section = "playlist-add" },
                                onCopy = { showPlaylistOptions("copy", playlist.id) },
                                onShare = { sharePlaylist(context, playlist.name, playlistEntries.map { it.track }) },
                                onQr = { showPlaylistOptions("qr", playlist.id) },
                                onMoveToFolder = { showPlaylistOptions("move", playlist.id) },
                                onPin = { scope.launch { playlists.setPinned(playlist.id, !playlist.pinned) } },
                                tasteExcluded = remember(preferenceRevision, playlist.id) { listeningPreferences.isTasteExcluded("playlist:"+playlist.id) },
                                onToggleTaste = {
                                    val id = "playlist:"+playlist.id
                                    listeningPreferences.setTasteExcluded(id, !listeningPreferences.isTasteExcluded(id))
                                },
                                onDelete = { dialog = "delete" },
                            )
                        }
                    }
                    "playlist-add" -> selectedPlaylist?.let { id ->
                        val name = playlistRows.firstOrNull { it.id == id }?.name.orEmpty()
                        val localSongs by produceState(emptyList<Track>(), id) { value = deviceAudio.songs() }
                        val suggestions = remember(favorites, history, completedDownloads, localSongs) {
                            (localSongs + favorites + history + completedDownloads.map { it.track }).distinctBy { it.uid }.take(60)
                        }
                        PlaylistAddScreen(name, suggestions, { query ->
                            val local = localSongs.filter { it.title.contains(query, true) || it.artist.contains(query, true) }
                            if (local.isEmpty()) catalog.search(query)
                            else local + com.mitansh.sidea.data.youtube.catalogOr(emptyList()) { catalog.search(query) }
                        }, { playlists.append(id, it) }, ::backSection, online)
                    }

                    "favorites" -> CollectionScreen(
                        title = "Liked Songs",
                        onBack = ::backSection,
                        songs = favorites,
                        favorites = favorites,
                        onPlay = { selectSong(favorites, it) },
                        onFavorite = ::saveSong,
                        onDownload = { offline.enqueue(it) },
                        onPlayAll = { if (favorites.isNotEmpty()) playList(controller, favorites, 0, "Liked Songs") },
                        onShuffle = { if (favorites.isNotEmpty()) playList(controller, favorites, favorites.indices.random(), "Liked Songs", shuffle = true) },
                        onDownloadAll = { offline.enqueueAll(favorites) },
                        albumLookup = lookupAlbums,
                        genreLookup = if (online) ({ artist ->
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { musicBrainz.artistGenres(artist) }
                        }) else null,
                        onPlayOrdered = { tracks, track -> selectSong(tracks, track) },
                        onPlayCollection = { tracks, shuffle ->
                            if (tracks.isNotEmpty()) playList(controller, tracks, if (shuffle) tracks.indices.random() else 0, "Liked Songs", shuffle)
                        },
                        onCreateFiltered = { tag, tracks -> scope.launch {
                            selectedPlaylist = playlists.create(tag + " songs", tracks)
                            sectionParent = "favorites"
                            section = "playlist"
                        } },
                    )

                    "recents" -> {
                        val days by remember(listeningStats) { listeningStats.observeRecents() }.collectAsStateWithLifecycle(initialValue = emptyList())
                        com.mitansh.sidea.ui.RecentsScreen(days, favorites, ::backSection,
                            onPlay = { selectSong(listOf(it), it) }, onFavorite = ::saveSong,
                            onDownload = { offline.enqueue(it) }, onOpenOlderHistory = { sectionParent = "recents"; section = "history" })
                    }
                    "history" -> CollectionScreen(
                        title = "Recently Played",
                        onBack = ::backSection,
                        songs = history,
                        favorites = favorites,
                        onPlay = { selectSong(listOf(it), it) },
                        onFavorite = ::saveSong,
                        onDownload = { offline.enqueue(it) },
                        onPlayAll = { if (history.isNotEmpty()) playList(controller, history, 0, "Recently Played") },
                        onShuffle = { if (history.isNotEmpty()) playList(controller, history, history.indices.random(), "Recently Played", shuffle = true) },
                    )

                    "downloads" -> {
                        val offlineState by offline.state.collectAsStateWithLifecycle()
                        DownloadsScreen(
                        state = offlineState,
                        limitBytes = offlineState.storageLimitBytes,
                        onSetLimit = { offline.setStorageLimitBytes(it) },
                        onAutomaticEnabled = { offline.setAutomaticEnabled(it) },
                        onAllowMetered = { offline.setAllowMetered(it) },
                        onRemove = { offline.remove(it) },
                        onRetry = { id -> offlineState.items.firstOrNull { it.id == id }?.let { offline.retry(it.track) } },
                        onKeep = { offline.promoteToManual(it) },
                        onNeverAutomatic = { id, never -> offline.setNeverAutomatic(id, never) },
                        onBack = ::backSection,
                        controls = {
                            ListeningSwitch("Offline mode", "Play music already saved on this device.", offlineOnly) {
                                listeningPreferences.offlineOnly = it
                            }
                            StorageBreakdown(context, offlineState)
                        },
                    )
                    }

                    "radio" -> RadioSettingsScreen(
                        autoplayEnabled = autoplayEnabled,
                        hiddenCount = hiddenCount,
                        onAutoplayEnabled = { enabled ->
                            radioPreferences.autoplayEnabled = enabled
                            autoplayEnabled = enabled
                        },
                        onReset = {
                            radioPreferences.reset()
                            autoplayEnabled = radioPreferences.autoplayEnabled
                            hiddenCount = radioPreferences.hiddenTracks().size
                        },
                        onBack = ::backSection,
                        controls = {
                            val fade = remember(preferenceRevision) { listeningPreferences.crossfadeSeconds }
                            var fadeDraft by remember(fade) { mutableFloatStateOf(fade.toFloat()) }
                            Column(Modifier.padding(horizontal = 16.dp)) {
                                Text(if (fadeDraft < 0.5f) "Crossfade · Off" else "Crossfade · " + fadeDraft.toInt() + " s")
                                Slider(fadeDraft, { fadeDraft = it }, valueRange = 0f..12f, steps = 11,
                                    onValueChangeFinished = { listeningPreferences.crossfadeSeconds = fadeDraft.toInt() },
                                    modifier = Modifier.semantics { contentDescription = "Crossfade seconds" })
                            }
                            ListeningSwitch("Automix", "Beat-match supported WAV tracks in your playlists.",
                                remember(preferenceRevision) { listeningPreferences.automix }) { listeningPreferences.automix = it }
                            ListeningSwitch("Gapless playback", "Play consecutive tracks without an added pause.",
                                remember(preferenceRevision) { listeningPreferences.gapless }) { listeningPreferences.gapless = it }
                            ListeningSwitch("Mono audio", "Combine left and right channels for stereo tracks.",
                                remember(preferenceRevision) { listeningPreferences.monoAudio }) { listeningPreferences.monoAudio = it }
                            ListeningSwitch("Fewer repeats", "When shuffling, play recently heard tracks later in the queue.",
                                remember(preferenceRevision) { listeningPreferences.fewerRepeats }) { listeningPreferences.fewerRepeats = it }
                            ListeningSwitch("Smart Shuffle", "Add recommendations between shuffled tracks.",
                                remember(preferenceRevision) { listeningPreferences.smartShuffle }) { listeningPreferences.smartShuffle = it }
                            ListeningSwitch("Device broadcast status", "Let compatible apps receive song and playback changes.",
                                remember(preferenceRevision) { listeningPreferences.broadcastPlayback }) {
                                listeningPreferences.broadcastPlayback = it
                            }
                        },
                    )
                    "import" -> ImportScreen(
                        loading = importDraft.loading,
                        progress = importDraft.progress,
                        session = importDraft.session,
                        error = importDraft.error,
                        choiceMessage = importDraft.choiceMessage,
                        choosing = importDraft.choosing,
                        pendingSessions = importDraft.pending,
                        onResume = { id -> scope.launch { importDraft.resume(id) } },
                        onChoose = { position, track -> scope.launch { importDraft.choose(position, track) } },
                        onNewLink = { importDraft.newLink() },
                        onFetch = { link ->
                            if (!importDraft.loading && importJob?.isActive != true) importJob = scope.launch { importDraft.read(link) }
                        },
                        onSave = { scope.launch { saveImport() } },
                        onCancel = { leaveImport() },
                        onBack = { leaveImport() },
                    )

                    "charts" -> ChartBrowseScreen(
                        jio = jioChartCards, youtube = YouTubeCharts.cards, online = online,
                        onBack = ::backSection,
                        onRetry = { jioChartCards = null; chartBrowseAttempt++ },
                        onOpenChart = { card ->
                            chartResult = null
                            chartSource = card.source; chartId = card.id; chartTitle = card.title
                            sectionParent = "charts"; section = "chart"
                        },
                    )

                    "chart" -> {
                        val chartKey = "$chartSource:$chartId"
                        val current = playerSnapshot.queue.getOrNull(playerSnapshot.currentIndex)?.mediaMetadata?.extras?.getString("chart_key") == chartKey
                        val tracks = chartResult?.getOrNull().orEmpty()
                        val cover = jioChartCards?.getOrNull()?.firstOrNull { it.id == chartId && it.source == chartSource }?.artworkUrl
                        ChartScreen(
                            card = ChartCard(chartId, chartTitle, cover, chartSource.orEmpty()),
                            loaded = chartResult,
                            favorites = favorites,
                            onBack = ::backSection,
                            onRetry = { chartResult = null; chartAttempt++ },
                            playingThisChart = current && playerSnapshot.isPlaying,
                            isCurrentChart = current,
                            isShuffleEnabled = playerSnapshot.shuffleEnabled,
                            onToggleShuffle = { controller?.shuffleModeEnabled = it },
                            onPlayAll = { ordered, shuffle ->
                                if (current && ordered == tracks) togglePlayback(controller)
                                else if (ordered.isNotEmpty()) playList(controller, ordered, if (shuffle) ordered.indices.random() else 0, chartTitle, shuffle, chartKey)
                            },
                            onPlay = { ordered, index, shuffle -> playList(controller, ordered, index, chartTitle, shuffle, chartKey) },
                            duplicating = duplicatingChart,
                            onDuplicate = {
                                if (!duplicatingChart && tracks.isNotEmpty()) {
                                    val name = "$chartTitle (copy)"
                                    duplicatingChart = true
                                    scope.launch {
                                        val saved = try {
                                            playlists.create(name, tracks)
                                            true
                                        } catch (cancel: CancellationException) {
                                            throw cancel
                                        } catch (_: Exception) {
                                            false
                                        } finally {
                                            duplicatingChart = false
                                        }
                                        snackbar.currentSnackbarData?.dismiss()
                                        snackbar.showSnackbar(if (saved) "Copy added to Your Library" else "Couldn't duplicate this playlist.", duration = SnackbarDuration.Short)
                                    }
                                }
                            },
                            onFavorite = ::saveSong,
                            onDownload = { offline.enqueue(it) },
                            onAddToPlaylist = ::manageSongSave,
                            albumLookup = lookupAlbums,
                        )
                    }

                    else -> when (destination.tab) {
                        SpokifyTab.HOME -> HomeScreen(
                            greeting = greeting(),
                            recentlyPlayed = history.take(12),
                            favorites = favorites,
                            offlineCount = completedDownloads.size,
                            onPlay = { selectSong(listOf(it), it) },
                            onFavorite = ::saveSong,
                            onDownload = { offline.enqueue(it) },
                            onAddToPlaylist = ::manageSongSave,
                            onHide = { hideFromRadio(it) },
                            onOpenFavorites = { section = "favorites" },
                            onOpenDownloads = { section = "offline" },
                            onOpenProfile = { scope.launch { drawerState.open() } },
                            onOpenSearch = { tab = SpokifyTab.SEARCH },
                            onRepeatCount = onRepeat.size,
                            onOpenOnRepeat = { section = "on-repeat" },
                            playlists = playlistCards,
                            onOpenPlaylist = { card -> selectedPlaylist = card.id; section = "playlist" },
                            activeGroupName = currentQueueTitle,
                            isPlaying = playerSnapshot.isPlaying,
                            stationSeeds = stationSeeds,
                            onOpenPodcasts = { showCatalog(CatalogDestination(CatalogKind.PODCAST)) },
                            onOpenAudiobooks = { showCatalog(CatalogDestination(CatalogKind.AUDIOBOOK)) },
                            onOpenMix = { mix -> selectedMix = mix; detailAttempt = 0; section = "mix" },
                            onOpenStation = { track, artist ->
                                detailTrack = track; artistStation = artist; detailAttempt = 0; section = "station"
                            },
                        )

                        SpokifyTab.SEARCH -> if (offlineOnly) PreferencePage("Search", { tab = SpokifyTab.HOME; section = "offline" }) {
                            Text("Turn off Offline mode to search the catalog.", Modifier.padding(16.dp))
                        } else SearchScreen(
                            playerVisible = expanded && playerSnapshot.current != null,
                            suggestions = search.suggestions,
                            focusRequested = searchFocusRequested,
                            onFocusRequestHandled = { searchFocusRequested = false },
                            query = search.query,
                            onQueryChange = searches::updateQuery,
                            loading = search.loading,
                            error = search.error,
                            results = search.results,
                            collections = search.collections,
                            onOpenCollection = { showCatalog(CatalogDestination(it.kind, it)) },
                            favorites = favorites,
                            onSearch = searches::search,
                            recent = search.recent, onRemoveRecent = searches::removeRecent, onClearHistory = searches::clearHistory,
                            onOpenProfile = { scope.launch { drawerState.open() } }, onOpenOnRepeat = { section = "on-repeat" }, browseTracks = history,
                            onOpenCharts = { sectionParent = null; section = "charts" },
                            onPlay = { searches.recordSelection(it); selectSong(listOf(it), it) },
                            onFavorite = ::saveSong,
                            onDownload = { offline.enqueue(it) },
                            onAddToPlaylist = ::manageSongSave,
                            onHide = { hideFromRadio(it) },
                        )
                        SpokifyTab.LIBRARY -> LibraryScreen(
                            playlists = playlistCards,
                            playerVisible = playerSnapshot.current != null && expanded,
                            folders = folders.map { it.name },
                            collections = savedCollections,
                            onOpenLocalAudio = { section = "local-audio" },
                            onOpenCollection = { showCatalog(CatalogDestination(it.kind, it)) },
                            onCreateFolder = { showPlaylistOptions("folder") },
                            onDeleteFolder = { name -> scope.launch { playlists.deleteFolder(name) } },
                            onPinPlaylist = { card -> scope.launch { playlists.setPinned(card.id, !card.pinned) } },
                            onMoveToFolder = { card -> showPlaylistOptions("move", card.id) },
                            downloadedPlaylists = downloadedPlaylists,
                            downloadedReleases = downloadedReleases,
                            likedDownloaded = favorites.isNotEmpty() && favorites.all { it.uid in completeUids },
                            onRepeatDownloaded = onRepeat.isNotEmpty() && onRepeat.all { it.uid in completeUids },
                            favoriteCount = favorites.size,
                            historyCount = history.size,
                            downloadCount = completedDownloads.size,
                            onOpenPlaylist = { card -> selectedPlaylist = card.id; section = "playlist" },
                            onOpenFavorites = { section = "favorites" },
                            onOpenHistory = { section = "history" },
                            onOpenDownloads = { section = "downloads" },
                            onOpenOfflineReady = { section = "offline" },
                            onOpenImport = { section = "import" },
                            onOpenSettings = { section = "settings" },
                            onOpenProfile = { scope.launch { drawerState.open() } },
                            onCreatePlaylist = { playlistName = ""; dialog = "create" },
                            onRepeatCount = onRepeat.size,
                            onOpenOnRepeat = { section = "on-repeat" },
                            activeGroupName = currentQueueTitle,
                        )
                    }
                }
            }

            }

        }

        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = if (expanded) 24.dp else 148.dp))
        com.mitansh.sidea.ui.CreateMenu(showCreate, tab, onDismiss = { showCreate = false },
            onSelect = { showCreate = false; sectionParent = null; tab = it; section = null },
            onPlaylist = { showCreate = false; playlistName = ""; dialog = "create" },
            onImport = { showCreate = false; sectionParent = null; section = "import" })
        }
        }
    }

    if (showSpeed) SpokifyTheme {
        val speed = controller?.playbackParameters?.speed ?: 1f
        AlertDialog(onDismissRequest = { showSpeed = false }, title = { Text("Playback speed") }, text = {
            Column {
                listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f).forEach { rate ->
                    Row(Modifier.fillMaxWidth().clickable {
                        controller?.setPlaybackSpeed(rate)
                        showSpeed = false
                    }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = speed == rate, onClick = null, modifier = Modifier.padding(12.dp))
                        Text(rate.toString() + "×")
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { showSpeed = false }) { Text("Done") } })
    }
    val optionsPlaylist = playlistRows.firstOrNull { it.id == playlistOptionsId }
    val dismissPlaylistOptions = { playlistOptions = null }
    if (playlistOptions != null) SpokifyTheme { when (playlistOptions) {
        "details" -> optionsPlaylist?.let { playlist ->
            PlaylistDetailsDialog(playlist, covers, dismissPlaylistOptions) { name, description, photo ->
                if (playlists.updateDetails(playlist.id, name, description, photo)) {
                    if (playlist.coverFile != photo) covers.remove(playlist.coverFile)
                } else error("Playlist is unavailable.")
            }
        }
        "qr" -> optionsPlaylist?.let { PlaylistQrDialog(it.name, playlistEntries.map { entry -> entry.track }, dismissPlaylistOptions) }
        "move" -> optionsPlaylist?.let { playlist ->
            val choices = listOf(null to "Your Library") + folders.map { it.name to it.name }
            PlaylistChoiceDialog("Move to folder", choices, dismissPlaylistOptions, emptyLabel = "No folders") { folder ->
                scope.launch { playlists.moveToFolder(playlist.id, folder) }
            }
        }
        "copy" -> optionsPlaylist?.let { playlist ->
            val tracks = playlistEntries.map { it.track }
            PlaylistChoiceDialog("Add to another playlist", playlistCards.filterNot { it.id == playlist.id }.map { it.id to it.name },
                dismissPlaylistOptions, emptyLabel = "Create another playlist first.") { id ->
                if (id != null) scope.launch {
                    playlists.appendAll(id, tracks)
                    snackbar.showSnackbar("Songs added")
                }
            }
        }
        "folder" -> {
            var name by rememberSaveable { mutableStateOf("") }
            AlertDialog(onDismissRequest = dismissPlaylistOptions, title = { Text("Create folder") },
                text = { OutlinedTextField(name, { name = it }, label = { Text("Folder name") }, singleLine = true) },
                confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = {
                    scope.launch { playlists.createFolder(name) }
                    dismissPlaylistOptions()
                }) { Text("Create") } },
                dismissButton = { TextButton(onClick = dismissPlaylistOptions) { Text("Cancel") } })
        }
    }

    }

    if (dialog != null) {
        val dialogState = remember(dialog, selectedPlaylist) {
            com.mitansh.sidea.ui.PlaylistDialogState(dialog!!, selectedPlaylist)
        }
        SpokifyTheme {
            com.mitansh.sidea.ui.PlaylistManagementDialog(
                state = dialogState,
                draft = if (dialogState.action == "rename") renameName else playlistName,
                onDraftChange = { if (dialogState.action == "rename") renameName = it else playlistName = it },
                onCommit = { operation -> operation.commitTo(playlists) },
                onSuccess = {
                    if (dialogState.action == "delete") {
                        val cover = playlistRows.firstOrNull { it.id == selectedPlaylist }?.coverFile
                        scope.launch { covers.remove(cover) }
                        selectedPlaylist = null
                        section = null
                    }
                    dialog = null
                },
                onDismiss = { dialog = null },
            )
        }
    }

    }
    addTrack?.let { track ->
        SpokifyTheme {
            MotionPreference {
            key(track.uid) {
            SaveToPlaylistSheet(
                track = track, liked = favorites.any { it.uid == track.uid },
                memberships = memberships.filter { it.uid == track.uid }.map { it.playlistId }.toSet(),
                playlists = playlistRows, counts = playlistCounts, artwork = playlistArtwork,
                onCommit = { initialLiked, liked, initialIds, selectedIds ->
                    SideADatabase.get(context).withTransaction {
                        if (initialLiked != liked) library.setFavorite(track, liked)
                        playlists.updateMemberships(track, initialIds, selectedIds)
                    }
                },
                onCreate = { name -> playlists.create(name, listOf(track)) },
                onDismiss = { addTrack = null },
            )
            }
            }
        }
    }
    }
}

@Composable
private fun PlayerPosition(controller: MediaController?, initial: Long, content: @Composable (Long) -> Unit) {
    var position by remember(controller) { mutableLongStateOf(initial) }
    LaunchedEffect(controller) {
        while (true) {
            position = controller?.currentPosition ?: initial
            kotlinx.coroutines.delay(POSITION_TICK_MS)
        }
    }
    content(position)
}

private fun greeting(): String {
    val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    return when {
        hour < 12 -> "Good morning"
        hour < 18 -> "Good afternoon"
        else -> "Good evening"
    }
}

private fun playList(controller: MediaController?, tracks: List<Track>, track: Track, queueTitle: String) = playList(controller, tracks, tracks.indexOf(track).coerceAtLeast(0), queueTitle)

private fun playList(controller: MediaController?, tracks: List<Track>, startIndex: Int, queueTitle: String, shuffle: Boolean = false, chartKey: String? = null, playlistId: String? = null) {
    val extras = Bundle().apply {
        putString("queue_title", queueTitle)
        chartKey?.let { putString("chart_key", it) }
        playlistId?.let { putString("playlist_id", it) }
    }
    val items = tracks.map { track -> MediaItem.Builder().setMediaId(track.id).setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist).setAlbumTitle(track.album).setArtworkUri(track.artworkUrl?.let(android.net.Uri::parse)).setDurationMs(track.durationMs).setExtras(Bundle(extras).apply { putString("track_source", track.source) }).build()).build() }
    if (items.isEmpty()) return
    controller?.setMediaItems(items, startIndex.coerceIn(items.indices), 0L)
    controller?.prepare(); controller?.play()
    // Starting a list plays it in list order; only an explicit Shuffle starts shuffled.
    controller?.shuffleModeEnabled = shuffle
}

private fun MediaItem.asTrack() = Track(mediaId, mediaMetadata.title?.toString().orEmpty(), mediaMetadata.artist?.toString().orEmpty(),
    mediaMetadata.durationMs ?: 0L, mediaMetadata.artworkUri?.toString(), mediaMetadata.extras?.getString("track_source") ?: SOURCE_YOUTUBE, mediaMetadata.albumTitle?.toString())

private fun togglePlayback(player: MediaController?) {
    player ?: return
    if (player.playerError != null || player.playbackState == Player.STATE_IDLE) { player.prepare(); player.play() }
    else if (player.playWhenReady) player.pause() else player.play()
}

private fun playNextTrack(controller: MediaController?) {
    controller ?: return
    val count = controller.mediaItemCount
    if (count <= 0) return
    val next = controller.currentMediaItemIndex + 1
    // A straight line: advance one item, never jump back to the start of the queue.
    if (next < count) {
        controller.seekToDefaultPosition(next)
        controller.play()
    } else if (controller.hasNextMediaItem()) {
        // Only repeat-all wraps here, which is what repeat-all means.
        controller.seekToNextMediaItem()
        controller.play()
    }
}

private fun playPreviousTrack(controller: MediaController?) {
    controller ?: return
    val count = controller.mediaItemCount
    if (count <= 0) return
    val previous = controller.currentMediaItemIndex - 1
    // Walk the queue backwards one item per press; the first item restarts instead of wrapping.
    if (previous >= 0) {
        controller.seekToDefaultPosition(previous)
        controller.play()
    } else {
        controller.seekTo(0L)
    }
}

private fun MediaController?.toUiSnapshot(): PlayerUiSnapshot {
    val player = this ?: return PlayerUiSnapshot()
    val queue = (0 until player.mediaItemCount).map(player::getMediaItemAt)
    return PlayerUiSnapshot(
        current = player.currentMediaItem?.asTrack(),
        isPlaying = player.isPlaying,
        isBuffering = player.playbackState == Player.STATE_BUFFERING,
        error = player.playerError?.let(com.mitansh.sidea.playback.PlaybackFailurePolicy::message),
        positionMs = player.currentPosition,
        durationMs = player.duration.coerceAtLeast(0L),
        queue = queue,
        currentIndex = player.currentMediaItemIndex,
        repeatMode = player.repeatMode,
        shuffleEnabled = player.shuffleModeEnabled,
        queueSnapshot = player.toQueueSnapshot(),
    )
}

private fun MediaController.toQueueSnapshot(): QueueSnapshot {
    val timeline = currentTimeline
    val window = androidx.media3.common.Timeline.Window()
    // Repeat is intentionally OFF for a single finite pass through the real playback order.
    val indices = queuePlaybackIndices(timeline.windowCount, timeline.getFirstWindowIndex(shuffleModeEnabled)) { index ->
        timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, shuffleModeEnabled)
    }
    val entries = indices.map { index ->
        timeline.getWindow(index, window)
        val metadata = window.mediaItem.mediaMetadata
        QueueEntry(index, metadata.title?.toString().orEmpty(), metadata.artist?.toString().orEmpty(),
            metadata.artworkUri?.toString(), metadata.durationMs ?: window.durationMs.coerceAtLeast(0L),
            metadata.extras?.getString(com.mitansh.sidea.playback.QueueRequest.ID) ?: window.uid,
            runCatching { com.mitansh.sidea.playback.QueueOrigin.valueOf(metadata.extras?.getString(com.mitansh.sidea.playback.QueueRequest.ORIGIN).orEmpty()) }
                .getOrDefault(com.mitansh.sidea.playback.QueueOrigin.CONTEXT))
    }
    return QueueSnapshot(entries, currentMediaItemIndex, shuffleModeEnabled)
}

@Composable
private fun PlayerButton(description: String, icon: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) { Icon(painterResource(icon), contentDescription = description, tint = com.mitansh.sidea.ui.SpokifyGreen) }
}
