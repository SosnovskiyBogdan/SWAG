// CsvImport.kt

package com.mochyy.mochymusic.importer

import com.mochyy.mochymusic.App
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.utils.youtubeIdOrNull

/** reads playlist csvs from tunemymusic, exportify and mochy's own export, columns are found by header name so order doesn't matter */
fun parseImportCsv(
    text: String,
    fallbackPlaylistName: String? = null,
): ParsedImport {
    val fallbackName = fallbackPlaylistName ?: runCatching { App.string(R.string.s3_imported_playlist_fallback) }
        .getOrDefault("Imported playlist")
    val rows = parseCsvRows(text).filter { row -> row.any { it.isNotBlank() } }
    if (rows.isEmpty()) return ParsedImport(emptyList(), emptyMap())

    val header = rows.first().map { normalizeHeader(it) }
    fun column(vararg names: String): Int = names.firstNotNullOfOrNull { name ->
        header.indexOf(normalizeHeader(name)).takeIf { it >= 0 }
    } ?: -1

    val titleIdx = column("Название трека", "Название", "Трек", "Песня", "Track name", "Track", "Title", "Song", "Song name", "Name")
    val artistIdx = column("Исполнитель", "Исполнители", "Артист", "Автор", "Artist name", "Artist name(s)", "Artist", "Artists", "Artist names")
    val albumIdx = column("Альбом", "Название альбома", "Album", "Album name", "Album title")
    val playlistIdx = column("Плейлист", "Название плейлиста", "Playlist name", "Playlist")
    val typeIdx = column("Type", "Тип")
    val durationMsIdx = column("Длительность (мс)", "Duration (ms)", "Duration ms", "Track duration (ms)")
    val durationIdx = column("Длительность", "Продолжительность", "Duration", "Length", "Time")
    val videoIdIdx = column("Video ID", "YouTube ID", "VideoId")
    val thumbnailIdx = column("Thumbnail", "Thumbnail URL")
    if (titleIdx < 0) return ParsedImport(emptyList(), emptyMap())

    val liked = mutableListOf<ImportedTrack>()
    val library = mutableListOf<ImportedTrack>()
    val playlists = linkedMapOf<String, MutableList<ImportedTrack>>()

    for (row in rows.drop(1)) {
        fun cell(idx: Int): String? = idx.takeIf { it >= 0 }?.let { row.getOrNull(it)?.trim() }?.takeIf { it.isNotEmpty() }

        val type = cell(typeIdx)?.lowercase()
        val isLiked = type == "мне нравится" || type == "избранное" || type == "favorite" || type == "favorites" || type == "liked" || type == "liked songs"
        // tunemymusic also lists albums/artists the user follows; only songs are importable
        if (type != null && type != "library" && !isLiked && type != "плейлист" && type != "трек" && type != "песня" && type != "playlist" && type != "track" && type != "song") continue

        val playlistName = cell(playlistIdx) ?: fallbackName
        val title = cell(titleIdx)
        if (title == null) {
            // a playlist row with no track keeps an empty playlist from a mochy export
            if (!isLiked && playlistIdx >= 0 && cell(playlistIdx) != null) playlists.getOrPut(playlistName) { mutableListOf() }
            continue
        }
        val videoId = youtubeIdOrNull(cell(videoIdIdx))
        val artist = cell(artistIdx).orEmpty()
        // without an artist, search is a guess - only keep those rows when the exact id is known
        if (artist.isEmpty() && videoId == null) continue

        val track = ImportedTrack(
            title = title,
            artist = artist,
            album = cell(albumIdx),
            durationMs = cell(durationMsIdx)?.toLongOrNull() ?: cell(durationIdx)?.let(::parseDurationMs),
            videoId = videoId,
            thumbnailUrl = cell(thumbnailIdx)?.takeIf { it.startsWith("https://") },
        )
        if (type == "library") library.add(track) else if (isLiked) liked.add(track) else playlists.getOrPut(playlistName) { mutableListOf() }.add(track)
    }

    return ParsedImport(liked, playlists, librarySongs = library)
}

/** kept for the setup wizard, which only ever offered tunemymusic files */
fun parseTuneMyMusicCsv(text: String): ParsedImport = parseImportCsv(text)

/** one row of a mochy export; playlistName is null for liked songs */
data class CsvExportRow(
    val playlistName: String?,
    val title: String?,
    val artist: String?,
    val album: String?,
    val durationMs: Long?,
    val videoId: String?,
    val thumbnailUrl: String?,
)

