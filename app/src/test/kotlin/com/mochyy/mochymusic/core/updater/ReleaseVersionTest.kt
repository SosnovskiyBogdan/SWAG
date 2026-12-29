package com.mochyy.mochymusic.core.updater

import org.junit.Test
import org.junit.Assert.*

class ReleaseVersionTest {
    @Test fun betaKeepsItsLabelAndSortsByBuild() {
        val current = parseFullVersion("12.0.BETA.2 build#1348")
        val next = parseFullVersion("SWAG 12.0.BETA.3 build#1349")
        val label = displayReleaseVersion("v12.0.BETA.3", next)
        assertEquals("12.0.BETA.3 (1349)", label)
        assertTrue(parseFullVersion(label) > current)
        assertEquals("12.0.0 (1349)", displayReleaseVersion("v98.0.BETA.3", next))
    }
    @Test fun betaUpgradeUsesBuildNumber() {
        val previous = parseFullVersion("12.0.BETA build#1347")
        val next = parseFullVersion("SWAG 12.0.BETA.2 build#1348 v12.0.BETA.2")
        assertTrue(next > previous)
        assertEquals(next, parseFullVersion("12.0.0 (1348)"))
        assertTrue(parseFullVersion("12.0.0 build#1349") > next)
    }

    @Test fun onlyExplicitBetaMarkersMatch() {
        assertTrue(isBetaBuild("12.0.BETA.2 build#1348"))
        assertTrue(isBetaBuild("12.0.BETA build#1347"))
        assertFalse(isBetaBuild("11.3.0 build#1344"))
        assertFalse(isBetaBuild("12.0.0 build#1349"))
    }
}
