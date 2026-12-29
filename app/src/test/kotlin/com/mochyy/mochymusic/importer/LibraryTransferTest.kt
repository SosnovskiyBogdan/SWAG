package com.mochyy.mochymusic.importer

import com.mochyy.mochymusic.importer.transfer.BackupPolicy
import com.mochyy.mochymusic.importer.transfer.ProtectedBackup
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class LibraryTransferTest {
    @Test fun csvCharsetsDelimitersLineEndingsAndQuotes() {
        for (enc in listOf(Charsets.UTF_8, charset("windows-1251"))) {
            for (separator in listOf(",", ";", "\t")) {
                for (line in listOf("\r\n", "\n", "\r")) {
                    val raw = "Название${separator}Исполнитель${line}\"Снег, \"\"день\"\";\nночь\"${separator}Ёжик"
                    val parsed = parseImportCsv(raw.byteInputStream(enc).readImportCsv(), "A")
                    val song = parsed.playlists.getValue("A").single()
                    assertEquals("Снег, \"день\";\nночь", song.title)
                    assertEquals("Ёжик", song.artist)
                }
            }
        }
    }

    @Test fun malformedAndOversizedCsvRejected() {
        assertTrue(runCatching { parseImportCsv("Track,Artist\n\"unfinished,artist", "A") }.isFailure)
        assertTrue(runCatching { "1234".byteInputStream().readImportCsv(limit = 3) }.isFailure)
    }

    @Test fun missedRowsRoundTripWithDestinations() {
        val song = ImportedTrack("День, ночь", "А, Б", "Один", 180000)
        val rows = listOf(
            UnmatchedTrack(song, "Лето", 700, "Каталог недоступен"),
            UnmatchedTrack(song.copy(title = "Раньше"), "Лето", 6, "Ошибка поиска"),
            UnmatchedTrack(song, null, 2, "Нет совпадения"),
            UnmatchedTrack(song, null, 4, "Нет совпадения", libraryOnly = true)
        )
        val csv = writeMissedCsv(rows)
        assertTrue(csv.contains(",700,Каталог недоступен"))
        val parsed = parseImportCsv(csv, "A")
        assertEquals(song, parsed.likedSongs.single())
        assertEquals(song, parsed.librarySongs.single())
        assertEquals(listOf("Раньше", song.title), parsed.playlists.getValue("Лето").map { it.title })
    }

    @Test fun m3uEscapesLineBreaksAndRejectsUnsupportedLocations() {
        assertEquals("#EXTINF:120,А - Ёж День\nhttps://music.youtube.com/watch?v=abcde123456\n",
            playlistEntry("abcde123456", null, 120, "Ёж\nДень", "А"))
        assertNull(playlistEntry("x", "content://x\na", 1, "A", "B"))
        assertNull(playlistEntry("foreign:42", null, 1, "A", "B"))
    }

    @Test fun backupFilterExcludesCredentials() {
        listOf("cookie", "auth_token", "discordRefreshToken", "api_key", "WebDavPassword", "private_key",
            "oauth.json", "clientSecret", "LastFMSession", "Authorization").forEach {
            assertTrue(it, BackupPolicy.exclude(it, "placeholder"))
        }
        assertTrue(BackupPolicy.exclude("url", "https://example.org/?access_token=placeholder"))
        assertTrue(BackupPolicy.exclude("collection", setOf("Bearer placeholder")))
        assertFalse(BackupPolicy.exclude("flow_snooze", 120))
        assertFalse(BackupPolicy.exclude("profile", "Мой профиль"))
    }

    @Test fun compatibilityGuards() {
        assertTrue(BackupPolicy.supported(1, 1, 50, 50))
        assertFalse(BackupPolicy.supported(2, 1, 50, 50))
        assertFalse(BackupPolicy.supported(1, 1, 51, 50))
        assertFalse(BackupPolicy.supported(0, 1, 50, 50))
        assertFalse(BackupPolicy.supported(1, 1, 0, 50))
    }

    @Test fun protectedBackupRoundTripAndWrongPassword() {
        val original = ByteArray(320000) { (it % 127).toByte() }
        val password = java.util.UUID.randomUUID().toString().toCharArray()
        val out = ByteArrayOutputStream()
        ProtectedBackup.seal(original.inputStream(), out, password)
        val packed = out.toByteArray()
        val clear = ByteArrayOutputStream()
        assertTrue(runCatching { ProtectedBackup.open(packed.inputStream(), clear, password.reversedArray()) }.isFailure)
        assertEquals(0, clear.size())
        ProtectedBackup.open(packed.inputStream(), clear, password)
        assertArrayEquals(original, clear.toByteArray())
        clear.reset()
        assertTrue(runCatching { ProtectedBackup.open(packed.copyOf(packed.size - 1).inputStream(), clear, password) }.isFailure)
    }
}
