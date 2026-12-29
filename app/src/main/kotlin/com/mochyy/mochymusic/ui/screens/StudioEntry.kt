package com.mochyy.mochymusic.ui.screens

import android.widget.Toast
import com.mochyy.mochymusic.constants.AudioNormalizationKey
import com.mochyy.mochymusic.constants.TrainBufferKey
import com.mochyy.mochymusic.constants.AutoDownloadOnLikeKey
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadService
import com.mochyy.mochymusic.LocalDatabase
import com.mochyy.mochymusic.LocalPlayerConnection
import com.mochyy.mochymusic.extensions.toMediaItem
import com.mochyy.mochymusic.models.MediaMetadata
import com.mochyy.mochymusic.models.toMediaMetadata
import com.mochyy.mochymusic.playback.ExoDownloadService
import com.mochyy.mochymusic.playback.queues.*
import com.mochyy.mochymusic.utils.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.time.LocalDateTime
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StudioEntry(current: MediaMetadata?, active: Boolean, clean: Boolean, history: List<MediaMetadata>,
                         favorites: List<MediaMetadata>, discovery: List<MediaMetadata>) {
    val player = LocalPlayerConnection.current ?: return
    val db = LocalDatabase.current
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("swag_home",0) }
    var panel by rememberSaveable { mutableIntStateOf(-1) }
    val tabs = listOf("Вкусы", "Rewind", "SWAG DJ", "В дорогу", "Умный микс")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        tabs.forEachIndexed { i, label ->
            TextButton(onClick = { panel = i }, colors=ButtonDefaults.textButtonColors(
                containerColor=if (i==2) Color(0xFFAF1238) else Color.White.copy(alpha=.08f))) {
                Text(label, color=Color.White, fontWeight=FontWeight.SemiBold)
            }
        }
    }
    if (panel < 0) return
    val scope = rememberCoroutineScope()
    fun message(s: String) = Toast.makeText(context,s,Toast.LENGTH_SHORT).show()
    fun play(items: List<MediaMetadata>) {
        if (items.isEmpty()) { message("Пока нет подходящих песен"); return }
        player.playQueue(ListQueue(title = tabs[panel], items = items.map { it.toMediaItem() }))
        panel = -1
    }
    ModalBottomSheet(onDismissRequest = { panel = -1 }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start=22.dp,end=22.dp,bottom=32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tabs[panel], fontWeight = FontWeight.Black, fontSize = 28.sp)
            if (panel == 0) {
                var hidden by remember { mutableStateOf(FlowTaste.excluded) }
                var ranks by remember { mutableStateOf(FlowTaste.profile()) }
                var alternate by remember { mutableStateOf(FlowTaste.second) }
                var expiry by remember(current?.id, alternate) { mutableLongStateOf(FlowTaste.mutedUntil(current?.id.orEmpty())) }
                StudioSwitch("Второй профиль FLOW", alternate) { next ->
                    FlowTaste.switchProfile(context, next)
                    alternate = next
                    ranks = FlowTaste.profile()
                    hidden = FlowTaste.excluded
                }
                Text("Обучение и исключения отдельные. Библиотека и история общие. Изменения действуют с новой подборки.")
                val artist = current?.artists?.firstOrNull()?.name.orEmpty()
                if (active && current != null && artist.isNotBlank()) {
                    Text("$artist · ${current.title}")
                    Row {
                        listOf("Больше такого" to 4, "Меньше такого" to -5).forEach { (name,delta) ->
                            TextButton(enabled = !FlowTaste.paused && !FlowTaste.privateSession, onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        FlowTaste.note(context,current.id,delta)
                                        FlowTaste.noteArtist(context,artist,delta)
                                    }
                                    ranks = FlowTaste.profile()
                                    message("Предпочтения сохранены")
                                }
                            }) { Text(name) }
                        }
                    }
                    val excluded = artist.trim().lowercase() in hidden
                    TextButton(onClick = {
                        FlowTaste.exclude(context, artist, !excluded)
                        hidden = FlowTaste.excluded
                    }) { Text(if (excluded) "Вернуть исполнителя" else "Исключить исполнителя из FLOW") }
                }
                if (current != null) {
                    val muted = expiry > System.currentTimeMillis()
                    if (muted) {
                        val until = java.text.DateFormat.getDateTimeInstance(
                            java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT
                        ).format(java.util.Date(expiry))
                        Text("«${current.title}» не появится в новых подборках FLOW до $until. Песню можно включить вручную.")
                    }
                    TextButton(onClick = {
                        expiry = if (muted) 0L else snoozeUntil(System.currentTimeMillis())
                        FlowTaste.mute(context, current.id, expiry)
                    }) { Text(if (muted) "Вернуть песню в FLOW" else "Не предлагать песню 7 дней") }
                }
                var confirm by remember { mutableStateOf(false) }
                TextButton(onClick={ confirm=true }) { Text("Сбросить обучение FLOW") }
                if (confirm) AlertDialog(onDismissRequest={ confirm=false },title={ Text("Сбросить профиль?") },
                    text={ Text("Обучение и исключения будут удалены. История, лайки и выбранные при настройке исполнители сохранятся.") },
                    confirmButton={ TextButton(onClick={
                        FlowTaste.reset(context)
                        ranks=emptyList()
                        hidden=emptySet()
                        expiry=0L
                        confirm=false
                    }) { Text("Сбросить") } },
                    dismissButton={ TextButton(onClick={confirm=false}) { Text("Отмена") } })
                Text("Профиль по прослушиваниям",fontWeight=FontWeight.Bold)
                if (ranks.isEmpty()) Text("Включи FLOW и слушай музыку, чтобы настроить рекомендации.")
                ranks.forEach { (name,score) ->
                    Row {
                        Text("$name   ${if (score > 0) "+" else ""}$score",Modifier.weight(1f).padding(top=12.dp))
                        TextButton(onClick={ FlowTaste.exclude(context,name,true); hidden=FlowTaste.excluded }) { Text("Скрыть") }
                    }
                }
                hidden.sorted().forEach { name ->
                    TextButton(onClick={ FlowTaste.exclude(context,name,false); hidden=FlowTaste.excluded }) { Text("Вернуть · $name") }
                }
            } else {
                var days by rememberSaveable { mutableIntStateOf(7) }
                var hours by rememberSaveable { mutableIntStateOf(2) }
                var rule by remember { mutableIntStateOf(prefs.getInt("smart_rule",0)) }
                var items by remember { mutableStateOf(emptyList<MediaMetadata>()) }
                var minutes by remember { mutableLongStateOf(0) }
                var count by remember { mutableIntStateOf(0) }
                var busy by remember { mutableStateOf(true) }
                var lastTrip by remember { mutableStateOf(prefs.getString("trip_ids", "").orEmpty()) }
                var sent by remember(hours) { mutableStateOf(false) }
                val hour = remember { LocalDateTime.now().hour }
                val offline = OfflineMode.isOn || !player.service.flowConnected
                val tab = panel
                LaunchedEffect(tab,days,rule,hours,offline,clean) {
                    busy = true
                    items = emptyList()
                    try {
                        items = withContext(Dispatchers.IO) {
                            val downloaded = db.downloadedSongsByCreateDateAsc().first().mapTo(hashSetOf()) { it.id }
                            val songs = when(tab) {
                                1 -> {
                                    val end = LocalDateTime.now().toInstant(ZoneOffset.UTC).toEpochMilli()
                                    val events = db.recapEvents(end-days*86400000L,end)
                                    val top = events.groupingBy { it.songId }.eachCount()
                                    minutes = events.sumOf { it.playTime } / 60000L
                                    count = top.size
                                    val ids = top.entries.sortedByDescending { it.value }.take(50).map { it.key }
                                    val byId = db.getSongsByIds(ids).associateBy { it.id }
                                    ids.mapNotNull { byId[it]?.toMediaMetadata() }
                                }
                                2 -> (history + favorites + discovery).shuffled()
                                3 -> db.likedSongsByCreateDateAsc().first().asReversed().map { it.toMediaMetadata() }
                                else -> db.likedSongsByCreateDateAsc().first().asReversed().asSequence().map { it.toMediaMetadata() }
                                    .filter { when(rule) {
                                        1 -> it.duration in 1..180
                                        2 -> it.id in downloaded || it.localUri != null
                                        3 -> FlowTaste.artistWeight(it.artists.firstOrNull()?.name.orEmpty()) > 0
                                        else -> true
                                    } }.take(200).toList()
                            }
                            val allowed = songs.distinctBy { recordingKey(it.title,it.artists.firstOrNull()?.name.orEmpty(),it.id) }
                                .filter { song ->
                                    val local = song.id in downloaded || song.localUri != null || song.id.startsWith("LOCAL_")
                                    (if (tab == 3) !local && song.id.matches(Regex("[A-Za-z0-9_-]{11}")) else !offline || local) &&
                                        (!clean || !song.explicit) && !RecommendationFilter.unwanted(song.toMediaItem()) &&
                                        (!AiMusicFilter.isOn || !AiMusicFilter.looksAi(song)) &&
                                        (tab == 1 || !FlowTaste.blocked(song.artists.map { it.name })) &&
                                        ((tab != 2 && tab != 4) || FlowTaste.mutedUntil(song.id) <= System.currentTimeMillis())
                                }
                            when(tab) {
                                2 -> djSequence(allowed,hour,player::cachedTrackAnalysis)
                                3 -> {
                                    var seconds = 0
                                    allowed.takeWhile { song ->
                                        val add = seconds < hours*3600
                                        seconds += song.duration.takeIf { it > 0 } ?: 210
                                        add
                                    }.take(100)
                                }
                                else -> allowed
                            }
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { message("Не удалось загрузить библиотеку") }
                    finally { busy = false }
                }
                when(tab) {
                    1 -> {
                        Row { listOf(7,30,365).forEach { n ->
                            TextButton(onClick={days=n}) { Text((if(days==n) "✓ " else "")+"$n дн.") }
                        } }
                        Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFFAF1238),Color(0xFF351333))),RoundedCornerShape(24.dp)).padding(22.dp)) {
                            Text("SWAG  /  $days дней",color=Color.White)
                            Text("$minutes мин",color=Color.White,fontSize=34.sp,fontWeight=FontWeight.Black)
                            Text("$count разных треков",color=Color.White)
                            if (count > 0) TextButton(onClick = {
                                val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_TEXT, "SWAG · За $days дн. я слушал музыку $minutes мин. Разных треков — $count.")
                                }
                                runCatching { context.startActivity(android.content.Intent.createChooser(share, "Моя статистика")) }
                                    .onFailure { message("Не найдено приложение для отправки") }
                            }) { Text("Поделиться статистикой", color = Color.White) }
                        }
                    }
                    2 -> {
                        Text("Учитываем время суток, твои вкусы и темп. Если есть анализ звука, подбираем близкие BPM и тональность.")
                        val (norm, setNorm) = rememberPreference(AudioNormalizationKey, true)
                        StudioSwitch("Выравнивать громкость в плеере",norm,setNorm)
                    }
                    3 -> {
                        val (train,setTrain) = rememberPreference(TrainBufferKey,false)
                        val (auto,setAuto) = rememberPreference(AutoDownloadOnLikeKey,false)
                        StudioSwitch("Длинный буфер в поездке",train,setTrain)
                        StudioSwitch("Скачивать новые лайки автоматически",auto,setAuto)
                        val (roaming, setRoaming) = rememberPreference(
                            androidx.datastore.preferences.core.booleanPreferencesKey("swag_block_roaming_downloads"), true)
                        StudioSwitch("Приостанавливать скачивание в роуминге", roaming, setRoaming)
                        TripStatus(lastTrip, clean, offline, ::play)
                        Text("Скачать из понравившихся. Уже скачанные пропускаем. Возможен расход мобильного трафика.")
                        Row { listOf(1,2,4).forEach { n ->
                            TextButton(onClick={hours=n}) { Text((if(hours==n) "✓ " else "")+"$n ч") }
                        } }
                    }
                    4 -> {
                        Text("Из понравившихся · обновляется при открытии")
                        listOf("Последние добавленные","До трёх минут","На устройстве","Любимые исполнители").forEachIndexed { i,name ->
                            TextButton(onClick={rule=i; prefs.edit().putInt("smart_rule",i).apply()}) { Text((if(i==rule) "✓ " else "")+name) }
                        }
                    }
                }
                if (busy) Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    repeat(3) { row ->
                        Spacer(Modifier.fillMaxWidth(1f-row*.15f).height(22.dp)
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha=.08f),RoundedCornerShape(10.dp)))
                    }
                }
                else if (items.isEmpty()) Text(if (tab==3) "Нет новых треков для скачивания" else "Нет доступных треков")
                else {
                    val free = remember(items, tab) { if (tab == 3) context.filesDir.usableSpace else 0L }
                    val selection = if (tab == 3) items.take(tripLimit(items.map { it.duration }, free)) else items
                    if (tab == 3) {
                        val estimate = items.sumOf { tripSize(it.duration) }
                        Text("На всю подборку ≈ ${(estimate + 1048575) / 1048576} МБ · свободно ${free / 1048576} МБ")
                        if (selection.size < items.size) Text(if (selection.isEmpty()) "Освободи место для скачивания. Оставляем 128 МБ в запасе."
                            else "Поместится ${selection.size} из ${items.size}. Оставляем 128 МБ в запасе.")
                    }
                    selection.take(5).forEachIndexed { i,s -> Text("${i+1}   ${s.title}  ·  ${s.artists.firstOrNull()?.name.orEmpty()}",maxLines=1) }
                    Button(enabled = tab!=3 || (!sent && !offline && selection.isNotEmpty()), onClick = {
                        if (tab != 3) play(items) else {
                            sent=true
                            lastTrip = selection.joinToString(",") { it.id }
                            prefs.edit().putString("trip_ids", lastTrip).apply()
                            val queued = selection.count { s ->
                                runCatching {
                                    val req=DownloadRequest.Builder(s.id,s.id.toUri()).setCustomCacheKey(s.id).setData(s.title.toByteArray()).build()
                                    DownloadService.sendAddDownload(context,ExoDownloadService::class.java,req,false)
                                }.isSuccess
                            }
                            message("Передано в загрузки · $queued из ${selection.size}")
                            if (queued < selection.size) sent=false
                        }
                    }) { Text(if(tab!=3) "Слушать · ${items.size}" else if(sent) "В очереди" else if(offline) "Нет сети" else "Скачать · ${selection.size}") }
                }
            }
        }
    }
}

