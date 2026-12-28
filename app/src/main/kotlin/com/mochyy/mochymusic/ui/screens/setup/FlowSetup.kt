package com.mochyy.mochymusic.ui.screens.setup

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.datastore.preferences.core.*
import com.mochyy.mochymusic.constants.*
import com.mochyy.mochymusic.utils.dataStore
import kotlinx.coroutines.launch

internal val FlowIntroDone = booleanPreferencesKey("swag.flow.intro.v1")
internal val FlowArtists = stringSetPreferencesKey("swag.flow.artists")
internal val FlowGenres = stringSetPreferencesKey("swag.flow.genres")
private val choices = linkedMapOf(
    "Русский рэп" to listOf("КРИСПИ","Экси","Скриптонит","ЛСП","Miyagi","25/17"),
    "Поп" to listOf("Дора","Zivert","Моя Мишель","The Weeknd"),
    "Рок" to listOf("Нервы","кис-кис","Танцы Минус","Кино"),
    "Инди" to listOf("Молчат Дома","Буерак","The Neighbourhood"),
    "Электроника" to listOf("Daft Punk","Disclosure","RÜFÜS DU SOL"),
    "Фонк" to listOf("DVRST","Kordhell","INTERWORLD"),
    "Хип-хоп" to listOf("Kendrick Lamar","Eminem","Travis Scott"),
    "Метал" to listOf("Metallica","Slipknot","Linkin Park"),
    "R&B" to listOf("SZA","Frank Ocean","The Weeknd"),
    "Джаз" to listOf("Miles Davis","Nina Simone","John Coltrane"),
    "Классика" to listOf("Шопен","Чайковский","Моцарт"),
    "K-pop" to listOf("BTS","BLACKPINK","Stray Kids"),
)
internal fun starterArtists(prefs: Preferences): List<String> {
    val selected = prefs[FlowArtists].orEmpty()
    val fromGenres = prefs[FlowGenres].orEmpty().shuffled().flatMap { choices[it].orEmpty().shuffled() }
    return com.mochyy.mochymusic.flowSeeds(selected.shuffled(), fromGenres)
}
private val red = Color(0xFFFF395C)
private val muted = Color(0xFFCBC5CD)

