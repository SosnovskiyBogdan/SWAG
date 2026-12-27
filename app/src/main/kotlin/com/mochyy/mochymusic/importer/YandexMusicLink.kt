package com.mochyy.mochymusic.importer

import java.net.URI
import kotlinx.serialization.json.*

/** Only public catalog metadata. Share parameters and account credentials never leave the device. */
internal object YandexMusicLink {
    private val hosts = setOf("ru", "com", "by", "kz", "uz", "am", "az", "ge", "kg", "md", "tj", "tm")
        .map { "music.yandex.$it" }.toSet()
    private val userPlaylist = Regex("""users/([a-zA-Z0-9_@.-]{1,128})/playlists/(\d{1,20})""")
    private val playlist = Regex("""playlists?/(?:lk\.)?([a-zA-Z0-9_-]{1,100})""")
    private val album = Regex("""album/(\d{1,20})""")
    private val track = Regex("""(?:album/\d{1,20}/)?track/(\d{1,20})""")

    data class Source(val path: String, val url: String)

    fun source(url: String): Source? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.host?.lowercase() !in hosts || uri.userInfo != null || uri.port != -1 ||
            uri.scheme?.lowercase() !in setOf("http", "https")) return null
        val path = uri.path.trim('/')
        if (path.split('/').any { it == "." || it == ".." }) return null
        val api = when {
            userPlaylist.matches(path) -> path
            playlist.matches(path) -> "playlist/" + path.substringAfter('/')
            album.matches(path) -> "albums/" + path.substringAfter('/') + "/with-tracks"
            track.matches(path) -> "tracks/" + path.substringAfterLast('/')
            else -> return null
        }
        return Source(api, "https://${uri.host}/$path")
    }

    private fun JsonObject.text(name: String) =
        (get(name) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }

    private fun JsonObject.objects(name: String) =
        (get(name) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

    private fun cover(item: JsonObject): String? {
        val url = (item.text("coverUri") ?: (item["cover"] as? JsonObject)?.text("uri"))
            ?.removePrefix("https://")?.removePrefix("http://")?.replace("%%", "400x400") ?: return null
        return if (url.startsWith("avatars.yandex.net/") || url.startsWith("avatars.mds.yandex.net/"))
            "https://$url" else null
    }

    fun parse(source: Source, body: String): ParsedImport {
        val result = Json.parseToJsonElement(body).jsonObject["result"]
        val root = result as? JsonObject
        val isAlbum = source.path.startsWith("albums/")
        val rows: List<JsonElement> = when {
            isAlbum -> (root?.get("volumes") as? JsonArray).orEmpty().flatMap { (it as? JsonArray).orEmpty() }
            source.path.startsWith("tracks/") -> (result as? JsonArray).orEmpty()
            else -> (root?.get("tracks") as? JsonArray).orEmpty()
        }
        val songs = rows.mapNotNull { row ->
            val entry = row as? JsonObject ?: return@mapNotNull null
            val song = entry["track"] as? JsonObject ?: entry
            val title = song.text("title") ?: return@mapNotNull null
            val artists = song.objects("artists").ifEmpty { if (isAlbum) root?.objects("artists").orEmpty() else emptyList() }
                .mapNotNull { it.text("name") }.joinToString(", ")
            if (artists.isBlank()) return@mapNotNull null
            val disc = song.objects("albums").firstOrNull()
            ImportedTrack(
                title = song.text("version")?.takeUnless { title.contains(it, ignoreCase = true) }
                    ?.let { "$title ($it)" } ?: title, artist = artists,
                album = disc?.text("title") ?: if (isAlbum) root?.text("title") else null,
                durationMs = song.text("durationMs")?.toLongOrNull()?.takeIf { it > 0 },
                thumbnailUrl = cover(song) ?: disc?.let(::cover),
                sourceId = song.text("id")?.let { "yandex:track:$it" },
                isrc = song.text("isrc"),
            )
        }
        if (songs.isEmpty()) throw LinkImportException("Нет доступных треков. Проверьте публичность ссылки или выберите «Яндекс Музыка · CSV».")
        val name = root?.text("title") ?: songs.first().title
        val missing = maxOf(rows.size, root?.text("trackCount")?.toIntOrNull() ?: 0) - songs.size
        val art = root?.let(::cover) ?: songs.firstNotNullOfOrNull { it.thumbnailUrl }
        return ParsedImport(
            likedSongs = emptyList(),
            playlists = mapOf(name to songs),
            provider = ImportSource.YANDEX_MUSIC,
            playlistOrigins = mapOf(name to PlaylistOrigin(remoteUrl = source.url)),
            playlistCovers = if (art == null) emptyMap() else mapOf(name to art),
            warnings = if (missing > 0) listOf("Недоступно треков: $missing. Для полного переноса используйте CSV.") else emptyList(),
        )
    }
}
