package com.mitansh.sidea.data.library

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.mitansh.sidea.core.Track
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

@Entity(tableName = "listening_days")
data class ListeningDay(@PrimaryKey val epochDay: Long, val listenedMs: Long)

@Entity(tableName = "listening_album_days", primaryKeys = ["epochDay", "title", "artist"])
data class ListeningAlbumDay(val epochDay: Long, val title: String, val artist: String, val listenedMs: Long)

data class ListeningWeek(val start: LocalDate, val rankings: MonthlyListening, val listenedMs: Long?,
    val topAlbum: ListeningAlbumDay? = null)

data class RecentListeningSource(val title: String?, val tracks: List<Track>)
data class RecentListeningDay(val date: LocalDate, val tracks: List<Track>, val sources: List<RecentListeningSource>)

internal fun ListeningStatEntry.sessionTrack(): Track? = if (':' !in uid || title.isBlank()) null
else Track(uid.substringAfter(':'), title, artist, durationMs, artworkUrl, uid.substringBefore(':'))

fun groupRecentListening(stats: List<ListeningStatEntry>, events: List<ListeningPlayEntry>, zone: ZoneId): List<RecentListeningDay> {
    val tracks = stats.associate { it.uid to it.sessionTrack() }
    return events.sortedWith(compareByDescending<ListeningPlayEntry> { it.playedAtEpochMs }.thenByDescending { it.id })
                .mapNotNull { event ->
            tracks[event.uid]?.let { track ->
                Instant.ofEpochMilli(event.playedAtEpochMs).atZone(zone).toLocalDate() to (event to track)
            }
        }
        .groupBy({ it.first }, { it.second }).map { (date, rows) ->
            val sources = rows.groupBy { (event, _) -> event.sourceId ?: event.sourceTitle }.values.map { plays ->
                RecentListeningSource(plays.first().first.sourceTitle, plays.map { it.second })
            }
            RecentListeningDay(date, rows.map { it.second }, sources)
        }
}

object WeeklyListening {
    fun startOfWeek(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun summarize(
        today: LocalDate,
        zone: ZoneId,
        stats: List<ListeningStatEntry>,
        plays: List<ListeningPlayEntry>,
        days: List<ListeningDay>,
        albums: List<ListeningAlbumDay> = emptyList(),
    ): List<ListeningWeek> {
        val current = startOfWeek(today)
        val playsByWeek = plays.groupBy { startOfWeek(Instant.ofEpochMilli(it.playedAtEpochMs).atZone(zone).toLocalDate()) }
        val daysByWeek = days.groupBy { startOfWeek(LocalDate.ofEpochDay(it.epochDay)) }
        val albumsByWeek = albums.groupBy { startOfWeek(LocalDate.ofEpochDay(it.epochDay)) }
        return (0L..4L).map { offset ->
            val week = current.minusWeeks(offset)
            val counts = playsByWeek[week].orEmpty().groupBy { it.uid }.map { (uid, sessions) ->
                RecentPlayCount(uid, sessions.size, sessions.maxOf { it.playedAtEpochMs })
            }
            val topAlbum = albumsByWeek[week].orEmpty().groupBy { it.artist to it.title }.values.map { rows ->
                rows.first().copy(listenedMs = rows.sumOf { it.listenedMs })
            }.maxByOrNull { it.listenedMs }
            ListeningWeek(week, MonthlyListeningPolicy.summarize(stats, counts), daysByWeek[week]?.sumOf { it.listenedMs }, topAlbum)
        }.filterIndexed { index, week -> index == 0 || week.rankings.plays > 0 || week.listenedMs != null }
    }
}