fun writeMochyCsv(rows: List<CsvExportRow>): String = buildString {
    appendCsvLine(listOf("Type", "Playlist name", "Track name", "Artist name", "Album", "Duration (ms)", "Video ID", "Thumbnail"))
    for (row in rows) {
        appendCsvLine(
            listOf(
                if (row.playlistName == null) "Favorite" else "Playlist",
                row.playlistName.orEmpty(),
                row.title.orEmpty(),
                row.artist.orEmpty(),
                row.album.orEmpty(),
                row.durationMs?.takeIf { it > 0 }?.toString().orEmpty(),
                row.videoId.orEmpty(),
                row.thumbnailUrl.orEmpty(),
            )
        )
    }
}

private fun normalizeHeader(name: String): String =
    name.removePrefix("﻿").trim().lowercase().replace(Regex("[\\s_]+"), " ")

/** "3:25", "1:02:03" or plain seconds */
private fun parseDurationMs(text: String): Long? {
    val parts = text.split(':').map { it.trim().toLongOrNull() ?: return null }
    val seconds = when (parts.size) {
        1 -> parts[0]
        2 -> parts[0] * 60 + parts[1]
        3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
        else -> return null
    }
    return (seconds * 1000).takeIf { it > 0 }
}

private fun StringBuilder.appendCsvLine(fields: List<String>) {
    fields.forEachIndexed { index, field ->
        if (index > 0) append(',')
        if (field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            append('"').append(field.replace("\"", "\"\"")).append('"')
        } else {
            append(field)
        }
    }
    append("\r\n")
}

private fun parseCsvRows(text: String): List<List<String>> {
    val content = text.removePrefix("﻿")
    val headerLine = content.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
    val separators = linkedMapOf(',' to 0, ';' to 0, '\t' to 0)
    var quoted = false
    for (c in headerLine) {
        if (c == '"') quoted = !quoted
        if (!quoted && c in separators) separators[c] = separators.getValue(c) + 1
    }
    val delimiter = separators.maxBy { it.value }.key
    val rows = mutableListOf<List<String>>()
    var row = mutableListOf<String>()
    val field = StringBuilder()
    var inQuotes = false
    var i = 0

    fun endField() {
        row.add(field.toString())
        field.clear()
    }

    fun endRow() {
        endField()
        rows.add(row)
        row = mutableListOf()
    }

    while (i < content.length) {
        val c = content[i]
        if (inQuotes) {
            when {
                c == '"' && i + 1 < content.length && content[i + 1] == '"' -> {
                    field.append('"')
                    i++
                }
                c == '"' -> inQuotes = false
                else -> field.append(c)
            }
        } else {
            when (c) {
                '"' -> inQuotes = true
                delimiter -> endField()
                '\r' -> {
                    endRow()
                    if (content.getOrNull(i + 1) == '\n') i++
                }
                '\n' -> endRow()
                else -> field.append(c)
            }
        }
        i++
    }
    require(!inQuotes) { "В CSV не закрыты кавычки" }
    if (field.isNotEmpty() || row.isNotEmpty()) endRow()

    return rows
}

/** Document providers can omit or under-report size. Bound the actual stream as well. */
internal fun java.io.InputStream.readImportCsv(limit: Int = 40 * 1024 * 1024): String {
    val bytes = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16384)
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        require(n <= limit - bytes.size()) { "CSV слишком большой" }
        bytes.write(buffer, 0, n)
    }
    val raw = bytes.toByteArray()
    return try {
        raw.decodeToString(throwOnInvalidSequence = true)
    } catch (_: java.nio.charset.CharacterCodingException) {
        raw.toString(charset("windows-1251"))
    }
}

internal fun writeMissedCsv(misses: List<UnmatchedTrack>): String = buildString {
    append('\uFEFF')
    appendCsvLine(listOf("Type", "Playlist name", "Track name", "Artist name", "Album", "Duration (ms)", "Позиция", "Причина"))
    misses.sortedWith(compareBy({ it.playlistName }, { it.libraryOnly }, { it.position })).forEach { miss ->
        val song = miss.track
        val type = when {
            miss.libraryOnly -> "Library"
            miss.playlistName == null -> "Favorite"
            else -> "Playlist"
        }
        appendCsvLine(listOf(type, miss.playlistName.orEmpty(), song.title, song.artist, song.album.orEmpty(),
            song.durationMs?.toString().orEmpty(), miss.position.toString(), miss.reason))
    }
}

private val videoKey = Regex("[A-Za-z0-9_-]{11}")
internal fun playlistEntry(id: String, local: String?, duration: Int, title: String, artist: String): String? {
    val location = when {
        local != null -> local.takeIf { it.startsWith("content://") || it.startsWith("file://") } ?: return null
        videoKey.matches(id) -> "https://music.youtube.com/watch?v=$id"
        else -> return null
    }
    if (location.any { it.isISOControl() } || '?' in location && local != null) return null
    val label = "$artist - $title".replace('\r', ' ').replace('\n', ' ')
    return "#EXTINF:${duration.takeIf { it > 0 } ?: -1},$label\n$location\n"
}
