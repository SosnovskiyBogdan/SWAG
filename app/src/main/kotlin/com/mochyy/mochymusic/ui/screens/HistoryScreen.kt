package com.mochyy.mochymusic.ui.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import com.mochyy.mochymusic.viewmodels.HistoryRange
import com.mochyy.mochymusic.db.entities.Event
import com.mochyy.mochymusic.db.entities.EventWithSong
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.mochyy.mochymusic.LocalPlayerAwareWindowInsets
import com.mochyy.mochymusic.LocalPlayerConnection
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.extensions.toMediaItem
import com.mochyy.mochymusic.playback.queues.ListQueue
import com.mochyy.mochymusic.ui.component.LocalMenuState
import com.mochyy.mochymusic.ui.component.SongSwipeBox
import com.mochyy.mochymusic.ui.component.detail.PlaylistEndOfLine
import com.mochyy.mochymusic.ui.component.detail.PlaylistTrackRow
import com.mochyy.mochymusic.ui.component.librarySwipeAction
import com.mochyy.mochymusic.ui.component.queueSwipeAction
import com.mochyy.mochymusic.ui.component.rememberRevealSeenState
import com.mochyy.mochymusic.ui.component.revealOnAppear
import com.mochyy.mochymusic.ui.menu.SongMenu
import com.mochyy.mochymusic.ui.screens.playlist.GeneratedGroupHeader
import com.mochyy.mochymusic.ui.screens.playlist.GeneratedNoResults
import com.mochyy.mochymusic.ui.screens.playlist.GeneratedPlaylistPage
import com.mochyy.mochymusic.ui.screens.playlist.generatedStats
import com.mochyy.mochymusic.ui.utils.backToMain
import com.mochyy.mochymusic.utils.makeTimeString
import com.mochyy.mochymusic.viewmodels.HistoryViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

