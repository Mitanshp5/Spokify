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

data class ListeningWeek(val start: LocalDate, val rankings: MonthlyListening, val listenedMs: Long?)

data class RecentListeningDay(val date: LocalDate, val tracks: List<Track>)

internal fun ListeningStatEntry.sessionTrack(): Track? = if (':' !in uid || title.isBlank()) null
else Track(uid.substringAfter(':'), title, artist, durationMs, artworkUrl, uid.substringBefore(':'))

fun groupRecentListening(stats: List<ListeningStatEntry>, events: List<ListeningPlayEntry>, zone: ZoneId): List<RecentListeningDay> {
    val tracks = stats.associate { it.uid to it.sessionTrack() }
    return events.sortedWith(compareByDescending<ListeningPlayEntry> { it.playedAtEpochMs }.thenByDescending { it.id })
        .mapNotNull { event -> tracks[event.uid]?.let { Instant.ofEpochMilli(event.playedAtEpochMs).atZone(zone).toLocalDate() to it } }
        .groupBy({ it.first }, { it.second }).map { (date, rows) -> RecentListeningDay(date, rows) }
}

object WeeklyListening {
    fun startOfWeek(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun summarize(
        today: LocalDate,
        zone: ZoneId,
        stats: List<ListeningStatEntry>,
        plays: List<ListeningPlayEntry>,
        days: List<ListeningDay>,
    ): List<ListeningWeek> {
        val current = startOfWeek(today)
        val playsByWeek = plays.groupBy { startOfWeek(Instant.ofEpochMilli(it.playedAtEpochMs).atZone(zone).toLocalDate()) }
        val daysByWeek = days.groupBy { startOfWeek(LocalDate.ofEpochDay(it.epochDay)) }
        return (0L..4L).map { offset ->
            val week = current.minusWeeks(offset)
            val counts = playsByWeek[week].orEmpty().groupBy { it.uid }.map { (uid, sessions) ->
                RecentPlayCount(uid, sessions.size, sessions.maxOf { it.playedAtEpochMs })
            }
            ListeningWeek(week, MonthlyListeningPolicy.summarize(stats, counts), daysByWeek[week]?.sumOf { it.listenedMs })
        }.filterIndexed { index, week -> index == 0 || week.rankings.plays > 0 || week.listenedMs != null }
    }
}