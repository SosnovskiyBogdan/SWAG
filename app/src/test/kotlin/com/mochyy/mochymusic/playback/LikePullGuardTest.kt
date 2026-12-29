package com.mochyy.mochymusic.playback

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LikePullGuardTest {
    @Test fun delayedSnapshotCannotOverwriteManualEdits() = runBlocking {
        LikePullGuard.watch { first ->
            LikePullGuard.edited("a")
            LikePullGuard.watch { second ->
                LikePullGuard.edited("b")
                assertEquals(setOf("b"), second)
            }
            LikePullGuard.edited("c")
            assertEquals(setOf("a", "b", "c"), first)
        }
        LikePullGuard.watch { assertEquals(emptySet<String>(), it) }
    }
}
