package com.mitansh.sidea.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mitansh.sidea.core.SOURCE_YOUTUBE
import com.mitansh.sidea.core.Track
import com.mitansh.sidea.data.library.Playlist
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun PlaylistDetailsDialog(
    playlist: Playlist,
    covers: ProfilePhotoStore,
    onDismiss: () -> Unit,
    onSave: suspend (String, String, String?) -> Unit,
) {
    var name by rememberSaveable(playlist.id) { mutableStateOf(playlist.name) }
    var description by rememberSaveable(playlist.id) { mutableStateOf(playlist.description.orEmpty()) }
    var picked by rememberSaveable(playlist.id) { mutableStateOf<Uri?>(null) }
    var clearCover by rememberSaveable(playlist.id) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { picked = uri; clearCover = false }
    }
    AlertDialog(onDismissRequest = { if (!saving) onDismiss() }, title = { Text("Name & details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val image = picked ?: covers.file(playlist.coverFile)?.takeUnless { clearCover }
                if (image != null) AsyncImage(image, "Playlist cover", Modifier.size(72.dp))
                Row {
                    TextButton(enabled = !saving, onClick = { picker.launch("image/*") }) { Text("Change cover") }
                    if (image != null) TextButton(enabled = !saving, onClick = { picked = null; clearCover = true }) { Text("Remove cover") }
                }
                OutlinedTextField(name, { name = it }, enabled = !saving, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(description, { description = it }, enabled = !saving, label = { Text("Description") }, maxLines = 4)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank() && !saving, onClick = {
            saving = true
            scope.launch {
                var imported: String? = null
                try {
                    imported = picked?.let { covers.import(it) }
                    onSave(name, description, imported ?: playlist.coverFile.takeUnless { clearCover })
                    onDismiss()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    covers.remove(imported)
                    error = "Couldn't save playlist details. Try again."
                } finally {
                    saving = false
                }
            }
        }) { Text(if (saving) "Saving..." else "Save") } },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun PlaylistChoiceDialog(
    title: String,
    choices: List<Pair<String?, String>>,
    onDismiss: () -> Unit,
    emptyLabel: String,
    onSelect: (String?) -> Unit,
) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        if (choices.isEmpty()) Text(emptyLabel)
        else LazyColumn(Modifier.heightIn(max = 300.dp)) {
            items(choices) { (id, name) ->
                TextButton(onClick = { onDismiss(); onSelect(id) }, modifier = Modifier.fillMaxWidth()) { Text(name) }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

internal fun sharePlaylist(context: Context, name: String, tracks: List<Track>) {
    val text = playlistShareText(name, tracks)
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, name).putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Share playlist").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun playlistShareText(name: String, tracks: List<Track>) = buildString {
    appendLine(name)
    tracks.forEach { track ->
        appendLine()
        appendLine(track.title + " - " + track.artist)
        if (track.source == SOURCE_YOUTUBE) appendLine("https://music.youtube.com/watch?v=" + Uri.encode(track.id))
    }
}.trim()

@Composable
internal fun PlaylistQrDialog(name: String, tracks: List<Track>, onDismiss: () -> Unit) {
    val code by produceState<android.graphics.Bitmap?>(null, name, tracks) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val text = playlistShareText(name, tracks)
            if (text.toByteArray().size > 2900) return@withContext null
            try {
                val size = 512
                val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size,
                    mapOf(com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8"))
                val pixels = IntArray(size * size) { i ->
                    if (matrix[i % size, i / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                }
                android.graphics.Bitmap.createBitmap(pixels, size, size, android.graphics.Bitmap.Config.ARGB_8888)
            } catch (_: com.google.zxing.WriterException) {
                null
            }
        }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Playlist QR code") }, text = {
        val image = code
        if (image != null) androidx.compose.foundation.Image(image.asImageBitmap(), "Scannable track list for " + name, Modifier.fillMaxWidth().aspectRatio(1f))
        else Text("Playlist codes work for track lists that fit in a single QR code. Use Share playlist for longer lists.")
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } })
}
