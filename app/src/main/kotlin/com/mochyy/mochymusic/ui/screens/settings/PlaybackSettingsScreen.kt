package com.mochyy.mochymusic.ui.screens.settings

import android.annotation.SuppressLint
import android.content.Context
import com.mochyy.mochymusic.ui.screens.devices.showDeviceIntegration
import com.mochyy.mochymusic.ui.screens.together.showListenTogetherSheet
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.res.pluralStringResource
import kotlin.math.roundToInt
import androidx.navigation.NavController
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.constants.DontSkipOnFailureKey
import com.mochyy.mochymusic.constants.MixWithOtherAppsKey
import com.mochyy.mochymusic.constants.PauseOnMute
import com.mochyy.mochymusic.constants.PreloadModulesKey
import com.mochyy.mochymusic.constants.PreloadAheadKey
import com.mochyy.mochymusic.constants.PreloadSecondsKey
import com.mochyy.mochymusic.constants.PreloadSecondsDefault
import com.mochyy.mochymusic.constants.PreloadSecondsMin
import com.mochyy.mochymusic.constants.PreloadSecondsMax
import com.mochyy.mochymusic.constants.PreloadAheadMax
import com.mochyy.mochymusic.constants.PreloadWholeSong
import com.mochyy.mochymusic.constants.PreloadWholeSongKey
import com.mochyy.mochymusic.constants.PersistentQueueKey
import com.mochyy.mochymusic.constants.PersistentShuffleAcrossQueuesKey
import com.mochyy.mochymusic.constants.ResumeOnBluetoothConnectKey
import com.mochyy.mochymusic.constants.SkipSilenceKey
import com.mochyy.mochymusic.constants.StopPlaybackOnTaskRemovedKey
import com.mochyy.mochymusic.constants.StreamFailureTimeoutKey
import com.mochyy.mochymusic.ui.component.DefaultPlayerSeekBarSlider
import com.mochyy.mochymusic.ui.screens.audiolab.LabSegmented
import com.mochyy.mochymusic.ui.component.SettingsItem
import com.mochyy.mochymusic.ui.component.LazySubSettingsScaffold
import com.mochyy.mochymusic.ui.component.SettingsHighlight
import com.mochyy.mochymusic.ui.component.SubSettingsSearchBar
import com.mochyy.mochymusic.ui.screens.settings.appmanager.showSlotSheet
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.utils.rememberEnumPreference
import com.mochyy.mochymusic.utils.rememberPreference

const val PlaybackSettingsRoute = "playback_settings"

// settings > playback: how music keeps going, shares the speaker, and what happens when a song won't load
@Composable
fun PlaybackSettingsScreen(navController: NavController) {
    var query by remember { mutableStateOf("") }

    // search links need the requested row laid out immediately so it can scroll into view
    val revealRow = remember { SettingsHighlight.pending != null }
    LazySubSettingsScaffold(
        title = stringResource(R.string.settings_playback_category),
        onBack = { navController.navigateUp() },
        searchBar = { SubSettingsSearchBar(query = query, onQueryChange = { query = it }) },
    ) {
        //main playback settings.
        item("listening") {
            val entries = listeningItems(navController)
            val devices = setOf("SWAG Connect devices", "SWAG Connect together", "Station Wi-Fi",
                "Яндекс Станция", "Resume on Bluetooth connection")
            val queue = setOf("Save Player's last state", "Keep shuffle on")
            SettingsSection(stringResource(R.string.settings_section_listening),
                entries.filterNot { it.highlightKey in devices || it.highlightKey in queue }.matching(query))
            SettingsSection("Очередь и продолжение",
                (entries.filter { it.highlightKey in queue } + upNextItems(navController)).matching(query))
            SettingsSection("Устройства и совместное прослушивание",
                entries.filter { it.highlightKey in devices }.matching(query))
            if (revealRow) PlaybackExtras(navController, query)
        }
        if (!revealRow) item("extras") { PlaybackExtras(navController, query) }
        item("footer") { Spacer(Modifier.height(140.dp)) }
    }
}

@Composable
private fun PlaybackExtras(navController: NavController, query: String) {
    SettingsSection(stringResource(R.string.settings_section_preload), preloadItems().matching(query))
    SettingsSection(stringResource(R.string.settings_section_failures), failureItems().matching(query))
    SettingsSection(stringResource(R.string.settings_related), relatedItems(navController).matching(query))
}

