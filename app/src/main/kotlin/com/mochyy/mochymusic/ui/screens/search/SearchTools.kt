package com.mochyy.mochymusic.ui.screens.search

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.mochyy.mochymusic.constants.PauseSearchHistoryKey
import com.mochyy.mochymusic.recognition.MusicRecognitionService
import com.mochyy.mochymusic.utils.dataStore
import com.music.shazamkit.models.RecognitionStatus
import kotlinx.coroutines.launch

internal val SearchHoldKey = androidx.datastore.preferences.core.intPreferencesKey("swag_search_hold_action")
internal val MultiCatalog = booleanPreferencesKey("swag.multiCatalog")

@Composable
internal fun SearchTools(submit: (String) -> Unit, offline: Boolean) {
    val context = LocalContext.current
    val prefs by context.dataStore.data.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val currentSubmit by rememberUpdatedState(submit)
    var confirm by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun listen() {
        if (job != null || offline) return
        job = scope.launch {
            hint = "Слушаю до 10 секунд…"
            try {
                val status = MusicRecognitionService.recognize(context)
                if (status is RecognitionStatus.Success) {
                    hint = ""
                    currentSubmit("${status.result.artist} ${status.result.title}")
                } else hint = "Не удалось узнать трек. Попробуйте ещё раз."
            } finally { job = null }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) listen() else hint = "Для распознавания нужен доступ к микрофону"
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (!offline) TextButton(onClick = {
                if (job != null) { job?.cancel(); hint = "" } else confirm = true
            }) { Text(if (job != null) "Остановить" else "Узнать песню") }
            TextButton(onClick = { expanded = !expanded }) { Text("Настройки поиска") }
        }
        if (hint.isNotBlank()) Text(hint,style = MaterialTheme.typography.bodySmall)
        if (expanded) {
            val hold = prefs?.get(SearchHoldKey) ?: 0
            Text("Долгое нажатие на трек в выдаче", style = MaterialTheme.typography.titleSmall)
            listOf("Открыть меню", "В конец очереди", "Скачать").forEachIndexed { index, text ->
                TextButton(onClick = { scope.launch { context.dataStore.edit { it[SearchHoldKey] = index } } }) {
                    Text(if (index == hold) "✓  $text" else text)
                }
            }
            listOf(MultiCatalog to "Искать ещё в двух подключённых каталогах",
                PauseSearchHistoryKey to "Не сохранять историю поиска").forEach { (key, title) ->
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(prefs?.get(key) == true, { enabled -> scope.launch { context.dataStore.edit { it[key] = enabled } } })
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },title = { Text("Узнать песню") },
        text = { Text("SWAG включит микрофон на 10 секунд и отправит звуковой отпечаток в Shazam. По результату откроется поиск.") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            if (MusicRecognitionService.hasRecordPermission(context)) listen()
            else permission.launch(android.Manifest.permission.RECORD_AUDIO)
        }) { Text("Слушать") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } })
}
