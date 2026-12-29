package com.mochyy.mochymusic.ui.component.detail

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

@Composable
internal fun SongFilters(query: TextFieldValue, change: (TextFieldValue) -> Unit, online: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
        Text("Фильтр", color = Color.White)
    }
    if (!open) return
    var draft by remember(query.text) { mutableStateOf(query.text) }
    val options = if (online) listOf("#видео", "#аудио", "#18+", "#без18+")
        else listOf("#лайк", "#файл", "#скачано", "#новые", "#видео", "#аудио", "#18+", "#без18+")
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Фильтры треков") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(draft, { draft = it }, label = { Text("Запрос") }, singleLine = true)
                options.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { tag ->
                            val active = draft.split(' ').contains(tag)
                            FilterChip(selected = active, onClick = {
                                val opposite = when (tag) {
                                    "#аудио" -> "#видео"
                                    "#видео" -> "#аудио"
                                    "#18+" -> "#без18+"
                                    "#без18+" -> "#18+"
                                    else -> null
                                }
                                draft = if (active) draft.split(' ').filterNot { it == tag }.joinToString(" ").trim()
                                else (draft.split(' ').filterNot { it == opposite }.joinToString(" ").trim() + " " + tag).trim()
                            }, label = { Text(tag) })
                        }
                    }
                }
                if (!online) Text("«#новые» — без времени прослушивания. «#файл» — локальная музыка.")
                Text("«#без18+» скрывает помеченные треки. У остальных маркировка может отсутствовать.")
                Text("Поля можно сочетать. Например, артист:Земфира трек:снег или альбом:\"Белая ночь\" -ремикс")
                if (!online) Text("жанр:рок год:2000-2009 папка:Music")
                Text("Длительность в минутах включительно — от:2 до:5")
                TextButton(onClick = { draft = "" }) { Text("Очистить запрос") }
            }
        },
        confirmButton = { TextButton(onClick = {
            val text = draft.trim()
            change(TextFieldValue(text, TextRange(text.length)))
            open = false
        }) { Text("Применить") } },
        dismissButton = { TextButton(onClick = { open = false }) { Text("Отмена") } },
    )
}
