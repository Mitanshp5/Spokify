package com.mitansh.sidea.data.library

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeeklyListeningTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val monday = LocalDate.of(2026, 11, 23)
    private fun at(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
    private val stat = ListeningStatEntry("youtube:1", "a", "Song", "A", 180_000, null, 42, 0, 0, 0, 0)

    @Test fun recentsGroupsByStableSourceAndPreservesOldRows() {
        val timestamp = at(monday)
        val result = groupRecentListening(listOf(stat), listOf(
            ListeningPlayEntry(uid = stat.uid, playedAtEpochMs = timestamp),
            ListeningPlayEntry(uid = stat.uid, playedAtEpochMs = timestamp + 1, sourceTitle = "Road", sourceId = "playlist:1"),
            ListeningPlayEntry(uid = stat.uid, playedAtEpochMs = timestamp + 2, sourceTitle = "Road", sourceId = "playlist:2"),
            ListeningPlayEntry(uid = stat.uid, playedAtEpochMs = timestamp + 3, sourceTitle = "Road trip", sourceId = "playlist:1"),
        ), zone).single()
        assertEquals(listOf("Road trip", "Road", null), result.sources.map { it.title })
        assertEquals(listOf(2, 1, 1), result.sources.map { it.tracks.size })
    }

    @Test fun `local Monday separates this week from last week without inventing past minutes`() {
        val result = WeeklyListening.summarize(monday, zone, listOf(stat), listOf(
            ListeningPlayEntry(uid = stat.uid, playedAtEpochMs = at(monday) - 1),
            ListeningPlayEntry(uid = stat.uid, playedAtEpochMs = at(monday)),
        ), listOf(ListeningDay(monday.toEpochDay(), 65_000)))
        assertEquals(1, result.first().rankings.plays)
        assertEquals(65_000L, result.first().listenedMs)
        assertEquals(1, result[1].rankings.plays)
        assertNull(result[1].listenedMs)
        assertEquals(monday.minusWeeks(1), result[1].start)
    }

    @Test fun `Sunday still belongs to the week that started Monday`() {
        val sunday = Instant.ofEpochMilli(at(monday.plusDays(6))).atZone(zone).toLocalDate()
        assertEquals(monday, WeeklyListening.startOfWeek(sunday))
    }

    @Test fun `recents keeps repeat plays and groups by local dates in reverse order`() {
        val result = groupRecentListening(listOf(stat), listOf(
            ListeningPlayEntry(uid = stat.uid, playedAtEpochMs = at(monday) - 1),
            ListeningPlayEntry(uid = stat.uid, playedAtEpochMs = at(monday)),
            ListeningPlayEntry(uid = stat.uid, playedAtEpochMs = at(monday) + 1),
        ), zone)
        assertEquals(listOf(monday, monday.minusDays(1)), result.map { it.date })
        assertEquals(listOf(2, 1), result.map { it.tracks.size })
        assertEquals(stat.uid, result.first().tracks.last().uid)
    }
}
