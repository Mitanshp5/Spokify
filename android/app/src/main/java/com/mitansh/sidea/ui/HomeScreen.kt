package com.mitansh.sidea.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mitansh.sidea.R
import com.mitansh.sidea.core.Track
import com.mitansh.sidea.data.youtube.PersonalMix


@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeScreen(
    greeting: String, recentlyPlayed: List<Track>, favorites: List<Track>, offlineCount: Int,
    onPlay: (Track) -> Unit, onFavorite: (Track) -> Unit,
    onDownload: (Track) -> Unit, onAddToPlaylist: (Track) -> Unit, onHide: (Track) -> Unit = {},
    onOpenFavorites: () -> Unit, onOpenDownloads: () -> Unit, onOpenSearch: () -> Unit,
    modifier: Modifier = Modifier, onOpenProfile: () -> Unit = {},
    onRepeatCount: Int = 0, onOpenOnRepeat: () -> Unit = {},
    playlists: List<PlaylistCard> = emptyList(), onOpenPlaylist: (PlaylistCard) -> Unit = {},

    activeGroupName: String? = null,
    isPlaying: Boolean = false,
    stationSeeds: List<Track> = emptyList(),
    onOpenPodcasts: () -> Unit = {},
    onOpenAudiobooks: () -> Unit = {},
    onOpenMix: (PersonalMix) -> Unit = {},
    onOpenStation: (Track, Boolean) -> Unit = { _, _ -> },
) {
    val favoriteUids = remember(favorites) { favorites.mapTo(hashSetOf()) { it.uid } }
    val dynamicShortcuts = remember(playlists) {
        buildHomeDynamicShortcuts(playlists)
    }
    val activeShortcutKey = remember(activeGroupName, dynamicShortcuts) {
        resolveActiveHomeShortcutKey(activeGroupName, dynamicShortcuts)
    }
    LazyColumn(modifier.fillMaxSize().background(SpokifyInk), contentPadding = PaddingValues(bottom = 16.dp + LocalBottomContentPadding.current)) {
        stickyHeader(key = "filters", contentType = "filters") {
            Row(Modifier.fillMaxWidth().background(SpokifyInk).horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ProfileButton(onOpenProfile)
                HomePill(stringResource(R.string.home_all), true) {}
                HomePill(stringResource(R.string.home_music), false, onOpenFavorites)
                HomePill(stringResource(R.string.settings_downloads), false, onOpenDownloads)
                HomePill(stringResource(R.string.home_podcasts), false, onOpenPodcasts)
                HomePill(stringResource(R.string.home_books), false, onOpenAudiobooks)
            }
        }
        item(key = "shortcuts", contentType = "shortcuts") {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Shortcut(
                        title = "On Repeat",
                        modifier = Modifier.weight(1f),
                        isPlaying = isPlaying && activeShortcutKey == "on-repeat",
                        onClick = onOpenOnRepeat,
                        customArtwork = {
                            OnRepeatArtwork(
                                Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp)),
                                compact = true,
                            )
                        },
                    )
                    Shortcut(
                        title = "Liked Songs",
                        modifier = Modifier.weight(1f),
                        icon = R.drawable.ic_favorite,
                        isPlaying = isPlaying && activeShortcutKey == "liked-songs",
                        onClick = onOpenFavorites,
                    )
                }
                dynamicShortcuts.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { card ->
                            Shortcut(
                                title = card.name,
                                modifier = Modifier.weight(1f),
                                artwork = card.artworkUrl,
                                isPlaying = isPlaying && activeShortcutKey == "playlist:${card.id}",
                                onClick = { onOpenPlaylist(card) },
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        item(key = "made-for-you-title", contentType = "heading") { SectionTitle(stringResource(R.string.home_mixes)) }
        item(key = "on-repeat", contentType = "recommendation") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(8.dp))
                .background(SpokifyElevated).motionClickable(onClick = onOpenOnRepeat).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OnRepeatArtwork(Modifier.size(104.dp), compact = true)
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text("On Repeat", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("The songs you keep coming back to.", color = SpokifyMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    Text(if (onRepeatCount > 0) "$onRepeatCount songs · Made for you" else "Made from your listening", color = SpokifyMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        item(key = "personal-mixes", contentType = "carousel") {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(PersonalMix.entries) { mix -> HomePill(mix.title, false) { onOpenMix(mix) } }
            }
        }
        if (stationSeeds.isNotEmpty()) {
            item(key = "station-title", contentType = "heading") { SectionTitle(stringResource(R.string.home_stations)) }
            item(key = "stations", contentType = "carousel") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(stationSeeds.flatMap { listOf(it to false, it to true) }, key = { (seed, artist) -> seed.uid + artist }) { (seed, artist) ->
                        Column(Modifier.width(130.dp).motionClickable { onOpenStation(seed, artist) }) {
                            Artwork(seed.artworkUrl, null, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)))
                            Text((if (artist) seed.artist else seed.title) + " radio", color = Color.White,
                                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        }
        if (playlists.isNotEmpty()) {
            item(key = "jump-back-title", contentType = "heading") { SectionTitle(stringResource(R.string.home_jump)) }
            item(key = "jump-back-carousel", contentType = "carousel") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(playlists, key = { "jump:${it.id}" }, contentType = { "playlist" }) { card ->
                        Column(Modifier.width(180.dp).motionClickable { onOpenPlaylist(card) }) {
                            Artwork(card.artworkUrl, "${card.name} artwork", Modifier.size(180.dp).clip(RoundedCornerShape(6.dp)), sizePx = 640)
                            Text("Playlist", color = SpokifyMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 9.dp))
                            Text(card.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (recentlyPlayed.isNotEmpty()) {
            item(key = "recent-title", contentType = "heading") { SectionTitle(stringResource(R.string.home_recent)) }
            items(recentlyPlayed, key = { "recent:${it.uid}" }, contentType = { "song" }) { track ->
                SongRow(track, track.uid in favoriteUids, { onPlay(track) }, { onFavorite(track) },
                    onDownload = { onDownload(track) }, onAddToPlaylist = { onAddToPlaylist(track) }, onHide = { onHide(track) })
            }
        }
        if (playlists.isEmpty() && recentlyPlayed.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 40.dp)) {
                    Text(greeting, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Text("Your next favourite is waiting.", color = SpokifyMuted, modifier = Modifier.padding(top = 8.dp))
                    androidx.compose.material3.Button(onClick = onOpenSearch, modifier = Modifier.padding(top = 20.dp)) { Text("Find your music") }
                }
            }
        }
    }
}

@Composable
fun HomePill(title: String, selected: Boolean = false, onClick: () -> Unit) {
    val foreground by animateColorAsState(if (selected) Color.Black else Color.White, motionTween(160), label = "filter text")
    val background by animateColorAsState(if (selected) SpokifyGreen else Color(0xFF282828), motionTween(160), label = "filter fill")
    Text(
        title,
        color = foreground,
        fontSize = 13.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(background)
            .motionClickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    )
}

@Composable
fun SectionTitle(title: String) {
    Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 26.dp, bottom = 16.dp))
}

@Composable
private fun Shortcut(
    title: String,
    modifier: Modifier,
    icon: Int? = null,
    artwork: String? = null,
    isPlaying: Boolean = false,
    onClick: () -> Unit,
    customArtwork: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .height(56.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFF2A2A2A))
            .motionClickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            customArtwork != null -> customArtwork()
            icon != null -> {
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp))
                        .background(Brush.linearGradient(if (icon == R.drawable.ic_favorite) listOf(Color(0xFF4824B8), Color(0xFFAFD9CF)) else listOf(Color(0xFF16634F), Color(0xFF213B31)))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(icon), null, Modifier.size(24.dp), tint = Color.White)
                }
            }
            else -> {
                Artwork(
                    artwork,
                    null,
                    Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp)),
                )
            }
        }
        Text(
            title,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
        if (isPlaying) {
            NowPlayingEqualizerBars(
                isPlaying = true,
                modifier = Modifier
                    .padding(end = 10.dp)
                    .size(width = 14.dp, height = 14.dp),
            )
        }
    }
}

