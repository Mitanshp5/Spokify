package com.mitansh.sidea.data.youtube

import android.content.Context
import com.mitansh.sidea.core.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem

enum class CatalogKind(val label: String, val filter: String) {
    ARTIST("Artist", "music_artists"),
    RELEASE("Album / single", "music_albums"),
    PODCAST("Podcast", ""),
    AUDIOBOOK("Audiobook", "");

    val spoken: Boolean get() = this == PODCAST || this == AUDIOBOOK
}

data class CatalogCard(val kind: CatalogKind, val url: String, val title: String, val artwork: String?, val artist: String = "")

internal suspend fun YouTubeCatalog.collections(query: String, kind: CatalogKind): List<CatalogCard> =
    withContext(Dispatchers.IO) {
        searchExtractor(query, kind.filter).apply { fetchPage() }.initialPage.items.mapNotNull { item ->
            when (item) {
                is ChannelInfoItem -> CatalogCard(CatalogKind.ARTIST, item.url, item.name, item.thumbnailUrl)
                is PlaylistInfoItem -> CatalogCard(CatalogKind.RELEASE, item.url, item.name, item.thumbnailUrl, item.uploaderName.orEmpty())
                else -> null
            }
        }.distinctBy { it.url }.take(20)
    }

internal suspend fun YouTubeCatalog.releaseTracks(release: CatalogCard): List<Track> {
    val listId = android.net.Uri.parse(release.url).getQueryParameter("list")
        ?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{10,100}")) } ?: return emptyList()
    return YouTubeCharts.playlist(listId).map { track ->
        track.copy(artist = track.artist.ifBlank { release.artist }, album = release.title)
    }
}

internal fun namesMatch(a: String, b: String) = a.isNotBlank() && b.isNotBlank() &&
    SongRadioMixer.normalizeArtist(a) == SongRadioMixer.normalizeArtist(b)

internal suspend fun <T> catalogOr(default: T, block: suspend () -> T): T = try {
    block()
} catch (cancel: CancellationException) {
    throw cancel
} catch (_: Exception) {
    default
}

internal class CatalogLibrary(context: Context) {
    private val prefs = context.getSharedPreferences("catalog-library", Context.MODE_PRIVATE)
    private val items = MutableStateFlow(read())
    val saved = items.asStateFlow()
    private val releases = MutableStateFlow(items.value.filter { it.kind == CatalogKind.RELEASE }
        .associate { it.url to readRelease(it.url) }.filterValues { it.isNotEmpty() })
    val savedReleaseTracks = releases.asStateFlow()

    fun cacheRelease(card: CatalogCard, tracks: List<Track>) {
        if (card.kind != CatalogKind.RELEASE || tracks.isEmpty() || releases.value[card.url] == tracks) return
        val json = JSONArray()
        tracks.forEach { track ->
            json.put(JSONObject().put("id", track.id).put("title", track.title).put("artist", track.artist)
                .put("duration", track.durationMs).put("artwork", track.artworkUrl).put("album", track.album))
        }
        prefs.edit().putString("release:"+card.url, json.toString()).apply()
        releases.value = releases.value + (card.url to tracks)
    }

    private fun readRelease(url: String): List<Track> = runCatching {
        val json = JSONArray(prefs.getString("release:"+url, "[]"))
        (0 until json.length()).mapNotNull { index ->
            val track = json.optJSONObject(index) ?: return@mapNotNull null
            Track(track.getString("id"), track.getString("title"), track.optString("artist"), track.optLong("duration"),
                track.optString("artwork").ifBlank { null }, album = track.optString("album").ifBlank { null })
        }
    }.getOrDefault(emptyList())

    fun toggle(card: CatalogCard) {
        val updated = if (items.value.any { it.url == card.url }) items.value.filterNot { it.url == card.url } else items.value + card
        val json = JSONArray()
        updated.forEach {
            json.put(JSONObject().put("kind", it.kind.name).put("url", it.url).put("title", it.title)
                .put("artwork", it.artwork).put("artist", it.artist))
        }
        prefs.edit().putString("collections", json.toString()).apply {
            if (card.kind == CatalogKind.RELEASE && updated.none { it.url == card.url }) remove("release:"+card.url)
        }.apply()
        items.value = updated
        if (updated.none { it.url == card.url }) releases.value = releases.value - card.url
    }

    private fun read(): List<CatalogCard> = runCatching {
        val json = JSONArray(prefs.getString("collections", "[]"))
        (0 until json.length()).mapNotNull {
            val row = json.optJSONObject(it) ?: return@mapNotNull null
            val kind = CatalogKind.entries.firstOrNull { kind -> kind.name == row.optString("kind") } ?: return@mapNotNull null
            CatalogCard(kind, row.getString("url"), row.getString("title"), row.optString("artwork").ifBlank { null }, row.optString("artist"))
        }
    }.getOrDefault(emptyList())
}
