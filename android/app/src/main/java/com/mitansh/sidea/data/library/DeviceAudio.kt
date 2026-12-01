package com.mitansh.sidea.data.library

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.mitansh.sidea.core.SOURCE_DEVICE_AUDIO
import com.mitansh.sidea.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest

internal class DeviceAudio(private val context: Context) {
    private val prefs = context.getSharedPreferences("device-audio", Context.MODE_PRIVATE)

    fun uri(id: String): Uri? = read(id)?.optString("uri")?.let(Uri::parse)?.takeIf { uri ->
        uri.scheme == "content" && context.contentResolver.persistedUriPermissions.any { it.isReadPermission && it.uri == uri }
    }

    suspend fun songs(): List<Track> = withContext(Dispatchers.IO) {
        prefs.all.keys.mapNotNull { id ->
            val row = read(id) ?: return@mapNotNull null
            if (uri(id) == null) return@mapNotNull null
            Track(id, row.optString("title"), row.optString("artist"), row.optLong("duration"), source = SOURCE_DEVICE_AUDIO,
                album = row.optString("album").ifBlank { null })
        }.sortedBy { it.title.lowercase() }
    }

    suspend fun add(uri: Uri): Track = withContext(Dispatchers.IO) {
        require(uri.scheme == "content") { "Select an audio file." }
        val resolver = context.contentResolver
        val mime = resolver.getType(uri)
        require(mime == null || mime.startsWith("audio/") || mime == "application/ogg" || mime == "application/octet-stream")
        val hadPermission = resolver.persistedUriPermissions.any { it.isReadPermission && it.uri == uri }
        if (!hadPermission) resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            val audio = MediaMetadataRetriever()
            try {
                audio.setDataSource(context, uri)
                require(audio.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes" &&
                    audio.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != "yes") { "Select a supported audio file." }
                val filename = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }.orEmpty()
                val track = Track(
                    id = MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray()).joinToString("") { "%02x".format(it) },
                    title = audio.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: filename.ifBlank { "Audio file" },
                    artist = audio.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty(),
                    durationMs = audio.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                    source = SOURCE_DEVICE_AUDIO,
                    album = audio.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                )
                prefs.edit().putString(track.id, JSONObject().put("uri", uri.toString()).put("title", track.title)
                    .put("artist", track.artist).put("duration", track.durationMs).put("album", track.album).toString()).apply()
                track
            } finally {
                audio.release()
            }
        } catch (error: Exception) {
            if (!hadPermission) resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            throw error
        }
    }

    private fun read(id: String): JSONObject? =
        prefs.getString(id, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
}
