package com.mochyy.mochymusic.ui.screens.settings

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.edit
import com.mochyy.mochymusic.constants.*
import com.mochyy.mochymusic.ui.player.RomanizeLanguageKeys
import com.mochyy.mochymusic.utils.dataStore
import com.mochyy.mochymusic.utils.rememberPreference
import kotlinx.coroutines.launch

private val accent = Color(0xFFFF889B)
private val subtitle = Color(0xFFC9C2CB)

@Composable
internal fun QuickListening(open: (String) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs by context.dataStore.data.collectAsState(initial=null)
    var expanded by rememberSaveable { mutableIntStateOf(-1) }
    val sections = listOf("Звук и переходы","Текст песен","Сеть и поездки")
    val mode = prefs?.let { transitionModeOf(it) } ?: DefaultTransitionMode
    val modeLabel = when (mode) {
        CrossmixMode.AUTO_CROSSFADE -> "Плавный переход"
        CrossmixMode.CROSSMIX -> "Микс с эффектами"
        CrossmixMode.MANUAL_CROSSFADE -> "Своя длительность"
        CrossmixMode.OFF -> "Без наложения"
    }
    Column(modifier.fillMaxWidth().padding(horizontal=20.dp, vertical=6.dp)
        .clip(RoundedCornerShape(24.dp)).background(Color(0xFF201D23)).padding(horizontal=16.dp,vertical=10.dp)) {
        Text("Быстрые настройки",color=accent,fontSize=13.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(vertical=6.dp))
        sections.forEachIndexed { index, name ->
            val selected = expanded == index
            if (index != 0) HorizontalDivider(color=Color.White.copy(alpha=.08f))
            Row(Modifier.fillMaxWidth().clickable(role=Role.Button) { expanded=if(selected) -1 else index }
                .padding(vertical=14.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name,color=Color.White,fontWeight=FontWeight.SemiBold,fontSize=16.sp)
                    if(index==0) Text(modeLabel,color=subtitle,fontSize=13.sp)
                }
                Text(if (selected) "−" else "+", color=accent,fontSize=22.sp)
            }
            AnimatedVisibility(selected,enter=expandVertically(tween(280))+fadeIn(tween(230)),
                exit=shrinkVertically(tween(230))+fadeOut(tween(140))) {
                Column(Modifier.fillMaxWidth().padding(bottom=12.dp)) {
                    when(index) {
                        0 -> {
                            val (normalize,setNormalize) = rememberPreference(AudioNormalizationKey,true)
                            QuickControl("Плавный переход","Следующая песня появляется постепенно, предыдущая затихает. В автоматическом режиме длительность зависит от темпа и пауз. Включение заменит ручной режим или микс с эффектами.",
                                mode==CrossmixMode.AUTO_CROSSFADE) { on ->
                                scope.launch { context.dataStore.edit {
                                    it[CrossmixModeKey]=(if(on) CrossmixMode.AUTO_CROSSFADE else CrossmixMode.OFF).name
                                    it[CrossfadeEnabledKey]=on
                                } }
                            }
                            QuickControl("Выравнивать громкость","Снижает разницу в громкости между записями, если источник передал данные об уровне звука.",normalize,setNormalize)
                            MoreSettings("Все режимы перехода") { open("crossmix_settings") }
                        }
                        1 -> {
                            val (translate,setTranslate) = rememberPreference(TranslateLyricsKey,false)
                            val reading = RomanizeLanguageKeys.any { prefs?.get(it) == true }
                            QuickControl("Транскрипция","Показывает произношение под строкой песни. Когда выключено, остаются исходные слова.",reading) { on ->
                                scope.launch { context.dataStore.edit { values ->
                                    RomanizeLanguageKeys.forEach { values[it]=on }
                                    if (!on) values[LyricsRomanizeAsMainKey]=false
                                } }
                            }
                            QuickControl("Продолжать перевод","Перевод включается из меню текста. С этой опцией он остаётся включённым при смене песни.",translate,setTranslate)
                            MoreSettings("Только оригинал") {
                                scope.launch {
                                    context.dataStore.edit { values ->
                                        RomanizeLanguageKeys.forEach { values[it]=false }
                                        values[LyricsRomanizeAsMainKey]=false
                                        values[TranslateLyricsKey]=false
                                        values[YouTubeCaptionTranslationKey]=false
                                    }
                                    com.mochyy.mochymusic.lyrics.LyricsTranslationHelper.hideForSession()
                                    android.widget.Toast.makeText(context,"Оставлен оригинал",android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        else -> {
                            val (train,setTrain) = rememberPreference(TrainBufferKey,false)
                            val (auto,setAuto) = rememberPreference(AutoDownloadOnLikeKey,false)
                            QuickControl("Режим поездки","Заранее загружает больше следующей песни при наличии места в кэше. Расход трафика может вырасти. Для долгой поездки скачай музыку заранее.",train,setTrain)
                            QuickControl("Скачивать новые лайки","Новые понравившиеся треки сохраняются на устройстве для прослушивания без сети. Потребуется место в памяти.",auto,setAuto)
                            MoreSettings("Память и кэш") { open("storage_settings") }
                        }
                    }
                }
            }
        }
        HorizontalDivider(color=Color.White.copy(alpha=.08f))
        val (minimal, setMinimal) = rememberPreference(
            androidx.datastore.preferences.core.booleanPreferencesKey("swag_minimal_player"), false)
        QuickControl("Чистый плеер", "Скрывает нижнюю стопку карточек и полосу громкости. Выключи, чтобы вернуть выбранный вид.", minimal, setMinimal)
        ListeningHelp(modeLabel)
    }
}

@Composable
private fun MoreSettings(label: String, onClick: () -> Unit) {
    Text(label, color=accent,modifier=Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=onClick).padding(vertical=14.dp))
}

@Composable
private fun QuickControl(label: String, explanation: String, checked: Boolean, change: (Boolean)->Unit) {
    var show by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),fontSize=15.sp,color=Color.White)
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(role=Role.Button){ show=true }
            .semantics { contentDescription="Справка — $label" },contentAlignment=Alignment.Center) {
            Box(Modifier.size(24.dp).border(1.dp,subtitle,CircleShape),contentAlignment=Alignment.Center) {
                Text("?",color=subtitle,fontSize=14.sp)
            }
        }
        Switch(checked,change,colors=SwitchDefaults.colors(checkedTrackColor=Color(0xFFC72448),checkedThumbColor=Color.White))
    }
    if (show) AlertDialog(onDismissRequest={show=false},title={Text(label)},text={Text(explanation)},
        confirmButton={TextButton(onClick={show=false}) {Text("Понятно")}})
}

