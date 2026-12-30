package com.mochyy.mochymusic.models

import org.junit.Assert.*
import org.junit.Test

class RecordingLocationTest {
    @Test fun reconnectPreservesSourceAndKey() {
        val source = RecordingLocation.fromLegacy("catalog:abc", null)
        val local = RecordingLocation.fromLegacy(source.recordingId, "content://folder/42")
        assertEquals("catalog:abc", local.sourceId)
        assertEquals(source.recordingId, local.recordingId)
        assertEquals("content://folder/42", local.playbackUri)
        assertEquals(source.playbackUri, local.copy(fileUri = null).playbackUri)
    }

    @Test fun standaloneFileHasNoInventedSource() {
        val file = RecordingLocation.fromLegacy("LOCAL_42", "file:///test.mp3")
        assertNull(file.sourceId)
        assertEquals("file:///test.mp3", file.playbackUri)
        assertEquals("old", RecordingLocation.fromLegacy("old", " ").playbackUri)
    }
}
