package com.mitansh.sidea.data.library

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
abstract class ListeningStatsDao {

    @Query("SELECT * FROM listening_stats WHERE uid = :uid")
    abstract suspend fun find(uid: String): ListeningStatEntry?

    @Query("SELECT * FROM listening_stats ORDER BY playCount DESC")
    abstract suspend fun all(): List<ListeningStatEntry>

    @Query("SELECT * FROM listening_stats ORDER BY playCount DESC")
    abstract fun observeAll(): Flow<List<ListeningStatEntry>>

    @Query("SELECT * FROM listening_stats WHERE playCount >= :minPlays ORDER BY lastPlayedAtEpochMs DESC")
    abstract suspend fun playedAtLeast(minPlays: Int): List<ListeningStatEntry>

    @Query("SELECT COUNT(*) FROM listening_stats")
    abstract suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsert(entry: ListeningStatEntry)

    @Query("DELETE FROM listening_stats")
    protected abstract suspend fun clearStats()

    @Query("DELETE FROM listening_plays")
    protected abstract suspend fun clearPlays()

    @Insert
    protected abstract suspend fun insertPlay(entry: ListeningPlayEntry)

    @Query("DELETE FROM listening_plays WHERE playedAtEpochMs < :cutoff")
    protected abstract suspend fun trimPlays(cutoff: Long)

    @Query("SELECT uid, COUNT(*) AS playCount, MAX(playedAtEpochMs) AS lastPlayedAtEpochMs FROM listening_plays WHERE playedAtEpochMs >= :cutoff AND playedAtEpochMs <= :now GROUP BY uid")
    abstract fun observeRecentPlays(cutoff: Long, now: Long): Flow<List<RecentPlayCount>>

    @Query("SELECT * FROM listening_plays WHERE playedAtEpochMs >= :start AND playedAtEpochMs < :end")
    abstract fun observeWindowPlays(start: Long, end: Long): Flow<List<ListeningPlayEntry>>

    @Query("SELECT * FROM listening_plays WHERE playedAtEpochMs >= :cutoff ORDER BY playedAtEpochMs DESC")
    abstract suspend fun tastePlays(cutoff: Long): List<ListeningPlayEntry>

    @Query("SELECT * FROM listening_plays ORDER BY playedAtEpochMs DESC, id DESC LIMIT 200")
    abstract fun observeLatestPlays(): Flow<List<ListeningPlayEntry>>

    @Query("SELECT * FROM listening_days WHERE epochDay BETWEEN :start AND :end")
    abstract fun observeDays(start: Long, end: Long): Flow<List<ListeningDay>>

    @Query("SELECT * FROM listening_album_days WHERE epochDay BETWEEN :start AND :end")
    abstract fun observeAlbums(start: Long, end: Long): Flow<List<ListeningAlbumDay>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertAlbumDay(row: ListeningAlbumDay): Long

    @Query("UPDATE listening_album_days SET listenedMs = listenedMs + :ms WHERE epochDay = :day AND title = :album AND artist = :artist")
    protected abstract suspend fun addAlbumDuration(day: Long, album: String, artist: String, ms: Long)

    @Query("DELETE FROM listening_album_days WHERE epochDay < :day")
    protected abstract suspend fun trimAlbums(day: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertDay(day: ListeningDay): Long

    @Query("UPDATE listening_days SET listenedMs = listenedMs + :ms WHERE epochDay = :day")
    protected abstract suspend fun addToDay(day: Long, ms: Long)

    @Query("DELETE FROM listening_days WHERE epochDay < :day")
    protected abstract suspend fun trimDays(day: Long)

    @Query("DELETE FROM listening_days")
    protected abstract suspend fun clearDays()

    @Transaction
    open suspend fun recordDuration(day: Long, ms: Long, album: String? = null, artist: String = "") {
        if (ms <= 0) return
        if (insertDay(ListeningDay(day, ms)) == -1L) addToDay(day, ms)
        if (!album.isNullOrBlank()) {
            if (insertAlbumDay(ListeningAlbumDay(day, album, artist, ms)) == -1L) addAlbumDuration(day, album, artist, ms)
            trimAlbums(day - 35)
        }
        trimDays(day - 35)
    }

    @Transaction
    open suspend fun recordQualified(
        metadata: ListeningStatEntry, completed: Boolean, sourceTitle: String? = null,
        excluded: Boolean = false, sourceId: String? = null,
    ): Int {
        val previous = find(metadata.uid)
        val row = metadata.copy(
            playCount = (previous?.playCount ?: 0) + 1,
            completedCount = (previous?.completedCount ?: 0) + if (completed) 1 else 0,
            skipCount = previous?.skipCount ?: 0,
            firstPlayedAtEpochMs = previous?.firstPlayedAtEpochMs ?: metadata.lastPlayedAtEpochMs,
        )
        upsert(row)
        insertPlay(ListeningPlayEntry(uid = row.uid, playedAtEpochMs = row.lastPlayedAtEpochMs,
            sourceTitle = sourceTitle, sourceId = sourceId, tasteExcluded = excluded))
        // Keep a small buffer beyond the playlist's rolling window.
        trimPlays(row.lastPlayedAtEpochMs - OnRepeatPolicy.WINDOW_MS - 5L * 24 * 60 * 60 * 1000)
        return row.playCount
    }

    /** Completion/skip bookkeeping must not overwrite a concurrently qualified replay. */
    @Transaction
    open suspend fun recordOutcome(metadata: ListeningStatEntry, completed: Boolean) {
        val previous = find(metadata.uid)
        upsert(metadata.copy(
            durationMs = metadata.durationMs.takeIf { it > 0 } ?: previous?.durationMs ?: 0,
            artworkUrl = metadata.artworkUrl ?: previous?.artworkUrl,
            playCount = previous?.playCount ?: 0,
            completedCount = (previous?.completedCount ?: 0) + if (completed) 1 else 0,
            skipCount = (previous?.skipCount ?: 0) + if (completed) 0 else 1,
            firstPlayedAtEpochMs = previous?.firstPlayedAtEpochMs ?: metadata.firstPlayedAtEpochMs,
            lastPlayedAtEpochMs = previous?.lastPlayedAtEpochMs ?: metadata.lastPlayedAtEpochMs,
        ))
    }

    @Transaction
    open suspend fun clear() { clearStats(); clearPlays(); clearDays(); trimAlbums(Long.MAX_VALUE) }
}
