package com.mochyy.mochymusic.ui.player.menu

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.mochyy.mochymusic.LocalPlayerConnection
import com.mochyy.mochymusic.importer.ImportMatches
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Hand off only an explicit user selection. No audio, cookies or credentials leave the app. */
@Composable
internal fun StationLink() {
    val context = LocalContext.current
    val connection = LocalPlayerConnection.current ?: return
    val current by connection.mediaMetadata.collectAsState()
    val song = current
    var source by remember(song?.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(song?.id) {
        if (song != null) source = withContext(Dispatchers.IO) {
            ImportMatches.get(context).forSong(song.id)?.key?.takeIf { it.startsWith("yandex:track:") }
                ?.substringAfterLast(':')?.takeIf { it.matches(Regex("[0-9]{1,18}")) }
        }
    }
    fun open(uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW,uri)
        runCatching { context.startActivity(Intent(intent).setPackage("ru.yandex.music")) }
            .recoverCatching { context.startActivity(intent) }
            .onFailure { Toast.makeText(context,"Открой Яндекс Музыку на телефоне",Toast.LENGTH_SHORT).show() }
    }
    Text("Алиса по Wi-Fi",color=Color.White)
    Text("Открой песню в Яндекс Музыке. В её плеере нажми значок устройств и выбери Станцию владельца. Чтобы слушать звук прямо из SWAG, используй Bluetooth.",color=Color.LightGray)
    if (source != null) TextButton(onClick={ open(Uri.parse("https://music.yandex.ru/track/$source")) }) {
        Text("Открыть импортированный трек")
    }
    TextButton(onClick={
        val uri = Uri.parse("https://music.yandex.ru/")
        open(if (song == null) uri else uri.buildUpon().appendPath("search")
            .appendQueryParameter("text",listOfNotNull(song.artists.firstOrNull()?.name,song.title).joinToString(" ")).build())
    }) { Text(if (song == null) "Открыть Яндекс Музыку" else "Найти «${song.title}» в Яндекс Музыке",maxLines=2) }
}
