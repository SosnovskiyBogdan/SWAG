package com.mochyy.mochymusic.models

/** Lossless projection of existing rows. Reconnecting a file never changes the queue or library key. */
internal data class RecordingLocation(
    val recordingId: String,
    val sourceId: String?,
    val fileUri: String?,
) {
    val playbackUri: String get() = fileUri ?: sourceId ?: recordingId

    companion object {
        fun fromLegacy(id: String, uri: String?) = RecordingLocation(
            recordingId = id,
            sourceId = id.takeUnless { it.startsWith("LOCAL_") },
            fileUri = uri?.takeUnless { it.isBlank() },
        )
    }
}
