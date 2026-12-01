package com.mitansh.sidea.ui

import android.content.Context
import android.os.StatFs
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mitansh.sidea.data.offline.OfflineState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PreferencePage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(title, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())
            .padding(bottom = LocalBottomContentPadding.current + 16.dp), content = content)
    }
}

@Composable
internal fun ListeningSwitch(title: String, detail: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = Color.White, fontSize = 16.sp)
            Text(detail, color = SpokifyMuted, fontSize = 13.sp)
        }
        Switch(checked, change, Modifier.semantics { contentDescription = title })
    }
}

@Composable
internal fun StorageBreakdown(context: Context, state: OfflineState) {
    var show by remember { mutableStateOf(false) }
    TextButton(onClick = { show = true }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Storage breakdown") }
    if (show) {
        val downloads = state.items.sumOf { it.bytesDownloaded.coerceAtLeast(0) }
        val rows by produceState<List<Pair<String, Long>>?>(null, downloads) {
            value = withContext(Dispatchers.IO) {
                val disk = StatFs(context.filesDir.path)
                val available = disk.availableBytes
                val cache = context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                val privateFiles = java.io.File(context.applicationInfo.dataDir).walkTopDown()
                    .filter { it.isFile }.sumOf { it.length() }
                listOf("Downloads" to downloads, "Cache" to cache,
                    "Other Spokify data" to (privateFiles - downloads - cache).coerceAtLeast(0),
                    "Other device usage" to (disk.totalBytes - available - privateFiles).coerceAtLeast(0),
                    "Free space" to available)
            }
        }
        AlertDialog(onDismissRequest = { show = false }, title = { Text("Storage breakdown") }, text = {
            Column {
                if (rows == null) CircularProgressIndicator(Modifier.size(24.dp))
                rows.orEmpty().forEach { (name, bytes) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Text(name, Modifier.weight(1f))
                        Text(android.text.format.Formatter.formatFileSize(context, bytes))
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { show = false }) { Text("Done") } })
    }
}
