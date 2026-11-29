package com.mitansh.sidea.data.library

import com.mitansh.sidea.core.Track

data class CapsuleSong(val track: Track, val plays: Int)
data class MonthlyListening(val songs: List<CapsuleSong> = emptyList()) {
    val plays: Int get() = songs.sumOf { it.plays }
    val artists: List<Pair<String, Int>> get() = songs.groupBy { it.track.artist }
        .map { (artist, songs) -> artist to songs.sumOf { it.plays } }
        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
}

object MonthlyListeningPolicy {
    fun summarize(stats: List<ListeningStatEntry>, sessions: List<RecentPlayCount>): MonthlyListening {
        val metadata = stats.associateBy { it.uid }
        return MonthlyListening(sessions.filter { it.playCount > 0 }.mapNotNull { session ->
            metadata[session.uid]?.sessionTrack()?.let { CapsuleSong(it, session.playCount) }
        }.sortedWith(compareByDescending<CapsuleSong> { it.plays }.thenBy { it.track.uid }))
    }
}
