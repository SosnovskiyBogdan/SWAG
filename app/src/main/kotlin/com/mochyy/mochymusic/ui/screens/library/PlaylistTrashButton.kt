package com.mochyy.mochymusic.ui.screens.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mochyy.mochymusic.LocalDatabase
import com.mochyy.mochymusic.db.entities.PlaylistTrash
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

@Composable
internal fun PlaylistTrashButton() {
    val db = LocalDatabase.current
    val entries by remember(db) { db.playlistTrash() }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    val trash = remember(entries) { entries.mapNotNull(PlaylistTrash::decode) }
    LaunchedEffect(trash) {
        val expired = trash.filter { it.expires <= System.currentTimeMillis() }
        if (expired.isNotEmpty()) db.withTransaction {
            for (entry in expired) {
                val current = playlistEntity(entry.original.id) ?: continue
                if (PlaylistTrash.decode(current) != entry) continue
                deleteImportedPlaylist(current.id)
                clearPlaylist(current.id)
                delete(current)
            }
        }
    }
    if (trash.isEmpty()) return
    TextButton(onClick = { open = true }) { Text("Корзина · ${trash.size}") }
    if (!open) return
    val format = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()) }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Корзина плейлистов") },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                item { Text("Локальные плейлисты хранятся 30 дней. Порядок треков и повторы сохраняются.") }
                items(trash, key = { it.original.id }) { entry ->
                    Column {
                        Text(entry.original.name)
                        Text("До ${format.format(Instant.ofEpochMilli(entry.expires))}")
                        TextButton(onClick = {
                            scope.launch {
                                db.withTransaction {
                                    val row = playlistEntity(entry.original.id) ?: return@withTransaction
                                    if (PlaylistTrash.decode(row) == entry && System.currentTimeMillis() < entry.expires) {
                                        update(entry.original)
                                    }
                                }
                            }
                        }) { Text("Восстановить") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Закрыть") } },
    )
}
