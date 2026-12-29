// ImportSteps.kt

package com.mochyy.mochymusic.importer

import android.content.Context
import com.mochyy.mochymusic.modules.SourceModules
import com.mochyy.mochymusic.modules.web.ProviderCatalog
import com.mochyy.mochymusic.module.catalog.CatalogArtistRef
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.constants.YtExcludeImportsKey
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.ImportSessionSong
import com.mochyy.mochymusic.db.entities.ImportedPlaylist
import com.mochyy.mochymusic.db.entities.ImportedSong
import com.mochyy.mochymusic.db.entities.PlaylistEntity
import com.mochyy.mochymusic.db.entities.PlaylistSongMap
import com.mochyy.mochymusic.extensions.isUserLoggedIn
import com.mochyy.mochymusic.models.toMediaMetadata
import com.mochyy.mochymusic.utils.dataStore
import com.mochyy.mochymusic.utils.get
import com.mochyy.mochymusic.backend.CatalogBackend
import com.mochyy.mochymusic.module.catalog.SongItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import timber.log.Timber
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.coroutines.coroutineContext

/** the work of an import or re-sync: match tracks on youtube music, file songs in the library, make or top up playlists, MusicImportService runs one at a time and owns progress */
internal class ImportSteps(
    private val context: Context,
    private val database: MusicDatabase,
    private val progress: MutableStateFlow<ImportProgress>,
    private val sources: SourceModules,
) {
    /** where the run comes from; set by the service before each run */
    @Volatile var source: ImportSource = ImportSource.OTHER

    /** the session the run records what it changes under, so it can be undone */
    @Volatile var sessionId: Long? = null

    /** where each imported playlist lives on its service and what it had there, for re-sync */
    val record = PlaylistSourceRecord(database)

    // Use only enabled search and playback providers, with the same IDs as ProviderResults.
    private suspend fun providerSongs(query: String): List<SongItem> = coroutineScope {
        sources.searchable().take(2).map { (id, _) ->
            async {
                try {
                    sources.searchCatalog(id, query).take(16).mapNotNull { row ->
                        val song = row.track
                        if (song.id.isBlank() || song.title.isBlank()) return@mapNotNull null
                        SongItem(
                            id = ProviderCatalog.mediaId(id, song.id), title = song.title,
                            artists = listOf(CatalogArtistRef(song.artist, null)),
                            duration = song.durationMs?.div(1000)?.toInt(),
                            thumbnail = song.thumbnailUrl.orEmpty(), explicit = row.explicit,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList<SongItem>()
                }
            }
        }.awaitAll().flatten()
    }

    /** a matcher for one run: it uses the versions the user picked and notes what it finds */
    fun newMatcher(libraryIds: Map<String, List<String>>? = null) = TrackMatcher(ImportMatches.get(context), source, providerSearch = ::providerSongs) { track ->
        // Reuse online IDs already in the library. Local-only IDs cannot be mirrored to YouTube.
        val title = track.title.substringBefore(" (").trim()
        val rows = if (libraryIds == null) database.searchSongs(title, 20).first() else {
            val ids = libraryIds[title.lowercase().replace('ё', 'е')].orEmpty()
            if (ids.isEmpty()) emptyList() else database.getSongsByIds(ids.take(20))
        }
        rows
            .filterNot { it.song.isLocal }.map { row ->
                SongItem(id = row.song.id, title = row.song.title,
                    artists = row.artists.map { com.mochyy.mochymusic.module.catalog.CatalogArtistRef(it.name, it.id) },
                    duration = row.song.duration.takeIf { it > 0 }, thumbnail = row.song.thumbnailUrl.orEmpty())
            }
    }

    suspend fun runImport(parsed: ParsedImport, options: ImportOptions) {
        // Snapshot once. Avoid a LIKE scan with a correlated artist subquery for every row.
        val libraryIds = if (source == ImportSource.YANDEX_MUSIC && parsed.totalSongs >= 100)
            database.librarySearchRows().first().groupBy(
                { it.title.substringBefore(" (").trim().lowercase().replace('ё', 'е') }, { it.id }
            ) else null
        val matcher = newMatcher(libraryIds)
        val signedIn = context.isUserLoggedIn()
        val keepOffYouTube = context.dataStore.get(YtExcludeImportsKey, false)
        val mirror = options.mirrorToYouTube && signedIn && !keepOffYouTube

        if (parsed.likedSongs.isNotEmpty()) importLiked(matcher, parsed.likedSongs, mirror)
        if (parsed.librarySongs.isNotEmpty()) importLibrarySongs(matcher, parsed.librarySongs)

        for ((name, tracks) in parsed.playlists) {
            coroutineContext.ensureActive()
            importPlaylist(matcher, name, tracks, parsed.playlistCovers[name], parsed.playlistOrigins[name], mirror, signedIn, parsed.originalOrder[name])
        }
    }

    private suspend fun importLiked(matcher: TrackMatcher, tracks: List<ImportedTrack>, mirror: Boolean) {
        val newlyLiked = mutableListOf<String>()
        var previous: LocalDateTime? = null
        matchAll(matcher, tracks, null, context.getString(R.string.import_progress_liked_songs_fallback)) { batch ->
            val dates = sourceDates(batch, previous)
            previous = dates[batch.last().item.id]
            var addedCount = 0
            database.withTransaction {
                batch.forEach { insert(it.item.toMediaMetadata()) }
                val ids = batch.map { it.item.id }
                addedCount = fileIntoLibrary(ids, dates)
                getSongsByIds(ids).forEach { row ->
                    val song = row.song
                    if (!song.liked) {
                        update(song.copy(liked = true, likedDate = dates.getValue(song.id)))
                        sessionId?.let { database.markLikedByImport(it, song.id) }
                        newlyLiked += song.id
                    }
                }
            }
            progress.update { it.copy(libraryAdded = it.libraryAdded + addedCount) }
            progress.update { it.copy(likedAdded = newlyLiked.size) }
        }
        if (newlyLiked.isEmpty()) return
        // remembered either way: a like that fails now (or before signing in) goes up on the next sync
        val youtubeLikes = newlyLiked.filterNot { ':' in it }
        PendingYouTubeLikes.add(context, youtubeLikes)
        if (mirror && youtubeLikes.isNotEmpty()) {
            progress.update { it.copy(currentLabel = context.getString(R.string.msg_liking_songs_on_youtube)) }
            val pushed = mutableListOf<String>()
            youtubeLikes.forEach { id ->
                coroutineContext.ensureActive()
                if (CatalogBackend.likeVideo(id, true).isSuccess) pushed += id
                delay(LIKE_DELAY_MS)
            }
            PendingYouTubeLikes.remove(context, pushed)
            if (pushed.size < youtubeLikes.size) {
                progress.update {
                    it.copy(
                        youtubeFailures = it.youtubeFailures + context.getString(
                            R.string.msg_liked_songs_youtube_retry,
                            youtubeLikes.size - pushed.size,
                        ),
                    )
                }
            }
        }
    }

    /** an account's whole song library: into the library's songs, and nowhere else */
    private suspend fun importLibrarySongs(matcher: TrackMatcher, tracks: List<ImportedTrack>) {
        var previous: LocalDateTime? = null
        matchAll(matcher, tracks, null, context.getString(R.string.msg_library_songs), libraryOnly = true) { batch ->
            val dates = sourceDates(batch, previous)
            previous = dates[batch.last().item.id]
            var addedCount = 0
            database.withTransaction {
                batch.forEach { insert(it.item.toMediaMetadata()) }
                addedCount = fileIntoLibrary(batch.map { it.item.id }, dates)
            }
            progress.update { it.copy(libraryAdded = it.libraryAdded + addedCount) }
        }
    }

    /** when each song was added on the source so lists keep its order, a song with no date gets one just before the song above it since dateless sources list newest first */
    private fun sourceDates(matched: List<Matched>, preceding: LocalDateTime?): Map<String, LocalDateTime> {
        val now = LocalDateTime.now()
        val dates = HashMap<String, LocalDateTime>()
        var previous = preceding
        matched.forEach { (track, item) ->
            val date = track.addedAtMs?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault()) }
                ?: previous?.minusSeconds(1)
                ?: now
            dates[item.id] = date
            previous = date
        }
        return dates
    }

    /** cover is the playlist's own picture on the source; without one the app shows its songs' covers */
    private suspend fun importPlaylist(
        matcher: TrackMatcher,
        name: String,
        tracks: List<ImportedTrack>,
        cover: String?,
        origin: PlaylistOrigin?,
        mirror: Boolean,
        signedIn: Boolean,
        order: List<String>?,
    ) {
        // importing a playlist again tops up the copy made last time instead of duplicating it
        record.existingCopy(source, name, origin)?.let { existing ->
            // topping up one that has no picture of its own: it gets the source's
            if (existing.thumbnailUrl == null && cover != null) database.update(existing.copy(thumbnailUrl = cover))
            val fresh = pendingTracks(existing.id, tracks)
            countAsDone(tracks.size - fresh.size)
            val added = topUp(matcher, existing, fresh, signedIn, intoLibrary = true)
            if (added.isNotEmpty() || order != null) restoreOrder(existing, order ?: tracks.map { it.matchKey() })
            record.remember(source, existing.id, confirmedTracks(tracks), origin)
            if (existing.browseId == null && mirror && added.isNotEmpty()) mirrorPlaylist(existing.id, name)
            return
        }

        val playlist = PlaylistEntity(
            name = name,
            bookmarkedAt = LocalDateTime.now(),
            isEditable = true,
            thumbnailUrl = cover,
        )
        var position = 0
        suspend fun append(batch: List<Matched>) {
            var addedCount = 0
            database.withTransaction {
                if (position == 0) {
                    insert(playlist)
                    insert(ImportedPlaylist(
                        playlistId = playlist.id, source = source.key, sessionId = sessionId,
                        importedAt = LocalDateTime.now(), remoteId = origin?.remoteId,
                        remoteUrl = origin?.remoteUrl, authorName = origin?.author?.name,
                        authorAvatarUrl = origin?.author?.avatarUrl, authorUrl = origin?.author?.profileUrl,
                    ))
                }
                batch.forEach { (_, item) ->
                    insert(item.toMediaMetadata())
                    insert(PlaylistSongMap(songId = item.id, playlistId = playlist.id, position = position++))
                }
                addedCount = fileIntoLibrary(batch.map { it.item.id }, metadata = batch.associate { it.item.id to it.item })
            }
            progress.update { it.copy(libraryAdded = it.libraryAdded + addedCount) }
            if (position == batch.size) progress.update { it.copy(playlistsCreated = it.playlistsCreated + 1) }
        }
        if (tracks.isEmpty()) append(emptyList())
        else matchAll(matcher, tracks, name, name, save = ::append)
        if (position == 0 && tracks.isNotEmpty()) return
        record.remember(source, playlist.id, confirmedTracks(tracks), origin)
        if (mirror) mirrorPlaylist(playlist.id, name)
    }

    suspend fun restoreOrder(playlist: PlaylistEntity, keys: List<String>) {
        if (source != ImportSource.YANDEX_MUSIC || playlist.browseId != null || keys.size < 2) return
        val ids = ImportMatches.get(context).orderedIds(keys)
        database.withTransaction {
            val maps = songMapsFlow(playlist.id).first().sortedBy { it.position }
            val positions = sourcePositions(maps.map { it.songId }, ids)
            positions.forEachIndexed { index, target ->
                if (index != target) update(maps[index].copy(position = maps[target].position))
            }
        }
    }

    suspend fun pendingTracks(playlistId: String, tracks: List<ImportedTrack>): List<ImportedTrack> {
        // Old versions recorded misses too. Recheck Yandex rows lacking a verified match.
        return if (source == ImportSource.YANDEX_MUSIC) {
            val present = database.songMapsFlow(playlistId).first().mapTo(hashSetOf()) { it.songId }
            val memory = ImportMatches.get(context)
            tracks.filter { track ->
                val id = memory.pinned(track, source)?.songId ?: memory.cachedYandex(track)?.id
                id == null || id !in present
            }
        } else record.newTracks(playlistId, tracks)
    }

    /** tracks a playlist already had count as found, so the progress still reaches the end */
    fun confirmedTracks(tracks: List<ImportedTrack>): List<ImportedTrack> {
        if (source != ImportSource.YANDEX_MUSIC) return tracks
        val memory = ImportMatches.get(context)
        return tracks.filter { memory.pinned(it, source) != null || memory.cachedYandex(it) != null }
    }

    private fun countAsDone(tracks: Int) {
        if (tracks <= 0) return
        progress.update { it.copy(processedTracks = it.processedTracks + tracks, matchedTracks = it.matchedTracks + tracks, alreadyLinked = it.alreadyLinked + tracks) }
    }

    /** finds tracks on youtube music and adds them to the end of playlist, skipping any it has. returns the ids added */
    suspend fun topUp(
        matcher: TrackMatcher,
        playlist: PlaylistEntity,
        tracks: List<ImportedTrack>,
        signedIn: Boolean,
        intoLibrary: Boolean,
    ): List<String> {
        if (tracks.isEmpty()) return emptyList()
        var position = (database.playlistSongs(playlist.id).first().maxOfOrNull { it.map.position } ?: -1) + 1
        val added = mutableListOf<String>()
        matchAll(matcher, tracks, playlist.name, playlist.name) { batch ->
            val ids = batch.map { it.item.id }
            var linked = 0
            var addedCount = 0
            database.withTransaction {
                val already = playlistDuplicates(playlist.id, ids).toSet()
                linked = already.size
                batch.forEach { (_, item) ->
                    insert(item.toMediaMetadata())
                    if (item.id !in already) {
                        insert(PlaylistSongMap(songId = item.id, playlistId = playlist.id, position = position++))
                        added += item.id
                    }
                }
                if (intoLibrary) addedCount = fileIntoLibrary(ids, metadata = batch.associate { it.item.id to it.item })
            }
            progress.update { it.copy(libraryAdded = it.libraryAdded + addedCount) }
            progress.update { it.copy(alreadyLinked = it.alreadyLinked + linked) }
        }

        // already linked to youtube: keep both sides in step and record setVideoIds for later deletes/reorders
        val browseId = playlist.browseId
        val youtubeIds = added.filterNot { ':' in it }
        if (browseId != null && signedIn && youtubeIds.isNotEmpty()) {
            progress.update { it.copy(currentLabel = context.getString(R.string.msg_adding_to_playlist_youtube, playlist.name)) }
            PlaylistAddedHere.add(context, playlist.id, youtubeIds)
            CatalogBackend.addVideosToPlaylistWithSetVideoIds(browseId, youtubeIds).onSuccess { pairs ->
                PlaylistAddedHere.confirmAdded(context, playlist.id, pairs.map { it.first })
                if (pairs.isNotEmpty()) {
                    val queues = pairs.groupBy({ it.first }, { it.second }).mapValues { ArrayDeque(it.value) }
                    val maps = database.playlistSongs(playlist.id).first().map { it.map }.sortedBy { it.position }
                    database.withTransaction {
                        maps.forEach { map ->
                            if (map.setVideoId == null) {
                                queues[map.songId]?.removeFirstOrNull()?.let { svid -> update(map.copy(setVideoId = svid)) }
                            }
                        }
                    }
                }
            }.onFailure {
                progress.update { p -> p.copy(youtubeFailures = p.youtubeFailures + playlist.name) }
            }
        }
        return added
    }

    /** files imported songs into the library (it only lists inLibrary songs) and tags them with source for the imported from cards and the youtube sync, local only, see mirrorToYouTube for youtube */
    suspend fun fileIntoLibrary(songIds: List<String>, addedAt: Map<String, LocalDateTime> = emptyMap(), metadata: Map<String, SongItem> = emptyMap()): Int {
        if (songIds.isEmpty()) return 0
        var inserted = 0
        val now = LocalDateTime.now()
        val from = source.key
        val session = sessionId
        database.withTransaction {
            songIds.distinct().chunked(400).forEach { ids ->
                getSongsByIds(ids).forEach { row ->
                val song = row.song
                val id = song.id
                val adding = song.inLibrary == null
                if (adding) inserted++
                // imported on purpose, so its album shows in Albums even when a like put it in first
                val missing = song.title.isBlank() || song.thumbnailUrl.isNullOrBlank()
                val verified = if (missing) metadata[id] else null
                if (adding || song.addedByLike || verified != null) update(song.copy(
                    inLibrary = song.inLibrary ?: addedAt[id] ?: now, addedByLike = false,
                    title = song.title.ifBlank { verified?.title ?: song.title },
                    thumbnailUrl = song.thumbnailUrl?.takeIf { it.isNotBlank() } ?: verified?.thumbnail,
                ))
                insert(ImportedSong(songId = id, source = from, importedAt = now))
                // the first step to touch a song records it; a later one finds it already in
                if (session != null) insert(ImportSessionSong(session, id, addedToLibrary = adding, liked = false))
                }
            }
        }
        return inserted
    }

    private suspend fun mirrorPlaylist(playlistId: String, name: String) {
        progress.update { it.copy(currentLabel = context.getString(R.string.msg_creating_playlist_youtube, name)) }
        if (!YouTubePlaylistMirror.mirror(context, database, playlistId, name)) {
            progress.update { it.copy(youtubeFailures = it.youtubeFailures + name) }
        }
    }

    /** a source track and the youtube music song found for it */
    private data class Matched(val track: ImportedTrack, val item: SongItem)

    /** matches in parallel (a few searches at a time) and keeps the source order */
    private suspend fun matchAll(
        matcher: TrackMatcher,
        tracks: List<ImportedTrack>,
        playlistName: String?,
        label: String,
        libraryOnly: Boolean = false,
        save: suspend (List<Matched>) -> Unit,
    ) = coroutineScope {
        val yandex = source == ImportSource.YANDEX_MUSIC
        if (yandex && tracks.isNotEmpty() && !CatalogBackend.isAvailable.value && sources.searchable().isEmpty()) {
            kotlinx.coroutines.withTimeoutOrNull(3000L) {
                while (!CatalogBackend.isAvailable.value && sources.searchable().isEmpty()) kotlinx.coroutines.delay(250)
            }
        }
        val failures = java.util.concurrent.atomic.AtomicInteger()
        val rejected = java.util.concurrent.atomic.AtomicInteger()
        val errors = java.util.concurrent.atomic.AtomicInteger()
        val semaphore = Semaphore(if (yandex) 5 else 4)
        val saved = hashSetOf<String>()
        val streak = java.util.concurrent.atomic.AtomicInteger()
        val resumeAt = java.util.concurrent.atomic.AtomicLong()
        val circuit = kotlinx.coroutines.sync.Mutex()
        // Keep searches in flight while earlier rows commit in source order.
        val partSize = if (yandex) 350 else 120
        val parts = tracks.chunked(partSize)
        parts.forEachIndexed { index, part ->
            val prefix = if (yandex && parts.size > 1) "Часть ${index + 1}/${parts.size} · " else ""
            if (yandex && index > 0) {
                progress.update { it.copy(currentLabel = prefix + "Пауза перед поиском") }
                delay(4500L)
            }
            part.chunked(120).forEachIndexed { windowIndex, batch ->
                val failedBefore = failures.get()
                batch.mapIndexed { rowIndex, track ->
                    val position = index * partSize + windowIndex * 120 + rowIndex + 1
                    async(kotlinx.coroutines.Dispatchers.IO) {
                        semaphore.withPermit {
                            var reason = "Нет точного совпадения"
                            val item = try {
                                if (yandex) {
                                    circuit.lock()
                                    try {
                                        val pause = resumeAt.get() - android.os.SystemClock.elapsedRealtime()
                                        if (pause > 0) {
                                            progress.update { it.copy(currentLabel = "Каталог не отвечает · повтор через ${pause / 1000 + 1} с") }
                                            delay(pause)
                                        }
                                    } finally { circuit.unlock() }
                                }
                                matcher.match(track).also {
                                    streak.set(0)
                                    if (it == null) rejected.incrementAndGet()
                                }
                            } catch (e: CatalogSearchUnavailable) {
                                reason = "Каталог недоступен"
                                failures.incrementAndGet()
                                if (yandex && streak.incrementAndGet() >= 10) {
                                    resumeAt.set(android.os.SystemClock.elapsedRealtime() + 20000L)
                                    streak.set(0)
                                }
                                null
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                reason = "Ошибка поиска"
                                errors.incrementAndGet()
                                Timber.w("Import lookup failed (%s)", e.javaClass.simpleName)
                                null
                            }
                            progress.update { p ->
                                p.copy(
                                    processedTracks = p.processedTracks + 1,

                                    currentLabel = "$prefix$label - ${track.title}",
                                    unmatched = if (item == null) p.unmatched + UnmatchedTrack(track, playlistName, position, reason, libraryOnly) else p.unmatched,
                                )
                            }
                            item?.let { Matched(track, it) }
                        }
                    }
                }.chunked(24).forEach { pending ->
                    val rows = pending.awaitAll().filterNotNull()
                    val unique = rows.filter { saved.add(it.item.id) }
                    if (unique.isNotEmpty()) save(unique)
                    // Save the source mapping after each four committed batches, not just at the end of 350.
                    if (yandex && saved.size / 96 != (saved.size - unique.size) / 96) matcher.flush()
                    progress.update { it.copy(
                        matchedTracks = it.matchedTracks + rows.size,
                        duplicateMatches = it.duplicateMatches + rows.size - unique.size,
                    ) }
                    if (yandex && pending.size == 24 && rows.isEmpty() && failures.get() - failedBefore >= 20) {
                        matcher.flush()
                        progress.update { it.copy(unavailable = it.unavailable + failures.get(), rejected = it.rejected + rejected.get(),
                            exceptions = it.exceptions + errors.get()) }
                        throw ImportBackoff()
                    }
                }
                matcher.flush()
                if (yandex && batch.size >= 24 && (failures.get() - failedBefore) * 5 >= batch.size * 4)
                    throw ImportBackoff()
            }
        }
        progress.update { it.copy(unavailable = it.unavailable + failures.get(), rejected = it.rejected + rejected.get(),
            exceptions = it.exceptions + errors.get()) }
        if (yandex && saved.isEmpty() && (failures.get() + errors.get() + rejected.get() > 0)) {
                val hint = if (!CatalogBackend.isAvailable.value && sources.searchable().isEmpty())
                    "Включите модуль поиска и воспроизведения." else "Проверьте обычный поиск в SWAG и повторите импорт."
                progress.update { state ->
                    state.copy(error = "Без результатов: ${failures.get()}. Не совпали: ${rejected.get()}. Ошибки: ${errors.get()}. $hint")
                }
        }
    }

    private companion object {
        const val LIKE_DELAY_MS = 120L
    }
}
