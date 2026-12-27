package com.mochyy.mochymusic.importer

import org.junit.Assert.*
import org.junit.Test

class YandexMusicLinkTest {
    private fun source(path: String) = requireNotNull(YandexMusicLink.source("https://music.yandex.ru/$path"))
    private val first = """{"id":"11","title":"Север","artists":[{"name":"А"},{"name":"Б"}],"durationMs":152000}"""
    private val second = """{"id":12,"title":"Юг","artists":[{"name":"В"}]}"""

    @Test fun shareLinksUseOnlyCatalogIdentifiers() {
        val link = source("users/example.name/playlists/17?utm_source=share&token=test#tracks")
        assertEquals("users/example.name/playlists/17", link.path)
        assertFalse(link.url.contains("token"))
        assertEquals("playlist/lk.abc_1-2", source("playlists/lk.abc_1-2/").path)
        assertEquals("albums/14/with-tracks", source("album/14").path)
        assertEquals("tracks/55", source("album/14/track/55").path)
        assertEquals("tracks/55", source("track/55").path)
    }

    @Test fun invalidHostsAndPathsAreRejected() {
        for (url in listOf("https://music.yandex.ru.example.org/album/1",
            "https://music.yandex.ru@invalid.example/track/1",
            "https://music.yandex.ru/users/../playlists/1",
            "https://music.yandex.ru/artist/1", "https://music.yandex.ru/track/bad"))
            assertNull(YandexMusicLink.source(url))
    }

    @Test fun publicPlaylistPreservesOrderAndWarnsAboutMissingItems() {
        val source = source("users/test/playlists/9")
        val data = YandexMusicLink.parse(source, """{"result":{"title":"Город","trackCount":3,"tracks":[{"track":$first},{"id":1},{"track":$second}]}}""")
        val tracks = data.playlists.getValue("Город")
        assertEquals(listOf("Север","Юг"), tracks.map { it.title })
        assertEquals("А, Б", tracks.first().artist)
        assertEquals(152000L, tracks.first().durationMs)
        assertEquals("yandex:track:12", tracks.last().sourceId)
        assertEquals(ImportSource.YANDEX_MUSIC, data.provider)
        assertEquals(source.url, data.playlistOrigins.getValue("Город").remoteUrl)
        assertTrue(data.warnings.single().contains("1"))
    }

    @Test fun multiDiscAlbumPreservesOrder() {
        val data = YandexMusicLink.parse(source("album/1"), """{"result":{"title":"Времена","volumes":[[$first],[$second]]}}""")
        assertEquals(listOf("Север","Юг"), data.playlists.getValue("Времена").map { it.title })
        assertEquals("Времена", data.playlists.getValue("Времена").last().album)
    }

    @Test fun singleTrackUsesMetadata() {
        val data = YandexMusicLink.parse(source("track/11"), """{"result":[$first]}""")
        assertEquals(1, data.totalSongs)
        assertEquals("Север",data.playlists.keys.single())
    }

    @Test(expected = LinkImportException::class)
    fun noEmptyImportOnDeniedAccess() {
        YandexMusicLink.parse(source("playlists/example"), """{"error":{"name":"forbidden"}}""")
    }

    @Test fun russianCsvWithQuotedSeparator() {
        val csv = "Название;Исполнитель;Альбом;Длительность;Плейлист\n\"День; ночь\";Автор;Сборник;3:20;Дорога"
        val song = parseImportCsv(csv, "Файл").playlists.getValue("Дорога").single()
        assertEquals("День; ночь", song.title)
        assertEquals(200000L, song.durationMs)
        assertEquals("Автор", song.artist)
    }
}
