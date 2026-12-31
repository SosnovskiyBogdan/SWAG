package com.mochyy.mochymusic.playback.queues

/** Keep provider order within a short window and carry recent artists across pages. */
internal class FlowOrder(
    private val recent: Set<String> = emptySet(),
    private val preferred: Set<String> = emptySet(),
    private val artistTaste: (String) -> Int = { 0 },
    private var discovery: Int? = null,
    private val familiar: Set<String> = emptySet(),
    private val taste: (String) -> Int = { 0 },
) {
    // A track station keeps the catalog's similarity ranking, even across pages.
    fun <T> related(items: List<T>, id: (T) -> String): List<T> =
        items.filter { item ->
            val key = id(item)
            key.isNotBlank() && seen.add(key)
        }

    var pairBonus: ((String, String) -> Int)? = null
    var previousId: String? = null
    private var quota = 50
    fun retune(percent: Int) {
        val target = percent.coerceIn(0, 100)
        if (discovery != target) {
            discovery = target
            quota = 50
        }
    }
    private val seen = linkedSetOf<String>()
    fun played(id: String) = id in seen
    private val artists = ArrayDeque<String>()
    private val frequency = HashMap<String, Int>()
    fun rememberArtist(artist: String) {
        val name = flowArtistKey(artist)
        artists.addFirst(name)
        frequency[name] = (frequency[name] ?: 0) + 1
        if (artists.size > 11) {
            val expired = artists.removeLast()
            val remaining = frequency.getValue(expired) - 1
            if (remaining == 0) frequency.remove(expired) else frequency[expired] = remaining
        }
    }

    private data class Candidate<T>(val item: T, val id: String, val artist: String, val penalty: Int, val stale: Boolean)

    fun <T> arrange(items: List<T>, id: (T) -> String, artist: (T) -> String): List<T> =
        page(items, Int.MAX_VALUE, id, artist)

    // Artists can arrive in whole albums. Stage one track per artist before the next
    // round so an artist beyond the scoring window can still play second.
    fun <T> page(items: List<T>, limit: Int, id: (T) -> String, artist: (T) -> String): List<T> {
        if (limit <= 0) return emptyList()
        val window = ArrayList<Candidate<T>>(18)
        val page = HashSet<String>()
        val rounds = ArrayList<MutableList<Candidate<T>>>()
        val counts = HashMap<String, Int>()
        val artistScores = HashMap<String, Int>()
        for (item in items) {
            val key = id(item)
            if (key.isBlank() || key in seen || !page.add(key)) continue
            val name = flowArtistKey(artist(item))
            val round = counts[name] ?: 0
            counts[name] = round + 1
            if (round == rounds.size) rounds.add(ArrayList())
            val affinity = taste(key).coerceIn(-10, 10)
            val penalty = (if (key in recent) 32 else 0) + (if (affinity <= -8) 23 else 0) -
                (if (key in preferred && affinity >= 0) 5 else 0) - affinity - artistScores.getOrPut(name) { artistTaste(name).coerceIn(-4, 4) }
            rounds[round].add(Candidate(item, key, name, penalty, key in recent || affinity <= -8))
        }
        // A large, homogeneous first page can otherwise hide the entire other category
        // behind the eighteen-track scoring window. Keep the artist rounds intact.
        val input = rounds.asSequence().flatMap { original ->
            // Keep the order stable within both groups. A full window of recent
            // songs must not hide a fresh artist further down the same round.
            val round = if (original.any { it.stale }) {
                val (fresh, stale) = original.partition { !it.stale }
                fresh + stale
            } else original
            val target = discovery
            if (target == null || round.size < 2) round else {
                val (known, new) = round.partition { it.id in familiar }
                blendDiscovery(known, new, target)
            }
        }.iterator()
        return buildList {
            while (size < limit) {
                while (window.size < 18 && input.hasNext()) window.add(input.next())
                if (window.isEmpty()) break
                val target = discovery?.coerceIn(0, 100)
                if (target != null) quota += target
                val wantNew = quota >= 100
                // Prefer a bridge when two candidates fit the current song equally well.
                // Only consult cached analysis for the first few alternatives.
                val pair = pairBonus
                val buffered = artists.firstOrNull()
                val best = window.indices.minBy { index ->
                    val candidate = window[index]
                    val distance = if (candidate.artist.isEmpty()) -1 else artists.indexOf(candidate.artist)
                    val mismatch = target != null && (candidate.id in familiar) == wantNew
                    val spacing = when {
                        candidate.artist.isEmpty() -> 6
                        distance < 0 -> 0
                        distance < 3 -> 450 - distance * 125
                        frequency.getValue(candidate.artist) >= 2 -> 90
                        distance == 3 -> 12
                        distance == 4 -> 5
                        else -> 0
                    }
                    val bonus = if (candidate.stale) 0 else previousId?.let { from ->
                        pairBonus?.invoke(from, candidate.id)?.coerceIn(-1, 6)
                    } ?: 0
                    var bridge = 0
                    if (pair != null && bonus >= 2 && index < 5 && spacing == 0) {
                        for (j in 0 until minOf(8, window.size)) {
                            val follow = window[j]
                            if (j == index || follow.stale || follow.artist.isBlank() || follow.artist == buffered || follow.artist == candidate.artist) continue
                            if (artists.indexOf(follow.artist) in 0..1) continue
                            if (pair(candidate.id, follow.id) >= 4) {
                                bridge = 2
                                break
                            }
                        }
                    }
                    index + candidate.penalty + (if (candidate.stale) 44 else 0) + (if (mismatch) 36 else 0) + spacing - bonus - bridge
                }
                val next = window.removeAt(best)
                // Pay for actual discoveries, including forced picks from single-category pages.
                if (target != null) quota = (quota - if (next.id in familiar) 0 else 100).coerceIn(-50, 150)
                add(next.item)
                previousId = next.id
                seen.add(next.id)
                if (seen.size > 400) seen.remove(seen.first())
                rememberArtist(next.artist)
            }
        }
    }
}

