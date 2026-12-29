// MochyCsvExporter.kt

package com.mochyy.mochymusic.importer

import com.mochyy.mochymusic.App
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.PlaylistEntity
import com.mochyy.mochymusic.db.entities.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** liked songs and library playlists as a csv mochy imports back exactly (rows carry the youtube id) and other tools can read (tunemymusic column names) */
object MochyCsvExporter {

    data class Summary(val likedSongs: Int, val playlists: Int, val playlistSongs: Int)

    suspend fun build(database: MusicDatabase): Pair<String, Summary> = withContext(Dispatchers.IO) {
        val rows = mutableListOf<CsvExportRow>()

        // newest first, which is the order an import re-creates
        val liked = database.likedSongsByCreateDateAsc().first().asReversed()
        liked.forEach { rows += it.toRow(playlistName = null) }

        val playlists = database.playlistsByNameAsc().first()
            .filterNot { it.playlist.id == PlaylistEntity.LIKED_PLAYLIST_ID || it.playlist.id == PlaylistEntity.DOWNLOADED_PLAYLIST_ID }
        val usedNames = HashSet<String>()
        var playlistSongs = 0
        playlists.forEach { playlist ->
            // two playlists with one name would merge on import; keep them apart
            var name = playlist.playlist.name.ifBlank { App.string(R.string.s3_untitled_playlist) }
            var suffix = 2
            while (!usedNames.add(name)) name = "${playlist.playlist.name} ($suffix)".also { suffix++ }

            val songs = database.playlistSongs(playlist.playlist.id).first().sortedBy { it.map.position }
            if (songs.isEmpty()) {
                rows += CsvExportRow(name, null, null, null, null, null, null)
            } else {
                songs.forEach { rows += it.song.toRow(playlistName = name) }
                playlistSongs += songs.size
            }
        }

        writeMochyCsv(rows) to Summary(liked.size, playlists.size, playlistSongs)
    }

    suspend fun exportPlaylists(database: MusicDatabase, output: java.io.OutputStream): Int = withContext(Dispatchers.IO) {
        var skipped = 0
        java.util.zip.ZipOutputStream(output.buffered()).use { zip ->
            fun write(index: Int, name: String, songs: List<Song>) {
                val safeName = name.map { if (it.isLetterOrDigit() || it in " _-") it else '_' }.joinToString("").take(80)
                zip.putNextEntry(java.util.zip.ZipEntry("$index-$safeName.m3u8"))
                val writer = zip.bufferedWriter(Charsets.UTF_8)
                writer.write("#EXTM3U\n")
                for (song in songs) {
                    val row = song.song
                    val entry = playlistEntry(row.id, row.localUri, row.duration, row.title, song.artists.joinToString(", ") { it.name })
                    if (entry == null) skipped++ else writer.write(entry)
                }
                writer.flush()
                zip.closeEntry()
            }
            write(0, "Понравившиеся", database.likedSongsByCreateDateAsc().first().asReversed())
            database.playlistsByNameAsc().first().forEachIndexed { index, p ->
                val id = p.playlist.id
                if (id != PlaylistEntity.LIKED_PLAYLIST_ID && id != PlaylistEntity.DOWNLOADED_PLAYLIST_ID) {
                    val songs = database.playlistSongs(id).first().sortedBy { it.map.position }
                    write(index + 1, p.playlist.name, songs.map { it.song })
                }
            }
        }
        skipped
    }

    private fun Song.toRow(playlistName: String?) = CsvExportRow(
        playlistName = playlistName,
        title = song.title,
        artist = artists.joinToString(", ") { it.name },
        album = album?.title ?: song.albumName,
        durationMs = song.duration.takeIf { it > 0 }?.times(1000L),
        // files on this phone have no youtube id; the import searches for those by name instead
        videoId = song.id.takeUnless { song.isLocal },
        thumbnailUrl = song.thumbnailUrl?.takeIf { it.startsWith("https://") },
    )
}
