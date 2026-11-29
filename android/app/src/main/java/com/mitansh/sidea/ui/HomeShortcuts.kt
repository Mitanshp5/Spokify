package com.mitansh.sidea.ui

/**
 * The home tiles mirror Spotify's: collections only (playlists, plus the fixed
 * On Repeat and Liked Songs tiles), never a row of individual songs.
 */
internal fun buildHomeDynamicShortcuts(playlists: List<PlaylistCard>): List<PlaylistCard> =
    playlists.take(6)

internal fun resolveActiveHomeShortcutKey(
    activeGroupName: String?,
    dynamicShortcuts: List<PlaylistCard>,
): String? {
    if (activeGroupName == "On Repeat") return "on-repeat"
    if (activeGroupName == "Liked Songs") return "liked-songs"

    val activePlaylist = dynamicShortcuts.firstOrNull { it.name == activeGroupName }
    if (activePlaylist != null) return "playlist:${activePlaylist.id}"

    return null
}
