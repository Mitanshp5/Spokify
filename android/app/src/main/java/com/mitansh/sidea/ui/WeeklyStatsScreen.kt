package com.mitansh.sidea.ui

import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mitansh.sidea.core.Track
import com.mitansh.sidea.data.library.ListeningWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private fun LocalDate.weekLabel(): String {
    val end = plusDays(6)
    val format = DateTimeFormatter.ofPattern("d MMM")
    return if (month == end.month) "$dayOfMonth–${end.format(format)}" else "${format(format)}–${end.format(format)}"
}

@Composable
internal fun WeeklyStatsScreen(
    week: ListeningWeek?, past: List<ListeningWeek>, isCurrent: Boolean, detail: String?, favorites: List<Track>,
    onBack: () -> Unit, onPlay: (Track) -> Unit, onFavorite: (Track) -> Unit, onDownload: (Track) -> Unit,
    onOpenDetail: (String) -> Unit, onOpenWeek: (LocalDate) -> Unit,
) {
    var help by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    var shareFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val songs = week?.rankings?.songs.orEmpty()
    val artists = week?.rankings?.artists.orEmpty().filter { it.first.isNotBlank() }
    val title = when (detail) { "top-songs" -> "Top songs"; "top-artists" -> "Top artists"; else -> "Listening stats" }
    Column(Modifier.fillMaxSize().background(SpokifyInk)) {
        ScreenHeader(title, onBack, actions = {
            if (week != null && detail == null && (week.rankings.plays > 0 || week.listenedMs != null)) {
                TextButton(enabled = !sharing, onClick = {
                    sharing = true
                    scope.launch {
                        try { shareListeningWeek(context, week) }
                        catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { shareFailed = true }
                        finally { sharing = false }
                    }
                }) { Text("Share") }
            }
        })
        if (week == null) return@Column
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp + LocalBottomContentPadding.current),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Column {
                    if (detail == null && isCurrent) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("This week", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        TextButton(onClick = { help = true }) { Text("Help", color = SpokifyMuted) }
                    }
                    Text(week.start.weekLabel(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
            when (detail) {
                "top-songs" -> {
                    item { StatsHeading("You listened to ${songs.size} different songs") }
                    itemsIndexed(songs.take(10), key = { _, row -> row.track.uid }) { index, row ->
                        Column {
                            Rank(index, row.plays)
                            SongRow(row.track, favorites.any { it.uid == row.track.uid }, { onPlay(row.track) }, { onFavorite(row.track) },
                                onDownload = { onDownload(row.track) })
                        }
                    }
                }
                "top-artists" -> {
                    item { StatsHeading("You listened to ${artists.size} different artists") }
                    itemsIndexed(artists.take(10), key = { _, row -> row.first }) { index, (artist, plays) ->
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(SpokifyElevated).padding(14.dp)) {
                            Text(artist, color = Color.White, fontWeight = FontWeight.Bold)
                            Rank(index, plays)
                        }
                    }
                }
                else -> {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                StatTile("Minutes listened", week.listenedMs?.let { (it / 60_000).toString() } ?: "—", large = true)
                                val artist = artists.firstOrNull()?.first
                                StatTile("Top artist", artist ?: "Not yet", songs.firstOrNull { it.track.artist == artist }?.track?.artworkUrl,
                                    round = true, onClick = if (artist != null) { { onOpenDetail("top-artists") } } else null)
                            }
                            val track = songs.firstOrNull()?.track
                            StatTile("Top song", track?.title ?: "Not yet", track?.artworkUrl,
                                modifier = Modifier.weight(1f), onClick = if (track != null) { { onOpenDetail("top-songs") } } else null)
                        }
                    }
                    if (shareFailed) item { Text("Couldn't share the card. Try again.", color = MaterialTheme.colorScheme.error) }
                    val topAlbum = week.topAlbum
                    if (topAlbum != null) item {
                        StatTile("Album you heard most", topAlbum.title)
                        Text(topAlbum.artist + " · " + (topAlbum.listenedMs / 60_000) + " min", color = SpokifyMuted,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                    }
                    if (artists.size > 1) item {
                        val (first, second) = artists.take(2).map { it.first }
                        StatTile("Your top artist pairing", first + " + " + second)
                    }
                    if (songs.isEmpty()) item { Text("Keep listening to see your top songs and artists.", color = SpokifyMuted) }
                    if (isCurrent && past.isNotEmpty()) {
                        item { StatsHeading("Past weeks") }
                        items(past, key = { it.start.toEpochDay() }) { previous ->
                            val song = previous.rankings.songs.firstOrNull()
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(SpokifyElevated)
                                .motionClickable { onOpenWeek(previous.start) }.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Artwork(song?.track?.artworkUrl, null, Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)))
                                Column {
                                    Text(previous.start.weekLabel(), color = Color.White, fontWeight = FontWeight.Bold)
                                    Text(song?.let { "${it.track.title} · ${it.plays} ${if (it.plays == 1) "play" else "plays"}" } ?: "Listening time",
                                        color = SpokifyMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (help) AlertDialog(onDismissRequest = { help = false }, title = { Text("About listening stats") },
        text = { Text("Weeks run Monday to Sunday. Minutes come from playback on this device. Older weeks may show rankings without a minutes total.") },
        confirmButton = { TextButton(onClick = { help = false }) { Text("Got it") } })
}

@Composable
private fun StatTile(label: String, value: String, artwork: String? = null, modifier: Modifier = Modifier,
    large: Boolean = false, round: Boolean = false, onClick: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(SpokifyElevated)
        .then(if (onClick == null) Modifier else Modifier.motionClickable(onClick = onClick)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = SpokifyMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
            if (onClick != null) Text("›", color = SpokifyMuted, fontSize = 22.sp)
        }
        Text(value, color = Color.White, fontSize = if (large) 42.sp else 21.sp, fontWeight = FontWeight.ExtraBold,
            maxLines = if (large) 1 else 3, overflow = TextOverflow.Ellipsis)
        if (artwork != null) Artwork(artwork, null, Modifier.fillMaxWidth().padding(top = 8.dp).aspectRatio(1f)
            .clip(if (round) CircleShape else RoundedCornerShape(4.dp)), sizePx = 480)
    }
}

@Composable
private fun StatsHeading(title: String) = Text(title, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)

@Composable
private fun Rank(index: Int, plays: Int) {
    Text("${index + 1} · $plays ${if (plays == 1) "play" else "plays"}", color = SpokifyMuted, fontSize = 13.sp)
}