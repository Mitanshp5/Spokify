// SPDX-License-Identifier: GPL-3.0-or-later
package com.mitansh.sidea.data.jiosaavn

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.mitansh.sidea.core.SOURCE_JIOSAAVN
import com.mitansh.sidea.core.Track
import java.io.IOException

/** A prebuilt playlist surfaced in the app, from one chart source. */
data class ChartCard(val id: String, val title: String, val artworkUrl: String?, val source: String)

/**
 * JioSaavn's own weekly charts and editorial lists, fetched live so they are always current.
 * Cards are derived from the same public API the website's charts page uses.
 */
object JioSaavnCharts {
    /** The weekly charts, plus featured editorial lists for genres the charts page lacks. */
    suspend fun charts(): List<ChartCard> {
        val chartResponse = JioSaavnResolver.getJson(mapOf("__call" to "content.getCharts"))
        val cards = (chartResponse as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            .filter { it.getString("type") == "playlist" }
            .take(6)
            .map { card(it.getString("id") ?: "", it) }
        return cards + featuredPop()
    }

    /** The tracks of one chart, in the provider's own ranking order. */
    suspend fun playlist(listId: String): List<Track> {
        val response = JioSaavnResolver.getJson(
            mapOf("__call" to "playlist.getDetails", "listid" to listId, "n" to "50", "p" to "1"),
        )
        val entries = (response as? JsonObject)?.getArray("list")
            ?: throw IOException("JioSaavn playlist $listId returned no track list")
        return mapTracks(entries)
    }

    /** Maps a chart's raw track objects to playable tracks; provider ids are kept verbatim. */
    internal fun mapTracks(entries: List<Any?>): List<Track> = entries.mapNotNull { entry ->
        val song = entry as? JsonObject ?: return@mapNotNull null
        val info = song.getObject("more_info") ?: return@mapNotNull null
        val id = song.getString("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val title = song.getString("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val artists = info.getObject("artistMap")?.getArray("primary_artists")
            .orEmpty().mapNotNull { (it as? JsonObject)?.getString("name") }
        Track(
            id = id,
            title = JioSaavnResolver.unescape(title),
            // Fallback for entries whose artist map is empty; the subtitle is "artists - album".
            artist = artists.joinToString(", ").ifBlank {
                song.getString("subtitle")?.substringBefore(" - ").orEmpty()
            },
            durationMs = (info.getString("duration")?.toIntOrNull() ?: 0) * 1_000L,
            artworkUrl = song.getString("image")?.replace("150x150", "500x500"),
            source = SOURCE_JIOSAAVN,
            album = info.getString("album")?.takeIf { it.isNotBlank() }?.let(JioSaavnResolver::unescape),
        )
    }

    /** Featured lists are editorial and reorder over time; Pop lists are picked by name. */
    private suspend fun featuredPop(): List<ChartCard> = runCatching {
        val featured = JioSaavnResolver.getJson(
            mapOf("__call" to "content.getFeaturedPlaylists", "n" to "30", "p" to "1"),
        )
        (featured as? JsonObject)?.getArray("data").orEmpty().filterIsInstance<JsonObject>()
            .filter { "pop" in (it.getString("title") ?: "").lowercase() }
            .take(2)
            .map { card(it.getString("id") ?: "", it) }
    }.getOrDefault(emptyList())

    private fun card(id: String, item: JsonObject) = ChartCard(
        id,
        item.getString("title") ?: "",
        item.getString("image"),
        SOURCE_JIOSAAVN,
    )
}
