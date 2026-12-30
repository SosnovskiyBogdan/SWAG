package com.mochyy.mochymusic.utils

import org.junit.Assert.*
import org.junit.Test

class PlaylistDeltaTest {
    @Test fun insertIsNotReorder() {
        val d = playlistDelta(listOf("a","b"), listOf("x","a","b"))
        assertEquals(listOf(0), d.added)
        assertTrue(d.moved.isEmpty())
        assertTrue(d.removed.isEmpty())
    }

    @Test fun identifiesRepeatedOccurrences() {
        val d = playlistDelta(listOf("a","b","a"), listOf("b","a"))
        assertEquals(listOf(2), d.removed)
        assertEquals(listOf(1 to 0, 0 to 1), d.moved)
        assertTrue(d.added.isEmpty())
    }

    @Test fun mixedEdit() {
        val d = playlistDelta(listOf("a","b","c","d"), listOf("b","c","c","d"))
        assertEquals(listOf(0), d.removed)
        assertEquals(listOf(2), d.added)
        assertTrue(d.moved.isEmpty())
    }

    @Test fun unchanged() {
        val ids = List(10000) { (it % 20).toString() }
        val d = playlistDelta(ids,ids)
        assertTrue(d.removed.isEmpty() && d.moved.isEmpty() && d.added.isEmpty())
    }
}
