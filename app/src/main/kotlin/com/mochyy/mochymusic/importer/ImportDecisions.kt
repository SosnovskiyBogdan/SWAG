package com.mochyy.mochymusic.importer

private val recordingCode = Regex("[A-Za-z]{2}[- ]?[A-Za-z0-9]{3}[- ]?[0-9]{2}[- ]?[0-9]{5}")

internal fun String?.canonicalIsrc(): String? =
    this?.trim()?.takeIf(recordingCode::matches)?.replace("-", "")?.replace(" ", "")?.uppercase()

/** Keep the same section order as ImportSteps, including duplicates before matching. */
internal fun <T> previewTracks(liked: List<T>, library: List<T>, playlists: Collection<List<T>>): List<T> =
    (sequenceOf(liked, library) + playlists.asSequence()).flatMap { it.asSequence() }.take(10).toList()

internal data class ImportUndo(val removeLike: Boolean, val removeFromLibrary: Boolean)

internal fun importUndo(
    addedBySession: Boolean,
    likedBySession: Boolean,
    currentlyLiked: Boolean,
    claimedElsewhere: Boolean,
): ImportUndo {
    val removeLike = likedBySession && currentlyLiked
    // A surviving like keeps the song in the library even if it came from another UI or sync.
    val removeSong = addedBySession && !claimedElsewhere && (!currentlyLiked || removeLike)
    return ImportUndo(removeLike, removeSong)
}
