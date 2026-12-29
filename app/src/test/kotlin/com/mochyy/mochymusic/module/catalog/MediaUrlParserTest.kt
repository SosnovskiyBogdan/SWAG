package com.mochyy.mochymusic.module.catalog

import org.junit.Assert.*
import org.junit.Test
import com.mochyy.mochymusic.module.catalog.MediaUrlParser.ParsedUrl

class MediaUrlParserTest {
    @Test fun supportedRoutes() {
        val id = "abcd1234_X-"
        listOf("youtu.be/$id?t=3", "https://music.youtube.com/watch?list=z&v=$id",
            "m.youtube.com/live/$id", "youtube.com/shorts/$id/").forEach {
            assertEquals(ParsedUrl.Track(id), MediaUrlParser.parse(it))
        }
        assertEquals(ParsedUrl.Album("MPRE12"), MediaUrlParser.parse("music.youtube.com/browse/MPRE12"))
        assertEquals(ParsedUrl.Artist("UC123"), MediaUrlParser.parse("youtube.com/channel/UC123"))
        assertEquals(ParsedUrl.Playlist("PL_12"), MediaUrlParser.parse("youtube.com/playlist?list=PL_12"))
    }

    @Test fun rejectUnrelatedOrAmbiguousLinks() {
        listOf("evil.example/youtu.be/12345678901", "https://a@youtu.be/12345678901",
            "youtu.be/123456789012", "ftp://youtu.be/12345678901", "youtu.be/short",
            "youtube.com/watch?av=12345678901", "youtube.com/watch?v=12345678901&v=12345678902",
            "https://youtube.com.example/playlist?list=PL1").forEach { assertNull(it, MediaUrlParser.parse(it)) }
    }
}
