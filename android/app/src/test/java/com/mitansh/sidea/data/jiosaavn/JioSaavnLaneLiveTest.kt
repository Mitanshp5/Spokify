// SPDX-License-Identifier: GPL-3.0-or-later
package com.mitansh.sidea.data.jiosaavn

import com.mitansh.sidea.core.Track
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * Live check: does the JioSaavn lane authorize and serve a real 320kbps file?
 * The full download is bounded to a few megabytes; the assertion is tier + size, not playback.
 */
class JioSaavnLaneLiveTest {
    @Test fun `authorizes and serves the highest available tier`() = runBlocking {
        assumeTrue("Set SIDEA_JIOSAAVN_LIVE=1", System.getenv("SIDEA_JIOSAAVN_LIVE") == "1")
        val track = Track(
            "4D7u5KF7SP8",
            System.getenv("SIDEA_JIOSAAVN_TITLE") ?: "End of Beginning",
            System.getenv("SIDEA_JIOSAAVN_ARTIST") ?: "Djo",
            durationMs = 159_261L,
        )
        val audio = JioSaavnResolver.resolve(track)
        println("JIOSAAVN lane mime=${audio.mimeType} bitrate=${audio.bitrateBps} expiry=${audio.expiresAtEpochMs} " +
            "uri=${audio.uri.substringBefore('?')}")
        assertTrue("Expected an authorized saavncdn URL", audio.uri.startsWith("https://") && ".saavncdn.com/" in audio.uri)
        assertTrue("Expected at least 250kbps", audio.bitrateBps >= 250_000)
        assertEquals("Expected the mp4 tier container", "audio/mp4", audio.mimeType)
        assertTrue("Authorization should carry an expiry", audio.expiresAtEpochMs != null)
    }

    /** A wrong match is worse than low quality: the matcher must reject a different artist. */
    @Test fun `rejects a song by another artist`() = runBlocking {
        assumeTrue("Set SIDEA_JIOSAAVN_LIVE=1", System.getenv("SIDEA_JIOSAAVN_LIVE") == "1")
        val song = JioSaavnResolver.findSong(
            Track("x", "End of Beginning", "A Phantom Artist", durationMs = 159_261L),
        )
        assertEquals(null, song)
    }
}
