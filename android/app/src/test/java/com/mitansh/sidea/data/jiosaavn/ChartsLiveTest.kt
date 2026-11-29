// SPDX-License-Identifier: GPL-3.0-or-later
package com.mitansh.sidea.data.jiosaavn

import com.mitansh.sidea.core.SOURCE_JIOSAAVN
import com.mitansh.sidea.core.SOURCE_YOUTUBE
import com.mitansh.sidea.data.youtube.YouTubeCatalog
import com.mitansh.sidea.data.youtube.YouTubeCharts
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Live check: the prebuilt charts really resolve. JioSaavn chart tracks must resolve to playable
 * audio through the ordinary catalog chain; the YouTube chart must yield real video ids.
 */
class ChartsLiveTest {
    @Test fun `jiosaavn chart playlists resolve to tracks and playable audio`() = runBlocking {
        assumeTrue("Set SIDEA_CHARTS_LIVE=1", System.getenv("SIDEA_CHARTS_LIVE") == "1")
        val cards = JioSaavnCharts.charts()
        assertTrue("Expected chart cards", cards.size >= 4)
        println("CHARTS cards: " + cards.joinToString { "${it.source}:${it.id} ${it.title}" })
        val playlist = JioSaavnCharts.playlist("1134548194")
        assertTrue("Expected ~50 tracks", playlist.size >= 40)
        assertTrue("Tracks need titles", playlist.all { it.title.isNotBlank() })
        assertTrue("Tracks need an artist", playlist.all { it.artist.isNotBlank() })
        assertEquals(SOURCE_JIOSAAVN, playlist.first().source)
        val audio = YouTubeCatalog().resolveAudio(playlist.first())
        println("CHARTS resolve lane=${audio.mimeType} bitrate=${audio.bitrateBps} uri=${audio.uri.substringBefore('?')}")
        assertTrue("Expected a playable https origin", audio.uri.startsWith("https://"))
    }

    @Test fun `youtube top 100 chart resolves to youtube tracks`() = runBlocking {
        assumeTrue("Set SIDEA_CHARTS_LIVE=1", System.getenv("SIDEA_CHARTS_LIVE") == "1")
        YouTubeCatalog.initialize()
        assertTrue("Expected chart cards", YouTubeCharts.cards.isNotEmpty())
        assertTrue("All YouTube charts", YouTubeCharts.cards.all { it.source == SOURCE_YOUTUBE })
        val tracks = YouTubeCharts.playlist(YouTubeCharts.GLOBAL_TOP_100)
        println("CHARTS youtube playlist=${tracks.size} first=${tracks.firstOrNull()?.title}")
        assertTrue("Expected 50+ tracks", tracks.size >= 50)
        assertTrue("Expected 11-char video ids", tracks.all { it.id.length == 11 })
    }

    @Test fun `youtube chart cards resolve to playlist artwork`() = runBlocking {
        assumeTrue("Set SIDEA_CHARTS_LIVE=1", System.getenv("SIDEA_CHARTS_LIVE") == "1")
        YouTubeCatalog.initialize()
        val cards = YouTubeCharts.cardsWithArtwork()
        val resolved = cards.count { it.artworkUrl?.startsWith("https://") == true }
        cards.forEach { println("CHARTS artwork ${it.title} -> ${it.artworkUrl?.substringBefore('?')}") }
        assertTrue("Expected most cards to resolve playlist artwork", resolved >= cards.size / 2)
    }

    /** Regression: gated reel URLs must fall through to the extractor's attested SABR stream. */
    @Test fun `youtube chart track resolves to playable audio`() = runBlocking {
        assumeTrue("Set SIDEA_CHARTS_LIVE=1", System.getenv("SIDEA_CHARTS_LIVE") == "1")
        YouTubeCatalog.initialize()
        val tracks = YouTubeCharts.playlist(YouTubeCharts.GLOBAL_TOP_100)
        val audio = YouTubeCatalog().resolveAudio(tracks.first())
        println("CHARTS youtube resolve mime=${audio.mimeType} bitrate=${audio.bitrateBps} sabr=${audio.sabr} uri=${audio.uri.substringBefore('?')}")
        assertTrue("Expected a playable https origin or a SABR stream", audio.sabr || audio.uri.startsWith("https://"))
    }
}
