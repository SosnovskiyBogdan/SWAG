package com.mochyy.mochymusic.playback

/** Window IDs distinguish intentional repeats of the same recording. */
internal class FailedWindows {
    private val visited = hashSetOf<Any>()
    fun canAdvance(current: Any, next: Any?, length: Int): Boolean {
        visited.add(current)
        return next != null && next !in visited && visited.size < length
    }
    fun reset() = visited.clear()
}

internal fun sameAlbum(
    firstId: String?, secondId: String?, firstTitle: String?, secondTitle: String?,
    firstArtist: String?, secondArtist: String?,
): Boolean {
    if (!firstId.isNullOrBlank() && !secondId.isNullOrBlank()) return firstId == secondId
    if (firstTitle.isNullOrBlank() || !firstTitle.trim().equals(secondTitle?.trim(), ignoreCase = true)) return false
    return firstArtist.isNullOrBlank() || secondArtist.isNullOrBlank() ||
        firstArtist.trim().equals(secondArtist.trim(), ignoreCase = true)
}

internal fun canRestoreShuffle(saved: List<Int>?, remaining: List<Int>, current: List<Int>): Boolean =
    saved != null && remaining == current && current.isNotEmpty()

internal fun pauseForDataPolicy(offline: Boolean, blockRoaming: Boolean, roaming: Boolean) =
    offline || (blockRoaming && roaming)

internal fun admitAutoDownload(active: Int, pending: Boolean, slots: Int): Boolean =
    slots > 0 && active < slots && !pending

/** In FLOW, repeated requests form a FIFO block before the automatic suggestions. */
internal inline fun manualAnchor(
    current: Int,
    windowCount: Int,
    next: (Int) -> Int,
    manual: (Int) -> Boolean,
): Int {
    var anchor = current
    repeat((windowCount - 1).coerceAtLeast(0)) {
        val candidate = next(anchor)
        if (candidate !in 0 until windowCount || candidate == current || !manual(candidate)) return anchor
        anchor = candidate
    }
    return anchor
}

internal fun allowRouteResume(
    enabled: Boolean, normalMode: Boolean, pendingInterruption: Boolean, casting: Boolean,
) = enabled && normalMode && !pendingInterruption && !casting
