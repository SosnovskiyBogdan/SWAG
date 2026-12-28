package com.mochyy.mochymusic.viewmodels

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchTextTest {
    @Test fun russianNames() {
        assertEquals(0, "КРИСПИ".searchKey().searchRank("криспи"))
        assertEquals(0, " Экси ".searchKey().searchRank("экси"))
        assertEquals(0, "Всё".searchKey().searchRank("все"))
    }
    @Test fun singleEdit() {
        for (key in listOf("кирспи", "крспи", "крсспи", "крисппи"))
            assertEquals(3, "криспи".searchRank(key))
        assertEquals(4, "криспи".searchRank("экси"))
        assertEquals(4, "экси".searchRank("эки"))
    }
}
