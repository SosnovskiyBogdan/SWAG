package com.mochyy.mochymusic.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mochyy.mochymusic.models.MediaMetadata
import com.mochyy.mochymusic.playback.saveLike
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LikePersistenceTest {
    @Test fun oneHundredWritesAndReopen() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "test-likes-" + UUID.randomUUID()
        fun open() = Room.databaseBuilder(context, InternalDatabase::class.java, name).build()
        val tracks = List(25) { MediaMetadata("test-$it", "Track $it", emptyList(), 180) }
        val expected = mutableSetOf<String>()
        try {
            val first = open()
            try {
                val db = MusicDatabase(first)
                db.insert(com.mochyy.mochymusic.db.entities.ImportSessionSong(42L, tracks.first().id, true, true))
                repeat(100) { index ->
                    val track = tracks[if (index < 75) index % 25 else (index - 75) % 13]
                    val desired = track.id !in expected
                    if (desired) expected.add(track.id) else expected.remove(track.id)
                    assertEquals(desired, db.saveLike(track, desired)?.liked)
                    assertNull(db.saveLike(track, desired))
                    if (index == 0) {
                        val link = db.importSessionSongs(42L).single()
                        assertEquals(false, link.liked)
                        assertEquals(false, link.addedToLibrary)
                    }
                    assertEquals(expected, db.likedSongsByCreateDateAsc().first().map { it.id }.toSet())
                }
            } finally { first.close() }
            val second = open()
            try {
                val db = MusicDatabase(second)
                assertEquals(expected, db.likedSongsByCreateDateAsc().first().map { it.id }.toSet())
            } finally { second.close() }
        } finally { context.deleteDatabase(name) }
    }
}
