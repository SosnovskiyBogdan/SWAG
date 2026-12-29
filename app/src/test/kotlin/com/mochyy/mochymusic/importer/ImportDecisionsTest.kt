package com.mochyy.mochymusic.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImportDecisionsTest {
    @Test fun strictRecordingCode() {
        for (code in listOf("us-a1b-24-00012", "USA1B2400012", " US A1B 24 00012 "))
            assertEquals("USA1B2400012", code.canonicalIsrc())
        for (code in listOf(null, "123456789012", "US-A1B-24-12", "US--A1B-24-00012", "USА1B2400012", "US-A1B-24-00012 X"))
            assertNull(code.canonicalIsrc())
    }

    @Test fun previewFollowsImportOrderAndShowsDuplicates() {
        val rows = previewTracks(listOf(1, 1), listOf(2), listOf(listOf(3, 4), (5..10000).toList()))
        assertEquals(listOf(1, 1) + (2..9), rows)
        assertEquals(listOf(1), previewTracks(emptyList(), emptyList(), listOf(listOf(1))))
    }

    @Test fun undoOnlyOwnChanges() {
        assertEquals(ImportUndo(true, true), importUndo(true, true, true, false))
        assertEquals(ImportUndo(true, false), importUndo(false, true, true, false))
        assertEquals(ImportUndo(false, false), importUndo(true, false, true, false))
        assertEquals(ImportUndo(false, false), importUndo(false, false, true, false))
        assertEquals(ImportUndo(false, false), importUndo(true, false, false, true))
        assertEquals(ImportUndo(false, true), importUndo(true, false, false, false))
    }
}
