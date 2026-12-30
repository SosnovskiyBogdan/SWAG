package com.mochyy.mochymusic.ui.screens.recap

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mochyy.mochymusic.db.MusicDatabase
import kotlinx.coroutines.*
import java.time.LocalDate

private data class Week(val minutes: Long, val previous: Long, val titles: List<String>)

@Composable
internal fun SwagCalendar(database: MusicDatabase, stats: ListeningStats, genres: List<GenreShare>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val range = stats.range
    val today = remember { LocalDate.now() }
    var day by remember(range) { mutableIntStateOf(-1) }
    val start = range.start
    val previous by produceState<List<String>?>(null,range) {
        value = null
        value = RecapRepository.load(database,range.previous()).topArtists.take(5).map { it.name }
    }
    val week by produceState<Week?>(null,today) {
        value = withContext(Dispatchers.IO) {
            val end = today.plusDays(1)
            val split = end.minusDays(7).toStoredMillis()
            val events = database.recapEvents(split,end.toStoredMillis())
            val before = database.listeningTotal(end.minusDays(14).toStoredMillis(),split)
            val ids = events.groupBy { it.songId }.entries.sortedByDescending { entry ->
                entry.value.sumOf { it.playTime }
            }.take(3).map { it.key }
            val names = if (ids.isEmpty()) emptyMap() else database.getSongsByIds(ids).associate { it.id to it.song.title }
            Week(events.sumOf { it.playTime } / 60000,before / 60000,ids.mapNotNull { names[it] })
        }
    }
    val red = Color(0xFFFF5369)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
        .clip(RoundedCornerShape(24.dp)).background(Color(0xFF1D161B)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("SWAG   /   7 ДНЕЙ",color = red,fontWeight = FontWeight.Bold)
        week?.let { w ->
            Text("${w.minutes} мин",fontSize = 30.sp,color = Color.White,fontWeight = FontWeight.Bold)
            Text("За предыдущие 7 дней — ${w.previous} мин",color = Color.LightGray)
            if (w.titles.isNotEmpty()) Text(w.titles.joinToString("  ·  "),color = Color.White)
        }
        Text("Календарь · ${range.label}",color = Color.White,fontWeight = FontWeight.Bold)
        val month = range.kind == StatsRange.Kind.Month
        val columns = if (month) 7 else 4
        val offset = if (month) start.dayOfWeek.value - 1 else 0
        val peak = stats.bucketMs.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        if (month) Row {
            listOf("Пн","Вт","Ср","Чт","Пт","Сб","Вс").forEach {
                Text(it,Modifier.weight(1f),color = Color.LightGray,fontSize = 12.sp)
            }
        }
        repeat((stats.bucketMs.size + offset + columns - 1)/columns) { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(columns) { col ->
                    val n = r * columns + col - offset
                    val ms = stats.bucketMs.getOrNull(n)
                    if (ms == null) Spacer(Modifier.weight(1f))
                    else Box(Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(9.dp))
                        .background(if (day == n) Color.White else red.copy(alpha = 0.08f + 0.65f * ms / peak))
                        .clickable { day = n },contentAlignment = Alignment.Center) {
                        Text((n+1).toString(),color = if (day == n) Color.Black else Color.White,fontSize = 12.sp)
                    }
                }
            }
        }
        if (day in stats.bucketMs.indices) {
            val date = if (month) start.plusDays(day.toLong()) else start.plusMonths(day.toLong())
            val label = date.format(java.time.format.DateTimeFormatter.ofPattern(
                if (month) "d MMMM yyyy" else "LLLL yyyy", java.util.Locale.forLanguageTag("ru")))
            Text("$label · ${stats.bucketMs[day]/60000} мин", color = Color.White)
            stats.bucketLeaders.getOrNull(day)?.let { song ->
                Text("Дольше всего слушали", color = Color.LightGray, fontSize = 13.sp)
                Text("${song.title} · ${song.artistName}", color = Color.White, fontWeight = FontWeight.Bold)
            }
        } else {
            Text("Выберите ${if (month) "день" else "месяц"}, чтобы увидеть любимый трек",
                color = Color.LightGray, fontSize = 13.sp)
        }
        val artists = stats.topArtists.take(5).map { it.name }
        val fresh = artists.filterNot { it in previous.orEmpty() }
        if (!previous.isNullOrEmpty()) Text(if (fresh.isEmpty()) "Топ-5 сохранился" else "Вошли в топ-5 · "+fresh.joinToString(),color = Color.LightGray)
        TextButton(onClick = {
            val lines = listOf("Последние 7 дней · ${week?.minutes ?: 0} мин") + week?.titles.orEmpty()
            scope.launch { shareSwagCard(context,"Моя неделя",lines) }
        },enabled = week != null) { Text("Поделиться неделей",color = red) }
        TextButton(onClick = {
            val lines = listOf("${stats.totalMs / 60000} мин · ${stats.songCount} треков") +
                artists.take(3) + genres.take(2).map { it.name }
            scope.launch { shareSwagCard(context,if (month) "${range.label} ${range.year}" else range.label,lines) }
        }) { Text("Поделиться итогами периода",color = red) }
    }
}
