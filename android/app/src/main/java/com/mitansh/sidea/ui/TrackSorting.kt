package com.mitansh.sidea.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import org.json.JSONObject
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mitansh.sidea.core.Track

internal enum class TrackOrder(val label: String) {
    ORIGINAL("Custom order"), RECENT("Recently added"), TITLE("Title"), ARTIST("Artist"), ALBUM("Album");

    fun sort(tracks: List<Track>, firstSeen: Map<String, Long> = emptyMap()): List<Track> = when (this) {
        ORIGINAL -> tracks
        RECENT -> tracks.sortedByDescending { firstSeen[it.uid] ?: 0L }
        TITLE -> tracks.sortedBy { it.title.lowercase() }
        ARTIST -> tracks.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
        ALBUM -> tracks.sortedWith(compareBy({ it.album.isNullOrBlank() }, { it.album.orEmpty().lowercase() }, { it.title.lowercase() }))
    }
}

@Composable
internal fun TrackSortButton(order: TrackOrder, fallback: TrackOrder, onChange: (TrackOrder) -> Unit) {
    var show by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { show = true }) { Text("Sort · " + order.label) }
        DropdownMenu(show, onDismissRequest = { show = false }) {
            val options = if (fallback == TrackOrder.ORIGINAL) TrackOrder.entries else TrackOrder.entries.drop(1)
            options.forEach { option ->
                DropdownMenuItem({ Text(option.label) }, onClick = { show = false; onChange(option) })
            }
        }
    }
}

internal fun trackMoods(genres: Set<String>): Set<String> = buildSet {
    val tokens = genres.joinToString(" ").lowercase()
    if (listOf("ambient", "acoustic", "lo-fi", "folk", "soul").any { it in tokens }) add("Mellow")
    if (listOf("dance", "house", "disco", "funk", "edm").any { it in tokens }) add("Upbeat")
    if (listOf("blues", "emo", "slowcore", "sadcore", "gothic").any { it in tokens }) add("Moody")
    if (listOf("metal", "punk", "hard rock", "drum and bass").any { it in tokens }) add("Energetic")
}

@Composable
internal fun chartTrackDates(key: String, tracks: List<Track>): Map<String, Long> {
    val context = LocalContext.current
    val dates by produceState(emptyMap<String, Long>(), key, tracks) {
        if (tracks.isEmpty()) return@produceState
        val prefs = context.getSharedPreferences("chart-track-dates", android.content.Context.MODE_PRIVATE)
        val recorded = runCatching { JSONObject(prefs.getString(key, "{}") ?: "{}") }.getOrElse { JSONObject() }
        val now = System.currentTimeMillis()
        val current = tracks.associate { it.uid to recorded.optLong(it.uid, now) }
        if (current.size != recorded.length() || current.keys.any { !recorded.has(it) }) {
            prefs.edit().putString(key, JSONObject(current).toString()).apply()
        }
        value = current
    }
    return dates
}

@Composable
internal fun albumOrderedTracks(
    order: TrackOrder, tracks: List<Track>, lookup: (suspend (List<Track>) -> Map<String, String>)?,
): Pair<List<Track>, Boolean> {
    val needed = order == TrackOrder.ALBUM && lookup != null && tracks.any { it.album.isNullOrBlank() }
    val names by produceState<Map<String, String>?>(emptyMap(), tracks, needed) {
        if (!needed || lookup == null) value = emptyMap()
        else {
            value = null
            value = com.mitansh.sidea.data.youtube.catalogOr(emptyMap()) { lookup(tracks) }
        }
    }
    val known = names.orEmpty()
    val enriched = if (!needed || known.isEmpty()) tracks else tracks.map {
        if (it.album.isNullOrBlank() && it.uid in known) it.copy(album = known[it.uid]) else it
    }
    return enriched to (needed && names == null)
}
