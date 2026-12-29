package com.mochyy.mochymusic.playback

import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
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
                LikePullGuard.edited(row.id)
                if (row.liked != requestedLike(row.liked, desired)) {
                    val next = row.toggleLike()
                    update(next)
                    protectManualLike(next.id, next.liked)
                    check(getSongById(target.id)?.song?.liked == next.liked)
                    changed = next
                } else if (desired == true) {
                    // A manual confirmation of an imported like must survive import rollback.
                    protectManualLike(row.id, true)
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

// A dismissed menu must not cancel an accepted edit. Serialize menu submissions in tap order.
private val menuWrites = kotlinx.coroutines.CoroutineScope(
    kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1)
)
private val menuLock = kotlinx.coroutines.sync.Mutex()

internal fun MusicDatabase.likeFromMenu(
    targets: List<MediaMetadata>,
    desired: Boolean,
    sync: com.mochyy.mochymusic.utils.SyncUtils,
    context: android.content.Context,
) {
    val app = context.applicationContext
    menuWrites.launch {
        menuLock.withLock {
            var failed = 0
            for (target in targets.distinctBy { it.id }) {
                try {
                    saveLike(target, desired)?.let(sync::likeSong)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed++
                }
            }
            if (failed > 0) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                android.widget.Toast.makeText(app, "Проверь «Понравившиеся». Ошибок при сохранении или синхронизации — $failed", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
}
