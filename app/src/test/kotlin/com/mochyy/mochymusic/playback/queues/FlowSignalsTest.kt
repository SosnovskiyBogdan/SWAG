package com.mochyy.mochymusic.playback.queues

import org.junit.Assert.assertEquals
import org.junit.Test

class FlowSignalsTest {
    private val now = 1_800_000_000_000L

    @Test fun skipWindowExpires() {
        val one = flowSignals(emptyList(), -4, now)
        assertEquals(false, flowCooling(one, now))
        val two = flowSignals(one, -4, now + 100)
        assertEquals(true, flowCooling(two, now + 100))
        assertEquals(false, flowCooling(two, now + 21_600_000L))
    }

    @Test fun replaysAndExplicitFeedbackDiffer() {
        val one = flowSignals(emptyList(), 2, now)
        assertEquals(one, flowSignals(one, 4, now))
        val repeated = flowSignals(one, 5, now + 2000)
        assertEquals(true, flowCooling(repeated, now + 2000))
        assertEquals(false, flowCooling(repeated, now + 86_400_000))
    }

    @Test fun discoveryDebtCarriesAcrossPages() {
        val mix = FlowOrder(discovery = 50, familiar = setOf("a","b","c"))
        mix.arrange(listOf("a","b"), { it }, { it })
        assertEquals(listOf("x","y","c"), mix.arrange(listOf("c","x","y"), { it }, { it }))
    }

    @Test fun reasonIdentifiesActualSignalAndTarget() {
        val text = flowReason(true, true, false, 0, 40)
        assertEquals(true, "избранном" in text && "40%" in text)
        assertEquals(true, "Открытие" in flowReason(false, false, false, 0, 100))
    }
}
