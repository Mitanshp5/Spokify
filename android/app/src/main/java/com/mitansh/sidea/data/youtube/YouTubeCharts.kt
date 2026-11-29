// SPDX-License-Identifier: GPL-3.0-or-later
package com.mitansh.sidea.data.youtube

import com.mitansh.sidea.core.SOURCE_YOUTUBE
import com.mitansh.sidea.core.Track
import com.mitansh.sidea.data.jiosaavn.ChartCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList

/**
 * YouTube's own auto-updated music charts, read as ordinary playlists through the extractor.
 * Their ids are YouTube playlist ids maintained upstream; a dead id simply yields no card data.
 */
object YouTubeCharts {
    // YouTube Music's official weekly chart, kept current by YouTube itself.
    const val GLOBAL_TOP_100 = "PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i"

    // The official weekly "Top 100 Songs" playlists of the YouTube Music Global Charts channel,
    // one per market. YouTube rotates their contents; a removed playlist just shows no data.
    val cards: List<ChartCard> = listOf(
        ChartCard(GLOBAL_TOP_100, "Top 100 Songs Global", null, SOURCE_YOUTUBE),
        ChartCard("PL4fGSI1pDJn4pTWyM3t61lOyZ6_4jcNOw", "Top 100 Songs India", null, SOURCE_YOUTUBE),
        ChartCard("PL4fGSI1pDJn6O1LS0XSdF3RyO0Rq_LDeI", "Top 100 Songs United States", null, SOURCE_YOUTUBE),
        ChartCard("PL4fGSI1pDJn4-UIb6RKHdxam-oAUULIGB", "Top 100 Songs Japan", null, SOURCE_YOUTUBE),
        ChartCard("PL4fGSI1pDJn6jXS_Tv_N9B8Z0HTRVJE0m", "Top 100 Songs South Korea", null, SOURCE_YOUTUBE),
        ChartCard("PL4fGSI1pDJn7rGBE8kEC0CqTa1nMh9AKB", "Top 100 Songs Brazil", null, SOURCE_YOUTUBE),
        ChartCard("PL4fGSI1pDJn6fko1AmNa_pdGPZr5ROFvd", "Top 100 Songs Mexico", null, SOURCE_YOUTUBE),
        ChartCard("PL4fGSI1pDJn6KpOXlp0MH8qA9tngXaUJ-", "Top 100 Songs Germany", null, SOURCE_YOUTUBE),
        ChartCard("PL4fGSI1pDJn7bK3y1Hx-qpHBqfr6cesNs", "Top 100 Songs France", null, SOURCE_YOUTUBE),
    )

    /** Cards with their playlist artwork resolved; a failed fetch keeps the plain card. */
    suspend fun cardsWithArtwork(): List<ChartCard> = withContext(Dispatchers.IO) {
        cards.map { card ->
            async {
                val artwork = runCatching {
                    val extractor = ServiceList.YouTube.getPlaylistExtractor("https://www.youtube.com/playlist?list=${card.id}")
                    extractor.fetchPage()
                    extractor.getThumbnailUrl()
                }.getOrNull()?.takeIf { it.startsWith("https://") }
                card.copy(artworkUrl = artwork)
            }
        }.awaitAll()
    }

    suspend fun playlist(playlistId: String): List<Track> = withContext(Dispatchers.IO) {
        val extractor = ServiceList.YouTube.getPlaylistExtractor("https://www.youtube.com/playlist?list=$playlistId")
        extractor.fetchPage()
        SearchResultMapper.toTracks(extractor.initialPage.items)
    }
}
