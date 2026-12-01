package com.mitansh.sidea.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mitansh.sidea.R
import com.mitansh.sidea.core.Track
import com.mitansh.sidea.data.library.PlaylistTrackEntry

@Composable
fun CollectionScreen(
    title: String,
    onBack: () -> Unit,
    songs: List<Track>,
    favorites: List<Track>,
    onPlay: (Track) -> Unit,
    onFavorite: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    modifier: Modifier = Modifier,
    onPlayAll: (() -> Unit)? = null,
    onShuffle: (() -> Unit)? = null,
    onDownloadAll: (() -> Unit)? = null,
    description: String? = null,
    genreLookup: (suspend (String) -> Set<String>)? = null,
    albumLookup: (suspend (List<Track>) -> Map<String, String>)? = null,
    onCreateFiltered: ((String, List<Track>) -> Unit)? = null,
    onPlayOrdered: ((List<Track>, Track) -> Unit)? = null,
    onPlayCollection: ((List<Track>, Boolean) -> Unit)? = null,
) {
    val isLiked = title == "Liked Songs"
    var order by rememberSaveable { mutableStateOf(TrackOrder.RECENT) }
    var showGenres by rememberSaveable { mutableStateOf(false) }
    var genre by rememberSaveable { mutableStateOf<String?>(null) }
    val tags = remember { mutableStateMapOf<String, Set<String>>() }
    var loadingGenres by remember { mutableStateOf(false) }
    val artists = remember(songs) { songs.map { it.artist }.filter { it.isNotBlank() }.distinct() }
    LaunchedEffect(artists, showGenres, genreLookup != null) {
        if (showGenres && genreLookup != null) {
            loadingGenres = true
            try {
                artists.filterNot(tags::containsKey).forEach { artist ->
                    val genres = genreLookup(artist)
                    tags[artist] = genres + trackMoods(genres)
                }
            } finally {
                loadingGenres = false
            }
        }
    }
    val selectedGenre = genre
    val (withAlbums, loadingAlbums) = albumOrderedTracks(order, songs, albumLookup)
    val visible = order.sort(if (selectedGenre == null) withAlbums else withAlbums.filter { selectedGenre in tags[it.artist].orEmpty() })
    val choices = artists.flatMap { tags[it].orEmpty() }.groupingBy { it }.eachCount().entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(24).map { it.key }
    val gradientColors = if (isLiked) {
        listOf(Color(0xFF2E1C60), SpokifyInk)
    } else {
        listOf(Color(0xFF343744), SpokifyInk)
    }
    val favoriteUids = remember(favorites) { favorites.mapTo(hashSetOf()) { it.uid } }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(gradientColors, endY = 850f)),
        contentPadding = PaddingValues(bottom = 20.dp + LocalBottomContentPadding.current),
    ) {
        item(key = "collection-header") {
            ScreenHeader("", onBack)
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    text = "${visible.size} songs",
                    color = SpokifyMuted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
                description?.let { Text(it, color = SpokifyMuted, modifier = Modifier.padding(top = 8.dp)) }
                if (songs.isNotEmpty()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onDownloadAll != null) {
                            val downloads = LocalSongEnvironment.current.downloads
                            val ready = songs.count { downloads[it.id]?.isComplete == true }
                            val isAllDownloaded = ready == songs.size
                            IconButton(onClick = onDownloadAll) {
                                Icon(
                                    painterResource(if (isAllDownloaded) R.drawable.ic_downloaded else R.drawable.ic_download),
                                    "Download all",
                                    tint = if (isAllDownloaded) SpokifyGreen else Color.White,
                                )
                            }
                        }
                        if (onShuffle != null) {
                            IconButton(onClick = { onPlayCollection?.invoke(visible, true) ?: onShuffle() }, enabled = visible.isNotEmpty()) {
                                Icon(
                                    painterResource(R.drawable.ic_shuffle),
                                    "Shuffle",
                                    tint = Color.White,
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if (onPlayAll != null) {
                            MotionFilledIconButton(
                                onClick = { onPlayCollection?.invoke(visible, false) ?: onPlayAll() },
                                enabled = visible.isNotEmpty(),
                                modifier = Modifier.size(56.dp),
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = SpokifyGreen,
                                    contentColor = Color.Black,
                                ),
                            ) {
                                Icon(painterResource(R.drawable.ic_play), "Play all", Modifier.size(28.dp))
                            }
                        }
                    }
                }
            }
        }
        if (isLiked) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TrackSortButton(order, TrackOrder.RECENT) { order = it }
                if (loadingAlbums) Text("Looking up albums...", color = SpokifyMuted)
                if (genreLookup != null) TextButton(onClick = { showGenres = !showGenres; genre = null }) { Text("Genres & moods") }
            }
            if (showGenres) {
                if (choices.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    choices.forEach { tag -> HomePill(tag, tag == genre) { genre = tag.takeUnless { it == genre } } }
                }
                if (loadingGenres) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
                else if (choices.isEmpty()) Text("Genre and mood tags are unavailable.", color = SpokifyMuted, modifier = Modifier.padding(16.dp))
                val active = genre
                if (active != null && visible.isNotEmpty() && onCreateFiltered != null) {
                    TextButton(onClick = { onCreateFiltered(active, visible) }) { Text("Make this a playlist") }
                }
            }
        }
        if (visible.isEmpty()) {
            item {
                Text(if (genre == null) "Nothing here yet." else "No songs match this filter.", color = SpokifyMuted, modifier = Modifier.padding(24.dp))
            }
        }
        items(visible, key = { it.uid }, contentType = { "song" }) { track ->
            SongRow(
                track = track,
                isFavorite = track.uid in favoriteUids,
                onPlay = { onPlayOrdered?.invoke(visible, track) ?: onPlay(track) },
                onFavorite = { onFavorite(track) },
                onDownload = { onDownload(track) },
                modifier = Modifier.animateItem(),
                showUnsavedSave = true,
            )
        }
    }
}

