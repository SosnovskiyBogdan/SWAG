package com.mochyy.mochymusic.playback.queues

import com.mochyy.mochymusic.models.MediaMetadata

internal fun djSequence(source: List<MediaMetadata>, hour: Int,
    cached: (String) -> com.mochyy.mochymusic.crossmix.TrackAnalysis?): List<MediaMetadata> {
    val pool = source.distinctBy { it.id }.take(120).toMutableList()
    var duration = when(hour) { in 6..11 -> 170; in 12..20 -> 205; else -> 260 }
    val cues = pool.associate { song -> song.id to cached(song.id)?.let { a ->
        com.mochyy.mochymusic.playback.DjCue(a.bpm.takeIf { a.isBeatReliable },a.key.takeIf { a.keyConfidence >= .5f })
    } }
    var previous: com.mochyy.mochymusic.playback.DjCue? = null
    val recent = ArrayDeque<String>()
    return buildList {
        while (pool.isNotEmpty() && size < 50) {
            val best = pool.minBy { song ->
                val name = flowArtistKey(song.artists.firstOrNull()?.name.orEmpty())
                com.mochyy.mochymusic.playback.djDistance(previous,cues[song.id],song.duration,duration) +
                    (if (name in recent) 100 else 0) - FlowTaste.artistWeight(name)*4 - FlowTaste.weight(song.id)
            }
            add(best)
            pool.remove(best)
            previous = cues[best.id]
            duration = best.duration.coerceIn(100,360)
            recent.addLast(flowArtistKey(best.artists.firstOrNull()?.name.orEmpty()))
            if (recent.size > 3) recent.removeFirst()
        }
    }
}
