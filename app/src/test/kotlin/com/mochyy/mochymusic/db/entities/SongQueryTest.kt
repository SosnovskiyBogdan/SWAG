package com.mochyy.mochymusic.db.entities

import org.junit.Assert.*
import org.junit.Test

class SongQueryTest {
    private fun match(q: String) = SongQuery.cached(q).matches(
        "Ёж в тумане", listOf("Иван", "Друг"), "Летняя ночь", "Рок", 2005,
        180, false, false, true, true, true, 0, "Music/Rock"
    )

    @Test fun fields() {
        assertTrue(match("трек:еж артист:друг альбом:\"летняя ночь\" жанр:РОК папка:music"))
        assertFalse(match("трек:иван"))
        assertFalse(match("артист:ночь"))
        assertFalse(match("альбом:туман"))
    }

    @Test fun combinedAndExcluded() {
        assertTrue(match(" ЕЖ  Друг\u00a0ночь -live -артист:петр"))
        assertFalse(match("еж -\"в тумане\""))
        assertFalse(match("\"еж тумане\""))
        assertTrue(match("\"ёж в"))
        assertTrue(match("   "))
    }

    @Test fun dates() {
        assertTrue(match("год:2005"))
        assertTrue(match("год:2000-2005"))
        assertFalse(match("год:2006-2009"))
        assertFalse(match("год:2005-1999"))
    }

    @Test fun length() {
        assertTrue(match("от:3 до:3"))
        assertFalse(match("до:2"))
        assertFalse(match("от:4"))
        assertFalse(match("от:abc"))
        assertFalse(match("до:99999999999999999999"))
    }

    @Test fun flags() {
        assertTrue(match("#лайк #файл #скачано #новые #аудио #без18+"))
        assertFalse(match("#видео"))
        assertFalse(match("#18+"))
        assertFalse(match("-#лайк"))
    }

    @Test fun unknownMetadata() {
        fun online(q: String) = SongQuery(q).matches("Song", emptyList(), null, null, null, -1, true, true)
        assertTrue(online("#видео #18+"))
        listOf("#новые", "#файл", "#скачано", "#лайк", "#без18+", "до:5", "год:2024").forEach {
            assertFalse(it, online(it))
        }
    }

    @Test fun longInput() {
        assertFalse(match("a\"".repeat(20000)))
    }
}
