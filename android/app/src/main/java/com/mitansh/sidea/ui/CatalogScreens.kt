package com.mitansh.sidea.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mitansh.sidea.core.Track
import com.mitansh.sidea.data.similar.MusicBrainzRepository
import com.mitansh.sidea.data.youtube.CatalogCard
import com.mitansh.sidea.data.youtube.CatalogKind
import com.mitansh.sidea.data.youtube.YouTubeCatalog
import com.mitansh.sidea.data.youtube.catalogOr
import com.mitansh.sidea.data.youtube.collections
import com.mitansh.sidea.data.youtube.namesMatch
import com.mitansh.sidea.data.youtube.releaseTracks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

@Composable
internal fun CatalogRow(card: CatalogCard, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().motionClickable(onClick = open).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Artwork(card.artwork, null, Modifier.size(52.dp).clip(if (card.kind == CatalogKind.ARTIST) CircleShape else RoundedCornerShape(4.dp)))
        Column(Modifier.weight(1f)) {
            Text(card.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(card.kind.label, card.artist).filter { it.isNotBlank() }.joinToString(" · "), color = SpokifyMuted, fontSize = 13.sp)
        }
    }
}

private data class CatalogPage(val card: CatalogCard?, val songs: List<Track>, val releases: List<CatalogCard> = emptyList())