// every day of history is headed by its own date in the app's language, "19 November 2026"
@Composable
internal fun historyDayHeading(day: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    val format = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale) }
    return remember(day, format) { day.format(format) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    navController: NavController,
    historyViewModel: HistoryViewModel = hiltViewModel()
) {
    val loadedEvents by historyViewModel.historyRows.collectAsState()
    val eventsMap = loadedEvents.orEmpty()
    val playerConnection = LocalPlayerConnection.current ?: return
    val menuState = LocalMenuState.current
    val haptic = LocalHapticFeedback.current
    val isPlaying by playerConnection.isEffectivelyPlaying.collectAsState()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()
    val queueTitle by playerConnection.queueTitle.collectAsState()
    val queueIndex by playerConnection.currentMediaItemIndex.collectAsState()


    val title = stringResource(R.string.history)
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val lazyListState = rememberLazyListState()
    val revealSeen = rememberRevealSeenState()

    var range by rememberSaveable(stateSaver = androidx.compose.runtime.saveable.listSaver<HistoryRange, String>(
        save = { listOf(it.first?.toString().orEmpty(), it.last?.toString().orEmpty()) },
        restore = { HistoryRange(it[0].takeIf(String::isNotEmpty)?.let(LocalDate::parse), it[1].takeIf(String::isNotEmpty)?.let(LocalDate::parse)) },
    )) { mutableStateOf(HistoryRange(null, null)) }
    var repeats by rememberSaveable { mutableStateOf(false) }
    var oldest by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf<List<Event>?>(null) }
    val notice by historyViewModel.notice.collectAsState()
    val matching = remember(eventsMap, range, query.text) {
        val q = query.text.trim()
        eventsMap.filterKeys { it in range }.mapValues { (_, rows) ->
            if (q.isEmpty()) rows else rows.filter { it.song.matchesMetadata(q) }
        }.filterValues { it.isNotEmpty() }
    }
    val raw = remember(matching) { matching.values.flatten() }
    val groups = remember(matching, repeats, oldest) {
        matching.map { (day, rows) ->
            val selected = if (repeats) rows else rows.distinctBy { it.song.id }
            day to if (oldest) selected.reversed() else selected
        }.let { if (oldest) it.reversed() else it }
    }
    val visible = remember(groups) { groups.flatMap { it.second } }
    val allSongs = remember(visible) { visible.map { it.song } }
    val totalSeconds = remember(allSongs) { allSongs.sumOf { it.song.duration.coerceAtLeast(0) } }
    val restricted = query.text.isNotBlank() || range.first != null || range.last != null || repeats || oldest
    val isThisQueue = queueTitle == title && !restricted
    val currentEvent = visible.getOrNull(queueIndex)?.takeIf { queueTitle == title && it.song.id == mediaMetadata?.id }?.event?.id
    val clock = remember { DateTimeFormatter.ofPattern("HH:mm") }
    androidx.compose.runtime.LaunchedEffect(range, repeats, oldest, query.text) { lazyListState.scrollToItem(0) }

    pending?.let { snapshot ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Удалить записи из истории?") },
            text = { Text("Записей — ${snapshot.size}, включая повторы. Период с ${snapshot.last().timestamp.toLocalDate()} по ${snapshot.first().timestamp.toLocalDate()}. Удаление только на этом устройстве. Лайки и плейлисты сохранятся. Можно отменить последнее удаление до выхода с экрана.") },
            confirmButton = { TextButton(onClick = { pending = null; historyViewModel.editHistory(snapshot) }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Отмена") } },
        )
    }

    fun playFrom(row: EventWithSong?, shuffled: Boolean = false) {
        if (allSongs.isEmpty()) return
        val items = if (shuffled) allSongs.shuffled() else allSongs
        playerConnection.playQueue(
            ListQueue(
                title = title,
                items = items.map { it.toMediaItem() },
                startIndex = row?.let { selected -> visible.indexOfFirst { it.event.id == selected.event.id }.coerceAtLeast(0) } ?: 0,
                position = 0L,
            )
        )
    }

    GeneratedPlaylistPage(
        songFilters = true,
        sortControl = {
            HistoryTools(range, repeats, oldest, raw,
                change = { r, show, asc -> range = r; repeats = show; oldest = asc },
                clear = { pending = raw.map { it.event } },
                reset = { query = TextFieldValue(); range = HistoryRange(null, null); repeats = false; oldest = false },
            )
        },
        title = title,
        coverUrl = allSongs.firstOrNull { !it.song.thumbnailUrl.isNullOrEmpty() }?.song?.thumbnailUrl,
        stats = generatedStats(allSongs.size, totalSeconds),
        lazyListState = lazyListState,
        contentPadding = LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom)
            .union(WindowInsets.ime).asPaddingValues(),
        isPlaying = isThisQueue && isPlaying,
        onPlayClick = { if (isThisQueue) playerConnection.togglePlayPause() else playFrom(null) },
        onShuffleClick = { playFrom(null, shuffled = true) },
        query = query,
        onQueryChange = { query = it },
        searchPlaceholder = stringResource(R.string.ui_search_history),
        onBackClick = { navController.navigateUp() },
        onBackLongClick = { navController.backToMain() },
    ) {
        if (range.first != null || range.last != null) {
            item(key = "history_range") {
                TextButton(onClick = { range = HistoryRange(null, null) }) {
                    Text("${range.first ?: "Начало"} — ${range.last ?: "сейчас"} · Сбросить период")
                }
            }
        }
        if (notice.isNotBlank()) {
            item(key = "history_notice") {
                androidx.compose.foundation.layout.Column {
                    Text(notice)
                    if (historyViewModel.undoAvailable) {
                        TextButton(onClick = { historyViewModel.editHistory() }) { Text("Вернуть записи") }
                    }
                }
            }
        }
        if (groups.isEmpty() && loadedEvents != null && query.text.isBlank()) {
            item(key = "history_empty") { Text(if (restricted) "За этот период записей нет" else "История пока пуста") }
        }
        if (groups.isEmpty() && query.text.isNotBlank()) {
            item(key = "no_results") { GeneratedNoResults(query.text) }
        }

        groups.forEach { (day, events) ->
            item(key = "header_$day", contentType = "group_header") {
                GeneratedGroupHeader(historyDayHeading(day) + " · " + events.size, modifier = Modifier.animateItem())
            }

            items(items = events, key = { it.event.id }, contentType = { "track" }) { eventWithSong ->
                val song = eventWithSong.song
                SongSwipeBox(
                    modifier = Modifier.animateItem(),
                    library = { librarySwipeAction(song.song) },
                    queue = { queueSwipeAction { song.toMediaItem() } },
                ) {
                    val active = if (currentEvent != null) eventWithSong.event.id == currentEvent else song.id == mediaMetadata?.id
                    PlaylistTrackRow(
                        thumbnailUrl = song.song.thumbnailUrl,
                        songId = song.id,
                        title = song.song.title,
                        subtitle = "${eventWithSong.event.timestamp.format(clock)} • ${song.artists.joinToString { it.name }} • ${if (song.song.duration > 0) makeTimeString(song.song.duration * 1000L) else "—"}",
                        isActive = active,
                        isPlaying = active && isPlaying,
                        modifier = Modifier.revealOnAppear(key = "event_${eventWithSong.event.id}", seenState = revealSeen),
                        onClick = {
                            if (eventWithSong.event.id == currentEvent) playerConnection.togglePlayPause() else playFrom(eventWithSong)
                        },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            menuState.show {
                                SongMenu(originalSong = song, event = eventWithSong.event, navController = navController, onDismiss = menuState::dismiss)
                            }
                        },
                        onMenuClick = {
                            menuState.show {
                                SongMenu(originalSong = song, event = eventWithSong.event, navController = navController, onDismiss = menuState::dismiss)
                            }
                        },
                    )
                }
            }
        }

        if (allSongs.isNotEmpty()) {
            item(key = "end_of_line") {
                PlaylistEndOfLine(songCount = allSongs.size, totalSeconds = totalSeconds)
            }
        }

        item(key = "bottom_spacer") {
            Spacer(Modifier.height(50.dp))
        }
    }
}
