package com.mitansh.sidea.data.youtube

import com.mitansh.sidea.core.AudioResolutionCache
import com.mitansh.sidea.core.ResolvedAudio
import com.mitansh.sidea.core.SOURCE_YOUTUBE
import com.mitansh.sidea.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.TimeUnit

class YouTubeCatalog(
    private val resolutions: AudioResolutionCache = SharedResolutionCache.instance,
) {
    private val probeClient = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()

    suspend fun search(query: String): List<Track> = withContext(Dispatchers.IO) {
        require(query.isNotBlank())
        SearchResultMapper.toTracks(searchExtractor(query).apply { fetchPage() }.initialPage.items)
    }

    internal suspend fun suggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        ServiceList.YouTube.suggestionExtractor.suggestionList(query)
    }

    internal fun searchExtractor(query: String, filter: String = "music_songs"): org.schabi.newpipe.extractor.search.SearchExtractor {
        val factory = ServiceList.YouTube.searchQHFactory
        val songs = factory.availableContentFilter.filterGroups
            .flatMap { it.filterItems.toList() }
            .first { it.name == filter }
        return ServiceList.YouTube.getSearchExtractor(
            factory.fromQuery(query, listOf(songs), emptyList())
        )
    }

    suspend fun resolve(track: Track): String = resolveAudio(track).uri

    /**
     * Resolves playable audio for [track], reusing a still-valid resolution when there is one.
     *
     * Media3 reopens the data source on every seek and for every track it prepares ahead, so
     * resolving on every open meant paying two upstream round-trips each time. The cache keeps a
     * resolution only until it is close to its upstream expiry.
     */
    suspend fun resolveAudio(track: Track): PlaybackAudio {
        val cached = resolutions.get(cacheKey(track), System.currentTimeMillis())
        if (cached != null) return cached.toPlaybackAudio()
        val resolved = withContext(Dispatchers.IO) {
            try {
                // 320kbps lane first; falls through when JioSaavn has no confident match.
                // shortcut: quality is chosen by availability, not measured bandwidth; add a
                // stall-driven tier drop if weak-network stalls become a real complaint.
                com.mitansh.sidea.data.jiosaavn.JioSaavnResolver.resolve(track)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                resolveViaYouTube(track)
            }
        }
        resolutions.put(
            cacheKey(track),
            ResolvedAudio(resolved.uri, resolved.mimeType, resolved.bitrateBps, resolved.expiresAtEpochMs),
            System.currentTimeMillis(),
        )
        return resolved
    }

    /** YouTube lanes resolve by video id, so chart tracks from other sources are matched by name first. */
    private suspend fun resolveViaYouTube(track: Track): PlaybackAudio {
        val recording = if (track.source == SOURCE_YOUTUBE) track
        else search("${track.title} ${track.artist}").firstOrNull()
            ?: throw UnsupportedAudioException("No YouTube recording of \"${track.title}\"")
        return try {
            // Reel ANDROID serves the complete progressive stream. The extractor's SABR lane
            // stops after ~1MiB without a PO token, so it is only a fallback.
            ReelPlaybackResolver.resolve(recording, ReelPlaybackResolver.ANDROID)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            val extractorAudio = runCatching { resolveExtractorAudio(recording) }.getOrNull()
            if (extractorAudio != null && (extractorAudio.sabr || probe(extractorAudio.uri))) extractorAudio
            else ReelPlaybackResolver.resolve(recording, ReelPlaybackResolver.IOS)
        }
    }

    /** One ranged request; a URL the server refuses to open is worse than none. */
    private fun probe(uri: String): Boolean {
        // shortcut: SABR descriptors are not plain https and can't be probed this way yet
        if (!uri.startsWith("https://")) return true
        return runCatching {
            probeClient.newCall(
                Request.Builder().url(uri).header("Range", "bytes=0-1").header("Accept-Encoding", "identity").build()
            ).execute().use { it.code in 200..299 }
        }.getOrDefault(false)
    }

    fun invalidate(track: Track) {
        resolutions.invalidate(cacheKey(track))
    }

    private fun resolveExtractorAudio(track: Track): PlaybackAudio {
        val extractor = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=${track.id}")
        extractor.fetchPage()
        return AudioStreamSelector.selectForPlayback(extractor.audioStreams, track.durationMs)
    }

    private fun cacheKey(track: Track) = track.id

    /** The cache this catalog resolves through, so a test can check that it is shared. */
    internal val resolutionsForTest: AudioResolutionCache get() = resolutions

    private fun ResolvedAudio.toPlaybackAudio() = PlaybackAudio(url, mimeType, bitrateBps, false, expiresAtEpochMs)

    companion object {
        fun initialize() = NewPipe.init(SideADownloader())
    }
}

/**
 * The one resolution cache for the process.
 *
 * The playback service and the download manager each build their own catalog, and a resolution
 * that one of them already holds is useful to the other: the same song is often played and then
 * saved. A per-instance cache would make each of them resolve the same song again, which costs
 * two upstream round-trips each time.
 */
object SharedResolutionCache {
    val instance: AudioResolutionCache = AudioResolutionCache()
}