@Composable
internal fun CatalogScreen(
    selected: CatalogCard?, seed: Track?, kind: CatalogKind, online: Boolean, favorites: List<Track>,
    catalog: YouTubeCatalog, musicBrainz: MusicBrainzRepository, saved: List<CatalogCard>, toggleSaved: (CatalogCard) -> Unit,
    onOpenRelease: (CatalogCard) -> Unit, onBack: () -> Unit,
    play: (List<Track>, Int, String) -> Unit, favorite: (Track) -> Unit, download: (Track) -> Unit,
    cachedReleases: Map<String, List<Track>>, onCacheRelease: (CatalogCard, List<Track>) -> Unit,
    onDownloadRelease: (CatalogCard, List<Track>) -> Unit,
) {
    var attempt by remember(selected, seed, kind) { mutableIntStateOf(0) }
    val result by produceState<Result<CatalogPage>?>(null, selected, seed, kind, online, attempt) {
        value = null
        val name = selected?.title ?: seed?.let { if (kind == CatalogKind.ARTIST) it.artist else it.album ?: it.title }.orEmpty()
        if (!online || name.isBlank()) return@produceState
        try {
            value = Result.success(if (kind == CatalogKind.ARTIST) coroutineScope {
                val songs = async { catalog.search(name).filter { namesMatch(it.artist, name) }.take(12) }
                val releases = async {
                    catalogOr(emptyList()) { catalog.collections(name, CatalogKind.RELEASE) }.filter { namesMatch(it.artist, name) }.take(10)
                }
                val card = selected ?: catalogOr(emptyList()) { catalog.collections(name, CatalogKind.ARTIST) }
                    .firstOrNull { namesMatch(it.title, name) }
                CatalogPage(card, songs.await(), releases.await())
            } else {
                val release = selected ?: seed?.let { track ->
                    val title = track.album ?: withContext(Dispatchers.IO) { musicBrainz.recordingDetails(track, false)?.album }
                        ?: track.title
                    catalog.collections(title + " " + track.artist, CatalogKind.RELEASE)
                        .firstOrNull { namesMatch(it.title, title) && namesMatch(it.artist, track.artist) }
                }
                CatalogPage(release, release?.let { catalog.releaseTracks(it) }.orEmpty())
            })
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            value = Result.failure(failure)
        }
    }
    val page = result?.getOrNull()
    val card = page?.card ?: selected
    val title = card?.title ?: seed?.let { if (kind == CatalogKind.ARTIST) it.artist else it.album ?: it.title }.orEmpty()
    val liked = if (kind == CatalogKind.ARTIST) favorites.filter { namesMatch(it.artist, title) } else emptyList()
    val fetched = page?.songs.orEmpty()
    val cached = card?.url?.let(cachedReleases::get).orEmpty()
    val songs = fetched.ifEmpty { cached }
    val isSaved = card != null && saved.any { it.url == card.url }
    LaunchedEffect(card, fetched, isSaved) {
        if (card?.kind == CatalogKind.RELEASE && isSaved && fetched.isNotEmpty()) onCacheRelease(card, fetched)
    }
    val favoriteUids = remember(favorites) { favorites.mapTo(hashSetOf()) { it.uid } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomContentPadding.current + 16.dp)) {
        item {
            ScreenHeader(kind.label, onBack)
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Artwork(card?.artwork ?: seed?.artworkUrl, null, Modifier.size(168.dp).align(Alignment.CenterHorizontally)
                    .clip(if (kind == CatalogKind.ARTIST) CircleShape else RoundedCornerShape(6.dp)), sizePx = 640)
                Text(title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                card?.artist?.takeIf { it.isNotBlank() }?.let { Text(it, color = SpokifyMuted) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (card != null) {
                        val inLibrary = isSaved
                        OutlinedButton(onClick = { toggleSaved(card) }) {
                            Text(if (kind == CatalogKind.ARTIST) if (inLibrary) "Following" else "Follow"
                                else if (inLibrary) "Saved" else "Save release")
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (songs.isNotEmpty()) {
                        Button(onClick = { play(songs, 0, title) }) { Text("Play") }
                    }
                }
                if (card?.kind == CatalogKind.RELEASE && online && songs.isNotEmpty()) {
                    TextButton(onClick = { onDownloadRelease(card, songs) }) { Text("Download release") }
                }
            }
        }
        if (songs.isEmpty()) item {
            when {
                !online -> Text("Connect to see catalog tracks.", Modifier.padding(16.dp))
                result == null -> CircularProgressIndicator(Modifier.padding(16.dp).size(24.dp))
                result?.isFailure == true -> TextButton(onClick = { attempt++ }) { Text("Couldn't load. Try again") }
                else -> Text("No matching tracks found.", Modifier.padding(16.dp))
            }
        } else {
            item { SectionTitle(if (kind == CatalogKind.ARTIST) "Popular songs" else "Tracks") }
            itemsIndexed(songs, key = { index, track -> "catalog:$index:"+track.uid }) { index, track ->
                SongRow(track, track.uid in favoriteUids, { play(songs, index, title) }, { favorite(track) }, onDownload = { download(track) })
            }
        }
        if (liked.isNotEmpty()) {
            item { SectionTitle("Your liked songs") }
            itemsIndexed(liked, key = { _, track -> "liked:"+track.uid }) { index, track ->
                SongRow(track, true, { play(liked, index, title) }, { favorite(track) }, onDownload = { download(track) })
            }
        }
        if (!page?.releases.isNullOrEmpty()) {
            item { SectionTitle("Releases") }
            items(page?.releases.orEmpty(), key = { it.url }) { release -> CatalogRow(release) { onOpenRelease(release) } }
        }
    }
}

@Composable
internal fun RecordingDetailsScreen(
    track: Track, showConnections: Boolean, internet: Boolean, musicBrainz: MusicBrainzRepository, onBack: () -> Unit,
) {
    val result by produceState<Result<MusicBrainzRepository.RecordingDetails?>?>(null, track, showConnections, internet) {
        value = null
        if (internet) {
            value = withContext(Dispatchers.IO) {
                try { Result.success(musicBrainz.recordingDetails(track, showConnections)) }
                catch (cancel: CancellationException) { throw cancel }
                catch (error: Exception) { Result.failure(error) }
            }
        }
    }
    PreferencePage(if (showConnections) "Song connections" else "Song credits", onBack) {
        Text(track.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp))
        Text(track.artist, color = SpokifyMuted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        val metadata = result?.getOrNull()
        val rows = if (showConnections) metadata?.connections.orEmpty() else metadata?.credits.orEmpty()
        when {
            !internet -> Text("Connect to look up MusicBrainz metadata.", Modifier.padding(16.dp))
            result == null -> CircularProgressIndicator(Modifier.padding(16.dp).size(24.dp))
            rows.isEmpty() -> Text(if (showConnections) "No recordings, samples or covers found." else "No structured credits found.", Modifier.padding(16.dp))
            else -> rows.groupBy({ it.first }, { it.second }).forEach { (role, names) ->
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(role, color = SpokifyMuted)
                    Text(names.distinct().joinToString(", "), color = Color.White, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}
