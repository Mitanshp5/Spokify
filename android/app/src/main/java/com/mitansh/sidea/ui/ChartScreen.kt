// SPDX-License-Identifier: GPL-3.0-or-later
package com.mitansh.sidea.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mitansh.sidea.R
import com.mitansh.sidea.core.SOURCE_JIOSAAVN
import com.mitansh.sidea.core.Track
import com.mitansh.sidea.data.jiosaavn.ChartCard

@Composable
internal fun ChartBrowseScreen(
    jio: Result<List<ChartCard>>?, youtube: List<ChartCard>, online: Boolean,
    onBack: () -> Unit, onRetry: () -> Unit, onOpenChart: (ChartCard) -> Unit,
) {
    Column(Modifier.fillMaxSize().background(SpokifyInk)) {
        ScreenHeader("Charts", onBack)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp + LocalBottomContentPadding.current)) {
            item { ChartHeading("YouTube Music") }
            items(youtube, key = { "${it.source}:${it.id}" }) { ChartRow(it, onOpenChart) }
            item { ChartHeading("JioSaavn") }
            val cards = jio?.getOrNull().orEmpty()
            when {
                cards.isNotEmpty() -> items(cards, key = { "${it.source}:${it.id}" }) { ChartRow(it, onOpenChart) }
                !online -> item { Text("Connect to load JioSaavn charts.", color = SpokifyMuted) }
                jio == null -> item { CircularProgressIndicator(color = SpokifyGreen, modifier = Modifier.size(24.dp)) }
                jio.isFailure -> item {
                    Text("Couldn't load JioSaavn charts.", color = SpokifyMuted)
                    TextButton(onClick = onRetry) { Text("Try again", color = SpokifyGreen) }
                }
                else -> item { Text("No JioSaavn charts available.", color = SpokifyMuted) }
            }
        }
    }
}

@Composable
private fun ChartHeading(title: String) {
    Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 12.dp))
}

@Composable
private fun ChartRow(card: ChartCard, onOpenChart: (ChartCard) -> Unit) {
    Row(Modifier.fillMaxWidth().motionClickable { onOpenChart(card) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Artwork(card.artworkUrl, null, Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)))
        Text(card.title, color = Color.White, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** One prebuilt chart playlist: header, its track list in provider order, and a retry on failure. */
@Composable
fun ChartScreen(
    card: ChartCard,
    loaded: Result<List<Track>>?,
    favorites: List<Track>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    playingThisChart: Boolean,
    isCurrentChart: Boolean,
    isShuffleEnabled: Boolean,
    onToggleShuffle: (Boolean) -> Unit,
    onPlayAll: (List<Track>, Boolean) -> Unit,
    onPlay: (List<Track>, Int, Boolean) -> Unit,
    onDuplicate: () -> Unit,
    duplicating: Boolean,
    onFavorite: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    albumLookup: (suspend (List<Track>) -> Map<String, String>)? = null,
) {
    var shuffleBeforePlay by rememberSaveable(card.source, card.id) { mutableStateOf(false) }
    var menuOpen by rememberSaveable(card.source, card.id) { mutableStateOf(false) }
    var trackOrder by rememberSaveable(card.source, card.id) { mutableStateOf(TrackOrder.ORIGINAL) }
    val shuffled = if (isCurrentChart) isShuffleEnabled else shuffleBeforePlay
    Column(Modifier.fillMaxSize().background(SpokifyInk)) {
        ScreenHeader(if (loaded?.getOrNull().isNullOrEmpty()) card.title else "", onBack, actions = {
            if (!loaded?.getOrNull().isNullOrEmpty()) Box {
                MotionIconButton(onClick = { menuOpen = true }) {
                    Icon(painterResource(R.drawable.ic_more), "Playlist options", tint = Color.White)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Duplicate playlist") }, enabled = !duplicating,
                        onClick = { menuOpen = false; onDuplicate() })
                }
            }
        })
        when {
            loaded == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = SpokifyGreen, modifier = Modifier.size(28.dp))
            }
            loaded.isFailure -> Column(Modifier.padding(24.dp)) {
                Text("Couldn't load this chart", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Check your connection and try again.", color = SpokifyMuted, modifier = Modifier.padding(top = 8.dp))
                TextButton(onClick = onRetry) { Text("Try again", color = SpokifyGreen) }
            }
            else -> {
                val chartTracks = loaded.getOrThrow()
                val (withAlbums, loadingAlbums) = albumOrderedTracks(trackOrder, chartTracks, albumLookup)
                val dates = chartTrackDates(card.source + ":" + card.id, chartTracks)
                val tracks = trackOrder.sort(withAlbums, dates)
                SongList(tracks, favorites, {}, onFavorite,
                    onDownload = onDownload, onAddToPlaylist = onAddToPlaylist,
                    modifier = Modifier.weight(1f), emptyMessage = "This chart has no songs right now.",
                    onPlayAt = { index -> onPlay(tracks, index, shuffled) }, header = {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            Artwork(card.artworkUrl ?: tracks.firstOrNull()?.artworkUrl, null,
                                Modifier.size(176.dp).align(Alignment.CenterHorizontally).clip(RoundedCornerShape(4.dp)), sizePx = 640)
                            Text(card.title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 16.dp))
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                val provider = if (card.source == SOURCE_JIOSAAVN) "JioSaavn" else "YouTube Music"
                                Text("$provider · ${tracks.size} songs", color = SpokifyMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                IconToggleButton(checked = shuffled, onCheckedChange = {
                                    shuffleBeforePlay = it
                                    if (isCurrentChart) onToggleShuffle(it)
                                }) {
                                    Icon(painterResource(R.drawable.ic_shuffle), "Shuffle playlist", tint = if (shuffled) SpokifyGreen else Color.White)
                                }
                                MotionFilledIconButton(onClick = { onPlayAll(tracks, shuffled) }, modifier = Modifier.size(56.dp),
                                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = SpokifyGreen, contentColor = Color.Black)) {
                                    Icon(painterResource(if (playingThisChart) R.drawable.ic_pause else R.drawable.ic_play),
                                        if (playingThisChart) "Pause playlist" else "Play playlist", Modifier.size(28.dp))
                                }
                            }
                            TrackSortButton(trackOrder, TrackOrder.ORIGINAL) { trackOrder = it }
                            if (loadingAlbums) Text("Looking up albums...", color = SpokifyMuted, modifier = Modifier.padding(8.dp))
                        }
                    })
            }
        }
    }
}
