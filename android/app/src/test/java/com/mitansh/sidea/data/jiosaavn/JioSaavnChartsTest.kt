// SPDX-License-Identifier: GPL-3.0-or-later
package com.mitansh.sidea.data.jiosaavn

import com.grack.nanojson.JsonParser
import com.mitansh.sidea.core.SOURCE_JIOSAAVN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixture-based: a chart's raw playlist entries must become playable, unescaped tracks. */
class JioSaavnChartsTest {
    private val entries = JsonParser.array().from(
        """
        [
          {"id":"jlBMldVu","title":"Saiyaan &amp; More","subtitle":"Someone Else - The Album",
           "image":"https://c.saavncdn.com/939/cover_150x150.jpg",
           "more_info":{"duration":"236","artistMap":{"primary_artists":[{"name":"Artist One"},{"name":"Artist Two"}]}}},
          {"id":"","title":"Dropped","more_info":{"duration":"100","artistMap":{}}},
          {"id":"abcDefGh","title":"No Artists","subtitle":"Solo Artist - Some Album",
           "image":"https://c.saavncdn.com/x_150x150.jpg","more_info":{"duration":"97","artistMap":{"primary_artists":[]}}}
        ]
        """.trimIndent(),
    )

    @Test fun `maps a chart entry to a playable track`() {
        val tracks = JioSaavnCharts.mapTracks(entries)
        assertEquals(2, tracks.size)
        val first = tracks.first()
        assertEquals("jlBMldVu", first.id)
        assertEquals("Saiyaan & More", first.title)
        assertEquals("Artist One, Artist Two", first.artist)
        assertEquals(236_000L, first.durationMs)
        assertEquals("https://c.saavncdn.com/939/cover_500x500.jpg", first.artworkUrl)
        assertEquals(SOURCE_JIOSAAVN, first.source)
    }

    @Test fun `falls back to the subtitle artist when the map is empty`() {
        val track = JioSaavnCharts.mapTracks(entries).last()
        assertEquals("abcDefGh", track.id)
        assertEquals("Solo Artist", track.artist)
        assertEquals(97_000L, track.durationMs)
    }
}
