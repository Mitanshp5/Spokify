package com.mitansh.sidea.data.youtube

import com.mitansh.sidea.core.Track
import com.mitansh.sidea.playback.sabr.SabrStreamSpec
import com.mitansh.sidea.core.StreamUrlExpiry
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class ReelPlaybackLiveTest {
    @Test fun `catalog resolves End of Beginning to a full-length audio-only stream`() = runBlocking {
        assumeTrue(System.getenv("SIDEA_REEL_LIVE") == "1")
        YouTubeCatalog.initialize()
        val videoId = System.getenv("SIDEA_REEL_VIDEO_ID") ?: "4D7u5KF7SP8"
        val audio = YouTubeCatalog().resolveAudio(
            Track(videoId, "End of Beginning", "Djo", durationMs = 159_261L)
        )
        assertTrue("Untrusted media origin", audio.uri.startsWith("https://") || SabrStreamSpec.parse(audio.uri) != null)
        if (audio.sabr) {
            // SABR lane: the descriptor must carry the full recording.
            val spec = SabrStreamSpec.parse(audio.uri) ?: error("Invalid SABR descriptor")
            assertTrue("Expected the full 159-second source, not a short clip", spec.contentLength > 2_000_000L)
            assertEquals(159_261L, spec.durationMs)
            println("REEL_PRODUCTION_ROUTE lane=SABR mime=${audio.mimeType} bitrate=${audio.bitrateBps} " +
                "itag=${spec.format.itag} length=${spec.contentLength}")
        } else {
            // Direct lane: the server must serve past the SABR attestation wall (~60s), i.e. the full source.
            assertTrue("Direct URL should carry an expiry", StreamUrlExpiry.expiryEpochMs(audio.uri) != null)
            val range = httpSize(audio.uri)
            println("REEL_PRODUCTION_ROUTE lane=DIRECT mime=${audio.mimeType} bitrate=${audio.bitrateBps} " +
                "length=$range")
            assertTrue("Expected the full 159-second source, not a short clip", range > 2_000_000L)
        }
    }

    /** Reads the total size of [uri] with one ranged request, without downloading it. */
    private fun httpSize(uri: String): Long {
        val response = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build().newCall(
            Request.Builder().url(uri).header("Range", "bytes=0-0").header("Accept-Encoding", "identity").build()
        ).execute()
        return response.use {
            if (!it.isSuccessful) error("Media HTTP ${it.code}")
            val contentRange = it.header("Content-Range")
                ?: error("No Content-Range; media did not answer a ranged request")
            contentRange.substringAfter('/').toLongOrNull() ?: error("Unreadable Content-Range: $contentRange")
        }
    }
}
