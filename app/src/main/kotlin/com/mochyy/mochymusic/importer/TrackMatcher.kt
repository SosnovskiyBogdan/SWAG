// TrackMatcher.kt

package com.mochyy.mochymusic.importer

import com.mochyy.mochymusic.backend.CatalogBackend
import com.mochyy.mochymusic.module.catalog.SongItem
import com.mochyy.mochymusic.module.catalog.WatchEndpoint.Companion.MUSIC_VIDEO_TYPE_ATV
import com.mochyy.mochymusic.module.catalog.WatchEndpoint.Companion.MUSIC_VIDEO_TYPE_UGC
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** finds the youtube music song for a track from another service, scored on title, artist, length and album, a song beats a music video unless none is close, one matcher per import so repeats search once */
class TrackMatcher(
    private val matches: ImportMatches? = null,
    private val source: ImportSource = ImportSource.OTHER,
    private val library: (suspend (ImportedTrack) -> List<SongItem>)? = null,
) {
    // Keep speculative searches bounded even when several tracks need them.
    private val fallbackSlots = Semaphore(4)
    private val lookups = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    private val cache = HashMap<String, SongItem?>()

    /** a search result offered by "choose different version", with how well it fits the track */
    data class Candidate(val song: SongItem, val score: Double)

    suspend fun match(track: ImportedTrack): SongItem? {
        track.ytItem?.let { return it }
        track.videoId?.let { id ->
            return SongItem(
                id = id,
                title = track.title,
                artists = splitArtists(track.artist).map { com.mochyy.mochymusic.module.catalog.CatalogArtistRef(name = it, id = null) },
                album = null,
                duration = track.durationMs?.let { (it / 1000).toInt() }?.takeIf { it > 0 },
                thumbnail = track.thumbnailUrl ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            )
        }
        matches?.pinned(track)?.let { return it.pinnedSong() }

        if (source == ImportSource.YANDEX_MUSIC) matches?.cachedYandex(track)?.let { return it }
        val key = "${normalizeText(track.title)}|${track.album}|${track.isrc}|${normalizeText(track.artist)}|${track.durationMs}"
        // One lookup per recording per import, including concurrent duplicates.
        val lock = lookups.getOrPut(key) { Mutex() }
        val result = lock.withLock {
            synchronized(cache) { if (cache.containsKey(key)) return@withLock cache[key] }
            findBest(track)?.also { synchronized(cache) { cache[key] = it } }
        }
        if (result != null) matches?.remember(track, source, result)
        return result
    }

    /** writes the matches noted so far. called once per batch of tracks rather than per song */
    fun flush() {
        matches?.flush()
    }

    /** everything a search turns up for track, songs and videos, best fit first, what choose different version lists */
    suspend fun candidates(track: ImportedTrack): List<Candidate> {
        val query = searchQuery(track)
        val found = search(query, com.mochyy.mochymusic.module.catalog.SearchFilter.FILTER_SONG) + search(query, com.mochyy.mochymusic.module.catalog.SearchFilter.FILTER_VIDEO)
        return found.distinctBy { it.id }
            .map { Candidate(it, score(track, it)) }
            .sortedByDescending { it.score }
    }

    private suspend fun findBest(track: ImportedTrack): SongItem? {
        val query = searchQuery(track)
        if (source == ImportSource.YANDEX_MUSIC || track.sourceId?.startsWith("yandex:") == true) {
            return findYandex(track, query)
        }

        val songs = search(query, com.mochyy.mochymusic.module.catalog.SearchFilter.FILTER_SONG).map { it to score(track, it) }
        pick(track, songs, SONG_ACCEPT)?.let { return it }

        // ISRC lookup resolves cross-country & non-Latin title mismatches directly to official Topic/ATV recordings
        val isrc = track.isrc?.trim()?.takeIf { it.length >= 10 }
        if (isrc != null) {
            val byIsrc = search(isrc, com.mochyy.mochymusic.module.catalog.SearchFilter.FILTER_SONG).map { it to score(track, it) }
            pick(track, byIsrc, SONG_FALLBACK_ACCEPT)?.let { return it }

        }

        // Fallback query with album or raw unstripped title when localized/bracketed names prevented a match
        val altQuery = fallbackSearchQuery(track, query)
        val altSongs = if (altQuery != null) {
            search(altQuery, com.mochyy.mochymusic.module.catalog.SearchFilter.FILTER_SONG).map { it to score(track, it) }
        } else emptyList()
        pick(track, altSongs, SONG_ACCEPT)?.let { return it }

        // some tracks only exist as uploads/videos on youtube
        val videos = search(query, com.mochyy.mochymusic.module.catalog.SearchFilter.FILTER_VIDEO).map { it to score(track, it) }
        pick(track, videos, VIDEO_ACCEPT)?.let { return it }

        return pick(track, songs + altSongs, SONG_FALLBACK_ACCEPT)
    }

    private suspend fun findYandex(track: ImportedTrack, query: String): SongItem? {
        val primary = splitArtists(track.artist).firstOrNull() ?: return null
        val alternate = "$primary ${track.title}".trim()
        val isrc = track.isrc?.trim()?.takeIf { it.matches(Regex("[A-Za-z]{2}[A-Za-z0-9]{3}[0-9]{7}")) }
        val candidates = linkedMapOf<String, Pair<SongItem, Double>>()
        var answered = false
        suspend fun lookup(request: suspend () -> List<SongItem>): List<SongItem>? = try {
            withTimeoutOrNull(6000L) { request() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        fun collectSongs(songs: List<SongItem>?) {
            if (songs == null) return
            answered = true
            songs.forEach { if (it.id.isNotBlank()) candidates.getOrPut(it.id) { it to yandexScore(track, it) } }
        }
        fun best(threshold: Double) = candidates.values
            .maxByOrNull { it.second }?.takeIf { it.second >= threshold }?.first
        val filter = com.mochyy.mochymusic.module.catalog.SearchFilter.FILTER_SONG
        suspend fun filtered(text: String) = lookup {
            CatalogBackend.search(text, filter).getOrThrow().items.filterIsInstance<SongItem>()
        }
        if (library != null && !CatalogBackend.isAvailable.value) {
            collectSongs(library.invoke(track))
            return best(0.84) ?: throw CatalogSearchUnavailable()
        }
        collectSongs(filtered(query))
        best(0.92)?.let { return it }
        best(0.84)?.takeIf { normalizeTitle(track.title) == normalizeTitle(it.title) &&
            (track.durationMs == null || it.duration == null) }?.let { return it }

        // Only the caller merges candidates, preserving the original tie-breaking order.
        return coroutineScope {
            val retry = !answered || !alternate.equals(query, ignoreCase = true)
            val summary = async {
                fallbackSlots.withPermit {
                    lookup {
                        CatalogBackend.searchSummary(alternate).getOrThrow().summaries
                            .flatMap { it.items }.filterIsInstance<SongItem>()
                    }
                }
            }
            val other = if (retry) async {
                fallbackSlots.withPermit { filtered(alternate) }
            } else null
            collectSongs(summary.await())
            val confident = best(0.84)
            if (confident != null) {
                other?.cancel()
                return@coroutineScope confident
            }
            collectSongs(other?.await())
            best(0.78)?.let { return@coroutineScope it }
            if (library != null) {
                val fromLibrary = library.invoke(track).map { it to yandexScore(track, it) }.maxByOrNull { it.second }
                if (fromLibrary != null && fromLibrary.second >= 0.84) return@coroutineScope fromLibrary.first
            }
            // Only spend extra requests on misses. Never accept a result on ISRC alone.
            fallbackSlots.withPermit {
                if (isrc != null) collectSongs(filtered(isrc))
                if (best(0.78) == null) {
                    collectSongs(lookup {
                        CatalogBackend.search(alternate, com.mochyy.mochymusic.module.catalog.SearchFilter.FILTER_VIDEO)
                            .getOrThrow().items.filterIsInstance<SongItem>()
                    })
                }
                if (best(0.78) == null && !answered) {
                    kotlinx.coroutines.delay(750)
                    collectSongs(filtered(query))
                }
            }
            if (!answered || candidates.isEmpty()) throw CatalogSearchUnavailable()
            best(0.78)
        }
    }

    internal fun yandexScore(track: ImportedTrack, song: SongItem): Double {
        val artist = normalizeText(splitArtists(track.artist).firstOrNull().orEmpty())
        if (artist.isBlank()) return 0.0
        val names = song.artists.flatMap { listOf(it.name) + splitArtists(it.name) }
            .map { normalizeText(it).removeSuffix(" topic").removeSuffix(" official") }
        val credited = names.firstOrNull { sameWriting(artist, it) } ?: return 0.0
        val expected = normalizeTitle(track.title)
        val full = normalizeTitle(song.title)
        val actual = if (sameWriting(expected, full)) full else full.removePrefix("$credited ").trim()
        if (expected.filter { it.isDigit() } != actual.filter { it.isDigit() }) return 0.0
        val exact = sameWriting(expected, actual)
        if (expected.isBlank() || (!exact && (expected.length < 5 || similarity(expected, actual) < 0.86))) return 0.0
        val words = VERSION_WORDS + listOf("кавер", "ремикс", "минус", "караоке", "концерт", "замедленная", "ускоренная", "лайв", "nightcore", "slowed", "sped")
        val src = " ${normalizeText(track.title)} "
        val dst = " ${normalizeText(song.title)} "
        if (words.any { src.contains(" $it ") != dst.contains(" $it ") }) return 0.0
        val seconds = track.durationMs?.takeIf { it > 0 }?.div(1000.0)
        val length = song.duration?.takeIf { it > 0 }
        if (seconds != null && length != null && abs(seconds - length) > max(7.0, seconds * 0.04)) return 0.0
        val transliterated = artist.replace(" ", "") != credited.replace(" ", "") ||
            (exact && expected.replace(" ", "") != actual.replace(" ", ""))
        if (transliterated && (seconds == null || length == null || abs(seconds - length) > 4)) return 0.0
        // Score the verified artist/title pair, not a second comparison against an uploader suffix.
        val normalized = song.copy(title = if (exact) track.title else actual,
            artists = listOf(com.mochyy.mochymusic.module.catalog.CatalogArtistRef(artist, null)))
        return score(track, normalized) - if (transliterated) 0.06 else 0.0
    }

    private fun sameWriting(a: String, b: String): Boolean {
        val x = a.replace(" ", "")
        val y = b.replace(" ", "")
        if (x == y) return true
        if (min(x.length, y.length) < 3 || x.any { it in 'а'..'я' } == y.any { it in 'а'..'я' }) return false
        fun latin(value: String) = buildString {
            for (c in value) if (c in 'а'..'я') append(CYRILLIC[c - 'а']) else append(c)
        }
        return latin(x) == latin(y)
    }

    private fun fallbackSearchQuery(track: ImportedTrack, primary: String): String? {
        val raw = "${track.title} ${splitArtists(track.artist).firstOrNull().orEmpty()}".trim()
        if (!raw.equals(primary, ignoreCase = true) && raw.isNotBlank()) return raw
        val album = track.album?.trim()?.takeIf { it.isNotBlank() && !it.equals(track.title, ignoreCase = true) }
        if (album != null) return "${cleanTitleForSearch(track.title)} $album".trim()
        return null
    }

    /** best result at or above accept, looking first at ones within a few seconds of the track's length since live, sped-up or extended takes run a different length */
    internal fun pick(track: ImportedTrack, scored: List<Pair<SongItem, Double>>, accept: Double = SONG_ACCEPT): SongItem? {
        val sourceSeconds = track.durationMs?.takeIf { it > 0 }?.div(1000.0)
        if (sourceSeconds != null) {
            scored.filter { (song, _) -> song.duration?.let { abs(it - sourceSeconds) <= CLOSE_SECONDS } == true }
                .maxByOrNull { it.second }
                ?.takeIf { it.second >= accept }
                ?.let { return it.first }
        }
        return scored.maxByOrNull { it.second }?.takeIf { it.second >= accept }?.first
    }

    private fun searchQuery(track: ImportedTrack): String {
        val firstArtist = splitArtists(track.artist).firstOrNull().orEmpty()
        return "${cleanTitleForSearch(track.title)} $firstArtist".trim()
    }

    private suspend fun search(query: String, filter: com.mochyy.mochymusic.module.catalog.SearchFilter): List<SongItem> {
        repeat(3) { attempt ->
            try {
                val result = CatalogBackend.search(query, filter).getOrThrow()
                return result.items.filterIsInstance<SongItem>().take(10)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (attempt < 2) kotlinx.coroutines.delay(600L * (attempt + 1))
            }
        }
        return emptyList()
    }

    internal fun score(track: ImportedTrack, candidate: SongItem): Double {
        val targetTitle = normalizeTitle(track.title)
        val candidateTitle = normalizeTitle(candidate.title)
        var titleScore = similarity(targetTitle, candidateTitle)

        val targetArtists = splitArtists(track.artist).map(::normalizeText).filter { it.isNotEmpty() }
        val candidateArtists = candidate.artists.map { normalizeText(it.name) }.filter { it.isNotEmpty() }
        var artistScore = if (targetArtists.isEmpty()) 0.5 else targetArtists.maxOf { target ->
            candidateArtists.maxOfOrNull { similarity(target, it) } ?: 0.0
        }

        // videos are often titled "artist - title (official video)"
        if (artistScore < 0.6 && targetArtists.any { it.isNotEmpty() && candidateTitle.contains(it) }) {
            artistScore = 0.8
            titleScore = max(titleScore, similarity(targetTitle, targetArtists.fold(candidateTitle) { acc, a -> acc.replace(a, " ") }.trim()))
        }

        val durationScore = durationScore(track.durationMs, candidate.duration)

        // a remix/live/stage take the source didn't ask for is a different song, whole words on the raw titles since cleaning drops live markers and live is inside alive
        val rawTarget = " ${normalizeText(track.title)} "
        val rawCandidate = " ${normalizeText(candidate.title)} "
        val versionPenalty = VERSION_WORDS.count { word ->
            rawCandidate.contains(" $word ") != rawTarget.contains(" $word ")
        } * VERSION_PENALTY

        if (titleScore < MIN_TITLE) return 0.0
        // punish unrelated artists so homonymous songs don't pass on title and duration alone
        val artistMismatchPenalty = if (targetArtists.isNotEmpty() && candidateArtists.isNotEmpty() && artistScore < 0.2) 0.45 else 0.0
        return titleScore * 0.5 + artistScore * 0.25 + durationScore * 0.25 +
            albumScore(track.album, candidate.album?.name) + uploadScore(candidate) - versionPenalty - artistMismatchPenalty
    }

    /** small lift for the same album and a penalty for a live or tour album the source isn't on, live albums often title tracks plainly so the title alone can't tell */
    private fun albumScore(sourceAlbum: String?, candidateAlbum: String?): Double {
        if (candidateAlbum.isNullOrBlank()) return 0.0
        val candidate = " ${normalizeText(candidateAlbum)} "
        val source = " ${normalizeText(sourceAlbum.orEmpty())} "
        val liveAlbum = LIVE_ALBUM_WORDS.any { candidate.contains(" $it ") && !source.contains(" $it ") }
        if (liveAlbum) return -VERSION_PENALTY
        if (sourceAlbum.isNullOrBlank()) return 0.0
        return if (similarity(source.trim(), candidate.trim()) >= 0.8) 0.05 else 0.0
    }

    /** the artist's own audio (a "topic" track) is the album version; a fan upload often isn't */
    private fun uploadScore(candidate: SongItem): Double = when (candidate.musicVideoType) {
        MUSIC_VIDEO_TYPE_ATV -> 0.05
        MUSIC_VIDEO_TYPE_UGC -> -0.08
        null -> if (candidate.album != null) 0.05 else 0.0
        else -> 0.0
    }

    private fun durationScore(sourceMs: Long?, candidateSeconds: Int?): Double {
        if (sourceMs == null || sourceMs <= 0 || candidateSeconds == null || candidateSeconds <= 0) return 0.5
        val diff = abs(sourceMs / 1000.0 - candidateSeconds)
        return when {
            diff <= CLOSE_SECONDS -> 1.0
            diff <= 8 -> 0.6
            diff <= 20 -> 0.1
            diff <= 60 -> -0.3
            else -> -1.0
        }
    }

    companion object {
        private val CYRILLIC = listOf("a","b","v","g","d","e","zh","z","i","i","k","l","m","n","o","p",
            "r","s","t","u","f","kh","ts","ch","sh","shch","","y","","e","yu","ya")
        private const val SONG_ACCEPT = 0.62
        private const val VIDEO_ACCEPT = 0.7
        private const val SONG_FALLBACK_ACCEPT = 0.5
        private const val MIN_TITLE = 0.45

        /** within this many seconds of the source's length, a result is taken to be the same recording */
        const val CLOSE_SECONDS = 3.0
        private const val VERSION_PENALTY = 0.3

        private val VERSION_WORDS = listOf(
            "remix", "live", "instrumental", "inst", "acoustic", "karaoke", "cover", "sped up", "slowed",
            "nightcore", "reverb", "8d", "stage", "dance practice", "practice", "performance", "fancam",
            "concert", "rehearsal", "reaction", "1 hour", "hour", "loop", "extended",
            "japanese", "korean", "english", "chinese",
        )
        private val LIVE_ALBUM_WORDS = listOf("live", "tour", "concert", "unplugged", "session", "sessions")

        private val NOISE_IN_BRACKETS = Regex(
            "[(\\[][^)\\]]*\\b(feat|ft|with|remaster|remastered|version|edit|mono|stereo|deluxe|explicit|clean|bonus|from|official|audio|video|lyrics?|visuali[sz]er|hd|hq|4k)\\b[^)\\]]*[)\\]]",
            RegexOption.IGNORE_CASE,
        )
        private val DASH_SUFFIX = Regex(
            "\\s[-\u2013\u2014]\\s.*(remaster|version|edit|mono|stereo|mix\\b|from |live at|bonus).*$",
            RegexOption.IGNORE_CASE,
        )
        private val FEAT_TAIL = Regex("\\s(feat\\.?|ft\\.?|featuring)\\s.*$", RegexOption.IGNORE_CASE)
        private val ARTIST_SPLIT = Regex("\\s*(,|&|;|/|\\sx\\s|\\sand\\s|\\sfeat\\.?\\s|\\sft\\.?\\s|\\sfeaturing\\s|\\swith\\s)\\s*", RegexOption.IGNORE_CASE)
        private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
        private val MARKS = Regex("\\p{M}+")

        fun splitArtists(artist: String): List<String> =
            artist.replace('\u00A0', ' ').split(ARTIST_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }

        private fun cleanTitleForSearch(title: String): String =
            title.replace(NOISE_IN_BRACKETS, " ").replace(DASH_SUFFIX, "").replace(FEAT_TAIL, "").replace(Regex("\\s+"), " ").trim()
                .ifEmpty { title }

        fun normalizeTitle(title: String): String = normalizeText(cleanTitleForSearch(title))

        fun normalizeText(text: String): String {
            val folded = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKD).replace(MARKS, "")
            return folded.replace(NON_WORD, " ").trim()
        }

        /** best of token overlap and character edit distance, so both reordered words and scripts without spaces score fairly */
        fun similarity(a: String, b: String): Double {
            if (a.isEmpty() || b.isEmpty()) return 0.0
            if (a == b) return 1.0
            val tokensA = a.split(' ').toSet()
            val tokensB = b.split(' ').toSet()
            val intersection = tokensA.intersect(tokensB).size
            val jaccard = intersection.toDouble() / (tokensA.size + tokensB.size - intersection)
            val compactA = a.replace(" ", "")
            val compactB = b.replace(" ", "")
            val edit = 1.0 - levenshtein(compactA, compactB).toDouble() / max(compactA.length, compactB.length)
            // one title fully containing the other ("song" vs "song pt. 1") is close but not exact
            val containment = if (compactA.length >= 3 && compactB.length >= 3 &&
                (compactA.contains(compactB) || compactB.contains(compactA))
            ) 0.8 else 0.0
            return maxOf(jaccard, edit, containment)
        }

        private fun levenshtein(a: String, b: String): Int {
            if (a.length > 200 || b.length > 200) return max(a.length, b.length) - min(a.length, b.length)
            var prev = IntArray(b.length + 1) { it }
            var curr = IntArray(b.length + 1)
            for (i in 1..a.length) {
                curr[0] = i
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    curr[j] = minOf(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
                }
                val tmp = prev; prev = curr; curr = tmp
            }
            return prev[b.length]
        }
    }
}

internal class CatalogSearchUnavailable : Exception("Каталог не вернул треки. Проверьте сеть и поиск треков в SWAG, затем повторите импорт.")
