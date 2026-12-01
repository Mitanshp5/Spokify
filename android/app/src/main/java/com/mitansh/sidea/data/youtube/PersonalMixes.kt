package com.mitansh.sidea.data.youtube

import com.mitansh.sidea.core.SOURCE_YOUTUBE
import com.mitansh.sidea.core.Track
import com.mitansh.sidea.data.library.ListeningStatsRepository
import com.mitansh.sidea.data.library.WeeklyListening
import com.mitansh.sidea.data.library.sessionTrack
import com.mitansh.sidea.data.radio.ListeningPreferences
import com.mitansh.sidea.data.similar.MusicBrainzRepository
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

internal enum class PersonalMix(val title: String) {
    DAILY("Daily Mix"),
    ACOUSTIC("Acoustic Mix"),
    UPBEAT("Upbeat Mix"),
    DAYPART("Daypart Mix"),
    DISCOVER("Weekly Discovery"),
    RELEASES("New for You");

    fun window(now: LocalDateTime): Pair<LocalDateTime, LocalDateTime> {
        val today = now.toLocalDate()
        return when (this) {
            DISCOVER -> WeeklyListening.startOfWeek(today).atStartOfDay().let { it to it.plusWeeks(1) }
            RELEASES -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.FRIDAY)).atStartOfDay().let { it to it.plusWeeks(1) }
            DAYPART -> today.atTime(now.hour / 6 * 6, 0).let { it to it.plusHours(6) }
            else -> today.atStartOfDay().let { it to it.plusDays(1) }
        }
    }

    fun titleAt(now: LocalDateTime): String = if (this != DAYPART) title else when (now.hour / 6) {
        0 -> "Late Night Mix"
        1 -> "Morning Mix"
        2 -> "Afternoon Mix"
        else -> "Evening Mix"
    }
}

internal val recommendationLanguages = mapOf(
    "en" to "English", "hi" to "Hindi", "es" to "Spanish", "pa" to "Punjabi",
    "ta" to "Tamil", "te" to "Telugu", "ko" to "Korean", "ja" to "Japanese",
)

internal class PersonalMixes(
    private val catalog: YouTubeCatalog, private val radio: SongRadioRepository,
    private val musicBrainz: MusicBrainzRepository, private val stats: ListeningStatsRepository,
    private val preferences: ListeningPreferences,
) {
    private var cached = emptyMap<List<Any>, List<Track>>()

    suspend fun load(mix: PersonalMix, now: LocalDateTime, favorites: List<Track>, followed: List<CatalogCard>): List<Track> {
        val languages = preferences.recommendationLanguages.mapNotNull(recommendationLanguages::get).sorted()
        val start = mix.window(now).first
        val key = listOf(mix, start, languages, followed.map { it.url }, preferences.revision.value)
        cached[key]?.let { return it }
        val taste = stats.tasteStats(preferences::isTasteExcluded).mapNotNull { it.sessionTrack() }
        val seeds = (taste + favorites).distinctBy { it.uid }.filterNot(preferences::excludesTrack)
        val artists = followed.map { it.title } + seeds.map { it.artist }
        val artistSeeds = seeds.distinctBy { SongRadioMixer.normalizeArtist(it.artist) }.filter { it.source == SOURCE_YOUTUBE }
        val result = when (mix) {
            PersonalMix.RELEASES -> resolveReleases(artists.filter { it.isNotBlank() }.distinct().take(5))
            PersonalMix.ACOUSTIC, PersonalMix.UPBEAT -> {
                val mood = if (mix == PersonalMix.ACOUSTIC) "acoustic chill" else "upbeat dance"
                searchLanguages(languages, mood)
            }
            PersonalMix.DAILY, PersonalMix.DAYPART, PersonalMix.DISCOVER -> {
                val rotation = Math.floorMod(start.toLocalDate().toEpochDay() + start.hour, maxOf(artistSeeds.size, 1).toLong()).toInt()
                val byHour = if (mix == PersonalMix.DAYPART) stats.tasteStats(preferences::isTasteExcluded, start.hour / 6)
                    .mapNotNull { it.sessionTrack() }.filter { it.source == SOURCE_YOUTUBE } else emptyList()
                val selected = (byHour + artistSeeds.drop(rotation) + artistSeeds.take(rotation)).distinctBy { it.uid }.take(2)
                val suggestions = if (languages.isNotEmpty() || selected.isEmpty()) {
                    val theme = when (mix) {
                        PersonalMix.DAYPART -> when (start.hour / 6) { 0 -> "late night chill"; 1 -> "morning acoustic"; 2 -> "indie pop"; else -> "evening soul" }
                        PersonalMix.DISCOVER -> "indie new music"
                        else -> "popular music"
                    }
                    searchLanguages(languages, theme)
                } else coroutineScope {
                    selected.map { seed -> async { catalogOr(emptyList()) { radio.fetch(seed).tracks } } }.awaitAll().flatten()
                }
                if (mix == PersonalMix.DISCOVER) {
                    val known = (stats.all().map { it.uid } + favorites.map { it.uid }).toHashSet()
                    suggestions.filterNot { it.uid in known }
                } else if (mix == PersonalMix.DAILY && languages.isEmpty()) {
                    suggestions.chunked(4).take(10).flatMapIndexed { i, chunk -> listOfNotNull(seeds.getOrNull(i)) + chunk }
                } else suggestions
            }
        }.filterNot(preferences::excludesTrack).distinctBy { it.uid }.take(40)
        if (result.isNotEmpty()) cached = (cached + (key to result)).entries.toList().takeLast(18).associate { it.toPair() }
        return result
    }

    suspend fun resolveReleases(artists: List<String>): List<Track> = coroutineScope {
        artists.map { artist -> async {
            val releases = withContext(Dispatchers.IO) { musicBrainz.recentReleases(artist) }.take(2)
            releases.flatMap { (title, _) ->
                val card = catalogOr(emptyList()) { catalog.collections("$title $artist", CatalogKind.RELEASE) }
                    .firstOrNull { namesMatch(title, it.title) && namesMatch(artist, it.artist) }
                if (card == null) emptyList() else catalogOr(emptyList()) { catalog.releaseTracks(card) }.take(4)
            }
        } }.awaitAll().flatten()
    }

    private suspend fun searchLanguages(languages: List<String>, mood: String): List<Track> = coroutineScope {
        val queries = languages.ifEmpty { listOf("") }.map { "$it $mood songs".trim() }
        queries.map { query -> async { catalogOr(emptyList()) { catalog.search(query) }.take(18) } }.awaitAll().flatten()
    }
}
