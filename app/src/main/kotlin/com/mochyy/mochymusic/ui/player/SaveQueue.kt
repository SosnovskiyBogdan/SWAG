package com.mochyy.mochymusic.ui.player

import android.widget.Toast
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.mochyy.mochymusic.LocalDatabase
import com.mochyy.mochymusic.db.entities.PlaylistEntity
import com.mochyy.mochymusic.db.entities.PlaylistSongMap
import com.mochyy.mochymusic.ui.player.models.QueueItemData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/** Snapshot at the tap, so a new FLOW page cannot change what was confirmed. */
@Composable
internal fun SaveQueue(items: List<QueueItemData>, title: String, tint: Color) {
    if (items.isEmpty()) return
    val database = LocalDatabase.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<List<QueueItemData>?>(null) }
    var name by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    TextButton(onClick = {
        snapshot = items.toList()
        name = title.ifBlank { "Моя очередь" }.take(100)
        failed = false
    }) { Text("Сохранить", color = tint) }
    val tracks = snapshot ?: return
    AlertDialog(
        onDismissRequest = { if (!saving) snapshot = null },
        title = { Text("Очередь в плейлист") },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(100) },
                enabled = !saving, singleLine = true,
                label = { Text("Название") },
                supportingText = {
                    Text(if (failed) "Не удалось сохранить все треки. Проверь доступность очереди."
                        else "На устройстве · ${tracks.size} треков, включая повторы")
                },
                isError = failed,
            )
        },
        confirmButton = {
            TextButton(enabled = !saving && name.isNotBlank(), onClick = {
                if (saving) return@TextButton
                saving = true
                val playlist = PlaylistEntity(name = name.trim(), isLocal = true, bookmarkedAt = LocalDateTime.now())
                scope.launch {
                    try {
                        database.withTransaction {
                            insert(playlist)
                            val stored = hashSetOf<String>()
                            tracks.forEachIndexed { index, item ->
                                if (stored.add(item.mediaId)) {
                                    val metadata = item.metadata
                                    if (metadata != null && metadata.id == item.mediaId) insert(metadata)
                                    else checkNotNull(getSongById(item.mediaId))
                                }
                                insert(PlaylistSongMap(playlistId = playlist.id, songId = item.mediaId, position = index))
                            }
                        }
                        snapshot = null
                        Toast.makeText(context, "Плейлист сохранён · ${tracks.size}", Toast.LENGTH_SHORT).show()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        saving = false
                    }
                }
            }) { Text(if (saving) "Сохраняем…" else "Создать") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = { snapshot = null }) { Text("Отмена") } },
    )
}
