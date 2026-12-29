// OnlineSearchViewModel.kt

package com.mochyy.mochymusic.viewmodels


import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.backend.CatalogBackend
import com.mochyy.mochymusic.backend.ServiceIntegrationBackend
import com.mochyy.mochymusic.constants.HideExplicitKey
import com.mochyy.mochymusic.constants.HideVideoSongsKey
import com.mochyy.mochymusic.constants.HideYoutubeShortsKey
import com.mochyy.mochymusic.extensions.toMediaItem
import com.mochyy.mochymusic.importer.ImportMatches
import com.mochyy.mochymusic.importer.ImportSource
import com.mochyy.mochymusic.importer.TrackMatcher
import com.mochyy.mochymusic.models.ItemsPage
import com.mochyy.mochymusic.models.toMediaMetadata
import com.mochyy.mochymusic.module.IntegrationArtist
import com.mochyy.mochymusic.module.IntegrationSearchResult
import com.mochyy.mochymusic.module.IntegrationTrack
import com.mochyy.mochymusic.module.ServiceIds
import com.mochyy.mochymusic.module.catalog.SearchSummaryPage
import com.mochyy.mochymusic.module.catalog.SearchSummary
import com.mochyy.mochymusic.module.catalog.SongItem
import com.mochyy.mochymusic.module.catalog.ArtistItem
import com.mochyy.mochymusic.module.catalog.SearchFilter
import com.mochyy.mochymusic.module.catalog.filterExplicit
import com.mochyy.mochymusic.module.catalog.filterVideoSongs
import com.mochyy.mochymusic.module.catalog.filterYoutubeShorts
import com.mochyy.mochymusic.playback.PlayerConnection
import com.mochyy.mochymusic.playback.queues.ListQueue
import com.mochyy.mochymusic.playback.queues.YouTubeQueue
import com.mochyy.mochymusic.ui.component.TopToaster
import com.mochyy.mochymusic.utils.dataStore
import com.mochyy.mochymusic.utils.get
import com.mochyy.mochymusic.utils.reportException
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import com.mochyy.mochymusic.modules.graph.AppRoutes
import com.mochyy.mochymusic.modules.graph.SlotItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class OnlineSearchViewModel
@Inject
constructor(
    @ApplicationContext val context: Context,
    savedStateHandle: SavedStateHandle,
    private val modules: com.mochyy.mochymusic.modules.SourceModules,
) : ViewModel() {
    // navigation already decoded it, decoding again turned a typed + into a space
    val query = savedStateHandle.get<String>("query").orEmpty()
    val filter = MutableStateFlow<com.mochyy.mochymusic.module.catalog.SearchFilter?>(null)
    var summaryPage by mutableStateOf<SearchSummaryPage?>(null)
    var summaryFailed by mutableStateOf(false)
    val viewStateMap = mutableStateMapOf<String, ItemsPage?>()
    val failedFilters = mutableStateMapOf<String, Boolean>()

    /** non-null when an installed service module (Spotify, Apple Music, etc.) is replacing Mochy Search */
    var activeServiceId by mutableStateOf<String?>(null)
        private set
    var activeServiceName by mutableStateOf<String?>(null)
        private set
    var serviceResult by mutableStateOf<IntegrationSearchResult?>(null)
        private set
    var serviceSearching by mutableStateOf(false)
        private set
    var serviceBusyTrackKey by mutableStateOf<String?>(null)
        private set

    /** every source search can switch between, from the app graph's search stack, the first one being where it opens */
    private val audioProviders = modules.searchable()
    val sources = (AppRoutes.searchSources().map { id -> id to sourceName(id) } + audioProviders).distinctBy { it.first }
    val originalProvider = savedStateHandle.get<String>("provider")
    val webProvider get() = audioProviders.firstOrNull { it.first == selectedSource }

    var selectedSource by mutableStateOf(originalProvider?.takeIf { id -> sources.any { it.first == id } } ?: sources.firstOrNull()?.first ?: SlotItems.Catalog)
        private set

    private var searchJob: Job? = null
    private var pageJob: Job? = null

    init {
        start(selectedSource)
    }

    /** runs the same search on another source from the stack, the chips above the results */
    fun selectSource(id: String) {
        if (id == selectedSource) return
        pageJob?.cancel()
        filter.value = null
        failedFilters.clear()
        summaryFailed = false
        serviceSearching = false
        selectedSource = id
        serviceResult = null
        summaryPage = null
        viewStateMap.clear()
        start(id)
    }

    private fun sourceName(id: String): String =
        if (AppRoutes.isService(id)) ServiceIntegrationBackend.module(id)?.info?.name ?: id
        else CatalogBackend.activeProviderName.value ?: "YouTube Music"

    private fun start(source: String) {
        searchJob?.cancel()
        activeServiceId = null
        activeServiceName = null
        if (webProvider != null) return
        searchJob = viewModelScope.launch {
            val activeMod = if (AppRoutes.isService(source)) ServiceIntegrationBackend.module(source) else null
            if (activeMod != null) {
                activeServiceId = activeMod.serviceId
                activeServiceName = activeMod.info.name
                serviceSearching = true
                val res = withContext(Dispatchers.IO) {
                    runCatching { activeMod.search(query, limit = 25) }.getOrElse { IntegrationSearchResult() }
                }
                currentCoroutineContext().ensureActive()
                if (source != selectedSource) return@launch
                serviceResult = res
                serviceSearching = false
                return@launch
            }
            activeServiceId = null
            activeServiceName = null

            filter.collectLatest { activeFilter ->
                loadFilter(activeFilter)
            }
        }
    }

    fun retry() {
        if (activeServiceId != null) return
        val activeFilter = filter.value
        if (activeFilter == null) {
            summaryFailed = false
        } else {
            failedFilters[activeFilter.value] = false
        }
        start(selectedSource)
    }

    private suspend fun loadFilter(activeFilter: com.mochyy.mochymusic.module.catalog.SearchFilter?) {
        if (activeFilter == null) {
            if (summaryPage != null || summaryFailed) return
            CatalogBackend
                .searchSummary(query).also { currentCoroutineContext().ensureActive() }
                .onSuccess {
                    val hideExplicit = context.dataStore.get(HideExplicitKey, false)
                    val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
                    val hideYoutubeShorts = context.dataStore.get(HideYoutubeShortsKey, true)
                    summaryFailed = false
                    summaryPage =
                        it.filterExplicit(
                            hideExplicit,
                        ).filterVideoSongs(hideVideoSongs).filterYoutubeShorts(hideYoutubeShorts).withoutRepeats()
                    val page = summaryPage ?: return@onSuccess
                    val key = query.searchKey()
                    val needle = MusicNeedle(key)
                    if (key.length in 3..40 &&
                        page.summaries.none { group -> group.items.any { row -> row is ArtistItem && row.title.searchKey() == key } }) {
                        val artists = kotlinx.coroutines.coroutineScope {
                            (listOf(query.trim()) + query.artistAlternatives()).map { variant ->
                                async {
                                    kotlinx.coroutines.withTimeoutOrNull(2200L) {
                                        CatalogBackend.search(variant, SearchFilter.FILTER_ARTIST)
                                            .getOrNull()?.items.orEmpty().filterIsInstance<ArtistItem>()
                                    }.orEmpty()
                                }
                            }.awaitAll().flatten()
                        }.distinctBy { it.id }.map { artist ->
                            artist to needle.rank(artist.title.searchKey(), artist.title.foldMusic())
                        }.filter { (artist, rank) -> rank <= 1 || (rank == 3 && key.length >= 5 && artist.title.searchKey().length >= 4) }
                            .sortedBy { it.second }
                            .take(4).map { it.first }
                        currentCoroutineContext().ensureActive()
                        if (artists.isNotEmpty()) {
                            val ids = artists.map { artist -> artist.id }.toSet()
                            summaryPage = page.copy(summaries = listOf(SearchSummary("Исполнители", artists)) +
                                page.summaries.map { group -> group.copy(items = group.items.filterNot { row -> row.id in ids }) }
                                    .filter { group -> group.items.isNotEmpty() })
                        }
                    }
                    if (query.length >= 3 && audioProviders.isNotEmpty() &&
                        !com.mochyy.mochymusic.utils.OfflineMode.isOn && context.dataStore.get(com.mochyy.mochymusic.ui.screens.search.MultiCatalog, false)) {
                        val base = summaryPage ?: return@onSuccess
                        val seen = base.summaries.flatMap { group -> group.items }.filterIsInstance<SongItem>()
                            .mapTo(hashSetOf()) { song -> song.title.foldMusic() to song.artists.firstOrNull()?.name?.foldMusic() }
                        val extras = withContext(Dispatchers.IO) {
                            audioProviders.take(2).map { (id, _) -> async {
                                val rows = try {
                                    kotlinx.coroutines.withTimeoutOrNull(1800L) { modules.searchCatalog(id, query) }.orEmpty()
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (_: Exception) { emptyList() }
                                rows.take(8).map { id to it }
                            } }.awaitAll().flatten().mapNotNull { (id, row) ->
                                    val song = row.track
                                    if (song.id.isBlank() || song.title.isBlank() || (hideExplicit && row.explicit) ||
                                        !seen.add(song.title.foldMusic() to song.artist.foldMusic())) return@mapNotNull null
                                    SongItem(id = com.mochyy.mochymusic.modules.web.ProviderCatalog.mediaId(id, song.id),
                                        title = song.title, artists = listOf(com.mochyy.mochymusic.module.catalog.CatalogArtistRef(song.artist, null)),
                                        duration = song.durationMs?.div(1000)?.toInt(), thumbnail = song.thumbnailUrl.orEmpty(), explicit = row.explicit)
                                }
                        }
                        currentCoroutineContext().ensureActive()
                        if (extras.isNotEmpty()) summaryPage = base.copy(summaries = base.summaries + SearchSummary("Другие источники", extras))
                    }
                }.onFailure {
                    summaryFailed = true
                    reportException(it)
                }
        } else {
            val key = activeFilter.value
            if (viewStateMap[key] != null || failedFilters[key] == true) return
            CatalogBackend
                .search(query, activeFilter).also { currentCoroutineContext().ensureActive() }
                .onSuccess { result ->
                    val hideExplicit = context.dataStore.get(HideExplicitKey, false)
                    val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
                    val hideYoutubeShorts = context.dataStore.get(HideYoutubeShortsKey, true)
                    failedFilters[key] = false
                    viewStateMap[key] =
                        ItemsPage(
                            result.items
                                .distinctBy { it.id }
                                .filterExplicit(
                                    hideExplicit,
                                )
                                .filterVideoSongs(hideVideoSongs)
                                .filterYoutubeShorts(hideYoutubeShorts),
                            result.continuation,
                        )
                }.onFailure {
                    failedFilters[key] = true
                    reportException(it)
                }
        }
    }

    // youtube sometimes lists the same song twice in one section, and two rows with one key closed the app
    private fun SearchSummaryPage.withoutRepeats() =
        copy(summaries = summaries.map { section -> section.copy(items = section.items.distinctBy { it.id }) })

    fun loadMore() {
        if (activeServiceId != null || webProvider != null || pageJob?.isActive == true) return
        val filter = filter.value?.value
        pageJob = viewModelScope.launch {
            if (filter == null) return@launch
            val viewState = viewStateMap[filter] ?: return@launch
            val continuation = viewState.continuation
            if (continuation != null) {
                val searchResult =
                    CatalogBackend.searchContinuation(continuation).getOrNull() ?: return@launch
                val hideExplicit = context.dataStore.get(HideExplicitKey, false)
                val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
                val hideYoutubeShorts = context.dataStore.get(HideYoutubeShortsKey, true)
                currentCoroutineContext().ensureActive()
                if (this@OnlineSearchViewModel.filter.value?.value != filter ||
                    viewStateMap[filter] !== viewState) return@launch
                val newItems = searchResult.items
                    .filterExplicit(hideExplicit)
                    .filterVideoSongs(hideVideoSongs)
                    .filterYoutubeShorts(hideYoutubeShorts)
                viewStateMap[filter] = ItemsPage(
                    (viewState.items + newItems).distinctBy { it.id },
                    searchResult.continuation.takeUnless { it == continuation }
                )
            }
        }
    }

    fun playServiceTrack(track: IntegrationTrack, playerConnection: PlayerConnection) {
        val serviceId = activeServiceId ?: return
        val importSource = importSourceOf(serviceId)
        val key = trackKey(track)
        viewModelScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) { serviceBusyTrackKey = key }
            try {
                val matcher = if (CatalogBackend.isAvailable.value) TrackMatcher(ImportMatches.get(context), importSource) else null
                val songItem = try {
                    ServiceHomeProvider.toPlayableSongItem(track, serviceId, matcher, context.getString(R.string.unknown))
                } finally {
                    matcher?.flush()
                }
                withContext(Dispatchers.Main) {
                    if (CatalogBackend.isAvailable.value && !songItem.id.startsWith("svc:")) {
                        playerConnection.playQueue(YouTubeQueue.radio(songItem.toMediaMetadata()))
                    } else {
                        playerConnection.playQueue(
                            ListQueue(title = track.title, items = listOf(songItem.toMediaItem())),
                        )
                    }
                }
            } finally {
                withContext(Dispatchers.Main) {
                    if (serviceBusyTrackKey == key) serviceBusyTrackKey = null
                }
            }
        }
    }

    fun startServiceRadio(seed: IntegrationTrack, playerConnection: PlayerConnection) {
        val serviceId = activeServiceId ?: return
        val serviceName = activeServiceName ?: serviceId
        val importSource = importSourceOf(serviceId)
        val key = trackKey(seed)
        viewModelScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) { serviceBusyTrackKey = key }
            try {
                val recs = ServiceIntegrationBackend.recommendations(
                    serviceId = serviceId,
                    seedTracks = listOfNotNull(seed.id),
                    limit = 16,
                )
                val candidates = (listOf(seed) + recs).distinctBy { it.id ?: "${it.title}|${it.artist}" }
                val matcher = if (CatalogBackend.isAvailable.value) TrackMatcher(ImportMatches.get(context), importSource) else null
                val gate = Semaphore(4)
                val items = try {
                    coroutineScope {
                        candidates.take(15).map { t ->
                            async { gate.withPermit { ServiceHomeProvider.toPlayableSongItem(t, serviceId, matcher, context.getString(R.string.unknown)) } }
                        }.awaitAll().distinctBy { it.id }
                    }
                } finally {
                    matcher?.flush()
                }
                if (items.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        playerConnection.playQueue(
                            ListQueue(
                                title = context.getString(R.string.radio_queue_title, seed.title),
                                items = items.map { it.toMediaItem() },
                            ),
                        )
                    }
                    TopToaster.show(
                        context.resources.getQuantityString(R.plurals.msg_radio_started_tracks, items.size, serviceName, items.size),
                        thumbnail = seed.artworkUrl,
                    )
                }
            } finally {
                withContext(Dispatchers.Main) {
                    if (serviceBusyTrackKey == key) serviceBusyTrackKey = null
                }
            }
        }
    }

    fun startArtistRadio(artist: IntegrationArtist, playerConnection: PlayerConnection) {
        val serviceId = activeServiceId ?: return
        val serviceName = activeServiceName ?: serviceId
        val importSource = importSourceOf(serviceId)
        val key = "artist:${artist.id}"
        viewModelScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) { serviceBusyTrackKey = key }
            try {
                val recs = ServiceIntegrationBackend.recommendations(
                    serviceId = serviceId,
                    seedArtists = listOf(artist.id),
                    limit = 16,
                )
                val matcher = if (CatalogBackend.isAvailable.value) TrackMatcher(ImportMatches.get(context), importSource) else null
                val gate = Semaphore(4)
                val items = try {
                    coroutineScope {
                        recs.take(15).map { t ->
                            async { gate.withPermit { ServiceHomeProvider.toPlayableSongItem(t, serviceId, matcher, context.getString(R.string.unknown)) } }
                        }.awaitAll().distinctBy { it.id }
                    }
                } finally {
                    matcher?.flush()
                }
                if (items.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        playerConnection.playQueue(
                            ListQueue(
                                title = context.getString(R.string.radio_queue_title, artist.name),
                                items = items.map { it.toMediaItem() },
                            ),
                        )
                    }
                    TopToaster.show(
                        context.getString(R.string.msg_radio_started_artist, artist.name, serviceName),
                        thumbnail = artist.artworkUrl,
                    )
                }
            } finally {
                withContext(Dispatchers.Main) {
                    if (serviceBusyTrackKey == key) serviceBusyTrackKey = null
                }
            }
        }
    }

    fun trackKey(track: IntegrationTrack): String = "${track.id ?: track.title}|${track.artist}"

    private fun importSourceOf(serviceId: String): ImportSource = when (serviceId) {
        ServiceIds.SPOTIFY -> ImportSource.SPOTIFY
        ServiceIds.APPLE_MUSIC -> ImportSource.APPLE_MUSIC
        ServiceIds.NAVIDROME -> ImportSource.NAVIDROME
        else -> ImportSource.OTHER
    }
}
