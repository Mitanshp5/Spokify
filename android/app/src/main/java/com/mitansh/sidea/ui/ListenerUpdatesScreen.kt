package com.mitansh.sidea.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mitansh.sidea.core.Track
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun ListenerUpdatesScreen(
    playlists: List<PlaylistCard>, releases: Result<List<Track>>?, online: Boolean, onBack: () -> Unit,
    onOpenPlaylist: (PlaylistCard) -> Unit, onPlay: (List<Track>, Track) -> Unit, onRefresh: () -> Unit,
) {
    val tracks = releases?.getOrNull().orEmpty()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomContentPadding.current + 16.dp)) {
        item { ScreenHeader("Your Updates", onBack) }
        if (playlists.isNotEmpty()) {
            item { SectionTitle("Playlist activity") }
            items(playlists, key = { it.id }) { card ->
                val date = Instant.ofEpochMilli(card.createdAtEpochMs).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("d MMM yyyy"))
                SettingsRow(card.name, "Playlist created · " + date, com.mitansh.sidea.R.drawable.ic_library) { onOpenPlaylist(card) }
            }
        }
        item {
            SectionTitle("New releases")
            when {
                !online -> Text("Connect to see new releases.", Modifier.padding(horizontal = 16.dp))
                releases == null -> CircularProgressIndicator(Modifier.padding(start = 16.dp).size(24.dp))
                releases.isFailure -> TextButton(onClick = onRefresh) { Text("Couldn't load releases. Try again") }
                tracks.isEmpty() -> Text("No recent releases found for your artists.", Modifier.padding(horizontal = 16.dp))
            }
        }
        items(tracks.take(25), key = { it.uid }) { track ->
            SettingsRow(track.title, track.artist, com.mitansh.sidea.R.drawable.ic_music) { onPlay(tracks, track) }
        }
    }
}