@Composable
fun PlaylistScreen(
    name: String, entries: List<PlaylistTrackEntry>, favorites: List<Track>, onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit, onFavorite: (Track) -> Unit, onDownload: (Track) -> Unit,
    onRemove: (PlaylistTrackEntry) -> Unit, onMove: (PlaylistTrackEntry, Boolean) -> Unit,
    onRemoveSelected: (Set<String>) -> Unit, onAddSongs: () -> Unit,
    onDownloadAll: (List<Track>) -> Unit, onEditDetails: () -> Unit, onDelete: () -> Unit,
    onPlayAll: (List<Track>, Boolean) -> Unit,
    onCopy: () -> Unit, onShare: () -> Unit, onQr: () -> Unit, onMoveToFolder: () -> Unit, onPin: () -> Unit,
    tasteExcluded: Boolean = false, onToggleTaste: () -> Unit = {},
    isPinned: Boolean = false, description: String? = null, artworkUrl: String? = null,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var finding by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val selection = remember { mutableStateMapOf<String, Boolean>() }
    fun closeEditor() {
        editing = false
        selecting = false
        selection.clear()
    }
    fun closeFind() { finding = false; query = "" }
    BackHandler(editing || finding) { if (editing) closeEditor() else closeFind() }
    val visible = entries.filter { it.track.matchesCollectionSearch(query) }
    val tracks = visible.map { it.track }
    val favoriteUids = remember(favorites) { favorites.mapTo(hashSetOf()) { it.uid } }
    LazyColumn(
        modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF343744), SpokifySurface), endY = 1000f)),
        contentPadding = PaddingValues(bottom = 20.dp + LocalBottomContentPadding.current),
    ) {
        item(key = "playlist-header", contentType = "playlist-header") {
            ScreenHeader(if (editing) "Edit playlist" else "", if (editing) ::closeEditor else onBack, actions = {
                if (editing) TextButton(onClick = {
                    selecting = !selecting
                    selection.clear()
                }) { Text(if (selecting) "Cancel selection" else "Select") }
                else Box {
                    MotionIconButton(onClick = { menu = true }) {
                        Icon(painterResource(R.drawable.ic_more), "Playlist options", tint = Color.White)
                    }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem({ Text("Edit playlist") }, onClick = { menu = false; closeFind(); editing = true })
                        DropdownMenuItem({ Text("Name & details") }, onClick = { menu = false; onEditDetails() })
                        DropdownMenuItem({ Text(if (isPinned) "Unpin playlist" else "Pin playlist") }, onClick = { menu = false; onPin() })
                        DropdownMenuItem({ Text(if (tasteExcluded) "Include in taste profile" else "Exclude from taste profile") },
                            onClick = { menu = false; onToggleTaste() })
                        DropdownMenuItem({ Text("Move to folder") }, onClick = { menu = false; onMoveToFolder() })
                        DropdownMenuItem({ Text("Add to another playlist") }, enabled = entries.isNotEmpty(), onClick = { menu = false; onCopy() })
                        DropdownMenuItem({ Text("Share playlist") }, enabled = entries.isNotEmpty(), onClick = { menu = false; onShare() })
                        DropdownMenuItem({ Text("Show QR code") }, enabled = entries.isNotEmpty(), onClick = { menu = false; onQr() })
                        DropdownMenuItem({ Text("Delete playlist") }, onClick = { menu = false; onDelete() })
                    }
                }
            })
            if (editing) {
                if (selecting) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${selection.size} selected", color = SpokifyMuted, modifier = Modifier.weight(1f))
                    TextButton(enabled = selection.isNotEmpty(), onClick = {
                        onRemoveSelected(selection.keys.toSet())
                        closeEditor()
                    }) { Text("Remove selected") }
                }
            } else Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Artwork(artworkUrl ?: entries.firstOrNull()?.artworkUrl, "$name artwork",
                    Modifier.size(180.dp).align(Alignment.CenterHorizontally).clip(RoundedCornerShape(4.dp)), sizePx = 640)
                Text(name, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 24.dp))
                description?.takeIf { it.isNotBlank() }?.let { Text(it, color = SpokifyMuted, modifier = Modifier.padding(top = 8.dp)) }
                Text("${entries.size} songs", color = SpokifyMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val downloads = LocalSongEnvironment.current.downloads
                    val isAllDownloaded = entries.isNotEmpty() && entries.all { downloads[it.track.id]?.isComplete == true }
                    IconButton(onClick = { onDownloadAll(entries.map { it.track }) }, enabled = entries.isNotEmpty()) {
                        Icon(painterResource(if (isAllDownloaded) R.drawable.ic_downloaded else R.drawable.ic_download),
                            "Download playlist", tint = if (isAllDownloaded) SpokifyGreen else Color.White)
                    }
                    IconButton(onClick = { onPlayAll(tracks, true) }, enabled = tracks.isNotEmpty()) {
                        Icon(painterResource(R.drawable.ic_shuffle), "Shuffle playlist", tint = Color.White)
                    }
                    Spacer(Modifier.weight(1f))
                    MotionFilledIconButton(onClick = { onPlayAll(tracks, false) }, enabled = tracks.isNotEmpty(),
                        modifier = Modifier.size(56.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = SpokifyGreen, contentColor = Color.Black)) {
                        Icon(painterResource(R.drawable.ic_play), "Play playlist", Modifier.size(28.dp))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomePill("Add songs", false, onAddSongs)
                    HomePill("Find in playlist", finding) { if (finding) closeFind() else finding = true }
                }
                if (finding) OutlinedTextField(query, { query = it }, label = { Text("Find in playlist") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }
        if (visible.isEmpty()) item {
            Text(if (entries.isEmpty()) "This playlist is empty." else "No matching songs.",
                color = SpokifyMuted, modifier = Modifier.padding(24.dp))
        }
        itemsIndexed(visible, key = { _, entry -> entry.entryId }, contentType = { _, _ -> "song" }) { index, entry ->
            if (editing) {
                val checked = entry.entryId in selection
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (selecting) Checkbox(checked, { if (it) selection[entry.entryId] = true else selection.remove(entry.entryId) })
                    else IconButton(onClick = { onRemove(entry) }) {
                        Icon(painterResource(R.drawable.ic_close), "Remove ${entry.title}")
                    }
                    Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                        Text(entry.title, color = Color.White)
                        Text(entry.artist, color = SpokifyMuted, fontSize = 13.sp)
                    }
                    if (!selecting) {
                        IconButton(onClick = { onPlay(tracks, index) }) { Icon(painterResource(R.drawable.ic_play), "Play ${entry.title}") }
                        IconButton(enabled = index > 0, onClick = { onMove(entry, true) }) {
                            Icon(painterResource(R.drawable.ic_chevron_down), "Move up",
                                modifier = Modifier.graphicsLayer { rotationZ = 180f })
                        }
                        IconButton(enabled = index < visible.lastIndex, onClick = { onMove(entry, false) }) {
                            Icon(painterResource(R.drawable.ic_chevron_down), "Move down")
                        }
                    }
                }
            } else SongRow(entry.track, entry.track.uid in favoriteUids, { onPlay(tracks, index) }, { onFavorite(entry.track) },
                onDownload = { onDownload(entry.track) }, modifier = Modifier.animateItem(), extraActions = {
                    SheetAction("Remove from this playlist", R.drawable.ic_close) { onRemove(entry) }
                })
        }
    }
}

