package com.mochyy.mochymusic.core.updater

import org.junit.Test
import org.junit.Assert.*

class ReleaseVersionTest {
    @Test fun betaHotfix() {
        val update = parseFullVersion("SWAG 12.0.BETA.7.1 build#1355")
        assertTrue(update > parseFullVersion("12.0.BETA.7 build#1354"))
        assertEquals("12.0.BETA.7.1 (1355)", displayReleaseVersion("v12.0.BETA.7.1", update))
        assertFalse(archiveMatchesRelease("12.0.BETA.7 build#1354", "SWAG 12.0.BETA.7.1 build#1355"))
    }

    @Test fun endOfBeta() {
        val installed = parseFullVersion("12.0.BETA.6 build#1352")
        val end = parseFullVersion("SWAG 12.0.BETA.END build#1353")
        assertTrue(end > installed)
        assertTrue(parseFullVersion("12.0.0 (1353)") > installed)
        assertTrue(isBetaBuild("12.0.BETA.END build#1353"))
        assertEquals("12.0.BETA.END (1353)", displayReleaseVersion("v12.0.BETA.END", end))
        assertTrue(parseFullVersion("12.0.0 build#1354") > end)
    }

    @Test fun rejectPreviousCachedBeta() {
        val name = "SWAG 12.0.BETA.END build#1353 v12.0.BETA.END"
        assertFalse(archiveMatchesRelease("12.0.BETA.6 build#1352", name))
        assertTrue(archiveMatchesRelease("12.0.BETA.END build#1353", name))
        assertTrue(archiveMatchesRelease("11.3.0 build#1344", "v11.3.0"))
        assertFalse(archiveMatchesRelease("unknown", "unknown"))
    }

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