@Composable
private fun StudioSwitch(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Switch(value,change)
    }
}

@Composable
private fun TripStatus(raw: String, clean: Boolean, offline: Boolean, play: (List<MediaMetadata>) -> Unit) {
    if (raw.isBlank()) return
    val db = LocalDatabase.current
    val context = LocalContext.current
    val ids = remember(raw) { raw.split(',').distinct().take(100) }
    val downloads by com.mochyy.mochymusic.LocalDownloadUtil.current.downloads.collectAsState()
    val tracks by produceState<List<MediaMetadata>>(emptyList(), raw, clean) {
        value = emptyList()
        value = withContext(Dispatchers.IO) {
            val rows = db.getSongsByIds(ids).associateBy { it.id }
            ids.mapNotNull { rows[it]?.toMediaMetadata() }.filter { s ->
                (!clean || !s.explicit) && !FlowTaste.blocked(s.artists.map { it.name }) &&
                    !RecommendationFilter.unwanted(s.toMediaItem()) &&
                    (!AiMusicFilter.isOn || !AiMusicFilter.looksAi(s))
            }
        }
    }
    val ready = tracks.filter { downloads[it.id]?.state == Download.STATE_COMPLETED }
    val failed = tracks.filter { downloads[it.id]?.state == Download.STATE_FAILED }
    val seconds = ready.sumOf { it.duration.coerceAtLeast(0) }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(18.dp))
        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Последняя подборка", fontWeight = FontWeight.Bold)
        Text("Доступно без сети · ${ready.size} из ${ids.size} · ${seconds / 60} мин")
        LinearProgressIndicator(progress = { ready.size.toFloat() / ids.size }, modifier = Modifier.fillMaxWidth())
        if (ready.isNotEmpty()) Button(onClick = { play(ready) }) { Text("Слушать скачанное") }
        if (failed.isNotEmpty()) TextButton(enabled = !offline, onClick = {
            val sent = failed.count { s ->
                runCatching {
                    val request = DownloadRequest.Builder(s.id, s.id.toUri()).setCustomCacheKey(s.id)
                        .setData(s.title.toByteArray()).build()
                    DownloadService.sendAddDownload(context, ExoDownloadService::class.java, request, false)
                }.isSuccess
            }
            Toast.makeText(context, "Запрошено повторно · $sent из ${failed.size}", Toast.LENGTH_SHORT).show()
        }) { Text("Повторить после ошибки · ${failed.size}") }
    }
}
