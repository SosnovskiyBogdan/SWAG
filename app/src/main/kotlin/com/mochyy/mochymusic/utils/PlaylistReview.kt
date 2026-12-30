package com.mochyy.mochymusic.utils

import com.mochyy.mochymusic.db.entities.PlaylistSongMap

internal data class PlaylistReview(
    val playlistId: String,
    val browseId: String,
    val local: List<PlaylistSongMap>,
    val remote: List<Pair<String, String?>>,
    val target: List<String>,
    val outgoingAdds: List<String>,
    val outgoingRemovals: Set<String>,
    val titles: Map<String, String>,
) {
    val delta = playlistDelta(local.map { it.songId }, target)
    val changes by lazy {
        buildList {
            fun title(id: String) = titles[id]?.takeIf { it.isNotBlank() } ?: id
            delta.removed.forEach { add("Убрать из списка · №${it + 1} · ${title(local[it].songId)}") }
            delta.added.forEach { add("Добавить · №${it + 1} · ${title(target[it])}") }
            delta.moved.forEach { (from, to) ->
                add("Перенести · ${from + 1} → ${to + 1} · ${title(target[to])}")
            }
            outgoingAdds.forEach { add("Отправить в сервис · ${title(it)}") }
            remote.filter { it.first in outgoingRemovals }.forEach { add("Убрать в сервисе · ${title(it.first)}") }
        }
    }
}
