package com.mitansh.sidea.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mitansh.sidea.core.Track
import com.mitansh.sidea.data.library.RecentListeningDay
import java.time.format.DateTimeFormatter

@Composable
internal fun RecentsScreen(
    days: List<RecentListeningDay>, favorites: List<Track>, onBack: () -> Unit,
    onPlay: (Track) -> Unit, onFavorite: (Track) -> Unit, onDownload: (Track) -> Unit,
    onOpenOlderHistory: () -> Unit,
) {
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    val favoriteUids = remember(favorites) { favorites.mapTo(hashSetOf()) { it.uid } }
    val dateFormat = remember { DateTimeFormatter.ofPattern("EEE, d MMM yyyy") }
    Column(Modifier.fillMaxSize().background(SpokifyInk)) {
        ScreenHeader("Recents", onBack)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = LocalBottomContentPadding.current + 16.dp)) {
            if (days.isEmpty()) item {
                Text("Songs appear here after you listen to them.", color = SpokifyMuted, modifier = Modifier.padding(16.dp))
            }
            days.forEach { day ->
                val dayKey = day.date.toEpochDay()
                val date = day.date.format(dateFormat)
                item(key = "day:$dayKey") {
                    Text(date, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                day.sources.forEachIndexed { index, source ->
                    val key = "day:$dayKey:$index"
                    val open = expanded[key] == true
                    val label = source.title ?: "Songs played"
                    item(key = key) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(8.dp)).background(SpokifyElevated)
                            .motionClickable { expanded[key] = !open }
                            .semantics { contentDescription = "${if (open) "Collapse" else "Expand"} $label on $date" }
                            .padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Artwork(source.tracks.first().artworkUrl, null, Modifier.size(44.dp).clip(RoundedCornerShape(4.dp)))
                            Column(Modifier.weight(1f)) {
                                Text(label, color = Color.White)
                                Text("${source.tracks.size} plays", color = SpokifyMuted, fontSize = 12.sp)
                            }
                            Text(if (open) "⌃" else "⌄", color = SpokifyMuted)
                        }
                    }
                    if (open) items(source.tracks.size, key = { "$key:$it" }) { i ->
                        val track = source.tracks[i]
                        SongRow(track, track.uid in favoriteUids, { onPlay(track) }, { onFavorite(track) },
                            onDownload = { onDownload(track) })
                    }
                }
            }
            item {
                androidx.compose.material3.TextButton(onClick = onOpenOlderHistory, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text("Recently Played collection", color = SpokifyMuted)
                }
            }
        }
    }
}