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
    @Test fun typingVariants() {
        for ((name, text) in listOf("КРИСПИ" to "krispi","КРИСПИ" to "rhb cgb".replace(" ",""),
            "ЛСП" to "lsp","25/17" to "2517","V $ X V PRiNCE" to "vxvprince", "ЭКСИ" to "eksi")) {
            assertEquals(name,1,MusicNeedle(text).rank(name.searchKey(),name.foldMusic()))
        }
    }

    @Test fun catalogVariants() {
        for ((query,expected) in listOf("rhbcgb" to "криспи","eksi" to "экси","krispi" to "криспи",
            "скриптонитт" to "скриптонит", "25 17" to "25/17")) {
            assertEquals(query, true, expected in query.artistAlternatives())
        }
        assertEquals(emptyList<String>(), "ab".artistAlternatives())
    }
}
