package com.mitansh.sidea.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mitansh.sidea.core.Track
import com.mitansh.sidea.data.library.SpokenAudio
import com.mitansh.sidea.data.youtube.CatalogCard
import com.mitansh.sidea.data.youtube.CatalogKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
internal fun SpokenAudioScreen(
    store: SpokenAudio, kind: CatalogKind, card: CatalogCard?, online: Boolean,
    saved: List<CatalogCard>, toggleSaved: (CatalogCard) -> Unit, favorites: List<Track>,
    open: (CatalogCard) -> Unit, back: () -> Unit, play: (List<Track>, Int, String) -> Unit, favorite: (Track) -> Unit,
) {
    if (card == null) {
        var query by rememberSaveable(kind) { mutableStateOf("") }
        var retry by remember { mutableIntStateOf(0) }
        val result by produceState<Result<List<CatalogCard>>?>(null, kind, query.trim(), online, retry) {
            value = null
            if (!online) return@produceState
            delay(350)
            try { value = Result.success(store.browse(kind, query.trim())) }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { value = Result.failure(failure) }
        }
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(if (kind == CatalogKind.PODCAST) "Podcasts" else "Audiobooks", back)
            OutlinedTextField(query, { query = it.take(100) }, singleLine = true,
                label = { Text(if (kind == CatalogKind.PODCAST) "Find podcasts" else "Find LibriVox audiobooks") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = LocalBottomContentPadding.current + 16.dp)) {
                val matching = saved.filter { it.kind == kind && it.title.contains(query.trim(), true) }
                if (matching.isNotEmpty()) {
                    item { SectionTitle(if (kind == CatalogKind.PODCAST) "Followed shows" else "Saved books") }
                    items(matching, key = { "saved:"+it.url }) { CatalogRow(it) { open(it) } }
                }
                item {
                    when {
                        !online -> Text("Connect to browse new audio.", Modifier.padding(16.dp))
                        result == null -> CircularProgressIndicator(Modifier.padding(16.dp).size(24.dp))
                        result?.isFailure == true -> TextButton(onClick = { retry++ }) { Text("Couldn't load. Try again") }
                        else -> SectionTitle(if (query.isBlank()) "Browse" else "Search results")
                    }
                }
                val cards = result?.getOrNull().orEmpty()
                if (result?.isSuccess == true && cards.isEmpty()) item { Text("No matching titles", Modifier.padding(16.dp)) }
                items(cards, key = { it.url }) { CatalogRow(it) { open(it) } }
            }
        }
        return
    }

    var retry by remember { mutableIntStateOf(0) }
    val result by produceState<Result<List<Track>>?>(null, card, online, retry) {
        value = null
        if (online) try { value = Result.success(store.tracks(card)) }
        catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) { value = Result.failure(failure) }
    }
    val tracks = result?.getOrNull().orEmpty()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomContentPadding.current + 16.dp)) {
        item {
            ScreenHeader(card.title, back)
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (card.artwork != null) Artwork(card.artwork, null, Modifier.size(72.dp))
                Column(Modifier.weight(1f)) {
                    Text(card.artist, color = SpokifyMuted)
                    val active = saved.any { it.url == card.url }
                    TextButton(onClick = { toggleSaved(card) }) {
                        Text(if (kind == CatalogKind.PODCAST) if (active) "Following" else "Follow show" else if (active) "Saved" else "Save book")
                    }
                }
                if (tracks.isNotEmpty()) Button(onClick = { play(tracks, 0, card.title) }) { Text("Play") }
            }
        }
        item {
            when {
                !online -> Text("Connect to stream this audio.", Modifier.padding(16.dp))
                result == null -> CircularProgressIndicator(Modifier.padding(16.dp).size(24.dp))
                result?.isFailure == true -> TextButton(onClick = { retry++ }) { Text("Couldn't load. Try again") }
                tracks.isEmpty() -> Text("No playable audio found.", Modifier.padding(16.dp))
                else -> SectionTitle(if (kind == CatalogKind.PODCAST) "Episodes" else "Chapters")
            }
        }
        itemsIndexed(tracks, key = { _, track -> track.uid }) { index, track ->
            SongRow(track, favorites.any { it.uid == track.uid }, { play(tracks, index, card.title) }, { favorite(track) })
        }
    }
}
