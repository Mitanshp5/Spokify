package com.mitansh.sidea.data.similar

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Resolves artist names to MusicBrainz ids and caches the answer.
 *
 * MusicBrainz rate-limits bursts, so a lookup that is repeated for every radio request would
 * either be slow or fail. The cache is keyed by the normalized artist name, and entries never
 * expire during a session, so a seed is only looked up once.
 */
open class MusicBrainzRepository(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
) {

    private val artistCache = ConcurrentHashMap<String, String>()

    /**
     * The MusicBrainz id for an artist name, or null when the name is not known.
     *
     * The first exact-looking match is used; MusicBrainz orders its results by search score, so
     * the disambiguation field of the caller should still be checked when it matters.
     */
    open fun artistId(artistName: String): String? {
        val key = normalize(artistName)
        if (key.isEmpty()) return null
        artistCache[key]?.let { return it }
        val found = searchArtist(artistName) ?: return null
        artistCache[key] = found
        return found
    }

    /** The recording id for an artist and title, or null when there is no confident match. */
    open fun recordingId(artistName: String, title: String): String? {
        val artist = normalize(artistName)
        val song = normalize(title)
        if (artist.isEmpty() || song.isEmpty()) return null
        val cacheKey = "$artist|$song"
        recordingCache[cacheKey]?.let { return it }
        val found = searchRecording(artistName, title) ?: return null
        recordingCache[cacheKey] = found
        return found
    }

    /** The artist and title of a recording id, for a seed the app already knows. */
    fun recordingArtistTitle(recordingMbid: String): Pair<String, String>? {
        val body = get("$MUSICBRAINZ/ws/2/recording/$recordingMbid?inc=artist-credits&fmt=json") ?: return null
        val title = body.getString("title") ?: return null
        val credits = body.getArray("artist-credit") ?: return null
        val artist = credits.joinToString(", ") { (it as? JsonObject)?.getString("name").orEmpty() }
        return artist to title
    }

    internal data class RecordingDetails(
        val credits: List<Pair<String, String>>, val connections: List<Pair<String, String>>, val album: String?,
    )

    internal fun recordingDetails(track: com.mitansh.sidea.core.Track, connections: Boolean): RecordingDetails? {
        val id = recordingId(track.artist, track.title) ?: return null
        val include = "artist-credits+artist-rels+work-rels+work-level-rels+recording-rels+release-rels+releases"
        val recording = get("$MUSICBRAINZ/ws/2/recording/$id?inc=$include&fmt=json") ?: return null
        if (normalize(recording.getString("title").orEmpty()) != normalize(track.title)) return null
        val main = objects(recording, "artist-credit").mapNotNull { it.getString("name") }
        if (main.none { normalize(track.artist).contains(normalize(it)) && it.isNotBlank() }) return null
        val relations = objects(recording, "relations")
        val works = relations.mapNotNull { it.getObject("work") }.filter { !it.isEmpty() }
        val credits = (main.map { "Recording artist" to it } + (relations + works.flatMap { objects(it, "relations") })
            .mapNotNull { relation ->
                val role = relation.getString("type") ?: return@mapNotNull null
                val name = relation.getObject("artist")?.getString("name") ?: return@mapNotNull null
                role.replaceFirstChar(Char::uppercase) to name
            }).distinct()
        val directLinks = relations.mapNotNull { relation ->
            val role = relation.getString("type") ?: return@mapNotNull null
            val target = relation.getObject("recording")?.getString("title")
                ?: relation.getObject("release")?.getString("title") ?: return@mapNotNull null
            role.replaceFirstChar(Char::uppercase) to target
        }
        val covers = if (connections) works.take(2).flatMap { work ->
            val workId = work.getString("id") ?: return@flatMap emptyList()
            val details = get("$MUSICBRAINZ/ws/2/work/$workId?inc=recording-rels&fmt=json") ?: return@flatMap emptyList()
            objects(details, "relations").mapNotNull { rel ->
                val target = rel.getObject("recording") ?: return@mapNotNull null
                if (target.getString("id") == id || !rel.getArray("attributes").orEmpty().contains("cover")) null
                else target.getString("title")?.let { "Cover recording" to it }
            }
        }.take(12) else emptyList()
        return RecordingDetails(credits, (directLinks + covers).distinct(),
            objects(recording, "releases").minByOrNull { it.getString("date") ?: "9999" }?.getString("title"))
    }

    internal fun albumsFor(tracks: List<com.mitansh.sidea.core.Track>): Map<String, String> =
        tracks.asSequence().filter { it.album.isNullOrBlank() && it.title.isNotBlank() && it.artist.isNotBlank() }
            .distinctBy { it.uid }.chunked(8).flatMap { batch ->
                val query = batch.joinToString(" OR ") { track ->
                    "(recording:" + quotedSearch(track.title) + " AND artist:" + quotedSearch(track.artist) + ")"
                }
                val body = get("$MUSICBRAINZ/ws/2/recording?query=" + encode(query) + "&limit=100&fmt=json")
                    ?: return@flatMap emptySequence()
                val rows = objects(body, "recordings")
                batch.asSequence().mapNotNull { track ->
                    val candidates = rows.filter { row ->
                        normalize(row.getString("title").orEmpty()) == normalize(track.title) &&
                            objects(row, "artist-credit").any { normalize(it.getString("name").orEmpty()) == normalize(track.artist) }
                    }
                    val row = candidates.minByOrNull {
                        kotlin.math.abs((it.getLong("length") ?: track.durationMs) - track.durationMs)
                    }
                    val album = row?.let { recording ->
                        objects(recording, "releases").filter { it.getString("status") == "Official" }
                            .minByOrNull { it.getString("date") ?: "9999" }?.getString("title")
                    }
                    album?.takeIf { it.isNotBlank() }?.let { track.uid to it }
                }
            }.toMap()

    private fun quotedSearch(value: String): String =
        "\"" + value.take(140).replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    internal fun artistGenres(artistName: String): Set<String> {
        val id = artistId(artistName) ?: return emptySet()
        val details = get("$MUSICBRAINZ/ws/2/artist/$id?inc=genres&fmt=json") ?: return emptySet()
        return objects(details, "genres").mapNotNull { it.getString("name") }.toSet()
    }

    internal fun recentReleases(artistName: String): List<Pair<String, java.time.LocalDate>> {
        val id = artistId(artistName) ?: return emptyList()
        val body = get("$MUSICBRAINZ/ws/2/release-group?artist=$id&type=album%7Csingle%7Cep&limit=100&fmt=json") ?: return emptyList()
        val cutoff = java.time.LocalDate.now().minusDays(90)
        return objects(body, "release-groups").mapNotNull { row ->
            val title = row.getString("title") ?: return@mapNotNull null
            val date = runCatching { java.time.LocalDate.parse(row.getString("first-release-date")) }.getOrNull() ?: return@mapNotNull null
            (title to date).takeIf { date >= cutoff && date <= java.time.LocalDate.now() }
        }.sortedByDescending { it.second }
    }

    private fun objects(row: JsonObject, name: String): List<JsonObject> = row.getArray(name).orEmpty().filterIsInstance<JsonObject>()

    private fun searchArtist(artistName: String): String? {
        val url = "$MUSICBRAINZ/ws/2/artist/?query=${encode("artist:\"$artistName\"")}&fmt=json&limit=1"
        val body = get(url) ?: return null
        val artists = body.getArray("artists") ?: return null
        return (artists.firstOrNull() as? JsonObject)?.getString("id")
    }

    private fun searchRecording(artistName: String, title: String): String? {
        val url = "$MUSICBRAINZ/ws/2/recording/?query=${encode("recording:\"$title\" AND artist:\"$artistName\"")}&fmt=json&limit=1"
        val body = get(url) ?: return null
        val recordings = body.getArray("recordings") ?: return null
        return (recordings.firstOrNull() as? JsonObject)?.getString("id")
    }

    private fun get(url: String): JsonObject? {
        synchronized(requestWindow) {
            val wait = nextRequest - System.nanoTime()
            if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait)
            nextRequest = System.nanoTime() + TimeUnit.SECONDS.toNanos(1)
        }
        return request(url)
    }

    private fun request(url: String): JsonObject? = try {
        val request = Request.Builder().url(url)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            val source = body.source()
            source.request(MAX_RESPONSE_BYTES + 1)
            if (source.buffer.size > MAX_RESPONSE_BYTES) return null
            JsonParser.`object`().from(source.readUtf8())
        }
    } catch (_: IOException) {
        null
    } catch (_: Exception) {
        null
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun normalize(value: String): String = value
        .lowercase()
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")

    private val recordingCache = ConcurrentHashMap<String, String>()

    companion object {
        private val requestWindow = Any()
        private var nextRequest = 0L
        private const val MUSICBRAINZ = "https://musicbrainz.org"

        private const val USER_AGENT = "Spokify/0.1 (personal music player)"

        private const val MAX_RESPONSE_BYTES = 4L * 1024L * 1024L
    }
}
