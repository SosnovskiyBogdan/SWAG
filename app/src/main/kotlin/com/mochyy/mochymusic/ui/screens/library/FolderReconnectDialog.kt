package com.mochyy.mochymusic.ui.screens.library

import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.mochyy.mochymusic.LocalDatabase
import com.mochyy.mochymusic.db.entities.Song
import com.mochyy.mochymusic.importer.FolderReconnect
import com.mochyy.mochymusic.importer.prepareReconnect
import com.mochyy.mochymusic.importer.reconnectRoot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberFolderReconnect(files: List<Song>, importing: Boolean): (() -> Unit)? {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val scope = rememberCoroutineScope()
    val roots = remember(files) { files.mapNotNull(::reconnectRoot).groupingBy { it }.eachCount() }
    var choose by remember { mutableStateOf(false) }
    var root by rememberSaveable { mutableStateOf<String?>(null) }
    var plan by remember { mutableStateOf<FolderReconnect?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val old = root
        root = null
        if (tree != null && old != null) {
            busy = true
            scope.launch {
                try {
                    plan = withContext(Dispatchers.IO) { prepareReconnect(context, old, tree, files) }
                    if (plan == null) message = "Не удалось сверить все имена, подпапки, названия и длительность. Библиотека не изменена."
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message = "Не удалось прочитать папку. Проверьте доступ."
                } finally {
                    busy = false
                }
            }
        }
    }
    if (choose) AlertDialog(
        onDismissRequest = { choose = false },
        title = { Text("Выберите прежнюю папку") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                roots.forEach { (key, count) ->
                    TextButton(onClick = {
                        choose = false
                        root = key
                        picker.launch(null)
                    }) { Text("${key.substringAfter('/')} · $count") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { choose = false }) { Text("Отмена") } },
    )
    plan?.let { pending ->
        AlertDialog(
            onDismissRequest = { plan = null },
            title = { Text("Переподключить папку?") },
            text = { Text("${pending.root.substringAfter('/')} → ${DocumentsContract.getTreeDocumentId(pending.tree)}\nСовпало треков — ${pending.links.size}. Обновятся только ссылки на файлы. Лайки и плейлисты сохранятся.") },
            confirmButton = {
                TextButton(enabled = !importing && !busy, onClick = {
                    plan = null
                    busy = true
                    scope.launch {
                        try {
                            val saved = withContext(Dispatchers.IO) { pending.apply(context, database) }
                            message = if (saved) "Подключено треков — ${pending.links.size}"
                                else "Ссылки обновлены, но список папок для сканирования не сохранился. Повторите подключение."
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            message = "Не удалось обновить ссылки. Проверьте доступ и повторите."
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Подключить") }
            },
            dismissButton = { TextButton(onClick = { plan = null }) { Text("Отмена") } },
        )
    }
    if (busy || message != null) AlertDialog(
        onDismissRequest = { if (!busy) message = null },
        text = { Text(if (busy) "Проверка папки…" else message.orEmpty()) },
        confirmButton = { if (!busy) TextButton(onClick = { message = null }) { Text("Закрыть") } },
    )
    if (roots.isEmpty() || importing || busy) return null
    return { choose = true }
}
