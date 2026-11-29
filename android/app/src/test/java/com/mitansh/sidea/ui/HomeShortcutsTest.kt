package com.mitansh.sidea.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Home tiles are playlists only; songs never appear as tiles. */
class HomeShortcutsTest {

    private fun samplePlaylist(id: String, name: String) =
        PlaylistCard(id = id, name = name, songCount = 5, artworkUrl = null)

    @Test
    fun dynamicShortcutsShowPlaylistsOnly() {
        val playlists = listOf(
            samplePlaylist("p1", "Mee"),
            samplePlaylist("p2", "Road"),
            samplePlaylist("p3", "Night"),
        )

        val shortcuts = buildHomeDynamicShortcuts(playlists)

        assertEquals(3, shortcuts.size)
        assertEquals("Mee", shortcuts[0].name)
        assertEquals("Road", shortcuts[1].name)
        assertEquals("Night", shortcuts[2].name)
    }

    @Test
    fun dynamicShortcutsShowEveryPlaylistUpToSix() {
        assertEquals(1, buildHomeDynamicShortcuts(listOf(samplePlaylist("p1", "Solo"))).size)
        assertEquals(3, buildHomeDynamicShortcuts((1..3).map { samplePlaylist("p$it", "P$it") }.toList()).size)
        assertEquals(6, buildHomeDynamicShortcuts((1..8).map { samplePlaylist("p$it", "P$it") }.toList()).size)
    }

    @Test
    fun onRepeatActiveOverridesPlaylistShortcut() {
        val shortcuts = buildHomeDynamicShortcuts(listOf(samplePlaylist("p1", "Mee")))

        assertEquals("on-repeat", resolveActiveHomeShortcutKey("On Repeat", shortcuts))
    }

    @Test
    fun likedSongsActiveOverridesPlaylistShortcut() {
        val shortcuts = buildHomeDynamicShortcuts(listOf(samplePlaylist("p1", "Mee")))

        assertEquals("liked-songs", resolveActiveHomeShortcutKey("Liked Songs", shortcuts))
    }

    @Test
    fun playingShortcutPlaylistMarksItActive() {
        val shortcuts = buildHomeDynamicShortcuts(
            listOf(samplePlaylist("p1", "Mee"), samplePlaylist("p2", "Road")),
        )

        assertEquals("playlist:p2", resolveActiveHomeShortcutKey("Road", shortcuts))
    }

    @Test
    fun noShortcutActiveWhenUnpinnedPlaylistPlays() {
        val shortcuts = buildHomeDynamicShortcuts(listOf(samplePlaylist("p1", "Mee")))

        assertNull(resolveActiveHomeShortcutKey("Some Other Playlist", shortcuts))
    }
}
