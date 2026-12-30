package com.mochyy.mochymusic.ui.player

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import com.mochyy.mochymusic.R
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mochyy.mochymusic.lyrics.*

@Composable
internal fun LyricReaderTools(
    lines: List<LyricsEntry>,
    plain: Boolean,
    size: Float,
    changeSize: (Float) -> Unit,
    resume: (() -> Unit)?,
    jump: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var show by remember(lines) { mutableStateOf(false) }
    Surface(modifier, shape = RoundedCornerShape(24.dp), color = Color.Black.copy(alpha = .64f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Keep the search target stationary when manual scrolling reveals the return action.
            IconButton(onClick = { show = true }, modifier = Modifier.size(48.dp)) {
                Icon(
                    painter = painterResource(R.drawable.manage_search),
                    contentDescription = "Поиск и размер текста песни",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
            if (resume != null) {
                TextButton(onClick = resume) {
                    Text("К песне", color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    var query by remember(lines) { mutableStateOf("") }
    val original = remember(lines) { lines.map { it.text } }
    val hits = remember(original, query) { lyricHits(original, query) }
    var cursor by remember(lines, query) { mutableIntStateOf(0) }
    if (!show) return
    val hit = hits.getOrNull(cursor)
    AlertDialog(
        onDismissRequest = { show = false },
        title = { Text("Текст песни") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (plain) Text("Текст без синхронизации")
                Text("Размер букв · ${size.toInt()}")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = size > 14f, onClick = { changeSize((size - 2f).coerceAtLeast(14f)) }) { Text("А−") }
                    TextButton(onClick = { changeSize(32f) }) { Text("Сбросить") }
                    TextButton(enabled = size < 44f, onClick = { changeSize((size + 2f).coerceAtMost(44f)) }) { Text("А+") }
                }
                Text(original.firstOrNull { it.isNotBlank() }.orEmpty(), fontSize = size.sp, lineHeight = (size * 1.25f).sp)
                OutlinedTextField(
                    value = query, onValueChange = { query = it.take(160) }, singleLine = true,
                    label = { Text("Найти в оригинале") }, modifier = Modifier.fillMaxWidth(),
                )
                if (hit != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { cursor = nextLyricHit(cursor, -1, hits.size) },
                            modifier = Modifier.semantics { contentDescription = "Предыдущее совпадение" }) { Text("↑") }
                        Text("${cursor + 1} из ${hits.size}")
                        TextButton(onClick = { cursor = nextLyricHit(cursor, 1, hits.size) },
                            modifier = Modifier.semantics { contentDescription = "Следующее совпадение" }) { Text("↓") }
                    }
                    val highlight = SpanStyle(background = MaterialTheme.colorScheme.primary, color = MaterialTheme.colorScheme.onPrimary)
                    val other = SpanStyle(background = MaterialTheme.colorScheme.secondaryContainer, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    Text(buildAnnotatedString {
                        append(original[hit.line])
                        hits.filter { it.line == hit.line }.forEach { addStyle(if (it == hit) highlight else other, it.start, it.end) }
                    })
                } else if (query.isNotBlank()) Text("Совпадений нет")
            }
        },
        confirmButton = {
            if (hit != null) TextButton(onClick = { show = false; jump(hit.line) }) { Text("К строке") }
        },
        dismissButton = { TextButton(onClick = { show = false }) { Text("Закрыть") } },
    )
}
