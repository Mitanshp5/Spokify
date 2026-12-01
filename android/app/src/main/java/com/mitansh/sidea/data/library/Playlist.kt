package com.mitansh.sidea.data.library

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "playlists")
data class Playlist(
    @PrimaryKey val id: String,
    val name: String,
    val createdAtEpochMs: Long,
    val position: Int,
    val description: String? = null,
    val coverFile: String? = null,
    val folder: String? = null,
    @ColumnInfo(defaultValue = "0") val pinned: Boolean = false,
)

@Entity(tableName = "playlist_folders")
data class PlaylistFolder(@PrimaryKey val name: String)
