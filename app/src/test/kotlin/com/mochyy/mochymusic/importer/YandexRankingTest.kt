package com.mochyy.mochymusic.importer

import com.mochyy.mochymusic.module.catalog.*
import org.junit.Assert.*
import org.junit.Test

class YandexRankingTest {
    private val matcher = TrackMatcher(source = ImportSource.YANDEX_MUSIC)
    private fun song(name: String, artist: String = "Группа", seconds: Int = 182) =
        SongItem(id = name, title = name, artists = listOf(CatalogArtistRef(artist, null)), duration = seconds, thumbnail = "")

    @Test fun exactMatchesAndNearMisses() {
        repeat(100) { n ->
            val title = "Трек $n"
            val track = ImportedTrack(title, "Группа, Гость", null, 180000L)
            assertTrue(matcher.yandexScore(track, song(title)) >= 0.92)
            for (wrong in listOf(song("Трек ${n + 1}"), song(title, "Гость"), song(title, "Другая группа"), song("$title (Remix)"),
                    song("$title (Live)"), song("$title (кавер)"), song(title, seconds = 210))) {
                assertEquals(0.0, matcher.yandexScore(track, wrong), 0.0)
            }
        }
    }

    @Test fun crossScriptNeedsDurationAndKeepsVersionChecks() {
        val track = ImportedTrack("Музыка", "Группа", null, 182000L)
        assertTrue(matcher.yandexScore(track, song("Gruppa - Muzyka (Official Audio)", "Gruppa - Topic")) >= 0.78)
        assertEquals(0.0, matcher.yandexScore(track, song("Muzyka (Cover)", "Gruppa")), 0.0)
        assertEquals(0.0, matcher.yandexScore(track.copy(durationMs = null), song("Muzyka", "Gruppa")), 0.0)
    }

    @Test fun accentsAndTopicSuffix() {
        val track = ImportedTrack("Ёлка", "Группа", null, 182000L)
        assertTrue(matcher.yandexScore(track, song("Елка", "Группа - Topic")) >= 0.78)
    }
}
