package com.mochyy.mochymusic.db.entities

import java.time.LocalDateTime
import java.time.ZoneOffset

// Local-only rows never dispatch a catalog play command. Reserve only the empty
// endpoint slot; restore the original bookmark and leave all song maps intact.
internal object PlaylistTrash {
    private const val PREFIX = "swag-trash-v1:"
    private const val RETENTION = 30L * 24 * 60 * 60 * 1000

    fun eligible(row: PlaylistEntity) =
        row.browseId == null && row.remoteId == null && row.isEditable &&
            row.bookmarkedAt != null && row.playEndpointParams == null &&
            row.id != PlaylistEntity.LIKED_PLAYLIST_ID && row.id != PlaylistEntity.DOWNLOADED_PLAYLIST_ID

    fun archive(row: PlaylistEntity, now: Long): PlaylistEntity {
        require(eligible(row))
        val bookmark = requireNotNull(row.bookmarkedAt).toInstant(ZoneOffset.UTC).toEpochMilli()
        return row.copy(bookmarkedAt = null, isEditable = false, playEndpointParams = "$PREFIX${now + RETENTION}:$bookmark")
    }

    data class Entry(val expires: Long, val original: PlaylistEntity)

    fun decode(row: PlaylistEntity): Entry? {
        if (row.browseId != null || row.remoteId != null || row.bookmarkedAt != null || row.isEditable) return null
        val token = row.playEndpointParams?.takeIf { it.startsWith(PREFIX) } ?: return null
        val parts = token.removePrefix(PREFIX).split(':')
        if (parts.size != 2) return null
        val expires = parts[0].toLongOrNull() ?: return null
        val stamp = parts[1].toLongOrNull() ?: return null
        val bookmark = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(stamp), ZoneOffset.UTC)
        return Entry(expires, row.copy(bookmarkedAt = bookmark, isEditable = true, playEndpointParams = null))
    }
}
