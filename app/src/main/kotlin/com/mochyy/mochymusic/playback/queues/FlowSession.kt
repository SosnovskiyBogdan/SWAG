package com.mochyy.mochymusic.playback.queues

import androidx.media3.common.Player
import com.mochyy.mochymusic.extensions.metadata
import com.mochyy.mochymusic.extensions.isManualQueued

/** Only the personal queue may reorder the upcoming window. Keep the buffered next song. */
internal class FlowSession(val seed: String, val familiar: Set<String>, initialDiscovery: Int) {
    @Volatile var discovery = initialDiscovery
        private set

    fun retune(player: Player, percent: Int) {
        discovery = percent.coerceIn(0, 100)
        refresh(player, force = true)
    }
    var pairBonus: ((String, String) -> Int)? = null
    private var last = -6
    private val skips = FlowSkipWindow()

    fun skipped(player: Player, artist: String, now: Long) {
        val avoided = skips.skip(artist, now)
        if (avoided.isNotEmpty()) refresh(player, force = true, avoid = avoided)
    }

    fun refresh(player: Player, force: Boolean = false, avoid: Set<String> = emptySet()) {
        if (!force) skips.clear()
        val position = player.currentMediaItemIndex
        if (player.shuffleModeEnabled || position < 0 || (!force && position - last in 0..5)) return
        last = position
        val start = position + 2
        val limit = minOf(start + (if (force) 18 else 10), player.mediaItemCount)
        // A manual request is a boundary. Never move an item across it.
        val end = (start until limit).firstOrNull { player.getMediaItemAt(it).isManualQueued } ?: limit
        if (end <= start) return
        val items = (start until end).map(player::getMediaItemAt)
        if (items.distinctBy { it.mediaId }.size != items.size) return
        val order = FlowOrder(emptySet(), emptySet(), FlowTaste::artistWeight, discovery, familiar, FlowTaste::weight)
        order.pairBonus = pairBonus
        order.previousId = player.getMediaItemAt(start - 1).mediaId
        // Include the unmodified prefix, especially the buffered next song.
        for (index in maxOf(0, start - 11) until start) {
            order.rememberArtist(player.getMediaItemAt(index).metadata?.artists?.firstOrNull()?.name.orEmpty())
        }
        val ranked = order.arrange(items, { it.mediaId }, { it.metadata?.artists?.firstOrNull()?.name.orEmpty() })
        val adjusted = if (avoid.isEmpty()) ranked else afterSkips(ranked, avoid) {
            it.metadata?.artists?.firstOrNull()?.name.orEmpty()
        }
        adjusted.forEachIndexed { index, item ->
            val target = start + index
            val source = (target until end).firstOrNull { player.getMediaItemAt(it).mediaId == item.mediaId }
            if (source != null && source > target) player.moveMediaItem(source, target)
        }
    }
}
