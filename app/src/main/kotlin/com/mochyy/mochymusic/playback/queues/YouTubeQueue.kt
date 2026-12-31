// YouTubeQueue.kt

package com.mochyy.mochymusic.playback.queues

import androidx.media3.common.MediaItem
import com.mochyy.mochymusic.backend.CatalogBackend
import com.mochyy.mochymusic.module.catalog.SongItem
import com.mochyy.mochymusic.module.catalog.WatchEndpoint
import com.mochyy.mochymusic.module.catalog.NextResult
import com.mochyy.mochymusic.extensions.toMediaItem
import com.mochyy.mochymusic.extensions.metadata
import com.mochyy.mochymusic.models.MediaMetadata
import com.mochyy.mochymusic.utils.AiMusicFilter
import com.mochyy.mochymusic.utils.RecommendationFilter
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

class YouTubeQueue(
    private var endpoint: WatchEndpoint,
    override val preloadItem: MediaMetadata? = null,
    private val flowRecent: Set<String>? = null,
    private val preferred: Set<String> = emptySet(),
    private val novelty: Int? = null,
    private val familiar: Set<String> = emptySet(),
    private val cleanFlow: Boolean = false,
    private val reserve: List<MediaMetadata> = emptyList(),
) : Queue {
    internal val session = if (flowRecent != null && preloadItem != null) FlowSession(preloadItem.id, familiar, novelty ?: 40) else null
    internal var warmTempos: ((List<String>) -> Unit)? = null
    private val flow = isSongRadioEndpoint(endpoint)
    private var order = newOrder()

    private fun newOrder() = if (flowRecent == null) FlowOrder()
        else FlowOrder(flowRecent, preferred, FlowTaste::artistWeight, novelty, familiar, FlowTaste::weight)

    private val versions = linkedSetOf<String>()
    private val pending = linkedMapOf<String, MediaItem>()
    private val probes = ArrayDeque<String>()
    private val queried = linkedSetOf<String>()
    private var triedHome = false
    private var hideExplicit = false
    private var hideVideo = false
    internal fun flowFilters(explicit: Boolean, video: Boolean) {
        hideExplicit = explicit
        hideVideo = video
    }

    private fun MediaItem.credit() = metadata?.artists?.firstOrNull()?.name.orEmpty()
    private fun MediaItem.recording() = recordingKey(metadata?.title.orEmpty(), credit(), mediaId)

    private fun accept(item: MediaItem): Boolean {
        val m = item.metadata ?: return false
        return item.mediaId.isNotBlank() && !(hideVideo && m.isVideoSong) &&
            flowAllowed(m.explicit, cleanFlow || hideExplicit, FlowTaste.mutedUntil(item.mediaId), System.currentTimeMillis()) &&
            !FlowTaste.cooling(item.mediaId) && !FlowTaste.blocked(m.artists.map { it.name }) &&
            !RecommendationFilter.unwanted(item) && !(AiMusicFilter.isOn && AiMusicFilter.looksAi(item))
    }

    private fun offer(items: List<MediaItem>) {
        val keys = pending.values.mapTo(hashSetOf()) { it.recording() }
        for (item in items) {
            if (pending.size >= 300) break
            if (item.mediaId in pending || !accept(item)) continue
            val recording = item.recording()
            if (recording !in versions && keys.add(recording)) pending[item.mediaId] = item
        }
    }

    private fun diverse() = flowHasVariety(pending.values.toList()) { it.credit() }
    private var pagesFromStation = 0

    private suspend fun <T> source(timeout: Long, load: suspend () -> T?): T? =
        flowSource { listOfNotNull(kotlinx.coroutines.withTimeoutOrNull(timeout) { load() }) }.firstOrNull()

    private suspend fun station(id: String): NextResult? = source(2400L) {
        CatalogBackend.next(radioWatchEndpoint(id)).getOrNull()
    }

    // Only the personal mix uses the reserve. A normal track station retains its exact provider order.
    private val pageLock = Mutex()
    private suspend fun personalPage(initial: Boolean): List<MediaItem> = pageLock.withLock {
        loadPersonalPage(initial)
    }

    private suspend fun loadPersonalPage(initial: Boolean): List<MediaItem> {
        val seed = preloadItem ?: return emptyList()
        if (initial) {
            pending.clear()
            versions.clear()
            probes.clear()
            queried.clear()
            continuation = null
            triedHome = false
            order = newOrder().also { it.pairBonus = session?.pairBonus }
            val first = seed.toMediaItem()
            versions.add(first.recording())
            order.arrange(listOf(first), { it.mediaId }, { it.credit() })
            pagesFromStation = 0
            if (seed.localUri == null && !seed.id.startsWith("LOCAL_")) probes.add(seed.id)
            probes.addAll(flowAnchors(reserve, first.credit(), preferred, flowRecent.orEmpty(),
                { it.id }, { it.artists.firstOrNull()?.name.orEmpty() },
                { it.localUri == null && FlowTaste.weight(it.id) > -4 && accept(it.toMediaItem()) }))
            if (probes.isEmpty()) reserve.firstOrNull {
                it.localUri == null && !it.id.startsWith("LOCAL_") && accept(it.toMediaItem())
            }?.let { probes.add(it.id) }
            val sample = flowReserve(reserve.filterNot { it.id == seed.id }, 160) { it.artists.firstOrNull()?.name.orEmpty() }
            offer(sample.map { it.toMediaItem() })
        }
        pending.entries.removeAll { !accept(it.value) }
        val online = !com.mochyy.mochymusic.utils.OfflineMode.isOn
        var related: com.mochyy.mochymusic.module.catalog.BrowseEndpoint? = null
        // Start from a ready mixed library without waiting on catalog IO. Refill
        // while there is still a page left, and retire repetitive continuations.
        val target = session?.discovery ?: novelty ?: 40
        val requiredNew = (target * 12 + 50) / 100
        val newCount = pending.keys.count { it !in familiar }
        val ready = diverse() && newCount >= requiredNew &&
            (pending.size - newCount >= 12 - requiredNew || familiar.isEmpty())
        if (online && (!ready || (!initial && pending.size < 20))) {
            val token = continuation?.takeUnless { pagesFromStation >= 2 && probes.isNotEmpty() }
            val probe = if (token == null) probes.removeFirstOrNull() else null
            val backup = if (probe != null && (!diverse() || (initial && target >= 40))) {
                probes.removeFirstOrNull()
            } else null
            if (token != null || probe != null) {
                val (result, extra) = coroutineScope {
                    val parallel = backup?.let { async { station(it) } }
                    val main = if (probe != null) station(probe) else source(2400L) {
                        CatalogBackend.next(endpoint, token).getOrNull()
                    }
                    main to parallel?.await()
                }
                if (probe != null) queried.add(probe)
                if (backup != null) queried.add(backup)
                while (queried.size > 400) queried.remove(queried.first())
                fun useful(page: NextResult?): Int = page?.items.orEmpty().take(70)
                    .distinctBy { it.id }.count { it.id !in pending && !order.played(it.id) && accept(it.toMediaItem()) }
                val primary = if (useful(extra) > useful(result)) extra else result ?: extra
                pagesFromStation = if (probe != null) 1 else pagesFromStation + 1
                continuation = primary?.continuation?.takeIf { it != token }
                if (primary != null) {
                    related = primary.relatedEndpoint
                    endpoint = primary.endpoint
                    if (primary.chips.isNotEmpty()) lastQueueChips = primary.chips
                    val main = flowReserve(result?.items.orEmpty(), 70) { it.artists.firstOrNull()?.name.orEmpty() }
                    val other = flowReserve(extra?.items.orEmpty(), 70) { it.artists.firstOrNull()?.name.orEmpty() }
                    val mixed = blendDiscovery(main, other, 50).map { it.toMediaItem() }
                    val existing = pending.values.toList()
                    pending.clear()
                    offer(blendDiscovery(existing, mixed, 50))
                }
            }
        }
        if (!diverse() && online && !triedHome) {
            triedHome = true
            val more = source(2400L) {
                CatalogBackend.home().getOrNull()?.sections.orEmpty().filterNot { it.isSpeedDial }
                    .flatMap { it.items.filterIsInstance<SongItem>() }.take(90).map { it.toMediaItem() }
            }
            offer(more.orEmpty())
        }
        if (!diverse() && online) related?.let { tab ->
            offer(source(2000L) {
                CatalogBackend.related(tab).getOrNull()?.songs.orEmpty().take(50).map { it.toMediaItem() }
            }.orEmpty())
        }
        if (pending.size < 2 && online && probes.isNotEmpty()) {
            val retry = probes.removeFirst()
            queried.add(retry)
            while (queried.size > 400) queried.remove(queried.first())
            station(retry)?.let { fresh ->
                endpoint = fresh.endpoint
                continuation = fresh.continuation
                pagesFromStation = 1
                offer(fresh.items.take(70).map { it.toMediaItem() })
            }
        }
        // Personal page loads run on IO; use only tempo headers, never decode audio.
        val ids = listOfNotNull(order.previousId) + flowReserve(pending.values.toList(), 24) { it.credit() }.map { it.mediaId }
        flowSource { warmTempos?.invoke(ids); emptyList<Unit>() }
        return takePersonal()
    }

    private fun takePersonal(): List<MediaItem> {
        session?.let { order.retune(it.discovery) }
        pending.entries.removeAll { !accept(it.value) }
        val candidates = pending.values.toList()
        val page = order.page(candidates, if (diverse()) 12 else 5, { it.mediaId }, { it.credit() })
        for (item in page) {
            versions.add(item.recording())
            if (versions.size > 400) versions.remove(versions.first())
            if (!item.mediaId.startsWith("LOCAL_") && item.metadata?.localUri == null &&
                item.mediaId !in queried && item.mediaId !in probes && FlowTaste.weight(item.mediaId) > -4
            ) probes.addLast(item.mediaId)
        }
        while (probes.size > 36) probes.removeFirst()
        pending.entries.removeAll { it.value.recording() in versions || order.played(it.key) }
        return page
    }

    internal suspend fun personalFallback(items: List<MediaItem>): List<MediaItem> = pageLock.withLock {
        offer(items)
        takePersonal()
    }

    private fun arrange(items: List<MediaItem>) = order.related(items) { it.mediaId }

    private var continuation: String? = null
    private var failedPageLoads = 0

    @Volatile
    var lastQueueChips: List<com.mochyy.mochymusic.module.catalog.QueueChip> = emptyList()
        private set

    override val isSongRadio: Boolean get() = flow || isSongRadioEndpoint(endpoint)

    override suspend fun getInitialStatus(): Queue.Status {
        return withContext(IO) {
            if (session != null) {
                val tail = personalPage(initial = true)
                return@withContext Queue.Status("FLOW", listOfNotNull(preloadItem?.toMediaItem()) + tail, 0)
            }
            val seedId = preloadItem?.id ?: endpoint.videoId
            if (seedId != null && seedId.startsWith("LOCAL_")) {
                val localItem = preloadItem?.toMediaItem()
                return@withContext Queue.Status(
                    title = preloadItem?.title,
                    items = listOfNotNull(localItem),
                    mediaItemIndex = 0,
                )
            }

            var lastException: Throwable? = null

            for (attempt in 0..MAX_RETRIES) {
                try {
                    var nextResult = CatalogBackend.next(endpoint, continuation).getOrThrow()

                    // a bare video id endpoint or a signed out session often returns just the song itself, even with a continuation that yields nothing similar, so with one item or less always upgrade to the song's radio station
                    if (nextResult.items.size <= 1) {
                        radioEndpoint()?.let { radio ->
                            CatalogBackend.next(radio).getOrNull()
                                ?.takeIf { it.items.size > nextResult.items.size }
                                ?.let { nextResult = it }
                        }
                    }

                    // the other way round, if the radio itself came back with one song or less try the bare video id which can resolve via the automix preview before falling back to related and artist songs
                    if (nextResult.items.size <= 1 && isSongRadioEndpoint(endpoint) && seedId != null) {
                        CatalogBackend.next(WatchEndpoint(videoId = seedId)).getOrNull()
                            ?.takeIf { it.items.size > nextResult.items.size }
                            ?.let { nextResult = it }
                    }

                    val mix = flow || isMix()
                    endpoint = nextResult.endpoint
                    continuation = nextResult.continuation
                    if (nextResult.chips.isNotEmpty()) {
                        lastQueueChips = nextResult.chips
                    }
                    var items = nextResult.items.map { it.toMediaItem() }
                    var index = nextResult.currentIndexFor(seedId)

                    // if youtube's radio or up next still gave one track or less, fill in similar songs from the related tab and as a last resort the artist's tracks so radio never stalls
                    if (mix && items.size <= 1 && seedId != null) {
                        val extra = fallbackSimilarItems(seedId, nextResult.relatedEndpoint)
                        if (extra.isNotEmpty()) {
                            val seed = items.firstOrNull() ?: preloadItem?.toMediaItem()
                            val combined = buildList {
                                if (seed != null) add(seed)
                                extra.forEach { candidate ->
                                    if (candidate.mediaId != seedId) add(candidate)
                                }
                            }.distinctBy { it.mediaId }
                            if (combined.size > items.size) {
                                items = combined
                                index = 0
                            }
                        }
                    }

                    if (!mix) {
                        return@withContext Queue.Status(title = nextResult.title, items = items, mediaItemIndex = index)
                    }
                    // the song you started from still plays even if you hid it or it's ai, only what youtube adds around it goes
                    val dropped = droppedFromMix()
                    if (flow && items.isNotEmpty()) {
                        versions.clear()
                        order = newOrder()
                        val first = preloadItem?.toMediaItem() ?: items.firstOrNull { it.mediaId == seedId }
                            ?: items[index.coerceIn(items.indices)]
                        val ranked = arrange(listOf(first)) + arrange(items.filterNot(dropped))
                        return@withContext Queue.Status("Волна по треку", ranked, 0)
                    }
                    return@withContext Queue.Status(
                        title = nextResult.title,
                        items = items.filterIndexed { i, item -> i == index || !dropped(item) },
                        mediaItemIndex = index - items.take(index).count(dropped),
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastException = e
                    // If RDAMVM failed, retry with bare videoId; if bare videoId failed, retry with RDAMVM.
                    if (isSongRadioEndpoint(endpoint) && seedId != null) {
                        endpoint = WatchEndpoint(videoId = seedId)
                    } else {
                        radioEndpoint()?.let { endpoint = it }
                    }
                    if (attempt < MAX_RETRIES) delay(RETRY_DELAY_MS * (attempt + 1))
                }
            }

            // final fallback, even if the backend failed on all retries try related or artist tracks so start radio still queues similar songs around the selected track
            if (seedId != null && (flow || isMix())) {
                val extra = fallbackSimilarItems(seedId, relatedEndpoint = null)
                val seed = preloadItem?.toMediaItem()
                if (extra.isNotEmpty() || seed != null) {
                    val dropped = droppedFromMix()
                    val combined = buildList {
                        if (seed != null) add(seed)
                        extra.forEach { candidate ->
                            if (candidate.mediaId != seedId && !dropped(candidate)) add(candidate)
                        }
                    }.distinctBy { it.mediaId }
                    if (combined.isNotEmpty()) {
                        if (flow) {
                            versions.clear()
                            order = newOrder()
                            return@withContext Queue.Status("Волна по треку", arrange(combined.take(1)) + arrange(combined.drop(1)), 0)
                        }
                        return@withContext Queue.Status(title = preloadItem?.title, items = combined, mediaItemIndex = 0)
                    }
                }
            }

            throw lastException ?: Exception("Failed to get initial status")
        }
    }

    private suspend fun fallbackSimilarItems(
        seedId: String,
        relatedEndpoint: com.mochyy.mochymusic.module.catalog.BrowseEndpoint?,
    ): List<MediaItem> {
        val resolvedRelated = relatedEndpoint
            ?: runCatching { CatalogBackend.next(WatchEndpoint(videoId = seedId)).getOrNull()?.relatedEndpoint }.getOrNull()
        val relatedSongs = resolvedRelated?.let { ep ->
            runCatching { CatalogBackend.related(ep).getOrNull()?.songs.orEmpty().map { it.toMediaItem() } }
                .getOrDefault(emptyList())
        }.orEmpty()
        if (relatedSongs.isNotEmpty()) return relatedSongs

        val artistId = preloadItem?.artists?.firstNotNullOfOrNull { it.id } ?: return emptyList()
        return runCatching {
            CatalogBackend.artist(artistId).getOrNull()?.sections.orEmpty()
                .flatMap { it.items }
                .filterIsInstance<SongItem>()
                .map { it.toMediaItem() }
                .distinctBy { it.mediaId }
        }.getOrDefault(emptyList())
    }

    override fun hasNextPage(): Boolean = session != null || continuation != null

    override suspend fun nextPage(): List<MediaItem> {
        return withContext(IO) {
            if (session != null) return@withContext personalPage(initial = false)
            var currentContinuation = continuation ?: return@withContext emptyList()
            var lastException: Throwable? = null

            for (attempt in 0..MAX_RETRIES) {
                try {
                    val nextResult = CatalogBackend.next(endpoint, currentContinuation).getOrThrow()
                    endpoint = nextResult.endpoint
                    continuation = nextResult.continuation
                    failedPageLoads = 0
                    val items = nextResult.items.map { it.toMediaItem() }
                    if (flow) {
                        val page = arrange(items.filterNot(droppedFromMix()))
                        val token = continuation
                        if (token == currentContinuation) continuation = null
                        // Skip duplicate-only pages without unbounded network requests.
                        if (page.isEmpty() && token != null && token != currentContinuation && attempt < MAX_RETRIES) {
                            currentContinuation = token
                            continue
                        }
                        return@withContext page
                    }
                    return@withContext if (isMix()) items.filterNot(droppedFromMix()) else items
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastException = e
                    if (attempt < MAX_RETRIES) delay(RETRY_DELAY_MS * (attempt + 1))
                }
            }
            // only give up on the continuation after repeated failed loads, so one network blip doesn't permanently end the queue
            if (++failedPageLoads >= MAX_FAILED_PAGE_LOADS) {
                continuation = null
            }
            throw lastException ?: Exception("Failed to get next page")
        }
    }

    // what a mix leaves out: songs you asked us not to recommend, artists you blocked, and ai-made ones while that filter is on
    private fun droppedFromMix(): (MediaItem) -> Boolean {
        val hideAi = AiMusicFilter.isOn
        return { item -> RecommendationFilter.unwanted(item) || (hideAi && AiMusicFilter.looksAi(item)) }
    }

    // a song on its own or a radio is youtube picking for you, curated (RDCLAK) and normal playlists and albums play as they are
    private fun isMix(): Boolean {
        val playlistId = endpoint.playlistId ?: return true
        return playlistId.startsWith("RD") && !playlistId.startsWith("RDCLAK")
    }

    private fun radioEndpoint(): WatchEndpoint? {
        val videoId = endpoint.videoId ?: preloadItem?.id ?: return null
        if (endpoint.playlistId != null) return null
        return radioWatchEndpoint(videoId)
    }

    private fun NextResult.currentIndexFor(videoId: String?): Int =
        currentIndex
            ?: videoId?.let { id -> items.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
            ?: 0

    companion object {
        private const val MAX_RETRIES = 2
        private const val MAX_FAILED_PAGE_LOADS = 3
        private const val RETRY_DELAY_MS = 750L

        internal fun radioWatchEndpoint(videoId: String): WatchEndpoint =
            WatchEndpoint(videoId = videoId, playlistId = "RDAMVM$videoId")

        internal fun isSongRadioEndpoint(endpoint: WatchEndpoint): Boolean =
            endpoint.playlistId?.startsWith("RDAMVM") == true

        // makes a standalone song click, not from an album or playlist, start the song's youtube music radio mix insted of a bare single video endpoint
        fun forSong(endpoint: WatchEndpoint?, song: MediaMetadata): YouTubeQueue {
            val resolved = if (endpoint?.playlistId != null) endpoint else radioWatchEndpoint(song.id)
            return YouTubeQueue(resolved, song)
        }

        fun radio(videoId: String): YouTubeQueue =
            YouTubeQueue(radioWatchEndpoint(videoId))

        fun flow(song: MediaMetadata, recent: Set<String>, preferred: Set<String> = emptySet(), novelty: Int? = null, familiar: Set<String> = emptySet(), clean: Boolean = false, reserve: List<MediaMetadata> = emptyList()): YouTubeQueue =
            YouTubeQueue(radioWatchEndpoint(if (song.localUri == null && !song.id.startsWith("LOCAL_")) song.id
                else reserve.firstOrNull { it.localUri == null && !it.id.startsWith("LOCAL_") }?.id ?: song.id),
                song, recent, preferred, novelty, familiar, clean, reserve)

        fun radio(song: MediaMetadata): YouTubeQueue {
            return YouTubeQueue(
                radioWatchEndpoint(song.id),
                song
            )
        }
    }
}
