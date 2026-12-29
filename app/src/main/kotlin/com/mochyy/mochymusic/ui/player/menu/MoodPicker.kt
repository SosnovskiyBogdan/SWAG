package com.mochyy.mochymusic.ui.player.menu

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.mochyy.mochymusic.LocalPlayerConnection
import com.mochyy.mochymusic.backend.CatalogBackend
import com.mochyy.mochymusic.constants.HideExplicitKey
import com.mochyy.mochymusic.models.toMediaMetadata
import com.mochyy.mochymusic.module.catalog.SearchFilter
import com.mochyy.mochymusic.module.catalog.SongItem
import com.mochyy.mochymusic.playback.queues.*
import com.mochyy.mochymusic.utils.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

@Composable
internal fun MoodPicker(dismiss: () -> Unit) {
    val player = LocalPlayerConnection.current ?: return
    if (OfflineMode.isOn || !player.service.flowConnected) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val moods = listOf("Энергия" to "энергичная музыка для тренировки", "Спокойствие" to "спокойная музыка chill",
        "Ночь" to "ночной chill электронная музыка", "Драйв" to "музыка в дорогу драйв")
    Column(Modifier.padding(vertical=8.dp)) {
        Text(if (failed) "Нет результатов · попробуй ещё" else "Сменить настроение FLOW", color=androidx.compose.ui.graphics.Color.White)
        if (loading) LinearProgressIndicator()
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            moods.forEach { (name, query) ->
                FilledTonalButton(enabled=!loading, onClick={
                    loading=true
                    failed=false
                    scope.launch {
                        try {
                            val before = player.mediaMetadata.value?.id
                            val clean = context.dataStore.data.first()[HideExplicitKey] == true
                            val songs = withTimeoutOrNull(5000) {
                                CatalogBackend.search(query, SearchFilter.FILTER_SONG).getOrNull()?.items
                            }.orEmpty().filterIsInstance<SongItem>().filter {
                                FlowTaste.mutedUntil(it.id) <= System.currentTimeMillis() && !it.isVideoSong && (!clean || !it.explicit) && it.id != before &&
                                    !FlowTaste.blocked(it.artists.map { a -> a.name }) && !RecommendationFilter.unwanted(it) &&
                                    (!AiMusicFilter.isOn || !AiMusicFilter.looksAi(it.toMediaMetadata()))
                            }
                            val seed = songs.take(10).maxByOrNull { FlowTaste.artistWeight(it.artists.firstOrNull()?.name.orEmpty()) }
                            if (seed == null || before != player.mediaMetadata.value?.id || OfflineMode.isOn) failed=true
                            else {
                                player.playQueue(YouTubeQueue.flow(seed.toMediaMetadata(), FlowTaste.recentIds(),
                                    novelty=context.getSharedPreferences("swag_home",0).getInt("discovery",40), familiar=FlowTaste.knownIds(), clean=clean))
                                dismiss()
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { failed=true }
                        finally { loading=false }
                    }
                }) { Text(name) }
            }
        }
    }
}
