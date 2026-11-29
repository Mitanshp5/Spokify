// SPDX-License-Identifier: GPL-3.0-or-later
package com.mitansh.sidea.data.jiosaavn

import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.mitansh.sidea.core.Track
import com.mitansh.sidea.data.youtube.PlaybackAudio
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The 320kbps lane: resolves a track on JioSaavn and returns an authorized CDN URL.
 *
 * Flow: search by title and artist, require a confident match, authorize the media at
 * descending bitrates until the CDN serves what it claims, then verify the served size
 * against the track duration. No credentials are involved anywhere.
 */
internal object JioSaavnResolver {
    private const val API = "https://www.jiosaavn.com/api.php"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Mobile Safari/537.36"
    /** The CDN answers 403 to media requests without it. */
    internal const val CDN_REFERER = "https://www.jiosaavn.com/"
    private val STANDARD_PARAMS = linkedMapOf(
        "_format" to "json", "_marker" to "0", "api_version" to "4", "ctx" to "web6dot0",
    )
    private val random = SecureRandom()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS).build()

    // Highest first; the CDN filename states the tier it actually served.
    private val TIERS = listOf(320, 160, 96)
    private val MIN_BPS = mapOf(320 to 250_000, 160 to 130_000, 96 to 70_000)

    suspend fun resolve(track: Track): PlaybackAudio {
        val song = findSong(track) ?: throw NoMatchingTrackException(track)
        val mediaUrl = song.getString("encrypted_media_url")?.takeIf { it.isNotBlank() }
            ?: throw IOException("JioSaavn track carries no media URL")
        val durationMs = (song.getString("duration")?.toIntOrNull()?.takeIf { it > 0 }
            ?: track.durationMs.div(1000).toInt()) * 1000L
        for (tier in TIERS) {
            val authorized = authorize(mediaUrl, tier) ?: continue
            val bps = verify(authorized.url, durationMs)
            if (bps != null && bps < (MIN_BPS[tier] ?: 0)) continue
            return PlaybackAudio(authorized.url, "audio/mp4", bps ?: tier * 1_000, false, authorized.expiresAtEpochMs)
        }
        throw IOException("JioSaavn served no usable media tier")
    }

    class NoMatchingTrackException(track: Track) :
        IOException("No confident JioSaavn match for \"${track.title}\" by ${track.artist}")

    private class AuthorizedUrl(val url: String, val expiresAtEpochMs: Long?)

    /** The song whose title and artist both match [track]; null when the catalog disagrees. */
    internal suspend fun findSong(track: Track): JsonObject? {
        val query = buildString {
            append(track.title)
            track.artist.takeIf { it.isNotBlank() }?.let { append(' ').append(it) }
        }.trim()
        if (query.isEmpty()) return null
        val response = get(
            mapOf("__call" to "search.getResults", "q" to query, "n" to "5", "p" to "1"),
        )
        val results = response.getArray("results") ?: return null
        val wantedArtists = track.artist.split(',').map(::normalize).filter { it.isNotEmpty() }
        for (result in results.mapNotNull { it as? JsonObject }) {
            if (normalize(unescape(result.getString("title") ?: "")) != normalize(track.title)) continue
            val song = result.getObject("more_info") ?: continue
            val artists = song.getObject("artistMap")?.getArray("primary_artists")
                .orEmpty().mapNotNull { (it as? JsonObject)?.getString("name") }.map(::normalize)
            if (wantedArtists.isNotEmpty() && artists.none { artist -> wantedArtists.any { it == artist } }) continue
            return song
        }
        return null
    }

    /** Authorizes [mediaUrl] at [tier]; null when the provider refuses that tier. */
    private suspend fun authorize(mediaUrl: String, tier: Int): AuthorizedUrl? {
        val response = get(mapOf("__call" to "song.generateAuthToken", "url" to mediaUrl, "bitrate" to tier.toString()))
        if (response.getString("status") != "success") return null
        val url = response.getString("auth_url")?.takeIf { it.startsWith("https://") && ".saavncdn.com/" in it }
            ?: return null
        return AuthorizedUrl(url, url.toHttpUrlOrNull()?.queryParameter("Expires")?.toLongOrNull()?.times(1_000L))
    }

    /** Served kbps in bits per second from one ranged request, or null when unverifiable. */
    private suspend fun verify(url: String, durationMs: Long): Int? {
        if (durationMs <= 0L) return null
        val response = exchange(
            url,
            linkedMapOf(
                "User-Agent" to USER_AGENT,
                "Accept-Encoding" to "identity",
                "Range" to "bytes=0-0",
                // The CDN answers 403 without a site referer.
                "Referer" to CDN_REFERER,
            ),
        ) ?: return null
        return response.use {
            val total = it.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: return null
            ((total * 8L) / (durationMs / 1000L)).toInt().takeIf { bps -> bps in 32_000..400_000 }
        }
    }

    private suspend fun get(params: Map<String, String>): JsonObject = getJson(params) as JsonObject

    /** The parsed response; some `__call` endpoints answer with a bare JSON array. */
    internal suspend fun getJson(params: Map<String, String>): Any {
        // api.php answers with an empty HTML body unless the web client's standard params are present.
        val query = (STANDARD_PARAMS + params).entries.joinToString("&") { (key, value) ->
            "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
        }
        val spoofed = indianAddress()
        val response = exchange(
            "$API?$query",
            linkedMapOf(
                "User-Agent" to USER_AGENT,
                "Accept" to "application/json, text/plain, */*",
                "Accept-Language" to "en-IN,en;q=0.9",
                "X-Forwarded-For" to spoofed,
                "X-Real-IP" to spoofed,
                "Referer" to CDN_REFERER,
            ),
        ) ?: throw IOException("JioSaavn API is unreachable")
        return response.use {
            if (!it.isSuccessful) throw IOException("JioSaavn HTTP ${it.code}")
            JsonParser.any().from(it.body.string())
        }
    }

    private suspend fun exchange(url: String, headers: Map<String, String>): Response? =
        runCatching {
            suspendCancellableCoroutine { result ->
                val builder = Request.Builder().url(url)
                headers.forEach { (name, value) -> builder.header(name, value) }
                val call = client.newCall(builder.build())
                result.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (result.isActive) result.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (result.isActive) result.resume(response)
                    }
                })
            }
        }.getOrNull()

    /**
     * JioSaavn gates part of its catalog by region; API calls present as an Indian mobile
     * network. The blocks are Reliance Jio and Bharti Airtel ranges, as the reference does.
     */
    private fun indianAddress(): String {
        val blocks = listOf("49.32.0.0" to 12, "152.56.0.0" to 14, "157.48.0.0" to 16, "117.96.0.0" to 14)
        val (network, prefix) = blocks[random.nextInt(blocks.size)]
        var base = 0L
        network.split('.').forEach { base = (base shl 8) or it.toLong() }
        val address = base + random.nextLong(1L shl (32 - prefix))
        return listOf(24, 16, 8, 0).joinToString(".") { ((address shr it) and 0xFFL).toString() }
    }

    private fun normalize(value: String): String = value.lowercase()
        .replace(Regex("[^a-z0-9]+"), " ").trim()

    internal fun unescape(value: String): String = value
        .replace("&amp;", "&").replace("&#039;", "'").replace("&#39;", "'")
        .replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">")
}
