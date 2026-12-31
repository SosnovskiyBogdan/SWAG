package com.mochyy.mochymusic.ui.screens.setup
import com.mochyy.mochymusic.ui.screens.settings.setRelay

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import com.mochyy.mochymusic.ui.screens.gesture.PlayerStylePreview
import kotlin.math.*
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
internal fun FlowSetup(auto: Boolean, dismiss: () -> Unit) {
    val context = LocalContext.current
    val store = context.dataStore
    val prefs by store.data.collectAsState(initial = null)
    val initial = prefs ?: return
    if (!com.mochyy.mochymusic.showFlowInvite(auto, initial[FlowIntroDone] == true)) return
    val scope = rememberCoroutineScope()
    val pages = if (auto) listOf(0, 2) else listOf(0, 2, 3)
    val pager = rememberPagerState { pages.size }
    val step = pager.currentPage
    fun move(delta: Int) { scope.launch { pager.animateScrollToPage((pager.currentPage + delta).coerceIn(0, pager.pageCount - 1)) } }
    var genres by rememberSaveable { mutableStateOf(ArrayList(initial[FlowGenres].orEmpty())) }
    var artists by rememberSaveable { mutableStateOf(ArrayList(initial[FlowArtists].orEmpty())) }
    var custom by rememberSaveable { mutableStateOf("") }
    var style by rememberSaveable { mutableStateOf(initial[PlayerStyleKey] ?: PlayerStyle.FLAGSHIP.name) }
    var travel by rememberSaveable { mutableStateOf(initial[TrainBufferKey] ?: false) }
    var cross by rememberSaveable { mutableStateOf(com.mochyy.mochymusic.constants.transitionModeOf(initial) != com.mochyy.mochymusic.constants.CrossmixMode.OFF) }
    var hide by rememberSaveable { mutableStateOf(initial[HideExplicitKey] ?: false) }
    var black by rememberSaveable { mutableStateOf(initial[PureBlackKey] ?: false) }
    var swipe by rememberSaveable { mutableStateOf(initial[PlayerSwipeDownAnywhereKey] ?: false) }
    var wave by rememberSaveable { mutableStateOf(initial[SeekBarStyleKey] == "M3_EXPRESSIVE") }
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
                        out[FlowArtists] = (artists + listOf(custom.trim()).filter { it.isNotBlank() }).distinctBy { it.lowercase() }.toSet()
                        out[FlowGenres] = genres.toSet()
                        if (black != (initial[PureBlackKey] ?: false)) out[PureBlackKey] = black
                        if (swipe != (initial[PlayerSwipeDownAnywhereKey] ?: false)) out[PlayerSwipeDownAnywhereKey] = swipe
                        if (wave != (initial[SeekBarStyleKey] == "M3_EXPRESSIVE")) out[SeekBarStyleKey] = if (wave) "M3_EXPRESSIVE" else "DEFAULT"
                        if (style != (initial[PlayerStyleKey] ?: PlayerStyle.FLAGSHIP.name)) out[PlayerStyleKey] = style
                        if (travel != (initial[TrainBufferKey] ?: false)) out[TrainBufferKey] = travel
                        out.setRelay(cross)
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
    Dialog(onDismissRequest = { if (step > 0) move(-1) else close(false) },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Column(Modifier.imePadding().padding(12.dp).widthIn(max = 490.dp).fillMaxWidth().fillMaxHeight(.89f).clip(RoundedCornerShape(32.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF461221),Color(0xFF181217),Color(0xFF0C0C10)))).padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("SWAG   /   FLOW", color = red, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { close(false) }, enabled = !saving) { Text(if (auto) "Пропустить" else "Отмена", color = muted) }
            }
            if (step >= 0) {
                val fraction by animateFloatAsState((step + 1f) / pages.size, tween(350), label = "progress")
                Box(Modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(.12f), CircleShape)) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(red, CircleShape))
                }
            }
            HorizontalPager(state = pager, modifier = Modifier.weight(1f), verticalAlignment = Alignment.Top,
                userScrollEnabled = !saving && pages[step] != 2) { index ->
                val page = pages[index]
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val title = when (page) {
                        0 -> "Что тебе нравится?"
                        2 -> "Выбери плеер"
                        else -> "Воспроизведение"
                    }
                    Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 26.sp)
                    Text(when (page) {
                        0 -> "Выбери жанры или добавь исполнителей. Дальше FLOW учтёт твои лайки и пропуски."
                        2 -> "Листай стили и нажми на понравившийся. Выбор можно изменить позже."
                        else -> "Эти параметры можно изменить в настройках."
                    }, color = muted, fontSize = 14.sp)
                    when (page) {
                        0 -> {
                            options(choices.keys.toList(), genres) { genres = it }
                            Text("Любимые исполнители", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(custom, { custom = it.take(64) }, singleLine = true,
                                    textStyle = androidx.compose.ui.text.TextStyle(color = Color.White),
                                    placeholder = { Text("Имя исполнителя",color = muted) }, modifier = Modifier.weight(1f))
                                TextButton(enabled = custom.isNotBlank(), onClick = {
                                    artists = ArrayList((artists + custom.trim()).distinctBy { it.lowercase() })
                                    custom = ""
                                }) { Text("Добавить",color = red) }
                            }
                            val names = (artists + genres.flatMap { choices[it].orEmpty().take(3) }.take(8)).distinct()
                            options(names, artists) { artists = it }
                        }
                        2 -> StyleCarousel(style) { style = it }
                        3 -> {
                            setting("Чёрный фон","Глубокий чёрный в тёмной теме AMOLED.",black) { black = it }
                            setting("Жест сворачивания","Проведи вниз в любой части плеера.",swipe) { swipe = it }
                            setting("Волна на шкале","Анимированная полоса перемотки в основном плеере.",wave) { wave = it }
                            setting("В поездке","Больше запаса звука при слабом сигнале. Расход трафика может вырасти.",travel) { travel = it }
                            setting("Перелив · DJ","Следующий трек вступает в ритм предыдущего.",cross) { cross = it }
                            setting("Скрывать 18+","Фильтровать записи с пометкой Explicit.",hide) { hide = it }
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (step > 0) TextButton(onClick = { move(-1) },enabled = !saving) { Text("Назад",color = muted) }
                Button(onClick = {
                    if (step == 0 && custom.isNotBlank()) {
                        artists = ArrayList((artists + custom.trim()).distinctBy { it.lowercase() })
                        custom = ""
                    }
                    if (step == pages.lastIndex) close(true) else move(1)
                },enabled = !saving,modifier = Modifier.weight(1f).heightIn(min = 52.dp),colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFCC123D))) {
                    Text(if (step == pages.lastIndex) "Сохранить" else "Далее  ·  ${step+1}/${pages.size}",color = Color.White)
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

@Composable
private fun StyleCarousel(selected: String, pick: (String) -> Unit) {
    val styles = listOf(PlayerStyle.FLAGSHIP, PlayerStyle.TURNTABLE, PlayerStyle.LYRICS, PlayerStyle.IPOD, PlayerStyle.BEDSIDE)
    val labels = listOf("Обложка", "Винил", "Текст песни", "Классика", "Ночные часы")
    val hints = listOf("Цвета альбома и крупная обложка", "Пластинка и тонарм для перемотки", "Слова песни на весь экран", "Колесо управления и компактный экран", "Крупное время и минимум света")
    val pager = rememberPagerState(initialPage = styles.indexOfFirst { it.name == selected }.coerceAtLeast(0)) { styles.size }
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val inset = ((maxWidth - 164.dp) / 2).coerceAtLeast(0.dp)
        HorizontalPager(state = pager, contentPadding = PaddingValues(horizontal = inset), pageSpacing = 10.dp,
            modifier = Modifier.fillMaxWidth().height(244.dp)) { index ->
            val on = styles[index].name == selected
            Box(Modifier.fillMaxSize().graphicsLayer {
                val d = abs(pager.currentPage - index + pager.currentPageOffsetFraction).coerceAtMost(1f)
                scaleX = 1f - d * .14f
                scaleY = scaleX
                alpha = 1f - d * .55f
            }.clip(RoundedCornerShape(23.dp)).background(Color(0xff24202a))
                .border(2.dp, if (on) red else Color.White.copy(.12f),RoundedCornerShape(23.dp))
                .clickable { pick(styles[index].name); scope.launch { pager.animateScrollToPage(index) } }.padding(10.dp)) {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp))) { PlayerStylePreview(styles[index]) }
            }
        }
    }
    LaunchedEffect(pager.settledPage) {
        if (styles.any { it.name == selected } || pager.settledPage != 0) pick(styles[pager.settledPage].name)
    }
    val index = pager.currentPage
    Column(Modifier.fillMaxWidth(),horizontalAlignment = Alignment.CenterHorizontally) {
        Text(labels[index],color = Color.White,fontSize = 20.sp,fontWeight = FontWeight.Bold)
        Text(hints[index],color = muted,fontSize = 13.sp)
        TextButton(onClick = { pick(styles[index].name) }) {
            Text(if (styles[index].name == selected) "✓  Выбрано" else "Выбрать этот плеер",color = red)
        }
    }
}
