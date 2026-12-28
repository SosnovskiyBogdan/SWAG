package com.mochyy.mochymusic.importer

import com.mochyy.mochymusic.module.catalog.CatalogArtistRef
import com.mochyy.mochymusic.module.catalog.SongItem
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class YandexLookupTest {
    private val matcher = TrackMatcher(source = ImportSource.YANDEX_MUSIC)
    private fun track(name: String, artist: String) = ImportedTrack(name, artist, null, 180000L)
    private fun row(t: ImportedTrack, artist: String = t.artist, title: String = t.title) =
        SongItem(id = t.title, title = title, artists = listOf(CatalogArtistRef(artist, null)),
            duration = 181, thumbnail = "")

    @Test fun stageNamesAndPunctuation() {
        assertEquals("Жду чуда 25/17", matcher.searchQuery(track("Жду чуда", "25/17")))
        assertEquals("За ней V $ X V PRINCE", matcher.searchQuery(track("За ней", "V $ X V PRINCE")))
        assertEquals(0.0, matcher.yandexScore(track("Жду чуда", "25/17"), row(track("Жду чуда", "25"))), 0.0)
    }

    @Test fun filteredResultNeedsOneRequest() = runBlocking {
        var requests = 0
        val t = track("Молчи", "кис-кис")
        val found = matcher.resolveYandex(t, online = true) { _, _ ->
            requests++
            listOf(row(t, "кис кис - Topic"))
        }
        assertEquals(t.title, found?.id)
        assertEquals(1, requests)
    }

    @Test fun providerWorksWithoutMainCatalog() = runBlocking {
        val t = track("Ты где?", "Вектор А")
        val found = matcher.resolveYandex(t, online = false, extra = { listOf(row(t)) }) { _, _ ->
            error("Main catalog is disabled")
        }
        assertEquals(t.title, found?.id)
    }

    @Test fun richerCreditsCanRepairSameId() = runBlocking {
        val t = track("Вороны", "Нервы")
        val found = matcher.resolveYandex(t, online = true) { kind, _ ->
            if (kind == TrackMatcher.Lookup.SUMMARY) listOf(row(t)) else listOf(row(t, "Сборник"))
        }
        assertEquals("Нервы", found?.artists?.first()?.name)
    }

    @Test fun labelUploadRequiresTitleCreditsAndDuration() {
        val t = track("Fire Man", "Miyagi & Эндшпиль")
        val song = row(t, "Label", "Miyagi & Эндшпиль — Fire Man (Official Audio)")
        assertTrue(matcher.yandexScore(t, song) >= 0.78)
        assertEquals(0.0, matcher.yandexScore(t, song.copy(duration = 200)), 0.0)
        assertEquals(0.0, matcher.yandexScore(t, row(t, "Label")), 0.0)
    }

    @Test fun fastFallbackCancelsStalledSummary() = runBlocking {
        val t = track("Половинка", "Танцы Минус")
        val found = withTimeout(2000L) {
            matcher.resolveYandex(t, online = true, extra = { listOf(row(t)) }) { kind, _ ->
                if (kind == TrackMatcher.Lookup.SUMMARY) awaitCancellation()
                emptyList()
            }
        }
        assertEquals(t.title, found?.id)
    }

    @Test fun knownLibraryMatchSkipsNetwork() = runBlocking {
        val t = track("Остаёмся дома", "Гарик Погорелов")
        val local = TrackMatcher(library = { listOf(row(t, title = "Остаемся дома")) })
        val found = local.resolveYandex(t, online = true) { _, _ -> throw AssertionError("Unexpected search") }
        assertEquals(t.title, found?.id)
    }
    @Test fun emptyResponseIsNotAnOutage() = runBlocking {
        assertNull(matcher.resolveYandex(track("Нет записи", "Экси"), online = true) { _, _ -> emptyList() })
    }

    @Test fun networkFailureIsRetryable() = runBlocking {
        val error = runCatching {
            matcher.resolveYandex(track("Нет сети", "Экси"), online = true) { _, _ -> throw java.io.IOException() }
        }.exceptionOrNull()
        assertTrue(error is CatalogSearchUnavailable)
    }

    @Test fun restoreMissingPositions() {
        val current = listOf("A", "local", "C", "B", "B")
        assertArrayEquals(intArrayOf(0, 1, 3, 2, 4), sourcePositions(current, listOf("A","B","C","absent")))
        val ids = List(2600) { it.toString() }
        val mixed = ids.filterIndexed { i, _ -> i % 350 != 0 } + ids.filterIndexed { i, _ -> i % 350 == 0 }
        assertArrayEquals(mixed.map { it.toInt() }.toIntArray(), sourcePositions(mixed, ids))
    }
}
