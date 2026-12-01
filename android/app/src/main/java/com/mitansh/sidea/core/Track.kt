package com.mitansh.sidea.core

const val SOURCE_YOUTUBE = "youtube"
const val SOURCE_JIOSAAVN = "jiosaavn"
const val SOURCE_DEVICE_AUDIO = "device-audio"
const val SOURCE_SPOKEN_AUDIO = "spoken-audio"

fun isDownloadableSource(source: String) = source == SOURCE_YOUTUBE || source == SOURCE_JIOSAAVN
val Track.canDownload: Boolean get() = isDownloadableSource(source)

/**
 * A playable song, independent of where its bytes come from.
 *
 * [id] is the stable upstream id (for YouTube, the 11-character video id) and [uid] the durable
 * source-qualified key persisted in the local library and reused by later playlist features.
 */
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val durationMs: Long = 0L,
    val artworkUrl: String? = null,
    val source: String = SOURCE_YOUTUBE,
    val album: String? = null,
) {
    val uid: String get() = "$source:$id"
}