private val hiddenMarks = Regex("[\\u200B\\u200E\\u200F\\uFEFF\\u2060]")
private val uploadTag = Regex("""\s+(?:[-–—|]\s+)(?:official (?:music )?(?:video|audio)|lyrics? video|официальный клип|текст песни)$""")
private fun cleanCredit(s: String): String =
    java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC)
        .replace(hiddenMarks, "").replace('’', '\'').trim().lowercase().replace(spaces, " ")

private val edition = Regex("""(?i)\s*[\[(](?:official (?:music )?(?:video|audio|lyric video)|lyrics?(?: video)?|официальный (?:клип|текст)|официальное (?:видео|аудио)|текст песни|визуализатор|official visualizer|official music visualizer|lyric video|аудио версия)[\])]\s*""")
internal fun recordingKey(title: String, artist: String, fallback: String): String {
    var name = cleanCredit(title).replace(uploadTag, "").replace(edition, " ").trim().replace(spaces, " ")
    val credit = flowArtistKey(artist)
    if (credit.isNotEmpty() && name.startsWith(credit)) {
        val suffix = name.substring(credit.length)
        if (suffix.startsWith(" - ") || suffix.startsWith(" – ") || suffix.startsWith(" — ")) {
            name = suffix.drop(3).trim()
        }
    }
    return if (name.isEmpty() || credit.isEmpty()) fallback else "$credit|$name"
}

internal fun <T> blendDiscovery(known: List<T>, fresh: List<T>, percent: Int): List<T> = buildList {
    val familiar = known.iterator()
    val new = fresh.iterator()
    var quota = 50
    while (familiar.hasNext() || new.hasNext()) {
        quota += percent.coerceIn(0, 100)
        val discover = quota >= 100
        if (discover) quota -= 100
        add(if (new.hasNext() && (discover || !familiar.hasNext())) new.next() else familiar.next())
    }
}

private val channelSuffix = Regex("""(?:\s+(?:[-–—]\s*topic|official(?: artist channel)?|\(official\)))+$""")
private val spaces = Regex("""\s+""")

internal fun flowArtistKey(raw: String): String =
    cleanCredit(raw).replace(channelSuffix, "")

internal val flowScenarios = mapOf(
    3 to ("Спорт" to "энергичная музыка для тренировки"),
    4 to ("Ночь" to "ночной chill электронная музыка"),
    5 to ("За рулём" to "музыка в дорогу драйв"),
    6 to ("Грусть" to "грустные песни меланхолия"),
    9 to ("Утро" to "лёгкая бодрая утренняя музыка"),
    10 to ("Фокус" to "инструментальная музыка для концентрации без слов"),
    11 to ("Вечеринка" to "танцевальные хиты для вечеринки"),
    13 to ("Энергия" to "бодрые хиты энергичный поп и танцевальная электроника"),
    12 to ("Андеграунд" to "русский андеграунд альтернативный хип хоп"),
)

internal fun flowDiscoveryTarget(mode: Int, requested: Int) = when (mode) {
    1 -> 100
    2 -> 0
    else -> requested.coerceIn(0, 100)
}

// A small library gets one broad starting point alongside the chosen artists.
// Use the local clock only. No listening history or location is sent here.
internal fun flowTimeQuery(hour: Int) = when (hour) {
    in 6..10 -> "бодрая музыка для утра"
    in 11..16 -> "популярная музыка дня"
    in 17..21 -> "вечерний плейлист хиты"
    else -> "спокойная музыка для ночи"
}

internal fun tripSize(seconds: Int): Long = (if (seconds > 0) seconds else 210) * 44_000L
internal fun tripLimit(seconds: List<Int>, available: Long): Int {
    var remaining = available.coerceAtLeast(0L) - 128L * 1024 * 1024
    for ((i, duration) in seconds.withIndex()) {
        remaining -= tripSize(duration)
        if (remaining < 0) return i
    }
    return seconds.size
}

internal fun flowAllowed(explicit: Boolean, clean: Boolean, until: Long, now: Long) =
    (!clean || !explicit) && until <= now

