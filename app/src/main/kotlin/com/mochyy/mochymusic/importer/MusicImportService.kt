// MusicImportService.kt

package com.mochyy.mochymusic.importer

import android.content.Context
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.ImportSession
import com.mochyy.mochymusic.extensions.isUserLoggedIn
import com.mochyy.mochymusic.importer.account.AccountImportException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MusicImportService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: MusicDatabase,
    sources: com.mochyy.mochymusic.modules.SourceModules,
) {
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable !is CancellationException) {
            Timber.e(throwable, "Music import coroutine exception")
        }
    }
    private val importJob = SupervisorJob()
    private val importScope = CoroutineScope(Dispatchers.IO + importJob + exceptionHandler)
    @Volatile private var runningJob: Job? = null
    internal val journal = ImportJournal(context)
    val canResume = MutableStateFlow(false)
    init { importScope.launch { canResume.value = journal.read() != null } }

    fun resume() {
        importScope.launch {
            val t = journal.read() ?: return@launch
            startImport(t.parsed, t.options)
        }
    }

    suspend fun candidates(track: ImportedTrack) = kotlinx.coroutines.withContext(Dispatchers.IO) {
        steps.newMatcher().candidates(track).take(8).map { it.song }
    }

    suspend fun choose(t: ImportedTrack, song: com.mochyy.mochymusic.module.catalog.SongItem) =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            ImportMatches.get(context).pin(TrackMatch(t.matchKey(), t.title, t.artist, t.album, t.durationMs,
                ImportSource.YANDEX_MUSIC.key, song.id), song)
        }

    private fun remaining(parsed: ParsedImport): ParsedImport {
        val misses = progress.value.unmatched.groupBy { it.playlistName }.mapValues { e -> e.value.map { it.track }.toSet() }
        val loose = progress.value.unmatched.filter { it.playlistName == null }
        val favorites = loose.filterNot { it.libraryOnly }.mapTo(hashSetOf()) { it.track }
        val library = loose.filter { it.libraryOnly }.mapTo(hashSetOf()) { it.track }
        return parsed.copy(originalOrder = if (parsed.provider != ImportSource.YANDEX_MUSIC) emptyMap() else
                parsed.playlists.filterKeys { it in misses }.mapValues { (name, tracks) ->
                    parsed.originalOrder[name] ?: tracks.map { it.matchKey() }
                },
            likedSongs = parsed.likedSongs.filter { it in favorites },
            librarySongs = parsed.librarySongs.filter { it in library },
            playlists = parsed.playlists.mapValues { (name, tracks) ->
                val wanted = misses[name].orEmpty()
                tracks.filter { it in wanted }
            }.filterValues { it.isNotEmpty() })
    }

    private val _progress = MutableStateFlow(ImportProgress())
    val progress: StateFlow<ImportProgress> = _progress.asStateFlow()

    /** the work itself; one import or re-sync runs at a time, so they share it */
    private val steps = ImportSteps(context, database, _progress, sources)

    /** re-syncs waiting behind the one running, and whether a re-sync run is going (guarded by the queue) */
    private val resyncQueue = ArrayDeque<ResyncRequest>()
    private var resyncing = false
    private val scheduledIds = hashSetOf<String>()

    val isRunning: Boolean get() = runningJob?.isCompleted == false

    /** starts an import in the background; false if one is already running */
    @Synchronized fun startImport(parsed: ParsedImport, options: ImportOptions = ImportOptions(), recovering: Boolean = false): Boolean {
        val durable = parsed.provider == ImportSource.YANDEX_MUSIC
        if (isRunning) return false
        steps.source = parsed.provider ?: ImportSource.OTHER
        _progress.value = ImportProgress(isRunning = true, totalTracks = parsed.totalSongs, source = parsed.provider)
        runningJob = importScope.launch {
            try {
                if (durable) {
                    journal.write(ImportTicket(parsed, options, true))
                    canResume.value = true
                    if (!recovering) journal.monitor()
                }
                steps.sessionId = database.insert(ImportSession(source = steps.source.key, startedAt = LocalDateTime.now()))
                steps.runImport(parsed, options)
                if (durable) {
                    val left = remaining(parsed)
                    journal.write(if (left.totalSongs == 0) null else ImportTicket(left, options, false))
                    canResume.value = left.totalSongs != 0
                }
                _progress.update { it.copy(isRunning = false, isDone = true, currentLabel = "") }
                val done = _progress.value
                ImportNotices.importFinished(context, done.matchedTracks, done.totalTracks)
            } catch (e: CancellationException) {
                if (durable) journal.write(ImportTicket(parsed, options, false))
                _progress.update { it.copy(isRunning = false, isDone = true, cancelled = true, currentLabel = "") }
                throw e
            } catch (e: Exception) {
                if (durable && e !is ImportBackoff) runCatching { journal.write(ImportTicket(parsed, options, false)) }
                Timber.e(e, "Import failed")
                _progress.update {
                    it.copy(isRunning = false, isDone = true, currentLabel = "", error = e.message ?: context.getString(R.string.import_sync_progress_failed))
                }
            } finally {
                steps.sessionId?.let { database.deleteImportSessionIfEmpty(it) }
                steps.sessionId = null
            }
        }
        return true
    }

    /** re-reads imported playlists and adds songs new on the service to their end, ones the user removed here stay out, requests during a run join it, false while an import runs */
    @Synchronized fun startResync(requests: List<ResyncRequest>): Boolean {
        val first = requests.firstOrNull() ?: return true
        synchronized(resyncQueue) {
            if (!resyncing && isRunning) return false
            val fresh = requests.filter { scheduledIds.add(it.playlistId) }
            if (fresh.isEmpty()) return true
            resyncQueue.addAll(fresh)
            if (resyncing) {
                _progress.update { it.copy(resync = it.resync?.copy(playlists = it.resync.playlists + fresh.size)) }
                return true
            }
            resyncing = true
            _progress.value = ImportProgress(isRunning = true, source = first.source, resync = ResyncSummary(first.playlistName, playlists = fresh.size))
        }
        runningJob = importScope.launch {
            try {
                while (true) {
                    val next = synchronized(resyncQueue) {
                        resyncQueue.removeFirstOrNull().also {
                            if (it == null) {
                                scheduledIds.clear()
                                resyncing = false
                            }
                        }
                    } ?: break
                    resyncOne(next)
                }
                _progress.update { it.copy(isRunning = false, isDone = true, currentLabel = "") }
                ImportNotices.resyncFinished(context, _progress.value)
            } catch (e: CancellationException) {
                synchronized(resyncQueue) {
                    resyncQueue.clear()
                    scheduledIds.clear()
                    resyncing = false
                }
                _progress.update { it.copy(isRunning = false, isDone = true, cancelled = true, currentLabel = "") }
                throw e
            }
        }
        return true
    }

    /** one playlist of a re-sync run. a playlist that fails is noted and the run goes on */
    private suspend fun resyncOne(request: ResyncRequest) {
        steps.source = request.source
        _progress.update {
            it.copy(
                source = request.source,
                currentLabel = context.getString(R.string.sweep2_import_reading_playlist, request.playlistName, request.source.label),
                resync = it.resync?.copy(playlistName = request.playlistName),
            )
        }
        var ownSession: Long? = null
        try {
            val read = request.read()
            val playlist = database.playlist(request.playlistId).first()?.playlist
                ?: throw LinkImportException(context.getString(R.string.sweep2_playlist_not_in_library))
            // new songs go in under the import that brought the playlist so undoing it takes them too, a playlist copied from a youtube page never put its songs in the library
            val owner = database.getImportedPlaylist(playlist.id)?.sessionId
            if (owner != null) {
                steps.sessionId = owner.takeIf { database.importSessionExists(it) }
                    ?: database.insert(ImportSession(source = steps.source.key, startedAt = LocalDateTime.now())).also { ownSession = it }
            }
            val fresh = steps.pendingTracks(playlist.id, read.tracks)
            _progress.update { it.copy(totalTracks = it.totalTracks + fresh.size) }
            val added = steps.topUp(steps.newMatcher(), playlist, fresh, context.isUserLoggedIn(), intoLibrary = owner != null)
            if (owner != null && added.isNotEmpty()) steps.restoreOrder(playlist, read.tracks.map { it.matchKey() })
            steps.record.remember(steps.source, playlist.id, steps.confirmedTracks(read.tracks), read.origin)
            _progress.update { progress ->
                progress.copy(resync = progress.resync?.let {
                    it.copy(
                        done = it.done + 1,
                        added = it.added + added.size,
                        playlistsChanged = it.playlistsChanged + if (added.isEmpty()) 0 else 1,
                        note = it.note ?: read.note,
                    )
                })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Re-sync of ${request.playlistName} failed")
            val reason = when (e) {
                is LinkImportException, is AccountImportException -> e.message
                else -> null
            } ?: context.getString(R.string.sweep2_check_connection_retry)
            _progress.update { progress ->
                progress.copy(
                    error = reason,
                    resync = progress.resync?.let { it.copy(done = it.done + 1, failed = it.failed + request.playlistName) },
                )
            }
        } finally {
            ownSession?.let { database.deleteImportSessionIfEmpty(it) }
            steps.sessionId = null
        }
    }

    /** stops after the current song; everything imported so far stays */
    fun cancel() {
        runningJob?.cancel()
    }

    /** forgets a finished import's summary so the next one starts clean */
    fun clearFinished() {
        if (!isRunning) _progress.value = ImportProgress()
    }

    /** early imports made a playlist named after the service and never filled the library, file their songs into the library once and keep the playlist since it may have been edited */
    suspend fun repairEarlierImports() {
        if (isRunning) return
        val legacy = database.playlistsByNameAsc().first()
            .filter { it.playlist.isEditable && it.playlist.browseId == null && it.playlist.name in LegacyLibraryPlaylists }
        for (playlist in legacy) {
            val songIds = database.playlistSongs(playlist.id).first().map { it.song.id }
            if (songIds.isEmpty()) continue
            val tagged = database.importedSongIds().toSet()
            val missing = songIds.filter { id ->
                id !in tagged || database.getSongById(id)?.song?.inLibrary == null
            }
            if (missing.isEmpty()) continue
            steps.source = LegacyLibraryPlaylists.getValue(playlist.playlist.name)
            steps.fileIntoLibrary(missing)
        }
        steps.source = ImportSource.OTHER
    }

    private companion object {
        /** what earlier versions named the playlist they made of a service's whole library */
        val LegacyLibraryPlaylists = mapOf("Apple Music library" to ImportSource.APPLE_MUSIC)
    }
}