@Composable
internal fun FlowSetup(auto: Boolean, existing: Boolean, dismiss: () -> Unit) {
    val context = LocalContext.current
    val store = context.dataStore
    val prefs by store.data.collectAsState(initial = null)
    val initial = prefs ?: return
    if (!com.mochyy.mochymusic.showFlowInvite(auto, initial[FlowIntroDone] == true)) return
    var step by rememberSaveable { mutableIntStateOf(if (auto && existing) -1 else 0) }
    var genres by rememberSaveable { mutableStateOf(ArrayList(initial[FlowGenres].orEmpty())) }
    var artists by rememberSaveable { mutableStateOf(ArrayList(initial[FlowArtists].orEmpty())) }
    var custom by rememberSaveable { mutableStateOf("") }
    var style by rememberSaveable { mutableStateOf(initial[PlayerStyleKey] ?: PlayerStyle.FLAGSHIP.name) }
    var travel by rememberSaveable { mutableStateOf(initial[TrainBufferKey] ?: false) }
    var cross by rememberSaveable { mutableStateOf(initial[CrossfadeEnabledKey] ?: false) }
    var hide by rememberSaveable { mutableStateOf(initial[HideExplicitKey] ?: false) }
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    fun close(applyChanges: Boolean) {
        if (saving) return
        if (!applyChanges && !auto) { dismiss(); return }
        saving = true
        scope.launch {
            try {
                store.edit { out ->
                    out[FlowIntroDone] = true
                    if (applyChanges) {
                        out[FlowArtists] = artists.toSet()
                        out[FlowGenres] = genres.toSet()
                        if (style != (initial[PlayerStyleKey] ?: PlayerStyle.FLAGSHIP.name)) out[PlayerStyleKey] = style
                        if (travel != (initial[TrainBufferKey] ?: false)) out[TrainBufferKey] = travel
                        if (cross != (initial[CrossfadeEnabledKey] ?: false)) out[CrossfadeEnabledKey] = cross
                        if (hide != (initial[HideExplicitKey] ?: false)) out[HideExplicitKey] = hide
                    }
                }
                dismiss()
            } catch (e: java.io.IOException) {
                saving = false
                android.widget.Toast.makeText(context, "Не удалось сохранить настройки", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    Dialog(onDismissRequest = { if (step > 0) step-- else close(false) },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Column(Modifier.padding(14.dp).widthIn(max = 470.dp).fillMaxWidth().clip(RoundedCornerShape(32.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF401222),Color(0xFF16151A),Color(0xFF101013)))).padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("SWAG   /   FLOW", color = red, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { close(false) }, enabled = !saving) { Text(if (auto) "Пропустить" else "Отмена", color = muted) }
            }
            if (step >= 0) {
                val fraction by animateFloatAsState((step + 1) / 4f, tween(350), label = "progress")
                Box(Modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(.12f), CircleShape)) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(red, CircleShape))
                }
            }
            AnimatedContent(targetState = step, modifier = Modifier.weight(1f, fill = false),
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (fadeIn(tween(240)) + slideInHorizontally { dir * it / 6 }) togetherWith
                        (fadeOut(tween(140)) + slideOutHorizontally { -dir * it / 6 })
                }, label = "setup") { page ->
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val title = listOf("Настроим SWAG?","Что ты слушаешь?","Кто у тебя на повторе?","Выбери плеер","Как будем слушать?")[page+1]
                    Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 31.sp)
                    Text(listOf("Подбери музыку для FLOW и выбери вид плеера. Настройки можно изменить позже на главной в FLOW.",
                        "Выбери любые жанры. Они помогут запустить FLOW даже без истории прослушиваний.",
                        "Отметь любимых или добавь своих. Для запуска FLOW SWAG ищет музыку выбранных артистов в каталоге.",
                        "Выбор изменит экран воспроизведения. Остальные стили доступны в настройках плеера.",
                        "Изменения вступят в силу после сохранения.")[page+1],color = muted, fontSize = 14.sp)
                    when (page) {
                        0 -> options(choices.keys.toList(), genres) { genres = it }
                        1 -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(custom, { custom = it.take(64) }, singleLine = true,
                                    textStyle = androidx.compose.ui.text.TextStyle(color = Color.White),
                                    placeholder = { Text("Имя исполнителя",color = muted) }, modifier = Modifier.weight(1f))
                                TextButton(enabled = custom.isNotBlank(), onClick = {
                                    artists = ArrayList((artists + custom.trim()).distinctBy { it.lowercase() })
                                    custom = ""
                                }) { Text("Добавить",color = red) }
                            }
                            val names = (genres.flatMap { choices[it].orEmpty() } + choices.values.flatten()).distinct()
                            options((artists.filterNot { it in names } + names), artists) { artists = it }
                        }
                        2 -> listOf(PlayerStyle.FLAGSHIP,PlayerStyle.TURNTABLE,PlayerStyle.POSTER).forEachIndexed { index, design ->
                            val on = style == design.name
                            val tint by animateColorAsState(if (on) red.copy(.24f) else Color.White.copy(.06f), label = "preset")
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(tint)
                                .clickable { style = design.name }.padding(12.dp),verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(54.dp).clip(if (index == 1) CircleShape else RoundedCornerShape(10.dp))
                                    .background(Brush.linearGradient(listOf(red,Color(0xFF470629),Color.Black))),contentAlignment = Alignment.Center) {
                                    Text(listOf("▶","◉","▂▅▇▃")[index], color = Color.White)
                                }
                                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                    Text(listOf("Обложка","Винил","Постер")[index],color = Color.White,fontWeight = FontWeight.Bold)
                                    Text(listOf("Цвета альбома","Вращающаяся пластинка","Визуализатор звука")[index],color = muted,fontSize = 12.sp)
                                }
                                if (on) Text("✓",color = red)
                            }
                        }
                        3 -> {
                            setting("В поездке","Больше запаса звука при слабом сигнале. Расход трафика может вырасти.",travel) { travel = it }
                            setting("Кроссфейд","Плавный переход между песнями.",cross) { cross = it }
                            setting("Скрывать 18+","Фильтровать записи с пометкой Explicit.",hide) { hide = it }
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (step > 0) TextButton(onClick = { step-- },enabled = !saving) { Text("Назад",color = muted) }
                Button(onClick = {
                    if (step == 1 && custom.isNotBlank()) {
                        artists = ArrayList((artists + custom.trim()).distinctBy { it.lowercase() })
                        custom = ""
                    }
                    if (step == 3) close(true) else step++
                },enabled = !saving,modifier = Modifier.weight(1f),colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFCC123D))) {
                    Text(when(step) { -1 -> "Настроить"; 3 -> "Сохранить"; else -> "Далее  ·  ${step+1}/4" },color = Color.White)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun options(names: List<String>, selected: List<String>, change: (ArrayList<String>) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEach { name ->
            val active = name in selected
            val color by animateColorAsState(if (active) Color(0xFFCC123D) else Color.White.copy(.09f), label = "choice")
            Text(if (active) "✓ $name" else name,color = Color.White, fontSize = 14.sp,
                modifier = Modifier.clip(CircleShape).background(color).clickable {
                    change(ArrayList(if (active) selected - name else selected + name))
                }.padding(horizontal = 13.dp,vertical = 13.dp))
        }
    }
}

@Composable
private fun setting(title: String, description: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title,color = Color.White,fontWeight = FontWeight.Bold)
            Text(description,color = muted,fontSize = 13.sp)
        }
        Switch(checked,change,colors = SwitchDefaults.colors(checkedTrackColor = red, checkedThumbColor = Color.White))
    }
}
