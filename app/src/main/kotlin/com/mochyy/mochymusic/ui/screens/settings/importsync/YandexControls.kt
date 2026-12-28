package com.mochyy.mochymusic.ui.screens.settings.importsync

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mochyy.mochymusic.importer.*
import com.mochyy.mochymusic.viewmodels.ImportSyncViewModel
import kotlinx.coroutines.launch

@Composable
internal fun YandexControls(vm: ImportSyncViewModel, busy: Boolean, misses: List<UnmatchedTrack> = emptyList()) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("swag_sync", 0) }
    var auto by remember { mutableStateOf(prefs.getBoolean("auto",false)) }
    val ready by vm.importService.canResume.collectAsState()
    var show by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<ImportedTrack?>(null) }
    val scope = rememberCoroutineScope()
    val picked = remember(misses) { mutableStateListOf<ImportedTrack>() }
    if (!busy && ready) TextButton(onClick = vm.importService::resume) {
        Text(if (misses.isEmpty()) "Продолжить импорт Яндекс Музыки" else "Повторить только пропущенные")
    }
    if (misses.isEmpty()) {
        Row(Modifier.fillMaxWidth().padding(12.dp)) {
            Text("Обновлять плейлисты Яндекса по ссылкам каждые 12 ч в безлимитной сети. Только добавление новых песен.", Modifier.weight(1f))
            Switch(checked = auto, onCheckedChange = {
                auto = it
                prefs.edit().putBoolean("auto", it).apply()
                ImportWorker.schedule(context,it)
            })
        }
        return
    }
    if (ready) TextButton(onClick = { show = true }) { Text("Выбрать версии вручную · ${picked.size}") }
    if (!show) return
    val t = selected
    AlertDialog(onDismissRequest = { show = false }, title = { Text(t?.title ?: "Нажмите на пропущенный трек") },
        text = {
            if (t == null) LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(misses) { m ->
                    Text((if (m.track in picked) "✓ " else "") + m.track.artist + " — " + m.track.title,
                        Modifier.fillMaxWidth().clickable { selected = m.track }.padding(vertical = 12.dp))
                }
            } else key(t) {
                val choices by produceState<List<com.mochyy.mochymusic.module.catalog.SongItem>?>(null,t) {
                    value = runCatching { vm.importService.candidates(t) }.getOrDefault(emptyList())
                }
                if (choices == null) CircularProgressIndicator()
                else if (choices.isNullOrEmpty()) Text("Нет вариантов. Проверьте подключение и доступные источники.")
                else LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(choices.orEmpty()) { item ->
                        Text("${item.title} · ${item.artists.joinToString { it.name }} · ${item.duration ?: "?"} с",
                            Modifier.fillMaxWidth().clickable {
                                scope.launch {
                                    vm.importService.choose(t, item)
                                    if (t !in picked) picked.add(t)
                                    selected = null
                                }
                            }.padding(vertical = 12.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = {
            if (t != null) selected = null else { show = false; if (picked.isNotEmpty()) vm.importService.resume() }
        }) { Text(if (t != null) "Назад" else if (picked.isEmpty()) "Закрыть" else "Применить и повторить") } })
}