internal fun resumeFlow(active: Boolean, playing: Boolean, selected: Int, previous: Int) =
    active && (playing || previous < 0 || selected == previous)

internal fun snoozeUntil(now: Long) = now + 7L * 86_400_000L

// Positive stamps are listens, negative stamps are early skips. Retain only the last day.
internal fun flowSignals(previous: List<Long>, delta: Int, now: Long): List<Long> {
    val events = previous.filter { kotlin.math.abs(it) in (now - 86_400_000L + 1)..now }
    return when (delta) {
        -4 -> events + (-now)
        2 -> events + now
        5 -> events + now + now
        else -> events
    }.takeLast(6)
}

internal fun flowCooling(events: List<Long>, now: Long): Boolean =
    events.count { it > 0 && now - it in 0L until 86_400_000L } >= 3 ||
        events.count { it < 0 && now + it in 0L until 21_600_000L } >= 2

internal fun flowReason(familiar: Boolean, liked: Boolean, artist: Boolean, affinity: Int, target: Int): String {
    val source = if (familiar) "Знакомый трек" else "Открытие из каталога"
    val signal = when {
        liked -> "есть в избранном"
        artist -> "исполнитель с положительной оценкой FLOW"
        affinity > 0 -> "учтены положительные реакции на трек"
        else -> "подобран по сходству с начальной песней"
    }
    return "$source · $signal. Цель подборки — ${target.coerceIn(0, 100)}% нового."
}

// Handle failure inside the child, before it can cancel the caller and sibling sources.
internal suspend fun <T> flowSource(load: suspend () -> List<T>): List<T> =
    try {
        load()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }

// A sparse catalog must not strand a session on its first station. Choose a second
// direction from another artist, preferring intentional choices over random hits.
internal fun <T> flowAnchors(
    candidates: List<T>, firstArtist: String, preferred: Set<String>, recent: Set<String>,
    id: (T) -> String, artist: (T) -> String, eligible: (T) -> Boolean,
): List<String> {
    val used = mutableSetOf("", flowArtistKey(firstArtist))
    return candidates.asSequence().filter(eligible)
        .filter { id(it).isNotBlank() && !id(it).startsWith("LOCAL_") }
        .sortedBy { (if (id(it) in preferred) 0 else 1) + (if (id(it) in recent) 2 else 0) }
        .distinctBy(id).filter { used.add(flowArtistKey(artist(it))) }
        .map(id).distinct().take(3).toList()
}

internal class FlowSkipWindow {
    private var last: Long? = null
    private val avoided = ArrayDeque<String>()
    fun clear() { last = null; avoided.clear() }
    fun skip(artist: String, now: Long): Set<String> {
        val paired = last?.let { now - it in 0..60000L } == true
        if (!paired) clear()
        last = now
        val key = flowArtistKey(artist)
        if (key.isNotEmpty()) { avoided.remove(key); avoided.addLast(key) }
        while (avoided.size > 3) avoided.removeFirst()
        return if (paired) avoided.toSet() else emptySet()
    }
}

internal fun <T> flowHasVariety(items: Collection<T>, artist: (T) -> String): Boolean =
    items.size >= 8 && items.asSequence().map { flowArtistKey(artist(it)) }
        .filter(String::isNotBlank).distinct().take(4).count() == 4

// Give the first unbuffered slot to another artist; keep all other relative ranks.
internal fun <T> afterSkips(items: List<T>, avoid: Set<String>, artist: (T) -> String): List<T> {
    val at = items.indexOfFirst {
        val key = flowArtistKey(artist(it))
        key.isNotBlank() && key !in avoid
    }
    if (at <= 0) return items
    return items.toMutableList().apply { add(0, removeAt(at)) }
}

// A tie-breaker only: never outweigh artist spacing, skips or the discovery quota.
internal fun flowPairBonus(from: Float?, to: Float?, keyDistance: Int?): Int {
    val harmonic = when (keyDistance) {
        0, 1 -> 2
        null, 2 -> 0
        else -> -1
    }
    if (from == null || to == null || from !in 40f..240f || to !in 40f..240f) return harmonic
    val ratio = to / from
    val drift = minOf(kotlin.math.abs(1f - ratio), kotlin.math.abs(1f - ratio * 2f), kotlin.math.abs(1f - ratio / 2f))
    return harmonic + when {
        drift <= .035f -> 4
        drift <= .075f -> 2
        else -> 0
    }
}

// Sample the head of each artist's list before a long album can occupy the reserve.
internal fun <T> flowReserve(items: List<T>, limit: Int, artist: (T) -> String): List<T> {
    if (items.size <= limit) return items
    val counts = hashMapOf<String,Int>()
    val rounds = arrayListOf<MutableList<T>>()
    for (item in items) {
        val key = flowArtistKey(artist(item))
        val n = counts[key] ?: 0
        if (n >= limit) continue
        counts[key] = n + 1
        if (n == rounds.size) rounds.add(arrayListOf())
        rounds[n].add(item)
    }
    return rounds.asSequence().flatten().take(limit).toList()
}