// where up next comes from once the queue runs out: the app graph's queue slot, in its sheet
@Composable
private fun upNextItems(navController: NavController): List<SettingsItem> {
    val appManager: com.mochyy.mochymusic.viewmodels.AppManagerViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    val slots by appManager.slots.collectAsState()
    val overlay = com.mochyy.mochymusic.ui.component.LocalZoomOutOverlayState.current
    val queue = slots[com.mochyy.mochymusic.modules.graph.Slot.Queue]
    val queueMoodsSupported by com.mochyy.mochymusic.backend.CatalogBackend.queueMoodsSupported.collectAsState()
    val queueMoodsEnabled by com.mochyy.mochymusic.backend.CatalogBackend.queueMoodsEnabled.collectAsState()
    return buildList {
        add(
            linkItem(
                key = "Up next from",
                title = stringResource(R.string.settings_up_next_from),
                value = if (queue?.live == false) stringResource(R.string.stack_off) else queue?.rows?.firstOrNull { !it.paused && it.usable }?.name.orEmpty(),
                icon = painterResource(R.drawable.queue_music),
                onClick = {
                    overlay.showSlotSheet(
                        com.mochyy.mochymusic.modules.graph.Slot.Queue,
                        appManager,
                        onOpenModule = { id -> navController.navigate(com.mochyy.mochymusic.ui.screens.settings.modules.moduleRoute(id)) },
                        onOpenGraph = { navController.navigate(com.mochyy.mochymusic.ui.screens.settings.appmanager.appManagerRoute(com.mochyy.mochymusic.modules.graph.Slot.Queue)) },
                    )
                },
            ),
        )
        if (queueMoodsSupported) {
            add(
                switchItem(
                    key = "Queue moods",
                    title = stringResource(R.string.playback_queue_moods),
                    description = stringResource(R.string.playback_queue_moods_desc),
                    icon = painterResource(R.drawable.discover_tune),
                    checked = queueMoodsEnabled,
                    onCheckedChange = { com.mochyy.mochymusic.backend.CatalogBackend.setQueueMoodsEnabled(it) },
                ),
            )
        }
    }
}

