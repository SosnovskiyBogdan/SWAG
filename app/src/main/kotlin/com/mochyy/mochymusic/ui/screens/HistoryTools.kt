package com.mochyy.mochymusic.ui.screens

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mochyy.mochymusic.db.entities.EventWithSong
import com.mochyy.mochymusic.viewmodels.HistoryRange
import com.mochyy.mochymusic.viewmodels.historyClock
import java.time.LocalDate

@Composable
internal fun HistoryTools(
    range: HistoryRange, repeats: Boolean, oldest: Boolean, rows: List<EventWithSong>,
    change: (HistoryRange, Boolean, Boolean) -> Unit, clear: () -> Unit, reset: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    TextButton(onClick = { open = true }) { Text("Период") }
    if (!open) return
    fun pick(initial: LocalDate?, set: (LocalDate) -> Unit) {
        val date = initial ?: LocalDate.now()
        DatePickerDialog(context, { _, y, m, d -> set(LocalDate.of(y, m + 1, d)) },
            date.year, date.monthValue - 1, date.dayOfMonth).show()
    }
    val stats = remember(rows) {
        val counts = rows.groupingBy { it.song.id }.eachCount()
        val top = counts.maxByOrNull { it.value }
        val artists = rows.flatMap { it.song.artists }.groupingBy { it.name }.eachCount()
        buildString {
            append("Записей — ${rows.size} · разных треков — ${counts.size}")
            append("\nВремя прослушивания — ${historyClock(rows.sumOf { it.event.playTime.coerceAtLeast(0L) })}")
            if (top != null) append("\nЧаще всего — ${rows.first { it.song.id == top.key }.song.title} × ${top.value}")
            artists.maxByOrNull { it.value }?.let { append("\nИсполнитель — ${it.key} × ${it.value}") }
        }
    }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("История прослушивания") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Период включительно")
                TextButton(onClick = { pick(range.first) { change(range.copy(first = it), repeats, oldest) } }) {
                    Text("С   ${range.first ?: "начала"}")
                }
                TextButton(onClick = { pick(range.last) { change(range.copy(last = it), repeats, oldest) } }) {
                    Text("По   ${range.last ?: "последнюю запись"}")
                }
                Row {
                    listOf(1, 7, 30).forEach { n ->
                        TextButton(onClick = { change(HistoryRange.recent(LocalDate.now(), n), repeats, oldest) }) {
                            Text(if (n == 1) "Сегодня" else "$n дн.")
                        }
                    }
                }
                TextButton(onClick = { change(HistoryRange(null, null), repeats, oldest) }) { Text("Всё время") }
                if (!range.valid) Text("Конечная дата раньше начальной", color = MaterialTheme.colorScheme.error)
                FilterChip(selected = repeats, onClick = { change(range, !repeats, oldest) }, label = { Text("Показывать повторы за день") })
                FilterChip(selected = oldest, onClick = { change(range, repeats, !oldest) }, label = { Text("Сначала старые") })
                Text("По текущему поиску, включая повторы")
                Text(stats)
                TextButton(onClick = reset) { Text("Сбросить период и поиск") }
                TextButton(enabled = rows.isNotEmpty() && range.valid, onClick = { open = false; clear() }) {
                    Text("Удалить найденные записи…", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Готово") } },
    )
}
