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
import com.mochyy.mochymusic.R
import androidx.compose.ui.res.painterResource
import com.mochyy.mochymusic.ui.component.SettingsItem

private val accent = Color(0xFFFF889B)

@Composable
internal fun QuickListening(open: (String) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs by context.dataStore.data.collectAsState(initial=null)
    var expanded by rememberSaveable { mutableIntStateOf(-1) }
    val sections = listOf("Звук и переходы","Текст песен","Сеть и поездки")
    val mode = prefs?.let { transitionModeOf(it) } ?: DefaultTransitionMode
    val wave = mode == CrossmixMode.CROSSMIX && prefs?.get(CrossmixStyleKey) ==
        com.mochyy.mochymusic.crossmix.CrossmixStyle.WaveEight.name
    val waveAuto = mode == CrossmixMode.CROSSMIX && prefs?.get(CrossmixStyleKey) ==
        com.mochyy.mochymusic.crossmix.CrossmixStyle.WaveAuto.name
    val relay = mode == CrossmixMode.CROSSMIX && prefs?.get(CrossmixStyleKey) ==
        com.mochyy.mochymusic.crossmix.CrossmixStyle.Relay.name
    val modeLabel = if (relay) "Перелив · DJ" else if (waveAuto) "Волна · Авто" else if (wave) "Волна · 8 тактов" else when (mode) {
        CrossmixMode.AUTO_CROSSFADE -> "Плавный переход"
        CrossmixMode.CROSSMIX -> "Микс с эффектами"
        CrossmixMode.MANUAL_CROSSFADE -> "Своя длительность"
        CrossmixMode.OFF -> "Без наложения"
    }
    val reading = RomanizeLanguageKeys.any { prefs?.get(it) == true }
    val (normalize,setNormalize) = rememberPreference(AudioNormalizationKey,true)
    val (translate,setTranslate) = rememberPreference(TranslateLyricsKey,false)
    val (train,setTrain) = rememberPreference(TrainBufferKey,false)
    val (auto,setAuto) = rememberPreference(AutoDownloadOnLikeKey,false)
    val (minimal,setMinimal) = rememberPreference(
        androidx.datastore.preferences.core.booleanPreferencesKey("swag_minimal_player"), false)
    val summaries = listOf(
        modeLabel + if (normalize) " · Громкость выровнена" else "",
        listOfNotNull("Транскрипция".takeIf { reading }, "Перевод".takeIf { translate })
            .joinToString(" · ").ifEmpty { "Оригинал" },
        (if (train) "В поездке" else "Обычный режим") + if (auto) " · Лайки скачиваются" else ""
    )
    val icons = listOf(R.drawable.equalizer, R.drawable.lyrics, R.drawable.storage)
    var looks by rememberSaveable { mutableStateOf(false) }
    val style = prefs?.get(PlayerStyleKey) ?: PlayerStyle.FLAGSHIP.name
    val currentLook = when (style) {
        PlayerStyle.TURNTABLE.name -> "Винил"
        PlayerStyle.LYRICS.name -> "Текст"
        PlayerStyle.POSTER.name -> if (prefs?.get(PosterVisualizerKey) == true) "Студия" else "Постер"
        PlayerStyle.FLAGSHIP.name -> when {
            minimal -> "Минимализм"
            prefs?.get(FlagshipBackgroundStyleKey) == PlayerBackgroundStyle.SOLID.name -> "Классика"
            (prefs?.get(FlagshipBackgroundStyleKey) ?: PlayerBackgroundStyle.AMBIENT.name) == PlayerBackgroundStyle.AMBIENT.name -> "Атмосфера"
            else -> "Свой стиль"
        }
        else -> "Свой стиль"
    }
    var news by rememberSaveable { mutableStateOf(false) }
    var help by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        SettingsSection("Быстрые настройки", buildList {
            sections.forEachIndexed { index, name ->
                val selected = expanded == index
                add(SettingsItem(title = { Text(name) }, descriptionText = summaries[index],
                    icon = painterResource(icons[index]), iconShape = CircleShape,
                    onClick = { expanded = if (selected) -1 else index },
                    trailingContent = { Icon(painterResource(if (selected) R.drawable.expand_less else R.drawable.expand_more),
                        if (selected) "Свернуть" else "Развернуть") }))
                if (selected) when (index) {
                    0 -> {
                        add(switchItem("QuickFade", "Автопереход", painterResource(R.drawable.graphic_eq),
                            mode == CrossmixMode.AUTO_CROSSFADE, { on ->
                                scope.launch { context.dataStore.edit {
                                    it[CrossmixModeKey] = (if (on) CrossmixMode.AUTO_CROSSFADE else CrossmixMode.OFF).name
                                    it[CrossfadeEnabledKey] = on
                                } }
                            }, description = "Плавно сводит соседние песни. Заменяет выбранный режим."))
                        add(switchItem("QuickRelay", "Перелив · DJ", painterResource(R.drawable.graphic_eq),
                            waveAuto, { enabled ->
                                scope.launch { context.dataStore.edit { it.setAdaptiveWave(enabled, true) } }
                            }, description = "Наложение в конце песни · 4–8 тактов. При выключении — автопереход."))
                        add(switchItem("QuickWaveAuto", "Волна · Авто", painterResource(R.drawable.graphic_eq),
                            waveAuto, { enabled ->
                                scope.launch { context.dataStore.edit { it.setAdaptiveWave(enabled) } }
                            }, description = "От 2 до 8 тактов под ритм и вокал. При выключении — автопереход."))
                        add(switchItem("QuickWave", "Волна · 8 тактов", painterResource(R.drawable.equalizer),
                            wave, { enabled ->
                                scope.launch { context.dataStore.edit {
                                    it[CrossmixModeKey] = (if (enabled) CrossmixMode.CROSSMIX else CrossmixMode.AUTO_CROSSFADE).name
                                    it[CrossfadeEnabledKey] = true
                                    it[CrossmixStyleKey] = if (enabled) com.mochyy.mochymusic.crossmix.CrossmixStyle.WaveEight.name else CrossmixStyleAuto
                                    if (enabled) {
                                        it[CrossmixTempoMatchKey] = CrossmixTempoMatch.FULL.name
                                    }
                                } }
                            }, description = "Сведение с подстройкой темпа и передачей баса. При выключении — автопереход."))
                        add(switchItem("QuickVolume", "Выравнивать громкость", painterResource(R.drawable.volume_up),
                            normalize, setNormalize, description = "Уменьшает разницу громкости между записями"))
                        add(linkItem("QuickMix", "Все режимы перехода", painterResource(R.drawable.tune),
                            onClick = { open("crossmix_settings") }))
                    }
                    1 -> {
                        add(switchItem("QuickRomanize", "Транскрипция", painterResource(R.drawable.lyrics), reading, { on ->
                            scope.launch { context.dataStore.edit { values ->
                                RomanizeLanguageKeys.forEach { values[it] = on }
                                if (!on) values[LyricsRomanizeAsMainKey] = false
                            } }
                        }, description = "Показывает произношение под строками песни"))
                        add(switchItem("QuickTranslate", "Сохранять перевод", painterResource(R.drawable.music_note),
                            translate, setTranslate, description = "Оставляет перевод включённым при смене песни"))
                        add(linkItem("QuickOriginal", "Только оригинал", painterResource(R.drawable.lyrics),
                            value = "Отключить перевод и транскрипцию", onClick = {
                                scope.launch {
                                    context.dataStore.edit { values ->
                                        RomanizeLanguageKeys.forEach { values[it] = false }
                                        values[LyricsRomanizeAsMainKey] = false
                                        values[TranslateLyricsKey] = false
                                        values[YouTubeCaptionTranslationKey] = false
                                    }
                                    com.mochyy.mochymusic.lyrics.LyricsTranslationHelper.hideForSession()
                                }
                            }))
                    }
                    else -> {
                        add(switchItem("QuickTravel", "В поездке", painterResource(R.drawable.cached), train, setTrain,
                            description = "Больше музыки в буфере, выше расход трафика"))
                        add(switchItem("QuickLikes", "Скачивать новые лайки", painterResource(R.drawable.library_music),
                            auto, setAuto, description = "Новые любимые треки будут доступны без сети"))
                        add(linkItem("QuickStorage", "Память и кеш", painterResource(R.drawable.storage),
                            onClick = { open("storage_settings") }))
                    }
                }
            }
            add(linkItem("LookPicker", "Стиль плеера", painterResource(R.drawable.tune),
                value = currentLook, onClick = { looks = true }))
            add(switchItem("QuickMinimal", "Чистый плеер", painterResource(R.drawable.music_note), minimal, setMinimal,
                description = if (minimal) "Карточки и громкость скрыты" else "Скрыть нижние карточки и полосу громкости"))
        })
        SettingsSection("Звук и данные", listOf(
            linkItem("SoundLabQuick", "Обработка звука", painterResource(R.drawable.equalizer),
                value = "Эквалайзер, эффекты и профили", onClick = { open("audio_lab") }),
            linkItem("CloudQuick", "Облачные копии", painterResource(R.drawable.backup),
                value = if (prefs?.get(CloudBackupAutoKey) == true) "По расписанию" else "Автосохранение выключено",
                onClick = { open("integrations_settings/backup") })
        ))
        SettingsSection("О приложении", listOf(
            linkItem("SwagChanges", "Что нового в SWAG 12.1", painterResource(R.drawable.info),
                value = "FLOW, переходы и настройки", onClick = { news = true }),
            linkItem("QuickHelp", "Помощь и диагностика", painterResource(R.drawable.settings),
                onClick = { help = true }),
            linkItem("QuickPerformance", "Диагностика воспроизведения", painterResource(R.drawable.graphic_eq),
                value = "Engine 2.0 · Буфер и плавность", onClick = { open("playback_diagnostics") })
        ))
    }
    if (looks) AlertDialog(onDismissRequest = { looks = false },
        title = { Text("Стиль плеера") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                listOf(
                    Triple("Классика", "Обложка на однотонном фоне", PlayerStyle.FLAGSHIP),
                    Triple("Винил", "Пластинка с тонармом", PlayerStyle.TURNTABLE),
                    Triple("Атмосфера", "Движущиеся цвета обложки", PlayerStyle.FLAGSHIP),
                    Triple("Текст", "Слова песни крупным планом", PlayerStyle.LYRICS),
                    Triple("Минимализм", "Без карточек и полосы громкости", PlayerStyle.FLAGSHIP),
                    Triple("Студия", "Постер с визуализатором", PlayerStyle.POSTER)
                ).forEach { (name, hint, target) ->
                    Row(Modifier.fillMaxWidth().clickable {
                        scope.launch {
                            context.dataStore.edit { values ->
                                values[PlayerStyleKey] = target.name
                                values[androidx.datastore.preferences.core.booleanPreferencesKey("swag_minimal_player")] = name == "Минимализм"
                                if (target == PlayerStyle.POSTER) values[PosterVisualizerKey] = true
                                if (target == PlayerStyle.FLAGSHIP) {
                                    values[FlagshipBackgroundStyleKey] = if (name == "Атмосфера") PlayerBackgroundStyle.AMBIENT.name else PlayerBackgroundStyle.SOLID.name
                                    values[PlayerCoverStyleKey] = if (name == "Атмосфера") PlayerCoverStyle.EDGE_TO_EDGE.name else PlayerCoverStyle.SQUARED.name
                                }
                            }
                            looks = false
                        }
                    }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = currentLook == name, onClick = null)
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Text(name, style = MaterialTheme.typography.titleMedium)
                            Text(hint, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { looks = false }) { Text("Закрыть") } })
    if (help) ListeningHelp(modeLabel) { help = false }
    if (news) AlertDialog(onDismissRequest = { news = false }, title = { Text("SWAG 12.1") },
        text = { Text("В FLOW появился режим «Энергия». Знакомые песни чередуются с открытиями.\n\nВ быстрых настройках можно выбрать один из шести стилей плеера.\n\nВ статистике выберите день недели, чтобы увидеть активность по часам.\n\nАвтопереход учитывает ритм, когда доступны данные обоих треков.") },
        confirmButton = { TextButton(onClick = { news = false }) { Text("Понятно") } })
}

@Composable
private fun MoreSettings(label: String, onClick: () -> Unit) {
    Text(label, color=accent,modifier=Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=onClick).padding(vertical=14.dp))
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
private fun ListeningHelp(mode: String, dismiss: () -> Unit) {
    val context = LocalContext.current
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
    AlertDialog(onDismissRequest = { dismiss() }, title = { Text("Помощь и диагностика") },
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
            dismiss()
        }) { Text("Скопировать") } },
        dismissButton = { TextButton(onClick = { dismiss() }) { Text("Закрыть") } })
}

internal fun androidx.datastore.preferences.core.MutablePreferences.setAdaptiveWave(enabled: Boolean, relay: Boolean = false) {
    this[CrossmixModeKey] = (if (enabled) CrossmixMode.CROSSMIX else CrossmixMode.AUTO_CROSSFADE).name
    this[CrossfadeEnabledKey] = true
    this[CrossmixStyleKey] = if (!enabled) CrossmixStyleAuto else if (relay) com.mochyy.mochymusic.crossmix.CrossmixStyle.Relay.name else com.mochyy.mochymusic.crossmix.CrossmixStyle.WaveAuto.name
    if (enabled) this[CrossmixTempoMatchKey] = CrossmixTempoMatch.FULL.name
}