@Composable
private fun listeningItems(navController: NavController): List<SettingsItem> {
    val (stopOnTaskRemoved, onStopOnTaskRemoved) = rememberPreference(StopPlaybackOnTaskRemovedKey, defaultValue = false)
    val (mixWithOtherApps, onMixWithOtherAppsChange) = rememberPreference(MixWithOtherAppsKey, defaultValue = false)
    val (resumeOnBluetooth, onResumeOnBluetoothChange) = rememberPreference(ResumeOnBluetoothConnectKey, defaultValue = false)
    val (pauseOnMute, onPauseOnMuteChange) = rememberPreference(PauseOnMute, defaultValue = false)
    val (persistentQueue, onPersistentQueueChange) = rememberPreference(PersistentQueueKey, defaultValue = true)
    val (persistentShuffle, onPersistentShuffleChange) = rememberPreference(PersistentShuffleAcrossQueuesKey, defaultValue = true)
    val (skipSilence, onSkipSilenceChange) = rememberPreference(SkipSilenceKey, defaultValue = false)
    val context = LocalContext.current
    val batteryScope = rememberCoroutineScope()
    val devices = com.mochyy.mochymusic.ui.screens.devices.rememberDevicesLink()
    val sheets = com.mochyy.mochymusic.ui.component.LocalZoomOutOverlayState.current
    val menu = com.mochyy.mochymusic.ui.component.LocalMenuState.current
    var connect by remember { mutableStateOf(false) }
    if (connect) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { connect = false },
            title = { Text("SWAG Connect") },
            text = { Text("Скажите «Алиса, включи Bluetooth» и выберите Станцию в настройках телефона. Если она уже подключена, выберите её как аудиовыход. Для Лайт 2 сторонний звук передаётся по Bluetooth. Для Wi-Fi используйте приложение Яндекс Музыки с поддержкой Станции. Устройства SWAG можно связать отдельно.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    connect = false
                    runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) }
                        .onFailure { android.widget.Toast.makeText(context, "Откройте настройки Bluetooth", android.widget.Toast.LENGTH_LONG).show() }
                }) { Text("Bluetooth") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = {
                    connect = false
                    val opened = android.os.Build.VERSION.SDK_INT >= 34 && runCatching {
                        android.media.MediaRouter2.getInstance(context).showSystemOutputSwitcher()
                    }.getOrDefault(false)
                    if (!opened) android.widget.Toast.makeText(context, "Выберите аудиовыход в панели мультимедиа Android", android.widget.Toast.LENGTH_LONG).show()
                }) { Text("Аудиовыход") }
            },
        )
    }
    // asked again on the way back from android's prompt, so the row leaves once it's allowed
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        batteryScope.launch { refreshPlaybackBatteryStatus(context) }
    }
    return listOf(
        switchItem(
            key = "Keep playing even when closed",
            title = stringResource(R.string.playback_keep_playing),
            icon = painterResource(R.drawable.clear_all),
            checked = !stopOnTaskRemoved,
            onCheckedChange = { onStopOnTaskRemoved(!it) },
        ),
        // realme, oppo and xiaomi close a swiped away app even mid song unless it's let off battery optimisation
        linkItem(
            key = "Let SWAG run in the background",
            title = stringResource(R.string.playback_run_in_background),
            value = stringResource(R.string.playback_run_in_background_desc),
            icon = rememberVectorPainter(Icons.Rounded.BatteryChargingFull),
            onClick = { askToRunInBackground(context) },
            visible = !stopOnTaskRemoved && !batteryUnrestricted,
            isSubOption = true,
        ),
        switchItem(
            key = "Play alongside other apps",
            title = stringResource(R.string.playback_mix_other_apps),
            icon = painterResource(R.drawable.volume_up),
            checked = mixWithOtherApps,
            onCheckedChange = onMixWithOtherAppsChange,
        ),
        linkItem(key = "SWAG Connect devices", title = "SWAG Connect · Устройства",
            value = "Связать устройства и управлять плеером в одной сети",
            icon = painterResource(R.drawable.settings), onClick = { sheets.showDeviceIntegration(devices) }),
        linkItem(key = "SWAG Connect together", title = "SWAG Connect · Слушать вместе",
            value = "Создать комнату или присоединиться к общей очереди",
            icon = painterResource(R.drawable.share), onClick = { menu.showListenTogetherSheet(true, navController) }),
        linkItem(key = "Station Wi-Fi", title = "Станция по Wi-Fi · Яндекс Музыка",
            value = "Открыть Яндекс Музыку и выбрать колонку в её плеере",
            icon = painterResource(R.drawable.bluetooth), onClick = {
                val launch = context.packageManager.getLaunchIntentForPackage("ru.yandex.music")
                    ?: android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://music.yandex.ru/"))
                runCatching { context.startActivity(launch) }.onFailure {
                    android.widget.Toast.makeText(context, "Откройте Яндекс Музыку на телефоне", android.widget.Toast.LENGTH_LONG).show()
                }
            }),
        linkItem(
            key = "Яндекс Станция",
            title = "SWAG Connect · Яндекс Станция",
            value = "Скажите «Алиса, включи Bluetooth», затем выберите колонку",
            icon = painterResource(R.drawable.bluetooth),
            onClick = { connect = true },
        ),
        switchItem(
            key = "Resume on Bluetooth connection",
            title = stringResource(R.string.playback_resume_bluetooth),
            icon = painterResource(R.drawable.bluetooth),
            checked = resumeOnBluetooth,
            onCheckedChange = onResumeOnBluetoothChange,
        ),
        switchItem(
            key = "Pause when muted",
            title = stringResource(R.string.pause_music_when_media_is_muted),
            icon = painterResource(R.drawable.volume_off),
            checked = pauseOnMute,
            onCheckedChange = onPauseOnMuteChange,
        ),
        switchItem(
            key = "Save Player's last state",
            title = stringResource(R.string.playback_save_state),
            icon = painterResource(R.drawable.cached),
            checked = persistentQueue,
            onCheckedChange = onPersistentQueueChange,
        ),
        // shuffle stays on from one playlist to the next, like spotify, until it's turned off
        switchItem(
            key = "Keep shuffle on",
            title = stringResource(R.string.settings_persistent_shuffle),
            icon = painterResource(R.drawable.shuffle),
            checked = persistentShuffle,
            onCheckedChange = onPersistentShuffleChange,
        ),
        switchItem(
            key = "Skip Silence",
            title = stringResource(R.string.playback_skip_silence),
            icon = painterResource(R.drawable.skip_next),
            checked = skipSilence,
            onCheckedChange = onSkipSilenceChange,
        ),
    )
}

