package com.mochyy.mochymusic.db.entities

import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class PlaylistTrashTest {
    private val source = PlaylistEntity(
        id = "LP_test", name = "Плейлист", bookmarkedAt = LocalDateTime.of(2026, 1, 1, 18, 30),
        description = "Описание", thumbnailUrl = "file:///test.png", mixItEnabled = true,
    )

    @Test fun archiveAndRestore() {
        val archived = PlaylistTrash.archive(source, 1000L)
        assertNull(archived.bookmarkedAt)
        assertEquals(source.id, archived.id)
        assertFalse(archived.isEditable)
        assertFalse(PlaylistTrash.eligible(archived))
        val decoded = requireNotNull(PlaylistTrash.decode(archived))
        assertEquals(2_592_001_000L, decoded.expires)
        assertEquals(source, decoded.original)
    }

    @Test fun neverRepurposeExistingEndpointsOrSharedRows() {
        for (row in listOf(
            source.copy(playEndpointParams = "play"),
            source.copy(remoteId = "shared"),
            source.copy(browseId = "sync"),
            source.copy(bookmarkedAt = null),
            source.copy(isEditable = false),
            source.copy(id = PlaylistEntity.LIKED_PLAYLIST_ID),
        )) {
            assertFalse(PlaylistTrash.eligible(row))
            assertNull(PlaylistTrash.decode(row))
        }
    }

    @Test fun staleMarkerCannotPurgeRestoredRow() {
        val archived = PlaylistTrash.archive(source, 1000L)
        assertNull(PlaylistTrash.decode(archived.copy(bookmarkedAt = source.bookmarkedAt)))
        assertNull(PlaylistTrash.decode(archived.copy(playEndpointParams = "swag-trash-v1:invalid")))
        assertNull(PlaylistTrash.decode(archived.copy(remoteId = "shared")))
    }
}
