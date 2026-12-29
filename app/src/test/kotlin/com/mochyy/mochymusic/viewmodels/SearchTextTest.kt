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

    @Test fun keyboardLayoutIsOnlyOfferedForEligibleQueries() {
        assertEquals("криспи", layoutSuggestion("RhBcGb"))
        for (text in listOf("криспи", "корtr", "@name", "https://example.org", "www.test", "123", "ab")) {
            assertEquals(null, layoutSuggestion(text))
        }
    }

    @Test fun twentyThousandTracksKeepExactAndAlternateMatches() {
        val rows = List(19998) { SearchCredit("$it", "Песня $it", "Исполнитель $it") } +
            listOf(SearchCredit("a", "Трек", "КРИСПИ"), SearchCredit("b", "Трек", "ЭКСИ"))
        for ((key, id) in listOf("криспи" to "a", "экси" to "b", "krispi" to "a", "eksi" to "b",
            "rhbcgb" to "a", "кирспи" to "a", "эксси" to "b")) {
            assertEquals(key, listOf(id), rows.previewIds(key, 8))
        }
        assertEquals("19997", rows.previewIds("песня 19997", 8).first())
        assertEquals(8, rows.previewIds("песня", 8).size)
    }

    @Test fun extraKeysAndDomains() {
        assertEquals("ёлка", layoutSuggestion("`krf"))
        assertEquals(null, layoutSuggestion("example.com"))
        assertEquals(listOf("еж", "море"), playlistTerms(" Ёж   мОре "))
    }

    @Test fun separateArtistCatalogues() {
        val pairs = listOf("1" to "Дуэт", "2" to "Дуэт", "2" to "Соло", "" to "Пусто")
        assertEquals(mapOf("1" to "Дуэт", "2" to "Соло"), artistExamples(pairs))
    }
}