// check from the settings grid so the battery row doesn't push other rows down mid transition
private var batteryUnrestricted by mutableStateOf(true)

internal suspend fun refreshPlaybackBatteryStatus(context: Context) {
    batteryUnrestricted = withContext(Dispatchers.IO) {
        context.getSystemService<PowerManager>()?.isIgnoringBatteryOptimizations(context.packageName) != false
    }
}

// android's own allow prompt first, then the battery list or the app's page on phones that hide it
@SuppressLint("BatteryLife")
private fun askToRunInBackground(context: Context) {
    val app = Uri.parse("package:${context.packageName}")
    val tries = listOf(
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app),
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app),
    )
    for (intent in tries) {
        if (runCatching { context.startActivity(intent) }.isSuccess) return
    }
}

// getting the next songs ready ahead of time, docs/notes/preloading.md has how it works; mobile data takes one song and half the seconds by itself
@Composable
private fun preloadItems(): List<SettingsItem> {
    val (modules, onModulesChange) = rememberPreference(PreloadModulesKey, defaultValue = true)
    val (wholeSong, onWholeSongChange) = rememberEnumPreference(PreloadWholeSongKey, defaultValue = PreloadWholeSong.OFF)
    val (songs, onSongsChange) = rememberPreference(PreloadAheadKey, defaultValue = com.mochyy.mochymusic.constants.PreloadAheadDefault)
    val (seconds, onSecondsChange) = rememberPreference(PreloadSecondsKey, defaultValue = PreloadSecondsDefault)
    val (train, setTrain) = rememberPreference(com.mochyy.mochymusic.constants.TrainBufferKey, defaultValue = false)
    val (eq, setEq) = rememberPreference(com.mochyy.mochymusic.constants.DeviceEqKey, defaultValue = false)
    val (limit, setLimit) = rememberPreference(com.mochyy.mochymusic.constants.SmartLimitKey, defaultValue = 0)
    val (savePlayed, setSavePlayed) = rememberPreference(com.mochyy.mochymusic.constants.SavePlayedKey, defaultValue = false)
    return listOf(
        switchItem(key = "Train", title = "В поездке", checked = train, onCheckedChange = setTrain,
            icon = painterResource(R.drawable.download),
            description = "После перезапуска плеера буфер до 150 с. Ранний повтор соединения и более длинная предзагрузка. Расход трафика может вырасти."),
        switchItem(key = "Device EQ", title = "Эквалайзер для наушников", checked = eq, onCheckedChange = setEq,
            icon = painterResource(R.drawable.settings),
            description = "Запоминать эквалайзер по модели при подключении и отключении наушников. Новые устройства наследуют текущую настройку."),
        SettingsItem(title = { Text("Лимит автозагрузок") }, descriptionText =
            (if (limit == 0) "Без очистки" else "$limit ГБ") + " · Нажмите для смены. После новых загрузок удаляются старые автокопии, кроме любимых и добавленных в библиотеку.",
            onClick = { setLimit(when (limit) { 0 -> 1; 1 -> 2; 2 -> 5; else -> 0 }) }),
        switchItem(
            key = "Save played offline",
            title = "Сохранять прослушанное офлайн",
            description = "После 90% прослушивания сохранять песни от 30 секунд до 20 минут в «Загрузки». Только в безлимитной сети при включённой истории и свободном месте от 1 ГБ. Отключение сохранит уже загруженные файлы.",
            icon = painterResource(R.drawable.download),
            checked = savePlayed,
            onCheckedChange = setSavePlayed,
        ),
        switchItem(
            key = "Preload from modules",
            title = stringResource(R.string.settings_preload_modules),
            icon = painterResource(R.drawable.download),
            checked = modules,
            onCheckedChange = onModulesChange,
        ),
        SettingsItem(
            title = { Text(stringResource(R.string.settings_preload_whole)) },
            highlightKey = "Whole next song",
            searchText = stringResource(R.string.settings_preload_whole),
            description = {
                LabSegmented(
                    options = listOf(
                        stringResource(R.string.settings_preload_whole_off),
                        stringResource(R.string.settings_preload_whole_wifi),
                        stringResource(R.string.settings_preload_whole_always),
                    ),
                    selectedIndex = wholeSong.ordinal,
                    onSelect = { onWholeSongChange(PreloadWholeSong.entries[it]) },
                    modifier = Modifier.padding(top = 8.dp),
                )
            },
            icon = painterResource(R.drawable.music_note),
            iconShape = CircleShape,
        ),
        SettingsItem(
            title = { ValueTitle(stringResource(R.string.settings_preload_ahead), pluralStringResource(R.plurals.settings_blend_ahead_value, songs, songs)) },
            highlightKey = "Songs ahead",
            searchText = stringResource(R.string.settings_preload_ahead),
            description = {
                DefaultPlayerSeekBarSlider(
                    value = songs.toFloat(),
                    onValueChange = { onSongsChange(it.roundToInt().coerceIn(1, PreloadAheadMax)) },
                    valueRange = 1f..PreloadAheadMax.toFloat(),
                    steps = PreloadAheadMax - 2,
                    modifier = Modifier.padding(top = 8.dp),
                )
            },
            icon = painterResource(R.drawable.queue_music),
            iconShape = CircleShape,
        ),
        SettingsItem(
            title = { ValueTitle(stringResource(R.string.settings_preload_seconds), stringResource(R.string.settings_seconds_short, seconds)) },
            highlightKey = "Seconds ahead",
            searchText = stringResource(R.string.settings_preload_seconds),
            description = {
                DefaultPlayerSeekBarSlider(
                    value = seconds.toFloat(),
                    onValueChange = { onSecondsChange((it / 5f).roundToInt() * 5) },
                    valueRange = PreloadSecondsMin.toFloat()..PreloadSecondsMax.toFloat(),
                    steps = (PreloadSecondsMax - PreloadSecondsMin) / 5 - 1,
                    modifier = Modifier.padding(top = 8.dp),
                )
            },
            icon = painterResource(R.drawable.speed),
            iconShape = CircleShape,
        ),
    )
}

