package com.mitansh.sidea.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mitansh.sidea.R
import com.mitansh.sidea.core.Track


@Composable
fun SearchScreen(
    query: String, onQueryChange: (String) -> Unit, loading: Boolean, error: String?,
    results: List<Track>, favorites: List<Track>, onSearch: (String) -> Unit,
    onPlay: (Track) -> Unit, onFavorite: (Track) -> Unit, onDownload: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit, onHide: (Track) -> Unit = {}, modifier: Modifier = Modifier,
    recent: List<RecentSearch> = emptyList(), onRemoveRecent: (String) -> Unit = {}, onClearHistory: () -> Unit = {},
    onOpenProfile: () -> Unit = {}, onOpenOnRepeat: () -> Unit = {}, browseTracks: List<Track> = emptyList(),
    onOpenCharts: () -> Unit = {},
    playerVisible: Boolean = false,
    suggestions: List<String> = emptyList(), focusRequested: Boolean = false, onFocusRequestHandled: () -> Unit = {},
    collections: List<com.mitansh.sidea.data.youtube.CatalogCard> = emptyList(),
    onOpenCollection: (com.mitansh.sidea.data.youtube.CatalogCard) -> Unit = {},
) {
    val favoriteUids = remember(favorites) { favorites.mapTo(hashSetOf()) { it.uid } }
    var focused by rememberSaveable { mutableStateOf(query.isNotBlank()) }
    val requester = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var editValue by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    val fieldValue = if (editValue.text == query) editValue else TextFieldValue(query, TextRange(query.length))
    fun submit(value: String) {
        onSearch(value)
        focus.clearFocus()
        keyboard?.hide()
    }
    fun refine(value: String) {
        editValue = TextFieldValue(value, TextRange(value.length))
        onQueryChange(value)
        requester.requestFocus()
        keyboard?.show()
    }
    BackHandler(enabled = searchBackEnabled(focused, playerVisible)) { focused = false; focus.clearFocus(); onQueryChange("") }
    LaunchedEffect(focused) { if (focused) requester.requestFocus() }
    LaunchedEffect(focusRequested) {
        if (focusRequested) {
            if (!focused) focused = true else {
                requester.requestFocus()
                keyboard?.show()
            }
            onFocusRequestHandled()
        }
    }
    Column(modifier.fillMaxSize().background(SpokifyInk)) {
        if (!focused) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ProfileButton(onOpenProfile)
                Text("Search", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 14.dp))
            }
            Surface(color = Color.White, shape = RoundedCornerShape(5.dp), modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp)
                .motionClickable { focused = true }) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_search), null, tint = Color.Black)
                    Text("What do you want to listen to?", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(start = 12.dp))
                }
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 24.dp + LocalBottomContentPadding.current), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item { Text("Browse all", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
                val categories = listOf("Music" to Color(0xFFE31689), "Made for you" to Color(0xFF36519D), "Charts" to Color(0xFF804500), "Chill" to Color(0xFF167568), "Focus" to Color(0xFF8053A3), "Indie" to Color(0xFFB44727), "Feel good" to Color(0xFFB2750C))
                items(categories.chunked(2)) { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        pair.forEach { (label, color) ->
                            Box(Modifier.weight(1f).height(88.dp).clip(RoundedCornerShape(7.dp)).background(color)
                                .motionClickable {
                                    when (label) {
                                        "Made for you" -> onOpenOnRepeat()
                                        "Charts" -> onOpenCharts()
                                        else -> { focused = true; onSearch(if (label == "Music") "new music" else "$label music") }
                                    }
                                }) {
                                Text(label, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(12.dp).fillMaxWidth(.72f))
                                val cover = browseTracks.getOrNull(categories.indexOfFirst { it.first == label })?.artworkUrl
                                if (cover != null) Artwork(cover, null, Modifier.align(Alignment.BottomEnd).offset(x = 14.dp, y = 14.dp).size(74.dp).rotate(23f).clip(RoundedCornerShape(5.dp)))
                                else Icon(painterResource(if (label == "Made for you") R.drawable.ic_repeat else R.drawable.ic_music), null,
                                    Modifier.align(Alignment.BottomEnd).offset(x = 6.dp, y = 10.dp).size(66.dp).rotate(23f), tint = Color.White.copy(alpha = .55f))
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().background(Color(0xFF202020)).padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                MotionIconButton(onClick = { focused = false; focus.clearFocus(); onQueryChange("") }) {
                    Icon(painterResource(R.drawable.ic_back), "Back to browse", tint = Color.White)
                }
                TextField(value = fieldValue, onValueChange = { input ->
                    editValue = input
                    if (input.text != query) onQueryChange(input.text)
                },
                    modifier = Modifier.weight(1f).focusRequester(requester),
                    placeholder = { Text("What do you want to listen to?", fontSize = 14.sp) }, singleLine = true,
                    trailingIcon = { if (query.isNotEmpty()) MotionIconButton(onClick = { onQueryChange("") }) { Icon(painterResource(R.drawable.ic_close), "Clear search") } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit(query) }),
                    shape = CircleShape,
                    colors = TextFieldDefaults.colors(focusedContainerColor = SpokifyElevated, unfocusedContainerColor = SpokifyElevated,
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedLeadingIconColor = Color.White,
                        unfocusedLeadingIconColor = Color.White, focusedTrailingIconColor = Color.White, unfocusedTrailingIconColor = Color.White,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, cursorColor = Color.White))
            }
            if (query.isBlank()) {
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp + LocalBottomContentPadding.current)) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Recents", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            if (recent.isNotEmpty()) TextButton(onClick = onClearHistory) { Text("Clear all", color = SpokifyMuted) }
                        }
                    }
                    if (recent.isEmpty()) item { Text("The music you search for will appear here.", color = SpokifyMuted, modifier = Modifier.padding(16.dp)) }
                    items(recent, key = { it.key }, contentType = { if (it.track == null) "query" else "recent-song" }) { entry ->
                        Row(Modifier.fillMaxWidth().motionClickable {
                            entry.track?.let(onPlay) ?: entry.query?.let(onSearch)
                            focus.clearFocus()
                        }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (entry.track != null) Artwork(entry.track.artworkUrl, null, Modifier.size(52.dp).clip(RoundedCornerShape(4.dp)))
                            else Box(Modifier.size(52.dp).clip(CircleShape).background(SpokifyElevated), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_search), null, tint = Color.White) }
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(entry.track?.title ?: entry.query.orEmpty(), color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(entry.track?.let { "Song · ${it.artist}" } ?: "Search", color = SpokifyMuted, fontSize = 13.sp)
                            }
                            entry.track?.let { SongSaveButton(it, it.uid in favoriteUids, { onFavorite(it) }) }
                            MotionIconButton(onClick = { onRemoveRecent(entry.key) }) { Icon(painterResource(R.drawable.ic_close), "Remove ${entry.track?.title ?: entry.query} from recent searches", tint = SpokifyMuted) }
                        }
                    }
                }
            } else if (loading) {
                SearchSuggestions(suggestions, ::submit, ::refine)
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = SpokifyGreen, modifier = Modifier.size(28.dp)) }
            } else if (error != null) {
                SearchSuggestions(suggestions, ::submit, ::refine)
                Column(Modifier.padding(24.dp)) {
                    Text("Couldn't load results", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("Check your connection and try again.", color = SpokifyMuted, modifier = Modifier.padding(top = 8.dp))
                    TextButton(onClick = { onSearch(query) }) { Text("Try again", color = SpokifyGreen) }
                }
            } else {
                if (results.isEmpty() && collections.isEmpty()) {
                    SearchSuggestions(suggestions, ::submit, ::refine)
                    Text("No results found. Try another search.", color = SpokifyMuted, modifier = Modifier.padding(24.dp))
                }
                SongList(results, favorites, onPlay, onFavorite, onDownload = onDownload, onAddToPlaylist = onAddToPlaylist, onHide = onHide,
                    modifier = Modifier.weight(1f), header = {
                        if (suggestions.isNotEmpty()) SearchSuggestions(suggestions, ::submit, ::refine)
                        if (collections.isNotEmpty()) LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(collections, key = { it.url }) { card ->
                                Box(Modifier.width(226.dp).clip(RoundedCornerShape(8.dp)).background(SpokifyElevated)) {
                                    CatalogRow(card) { focus.clearFocus(); onOpenCollection(card) }
                                }
                            }
                        }
                        if (results.isNotEmpty()) Text("Songs", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
                    })
            }
        }
    }
}

@Composable
private fun SearchSuggestions(suggestions: List<String>, onSelect: (String) -> Unit, onRefine: (String) -> Unit) {
    suggestions.forEach { suggestion ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).semantics { contentDescription = "Search for $suggestion" }
                .motionClickable { onSelect(suggestion) }.heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_search), null, tint = SpokifyMuted, modifier = Modifier.size(19.dp))
                Text(suggestion, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 16.dp))
            }
            MotionIconButton(onClick = { onRefine(suggestion) }, modifier = Modifier.padding(end = 4.dp)) {
                Icon(painterResource(R.drawable.ic_back), "Add suggestion $suggestion", tint = SpokifyMuted,
                    modifier = Modifier.size(18.dp).rotate(45f))
            }
        }
    }
}