@Composable
internal fun TransitionGuide() {
    var show by rememberSaveable { mutableStateOf(false) }
    MoreSettings("Как выбрать режим перехода?") { show=true }
    if (show) AlertDialog(
        onDismissRequest={show=false},
        title={Text("Переходы между песнями")},
        text={Text("Автоматический — плавная смена громкости. Подходит для обычного прослушивания.\n\nРучной — длительность задаёшь сам.\n\nМикс — может менять темп и добавлять эффекты. Если слышишь скачки громкости, выбери автоматический.\n\nБез наложения — песни идут по очереди. Подходит для концертных альбомов и аудиокниг.")},
        confirmButton={TextButton(onClick={show=false}) {Text("Понятно")}}
    )
}

@Composable
private fun ListeningHelp(mode: String) {
    val context = LocalContext.current
    var show by rememberSaveable { mutableStateOf(false) }
    MoreSettings("Помощь и диагностика") { show = true }
    if (!show) return
    val database = com.mochyy.mochymusic.LocalDatabase.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var integrity by remember { mutableStateOf("") }
    val report = remember(mode) {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        val network = runCatching {
            val service = context.getSystemService(android.net.ConnectivityManager::class.java)
            val caps = service?.let { it.getNetworkCapabilities(it.activeNetwork) }
            when {
                caps == null -> "нет сведений о сети"
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "мобильная сеть"
                else -> "другая сеть"
            }
        }.getOrDefault("неизвестно")
        val free = context.filesDir.usableSpace / 1048576
        "SWAG $version · Android ${android.os.Build.VERSION.SDK_INT} (API)\nСеть — $network\nПереход — $mode\nСвободно — $free МБ"
    }
    AlertDialog(onDismissRequest = { show = false }, title = { Text("Помощь и диагностика") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val tips = listOf(
                    "Почему песен меньше, чем совпадений?" to "Одна запись может встретиться в нескольких списках. Проверь число новых композиций в отчёте. Уже сохранённые треки остаются на месте.",
                    "Как слушать в поезде?" to "На главной открой «В дорогу». Скачай подборку по Wi-Fi и проверь, сколько минут доступно без сети. Длинный буфер помогает при коротких обрывах.",
                    "Почему меняется громкость?" to "На время проверки отключи наложение песен. Если разница осталась, включи выравнивание громкости в настройках звука.",
                    "Как слушать на Станции?" to "Для вывода звука телефона используй Bluetooth. Поиск песни в другом сервисе не передаёт очередь SWAG на колонку."
                )
                tips.forEach { (question, answer) ->
                    var visible by rememberSaveable { mutableStateOf(false) }
                    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { visible = !visible }.padding(vertical = 10.dp)) {
                        Text(if (visible) "−  $question" else "+  $question", fontWeight = FontWeight.Bold)
                        AnimatedVisibility(visible = visible) { Text(answer, Modifier.padding(top = 8.dp)) }
                    }
                }
                TextButton(enabled = !checking, onClick = {
                    checking = true
                    scope.launch {
                        try {
                            integrity = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                val db = database.openHelper.readableDatabase
                                val ok = db.query("PRAGMA quick_check(1)").use { it.moveToFirst() && it.getString(0) == "ok" }
                                val broken = db.query("PRAGMA foreign_key_check").use { it.count }
                                when {
                                    !ok -> "Проверка базы выявила ошибку. Сохрани отдельную копию перед восстановлением."
                                    broken > 0 -> "Нарушенных связей — $broken. Сохрани отдельную копию и сравни с последней рабочей версией."
                                    else -> "Ошибок структуры и связей не обнаружено."
                                }
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (_: Exception) { integrity = "Проверка не завершилась. Попробуй ещё раз после импорта." }
                        finally { checking = false }
                    }
                }) { Text(if (checking) "Проверяем…" else "Проверить библиотеку без изменений") }
                if (integrity.isNotEmpty()) Text(integrity)
                Text("Скопируется только этот отчёт", fontWeight = FontWeight.Bold)
                Text(report)
            }
        },
        confirmButton = { TextButton(onClick = {
            context.getSystemService(android.content.ClipboardManager::class.java)
                ?.setPrimaryClip(android.content.ClipData.newPlainText("SWAG", report))
            show = false
        }) { Text("Скопировать") } },
        dismissButton = { TextButton(onClick = { show = false }) { Text("Закрыть") } })
}
