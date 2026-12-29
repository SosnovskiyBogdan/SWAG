package com.mochyy.mochymusic.module.catalog

/** generic link parser that recognizes external media urls passed into search or share intents */
object MediaUrlParser {
    sealed class ParsedUrl {
        abstract val id: String
        data class Track(override val id: String) : ParsedUrl()
        data class Artist(override val id: String) : ParsedUrl()
        data class Playlist(override val id: String) : ParsedUrl()
        data class Album(override val id: String) : ParsedUrl()
    }

    private val idPattern = Regex("[a-zA-Z0-9_-]{1,256}")
    private val hosts = setOf("youtube.com", "www.youtube.com", "music.youtube.com", "m.youtube.com", "youtu.be")

    fun isRecognizedUrl(text: String): Boolean = parse(text) != null

    fun parse(url: String): ParsedUrl? {
        val raw = url.trim()
        val uri = runCatching { java.net.URI(if ("://" in raw) raw else "https://$raw") }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (host !in hosts || uri.rawAuthority.lowercase() != host || uri.scheme.lowercase() !in setOf("http", "https")) return null
        val path = uri.rawPath.removePrefix("/").removeSuffix("/")
        fun param(key: String) = uri.rawQuery.orEmpty().split('&').singleOrNull { it.startsWith("$key=") }
            ?.substringAfter('=')?.takeIf(idPattern::matches)
        fun track(id: String?) = id?.takeIf { it.length == 11 && idPattern.matches(it) }?.let { ParsedUrl.Track(it) }
        if (host == "youtu.be") return track(path)
        if (path == "watch") return track(param("v"))
        if (path == "playlist") return param("list")?.let { ParsedUrl.Playlist(it) }
        val id = path.substringAfter('/', "").takeIf(idPattern::matches) ?: return null
        return when (path.substringBefore('/')) {
            "shorts", "live" -> track(id)
            "channel" -> ParsedUrl.Artist(id)
            "browse" -> when {
                id.startsWith("MPRE") && id.length > 4 -> ParsedUrl.Album(id)
                id.startsWith("UC") && id.length > 2 -> ParsedUrl.Artist(id)
                else -> null
            }
            else -> null
        }
    }

    fun extractTrackId(url: String): String? = (parse(url) as? ParsedUrl.Track)?.id
}
