package com.mitansh.sidea.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mitansh.sidea.core.Track
import com.mitansh.sidea.data.library.DeviceAudio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun DeviceAudioScreen(
    store: DeviceAudio, favorites: List<Track>, onBack: () -> Unit,
    onPlay: (List<Track>, Track) -> Unit, onFavorite: (Track) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var songs by remember { mutableStateOf(emptyList<Track>()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(store) { songs = store.songs() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        if (files.isNotEmpty()) scope.launch {
            loading = true
            message = null
            try {
                var errors = 0
                files.distinct().forEach {
                    try { store.add(it) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { errors++ }
                }
                songs = store.songs()
                if (errors > 0) message = "Could not add $errors audio file(s)."
            } finally {
                loading = false
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Local audio", onBack, actions = {
            TextButton(onClick = { picker.launch(arrayOf("audio/*")) }, enabled = !loading) { Text("Add files") }
        })
        message?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        SongList(songs, favorites, { onPlay(songs, it) }, onFavorite, emptyMessage = "Add audio files from this device.")
    }
}
