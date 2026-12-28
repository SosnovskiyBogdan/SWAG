package com.mochyy.mochymusic.playback

import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.SongEntity
import com.mochyy.mochymusic.models.MediaMetadata
import com.mochyy.mochymusic.requestedLike
import kotlinx.coroutines.delay

/** Retry only rolled-back transactions. Network side effects stay outside the transaction. */
internal suspend fun MusicDatabase.saveLike(target: MediaMetadata, desired: Boolean?): SongEntity? {
    repeat(3) { attempt ->
        try {
            var changed: SongEntity? = null
            withTransaction {
                insert(target.copy(liked = false, likedDate = null))
                val row = checkNotNull(getSongById(target.id)).song
                if (row.liked != requestedLike(row.liked, desired)) {
                    val next = row.toggleLike()
                    update(next)
                    check(getSongById(target.id)?.song?.liked == next.liked)
                    changed = next
                }
            }
            return changed
        } catch (e: android.database.sqlite.SQLiteDatabaseLockedException) {
            if (attempt == 2) throw e
            delay(100L shl attempt)
        }
    }
    return null
}
