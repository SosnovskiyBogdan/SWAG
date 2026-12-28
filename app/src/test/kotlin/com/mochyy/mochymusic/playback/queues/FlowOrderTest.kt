package com.mochyy.mochymusic.playback.queues

import org.junit.Assert.assertEquals
import org.junit.Test

class FlowOrderTest {
    private val session = FlowOrder(setOf("old"))

    private fun rank(vararg raw: String) =
        session.arrange(raw.toList(), { it.substringBefore(':') }, { it.substringAfter(':') })

    @Test fun topicAndOfficialAreTheSameArtist() {
        rank("seed:A")
        assertEquals("b:B", rank("other:A - Topic", "b:B").first())
    }

    @Test fun sessionRemembersSeedAndPreviousPages() {
        assertEquals(listOf("seed:A"), rank("seed:A"))
        val page = rank("seed:A", "a:a", "old:B", "c:C", "d:D", "c:X")
        assertEquals("c:C", page.first())
        assertEquals(4, page.size)
        assertEquals(emptyList<String>(), rank("c:C", "a:A"))
    }

    @Test fun shortCatalogStillPlaysEveryUniqueSong() {
        assertEquals(listOf("x:X", "y:X", "z:X"), rank("x:X", "y:X", "z:X"))
    }

    @Test fun noArtistMetadataPreservesProviderRanking() {
        val ids = (0..200).map { it.toString() }
        assertEquals(ids, session.arrange(ids + ids, { it }, { "" }))
    }

    @Test fun likesAffectLaterPagesButDoNotOverrideArtistSpacing() {
        val order = FlowOrder(preferred = setOf("like", "same"))
        order.arrange(listOf("seed"), { it }, { "A" })
        val result = order.arrange(listOf("other","same","like"), { it }, { if (it == "same") "a" else it })
        assertEquals(listOf("like", "other", "same"), result)
    }

    @Test fun metadataIsReadOncePerUniqueTrack() {
        var calls = 0
        val ids = (1..2000).map { it.toString() }
        val result = session.arrange(ids + ids + "", { it }, { calls++; "Artist" })
        assertEquals(ids, result)
        assertEquals(ids.size, calls)
    }

    @Test fun learnedScoresReorderWithoutRemovingSongs() {
        val mix = FlowOrder(taste = { when (it) { "skip" -> -8; "repeat" -> 6; else -> 0 } })
        assertEquals(listOf("repeat","new","skip"), mix.arrange(listOf("skip","new","repeat"), { it }, { it }))
    }

    @Test fun trackStationNeverLooksAtTasteOrHistory() {
        val station = FlowOrder(setOf("first"), setOf("last")) { error("personal signal read") }
        val ids = listOf("first", "second", "last", "", "first")
        assertEquals(ids.take(3), station.related(ids) { it })
        assertEquals(listOf("new"), station.related(listOf("second","new","first")) { it })
    }

    @Test fun balanceDoesNotLetAnOldLikeOverrideFrequentSkips() {
        val mix = FlowOrder(preferred = setOf("skip")) { if (it == "skip") -10 else 0 }
        val ids = listOf("skip", "a", "b")
        assertEquals(listOf("a","b","skip"), mix.arrange(ids, { it }, { it }))
    }
    @Test fun newTrackByFavoriteArtistCanMoveAhead() {
        val mix = FlowOrder(artistTaste = { if (it == "экси") 4 else 0 })
        assertEquals("b", mix.arrange(listOf("a","b"), { it }, { if (it == "b") "ЭКСИ - Topic" else "other" }).first())
        val station = FlowOrder(artistTaste = { error("track radio must ignore artist taste") })
        assertEquals(listOf("a","b"), station.related(listOf("a","b","a")) { it })
    }
}