internal fun Track.matchesCollectionSearch(query: String): Boolean =
    title.contains(query.trim(), ignoreCase = true) || artist.contains(query.trim(), ignoreCase = true)

@Composable
internal fun PlaylistAddScreen(
    name: String,
    suggested: List<Track>,
    search: suspend (String) -> List<Track>,
    onAdd: suspend (Track) -> Unit,
    onBack: () -> Unit,
    online: Boolean,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var matches by remember { mutableStateOf<List<Track>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val added = remember { mutableStateMapOf<String, Boolean>() }
    val pending = remember { mutableStateMapOf<String, Boolean>() }
    val scope = rememberCoroutineScope()
    var addError by remember { mutableStateOf(false) }
    val term = query.trim()
    LaunchedEffect(term, online, retry) {
        failed = false
        matches = null
        if (term.isNotEmpty()) {
            if (!online) matches = suggested.filter { it.matchesCollectionSearch(term) }
            else {
                delay(300)
                try {
                    matches = search(term)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    failed = true
                }
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Add songs to $name", onBack)
        OutlinedTextField(query, { query = it }, label = { Text("Search songs") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        LazyColumn(contentPadding = PaddingValues(bottom = LocalBottomContentPadding.current + 16.dp)) {
            val songs = (if (term.isEmpty()) suggested else matches.orEmpty()).distinctBy { it.uid }
            if (addError) item { Text("Couldn't add song. Try again.", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
            when {
                term.isEmpty() -> item { Text("Suggested songs", color = SpokifyMuted, modifier = Modifier.padding(16.dp)) }
                failed -> item { TextButton(onClick = { retry++ }) { Text("Search failed. Try again") } }
                matches == null -> item { CircularProgressIndicator(Modifier.padding(16.dp).size(24.dp)) }
                songs.isEmpty() -> item { Text("No matching songs", color = SpokifyMuted, modifier = Modifier.padding(16.dp)) }
            }
            items(songs, key = { it.uid }) { track ->
                ListItem(
                    headlineContent = { Text(track.title) },
                    supportingContent = { Text(track.artist) },
                    leadingContent = { Artwork(track.artworkUrl, null, Modifier.size(48.dp)) },
                    trailingContent = {
                        val saved = track.uid in added
                        IconButton(enabled = !saved && track.uid !in pending, onClick = {
                            pending[track.uid] = true
                            scope.launch {
                                addError = false
                                try {
                                    onAdd(track)
                                    added[track.uid] = true
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (_: Exception) {
                                    addError = true
                                } finally { pending.remove(track.uid) }
                            }
                        }) {
                            Icon(painterResource(if (saved) R.drawable.ic_check else R.drawable.ic_add),
                                if (saved) "Added ${track.title}" else "Add ${track.title}")
                        }
                    },
                )
            }
        }
    }
}

@Composable
fun ScreenHeader(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        MotionIconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), "Go back", tint = Color.White) }
        Text(title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        actions()
    }
}