@Composable
private fun failureItems(): List<SettingsItem> {
    val (dontSkipOnFailure, onDontSkipOnFailureChange) = rememberPreference(DontSkipOnFailureKey, defaultValue = false)
    val (failureTimeout, onFailureTimeoutChange) = rememberPreference(StreamFailureTimeoutKey, defaultValue = 6)
    return listOf(
        switchItem(
            key = "Don't skip on failure",
            title = stringResource(R.string.settings_dont_skip_failure),
            icon = painterResource(R.drawable.skip_next),
            checked = dontSkipOnFailure,
            onCheckedChange = onDontSkipOnFailureChange,
        ),
        SettingsItem(
            title = { ValueTitle(stringResource(R.string.settings_skip_timeout), stringResource(R.string.settings_seconds_short, failureTimeout)) },
            highlightKey = "Skip timeout failure",
            searchText = stringResource(R.string.settings_skip_timeout),
            description = {
                DefaultPlayerSeekBarSlider(
                    value = failureTimeout.toFloat(),
                    onValueChange = { onFailureTimeoutChange(it.toInt()) },
                    valueRange = 5f..20f,
                    steps = 14,
                    modifier = Modifier.padding(top = 8.dp),
                )
            },
            icon = painterResource(R.drawable.speed),
            iconShape = CircleShape,
            isVisible = !dontSkipOnFailure,
            isSubOption = true,
        ),
    )
}

// the sound side of playback lives in audio lab, these take people there
@Composable
private fun relatedItems(navController: NavController): List<SettingsItem> = listOf(
    linkItem(
        key = "Transition crossfade",
        title = stringResource(R.string.transition_title),
        icon = painterResource(R.drawable.linear_scale),
        onClick = { navController.navigate("crossmix_settings") },
    ),
    linkItem(
        key = "Audio Pass output usb dac",
        title = stringResource(R.string.audiopass_hub_title),
        icon = rememberVectorPainter(Icons.Rounded.GraphicEq),
        onClick = { navController.navigate("audio_pass") },
    ),
)
