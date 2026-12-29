package com.mochyy.mochymusic.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class CoverBudgetTest {
    private val mb = 1_048_576L

    @Test fun honorsUserChoiceAndDisabledCache() {
        assertEquals(0L, coverDiskBytes(0, 8192 * mb))
        assertEquals(0L, coverDiskBytes(-1, 8192 * mb))
        assertEquals(128 * mb, coverDiskBytes(128, 8192 * mb))
    }

    @Test fun protectsLowStorage() {
        assertEquals(32 * mb, coverDiskBytes(512, 256 * mb))
        assertEquals(0L, coverDiskBytes(512, 7 * mb))
        assertEquals(512 * mb, coverDiskBytes(512, 0))
    }
}
