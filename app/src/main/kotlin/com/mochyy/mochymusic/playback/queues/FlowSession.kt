package com.mochyy.mochymusic.playback.queues

import androidx.media3.common.Player
import com.mochyy.mochymusic.extensions.metadata
import com.mochyy.mochymusic.extensions.isManualQueued

/** Only the personal queue may reorder the upcoming window. Keep the buffered next song. */
internal class FlowSession(val seed: String, val familiar: Set<String>, val discovery: Int) {
    private var last = -6
    fun refresh(player: Player, force: Boolean = false) {
        val position = player.currentMediaItemIndex
        if (player.shuffleModeEnabled || position < 0 || (!force && position - last in 0..5)) return
        last = position
        val start = position + 2
        val end = minOf(start + 10, player.mediaItemCount)
        if (end <= start) return
        val items = (start until end).map(player::getMediaItemAt)
        if (items.any { it.isManualQueued } || items.distinctBy { it.mediaId }.size != items.size) return
        val order = FlowOrder(emptySet(), emptySet(), FlowTaste::artistWeight, discovery, familiar, FlowTaste::weight)
        // Include the unmodified prefix, especially the buffered next song.
        for (index in maxOf(0, start - 3) until start) {
            order.rememberArtist(player.getMediaItemAt(index).metadata?.artists?.firstOrNull()?.name.orEmpty())
        }
        val ranked = order.arrange(items, { it.mediaId }, { it.metadata?.artists?.firstOrNull()?.name.orEmpty() })
        ranked.forEachIndexed { index, item ->
            val target = start + index
            val source = (target until end).firstOrNull { player.getMediaItemAt(it).mediaId == item.mediaId }
            if (source != null && source > target) player.moveMediaItem(source, target)
        }
    }
}
