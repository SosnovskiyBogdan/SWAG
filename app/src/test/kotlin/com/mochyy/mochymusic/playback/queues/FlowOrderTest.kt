package com.mochyy.mochymusic.playback.queues

import org.junit.Assert.assertEquals
import org.junit.Test

class FlowOrderTest {
    private val session = FlowOrder(setOf("old"))

    private fun rank(vararg raw: String) =
        session.arrange(raw.toList(), { it.substringBefore(':') }, { it.substringAfter(':') })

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
}
