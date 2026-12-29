package com.mochyy.mochymusic.playback

/** Keep directions separate. A previous item can become next without changing the set of IDs. */
internal data class PreloadPlan(val ahead: List<String>, val previous: String?) {
    val empty get() = ahead.isEmpty() && previous == null
}

/** A duplicate media ID can represent two independent queue positions. */
internal data class RetryWindow(val uid: Any, val mediaId: String) {
    fun position(current: RetryWindow?, positionMs: Long, rangeError: Boolean, attempt: Int): Long? =
        when {
            this != current -> null
            rangeError && attempt > 1 -> 0L
            else -> positionMs
        }
}
