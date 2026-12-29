// HistoryViewModel.kt

package com.mochyy.mochymusic.viewmodels

import android.content.Context
import com.mochyy.mochymusic.db.entities.Event
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mochyy.mochymusic.backend.CatalogBackend
import com.mochyy.mochymusic.module.catalog.HistoryPage
import com.mochyy.mochymusic.constants.HideVideoSongsKey
import com.mochyy.mochymusic.constants.HistorySource
import com.mochyy.mochymusic.constants.YtPullHistoryKey
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.utils.SyncUtils
import com.mochyy.mochymusic.utils.dataStore
import com.mochyy.mochymusic.utils.get
import com.mochyy.mochymusic.utils.reportException
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel
@Inject
constructor(
    @ApplicationContext private val context: Context,
    val database: MusicDatabase,
    private val syncUtils: SyncUtils,
) : ViewModel() {
    var historySource = MutableStateFlow(HistorySource.LOCAL)

    val historyPage = MutableStateFlow<HistoryPage?>(null)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            if (context.dataStore.get(YtPullHistoryKey, true) && syncUtils.hasYouTubeAccount()) {
                syncUtils.syncHistory()
            }
        }
    }

    val historyRows =
        context.dataStore.data
            .map { it[HideVideoSongsKey] ?: false }
            .distinctUntilChanged()
            .flatMapLatest { hideVideoSongs ->
                // all of it, not just the newest plays: the search, the totals and play all cover the whole history
                database
                    .events()
                    .map { events ->
                        events
                            .filter { !hideVideoSongs || !it.song.song.isVideo }
                            // one group per day, newest first, each headed by its own date
                            .groupBy { it.event.timestamp.toLocalDate() }
                            .toSortedMap(compareByDescending { it })
                            .mapValues { entry -> entry.value.sortedByDescending { it.event.timestamp } }
                    }
            // null until the first read, so a page can tell loading from never played
            }.flowOn(Dispatchers.Default).stateIn<Map<LocalDate, List<com.mochyy.mochymusic.db.entities.EventWithSong>>?>(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val events = historyRows.map { days ->
        days?.mapValues { entry -> entry.value.distinctBy { it.song.id } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val notice = MutableStateFlow("")
    private var removed = emptyList<Event>()
    private var writing = false
    val undoAvailable get() = removed.isNotEmpty() && !writing

    fun editHistory(snapshot: List<Event>? = null) {
        if (writing) return
        val records = snapshot ?: removed
        if (records.isEmpty()) return
        writing = true
        notice.value = "Сохранение…"
        viewModelScope.launch {
            try {
                database.withTransaction {
                    if (snapshot == null) restoreHistoryRecords(records)
                    else records.forEach {
                        check(removeHistoryRecord(it.id, it.songId, it.timestamp, it.playTime) == 1)
                    }
                }
                removed = if (snapshot == null) emptyList() else records
                notice.value = if (snapshot == null) "Восстановлено — ${records.size}" else "Удалено — ${records.size}"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                notice.value = "Не удалось изменить историю. Обновите список и повторите."
            } finally {
                writing = false
            }
        }
    }

    // only fetch remote YouTube history on demand; HistoryScreen reads local synced events directly
    fun fetchRemoteHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            CatalogBackend.musicHistory().onSuccess {
                historyPage.value = it
            }.onFailure {
                reportException(it)
            }
        }
    }
}
