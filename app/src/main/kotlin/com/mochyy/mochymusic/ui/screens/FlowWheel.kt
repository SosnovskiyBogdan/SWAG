package com.mochyy.mochymusic.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import kotlinx.coroutines.launch
import com.mochyy.mochymusic.utils.dataStore
import com.mochyy.mochymusic.ui.screens.setup.FlowSetup
import com.mochyy.mochymusic.ui.screens.setup.FlowArtists
import com.mochyy.mochymusic.ui.screens.setup.starterArtists
import com.mochyy.mochymusic.module.catalog.SearchFilter
import com.mochyy.mochymusic.module.catalog.SongItem
import com.mochyy.mochymusic.backend.CatalogBackend
import com.mochyy.mochymusic.constants.HideExplicitKey
import kotlinx.coroutines.flow.first
import com.mochyy.mochymusic.models.toMediaMetadata
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mochyy.mochymusic.LocalPlayerConnection
import com.mochyy.mochymusic.extensions.toMediaItem
import com.mochyy.mochymusic.models.MediaMetadata
import com.mochyy.mochymusic.playback.queues.*
import com.mochyy.mochymusic.utils.AiMusicFilter
import com.mochyy.mochymusic.utils.OfflineMode
import com.mochyy.mochymusic.utils.RecommendationFilter
import kotlin.math.*

@Composable
internal fun FlowWheel(
    history: List<MediaMetadata>,
    favorites: List<MediaMetadata>,
    discovery: List<MediaMetadata>,
    online: Boolean,
) {
    val player = LocalPlayerConnection.current ?: return
    val playing by player.isEffectivelyPlaying.collectAsState()
    val title by player.queueTitle.collectAsState()
    val current by player.mediaMetadata.collectAsState()
    val active = title == "FLOW" && player.service.personalFlow
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("swag_home",0) }
    val sessionMode = remember { if (active) prefs.getInt("flow_mode", 0).coerceIn(0, 12) else 0 }
    var mode by rememberSaveable { mutableIntStateOf(sessionMode) }
    var lastMode by rememberSaveable { mutableIntStateOf(if (active) sessionMode else -1) }
    var used by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val cover by com.mochyy.mochymusic.ui.theme.rememberCoverThemeColor(current?.thumbnailUrl)
    val palette = remember(cover) { cover?.let { com.mochyy.mochymusic.ui.theme.ArtworkPalette.from(it) } }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    fun tap() = haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
    val surface by androidx.compose.animation.animateColorAsState(palette?.surface ?: Color(0xFF2C101C), tween(520), label = "flow-surface")
    val lime = Color(0xFFFF5367)
    val cloud by androidx.compose.animation.animateColorAsState(palette?.accent ?: Color(0xFFFFA18F), tween(520), label = "swag-art")
    var compact by remember { mutableStateOf(prefs.getBoolean("compact",false)) }
    var tuning by rememberSaveable { mutableStateOf(false) }
    var privacy by remember { mutableStateOf(FlowTaste.paused) }
    var novelty by remember { mutableFloatStateOf(prefs.getInt("discovery", 40).toFloat()) }
    var explanation by rememberSaveable { mutableStateOf(false) }
    var reason by rememberSaveable { mutableStateOf("") }
    val modes = remember {
        (0..12).map { index ->
            when (index) {
                0 -> "Мой FLOW"
                1 -> "Открытия"
                2 -> "Любимое"
                7 -> "Ностальгия"
                8 -> "Офлайн"
                else -> flowScenarios.getValue(index).first
            }
        }
    }
    var incognito by remember { mutableStateOf(FlowTaste.privateSession) }
    val diameter by animateDpAsState(if (compact) 112.dp else 196.dp, tween(360), label = "flow-size")
    val offlineDb = com.mochyy.mochymusic.LocalDatabase.current
    val offlineScope = rememberCoroutineScope()
    var offlineJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    if (editing) FlowSetup(auto = false, existing = true) { editing = false }
    var preparing by remember { mutableStateOf(false) }
    val settings by context.dataStore.data.collectAsState(initial = null)
    val favoriteNames = remember(settings?.get(FlowArtists)) { settings?.get(FlowArtists).orEmpty().map { it.trim().lowercase() }.toSet() }
    val username = settings?.get(com.mochyy.mochymusic.constants.UsernameKey)?.trim().orEmpty()
    val greeting = remember { when (java.time.LocalTime.now().hour) {
        in 5..11 -> "Доброе утро"
        in 12..17 -> "Добрый день"
        in 18..22 -> "Добрый вечер"
        else -> "Доброй ночи"
    } }
    val clean = settings?.get(HideExplicitKey) == true
    fun chosen(item: MediaMetadata) = item.artists.any { it.name.trim().lowercase().removeSuffix(" - topic") in favoriteNames }
    fun begin(network: Boolean, downloads: List<MediaMetadata>, starters: List<MediaMetadata> = emptyList()) {
        val recent = history.take(24).mapTo(hashSetOf()) { it.id }
        recent.addAll(used)
        recent.addAll(FlowTaste.recentIds())
        val known = (favorites + history).distinctBy { it.id }
        val familiar = known.mapTo(hashSetOf()) { it.id } + FlowTaste.knownIds()
        val target = when (mode) { 1 -> 100; 2 -> 0; else -> novelty.toInt() }
        val preferred = if (mode != 1) (known + discovery + starters + downloads).filter { it.liked || chosen(it) }.mapTo(hashSetOf()) { it.id } else emptySet<String>()
        if (mode == 1) recent.addAll(known.map { it.id })
        val candidates = when (mode) {
            1 -> discovery.shuffled() + known.shuffled()
            2 -> known.shuffled() + discovery.shuffled()
            7 -> known.asReversed() + discovery
            else -> blendDiscovery(known.shuffled(), discovery.shuffled(), novelty.toInt())
        }
        val hideAi = AiMusicFilter.isOn
        val pool = (starters + candidates.sortedByDescending { chosen(it) } + listOfNotNull(current)).distinctBy { it.id }.filter {
            it.id.isNotBlank() && (!clean || !it.explicit) && !RecommendationFilter.unwanted(it.toMediaItem()) &&
                (!hideAi || !AiMusicFilter.looksAi(it))
        }
        val playable = if (network) pool else (pool.filter { it.localUri != null || it.id.startsWith("LOCAL_") } +
            downloads.filter { (!clean || !it.explicit) && !RecommendationFilter.unwanted(it.toMediaItem()) && (!hideAi || !AiMusicFilter.looksAi(it)) }).distinctBy { it.id }
        val available = playable.filterNot { song -> FlowTaste.mutedUntil(song.id) > System.currentTimeMillis() || FlowTaste.blocked(song.artists.map { it.name }) }.distinctBy { recordingKey(it.title, it.artists.firstOrNull()?.name.orEmpty(), it.id) }
        // A one-song offline library must still be playable.
        val distinct = available.filterNot { FlowTaste.cooling(it.id) }.ifEmpty { available }
        val choices = distinct.filter { it.id !in used && it.id != current?.id }
        val candidatesForMode = when (mode) {
            in 3..7, in 9..12 -> choices.filter { song -> starters.any { it.id == song.id } }
            2 -> choices.filter { (it.liked || chosen(it)) && it.id !in recent }.ifEmpty { choices.filter { it.liked } }
            else -> choices.filterNot { it.id in recent }
        }.ifEmpty { choices }
        val currentArtist = current?.artists?.firstOrNull()?.name?.trim()?.lowercase()
        val varied = candidatesForMode.filter { item ->
            val artist = item.artists.firstOrNull()?.name?.trim()?.lowercase()
            (artist.isNullOrEmpty() || artist != currentArtist) && FlowTaste.weight(item.id) > -8
        }.ifEmpty { candidatesForMode }
        val seed = varied.asSequence()
            .take(10).withIndex().maxByOrNull { (index, item) ->
                (if (mode == 1) 0 else FlowTaste.weight(item.id) + FlowTaste.artistWeight(item.artists.firstOrNull()?.name.orEmpty())) + (if (item.id in preferred) 4 else 0) - index
            }?.value
            ?: distinct.filter { it.id != current?.id }.minByOrNull { used.lastIndexOf(it.id) }
            ?: distinct.firstOrNull()
        if (seed == null) {
            android.widget.Toast.makeText(context, if (clean) "Нет доступных песен без маркировки 18+" else "Для FLOW добавь музыку в библиотеку", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        lastMode = mode
        prefs.edit().putInt("flow_mode", mode).apply()
        reason = when {
            !network -> "Из музыки на устройстве"
            (mode == 7 || mode in flowScenarios) && starters.any { it.id == seed.id } -> "Подборка «${modes[mode]}»"
            chosen(seed) -> "Ты выбрал этого исполнителя в настройках FLOW"
            seed.liked -> "Из понравившихся песен"
            FlowTaste.weight(seed.id) > 0 -> "По истории дослушиваний и повторов"
            discovery.any { it.id == seed.id } -> "Из рекомендаций каталога"
            else -> "Из недавней музыки и медиатеки"
        } + " · ${seed.title}"
        used = ArrayList((used + seed.id).takeLast(12))
        if (network && seed.localUri == null && !seed.id.startsWith("LOCAL_")) {
            player.playQueue(YouTubeQueue.flow(seed, recent, preferred, target, familiar, clean))
        } else {
            val order = FlowOrder(recent, preferred, FlowTaste::artistWeight, target, familiar, FlowTaste::weight)
            val pick = listOf(seed) + distinct.filter { it.id != seed.id }
            val items = order.arrange(pick.take(1), { it.id }, { it.artists.firstOrNull()?.name.orEmpty() }) +
                order.arrange(pick.drop(1), { it.id }, { it.artists.firstOrNull()?.name.orEmpty() })
            player.playQueue(ListQueue(title = "FLOW", items = items.map { it.toMediaItem() }).apply { personalFlow = true })
        }
    }

    fun start() {
        offlineJob?.cancel()
        preparing = false
        if (mode == 7) {
            offlineJob = offlineScope.launch {
                val old = offlineDb.longUnplayed(System.currentTimeMillis() - 30L * 86400000L, false).map { it.toMediaMetadata() }
                val connected = online && !OfflineMode.isOn && player.service.flowConnected
                val downloaded = if (connected) emptyList() else offlineDb.downloadedSongsByCreateDateAsc().first().map { it.toMediaMetadata() }
                begin(connected, downloaded, old)
            }
        } else if (mode != 8 && online && !OfflineMode.isOn && player.service.flowConnected) {
            val mood = flowScenarios[mode]?.second
            if (mood != null) {
                offlineJob = offlineScope.launch {
                    val before = player.mediaMetadata.value?.id
                    preparing = true
                    try {
                        val songs = kotlinx.coroutines.withTimeoutOrNull(4500L) {
                            CatalogBackend.search(mood, SearchFilter.FILTER_SONG).getOrNull()?.items
                        }.orEmpty().filterIsInstance<SongItem>().filterNot { it.isVideoSong }.map { it.toMediaMetadata() }.shuffled()
                        if (before == player.mediaMetadata.value?.id && !OfflineMode.isOn) begin(true, emptyList(), songs)
                    } finally { preparing = false }
                }
                return
            }
            val names = settings?.let { starterArtists(it) }.orEmpty()
            if (names.isEmpty() || (history.size >= 12 && mode != 2) ||
                (favorites + discovery).any { chosen(it) && it.id !in used }) {
                begin(true, emptyList())
            } else offlineJob = offlineScope.launch {
                val before = player.mediaMetadata.value?.id
                preparing = true
                try {
                    val matches = mutableListOf<MediaMetadata>()
                    for (artist in names.take(2)) {
                        val result = kotlinx.coroutines.withTimeoutOrNull(2400L) {
                            CatalogBackend.search(artist, SearchFilter.FILTER_SONG).getOrNull()
                        }
                        matches += result?.items.orEmpty().filterIsInstance<SongItem>().filter { song ->
                            song.artists.any { it.name.trim().lowercase().removeSuffix(" - topic") == artist.lowercase() } &&
                                (!clean || !song.explicit) && !RecommendationFilter.unwanted(song)
                        }.shuffled().take(6).map { it.toMediaMetadata() }
                        if (matches.any { it.id !in used }) break
                    }
                    if (before == player.mediaMetadata.value?.id && !OfflineMode.isOn) begin(true, emptyList(), matches)
                } finally { preparing = false }
            }
        }
        else offlineJob = offlineScope.launch {
            val rows = offlineDb.flowDownloads()
            begin(false, rows.shuffled().take(250).map { it.toMediaMetadata() })
        }
    }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(32.dp)).background(Brush.linearGradient(listOf(surface,Color(0xFF101114)))).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!compact) Text(if (username.isBlank()) greeting else "$greeting, $username", color = Color.White.copy(.78f),
            fontSize = 15.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(start = 2.dp, bottom = 4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("FLOW", color = Color.White, fontWeight = FontWeight.Black, fontSize = 25.sp)
            Spacer(Modifier.weight(1f))
            Text(if (compact) "Больше" else "Меньше", color = Color.White, fontSize = 12.sp,
                modifier = Modifier.clip(CircleShape).clickable {
                    compact = !compact
                    prefs.edit().putBoolean("compact",compact).apply()
                }.padding(9.dp))
            Text("Новый микс  ↻", color = lime, modifier = Modifier.clip(CircleShape)
                .clickable(role = Role.Button) { start() }.padding(12.dp))
        }
        Text(if (preparing) "Подбираем музыку…" else "Настроить FLOW и плеер", color = Color.White,
            modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = .09f))
                .clickable(role = Role.Button) { offlineJob?.cancel(); tap(); editing = true }
                .padding(horizontal = 16.dp, vertical = 11.dp))
        val path = remember { Path() }
        val pause = active && playing
        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        val lifecycleState by lifecycle.currentStateFlow.collectAsState()
        val reduced = remember { (context.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true) ||
            (android.os.Build.VERSION.SDK_INT >= 26 && !android.animation.ValueAnimator.areAnimatorsEnabled()) }
        val animate = pause && !reduced && lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        val bands = remember { FloatArray(9) }
        val pulse = remember { mutableFloatStateOf(0f) }
        LaunchedEffect(animate, compact, player) {
            pulse.floatValue = 0f
            var lastSample = 0L
            var lastFrame = 0L
            var target = 0f
            var period = 50_000_000L
            while (animate && !compact) {
                val now = withFrameNanos { it }
                if (now - lastSample >= period) {
                    val engine = player.player
                    val available = player.service.spectrumOf(engine)?.read(engine.currentPosition, bands) == true
                    target = if (available) ((bands[0] + bands[1] + bands[2]) / 3f).coerceIn(0f,1f) else 0f
                    period = if (available) 50_000_000L else 250_000_000L
                    lastSample = now
                }
                val delta = (now - lastFrame).coerceIn(0L,50_000_000L)
                lastFrame = now
                val tau = if (target > pulse.floatValue) 70_000_000.0 else 155_000_000.0
                pulse.floatValue += (target - pulse.floatValue) * (1.0 - exp(-delta / tau)).toFloat()
            }
        }
        val phase = if (animate && !compact) rememberInfiniteTransition(label = "flow").animateFloat(
            initialValue = 0f, targetValue = 6.2831855f,
            animationSpec = infiniteRepeatable(tween(11000, easing = LinearEasing)), label = "orbit")
        else remember { mutableFloatStateOf(0f) }
        Box(Modifier.size(diameter).clip(CircleShape).clickable(
            enabled = !preparing,
            role = Role.Button, onClickLabel = when {
                pause -> "Пауза"
                resumeFlow(active, playing, mode, lastMode) -> "Продолжить FLOW"
                else -> "Запустить FLOW"
            },
        ) {
            tap()
            if (resumeFlow(active, playing, mode, lastMode)) player.togglePlayPause() else start()
        }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2f
                val t = phase.value
                drawCircle(Brush.radialGradient(listOf(lime.copy(alpha = 0.19f),Color.Transparent), center,r))
                val brush = Brush.sweepGradient(listOf(lime,cloud,Color.White,lime),center)
                val stroke = Stroke(1.35.dp.toPx())
                val ct = cos(t)
                val st = sin(t)
                repeat(if (compact) 5 else 9) { layer ->
                    path.reset()
                    val u = t*2 + layer*0.32f
                    val v = layer*0.17f - t
                    val su = sin(u)
                    val cu = cos(u)
                    val sv = sin(v)
                    val cv = cos(v)
                    for (i in 0..120) {
                        val radius = r * (0.65f + layer * 0.025f +
                            (if (pause) 0.078f + 0.024f * pulse.floatValue else 0.05f) * (sin4[i]*cu + cos4[i]*su) +
                            0.044f*(cos7[i]*cv - sin7[i]*sv))
                        val x = center.x + radius*(cos1[i]*ct - sin1[i]*st)
                        val y = center.y + radius*(sin1[i]*ct + cos1[i]*st)
                        if (i == 0) path.moveTo(x,y) else path.lineTo(x,y)
                    }
                    path.close()
                    drawPath(path, brush,
                        alpha = 1f-layer*0.082f, style = stroke)
                }
                drawCircle(Brush.radialGradient(listOf(cloud, lime, Color(0xffad1039)), center - Offset(r*.13f,r*.18f), r*.67f),
                    r * (0.43f + 0.045f * pulse.floatValue))
                if (pause) {
                    for (sign in -1..1 step 2) drawLine(Color.Black,center+Offset(sign*r*0.07f,-r*0.12f),
                        center+Offset(sign*r*0.07f,r*0.12f),r*0.064f,StrokeCap.Round)
                } else drawPath(Path().apply {
                    moveTo(center.x-r*0.09f,center.y-r*0.16f)
                    lineTo(center.x+r*0.17f,center.y)
                    lineTo(center.x-r*0.09f,center.y+r*0.16f)
                    close()
                }, Color.Black)
            }
        }
        Text(if (active) current?.title ?: "Мой поток" else "Музыка по вашему вкусу",
            color = Color.White, maxLines = 1, modifier = Modifier.padding(vertical = 12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            modes.forEachIndexed { index, text ->
                Text(text, fontSize = 13.sp, maxLines = 1, color = if (mode == index) Color.Black else Color.White,
                    modifier = Modifier.clip(CircleShape).background(if (mode == index) lime else Color(0xFF28292F))
                        .clickable(role = Role.Button) { if (mode != index) { tap(); offlineJob?.cancel(); if (active && lastMode < 0) lastMode = mode; mode = index; if (active && playing) start() } }
                        .padding(horizontal = 12.dp, vertical = 11.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (tuning) "Свернуть" else "Параметры микса", color = lime, fontSize = 13.sp,
                modifier = Modifier.clickable { tuning = !tuning }.padding(10.dp))
            if (active) Text("Почему играет?", color = Color.White, fontSize = 13.sp,
                modifier = Modifier.clickable { explanation = !explanation }.padding(10.dp))
        }
        androidx.compose.animation.AnimatedVisibility(explanation && active) {
            current?.let { song ->
                val session = player.service.flowSession
                val explanationText = when {
                    session == null -> "Из музыки на устройстве"
                    session.seed == song.id -> reason.takeIf { it.endsWith(" · ${song.title}") }?.removeSuffix(" · ${song.title}") ?: "Начальная песня FLOW"
                    else -> flowReason(
                        song.id in session.familiar, song.liked || favorites.any { it.id == song.id },
                        FlowTaste.artistWeight(song.artists.firstOrNull()?.name.orEmpty()) > 0,
                        FlowTaste.weight(song.id), session.discovery,
                    )
                }
                Text("${song.title} · $explanationText", color = Color.White, fontSize = 13.sp)
            }
        }
        androidx.compose.animation.AnimatedVisibility(tuning) {
            Column {
                Text("Следующий FLOW · ${novelty.toInt()}% нового, ${100 - novelty.toInt()}% знакомого", color = Color.White, fontSize = 13.sp)
                Text("После двух быстрых пропусков за 6 часов или трёх прослушиваний за сутки FLOW даст песне отдохнуть, если есть замена.", color = Color.White.copy(alpha = .8f), fontSize = 12.sp)
                androidx.compose.material3.Slider(value = novelty, onValueChange = { novelty = it },
                    valueRange = 0f..100f, steps = 9, onValueChangeFinished = { prefs.edit().putInt("discovery",novelty.toInt()).apply() })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Приостановить обучение FLOW до перезапуска", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    androidx.compose.material3.Switch(privacy, { privacy = it; FlowTaste.paused = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Приватный сеанс до перезапуска · без локальной истории и обучения", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    androidx.compose.material3.Switch(incognito, { incognito = it; FlowTaste.privateSession = it })
                }
            }
        }
        StudioEntry(current, active, clean, history, favorites, discovery)
        val db = com.mochyy.mochymusic.LocalDatabase.current
        val scope = rememberCoroutineScope()
        var busy by remember { mutableStateOf(false) }
        Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("На повторе", "Давно не слушал", "Забытые любимые", "Открытия пятницы").forEachIndexed { index, name ->
                Text(name, color = Color.White, fontSize = 13.sp, modifier = Modifier.clip(CircleShape)
                    .background(Color.Black.copy(alpha = .38f)).clickable(enabled = !busy, role = Role.Button) {
                        tap()
                        busy = true
                        scope.launch {
                            try {
                                val cutoff = System.currentTimeMillis() - 30L * 86400000
                                val songs = when (index) {
                                    0 -> db.mostPlayedSongs(fromTimeStamp = cutoff, limit = 50).first().map { it.toMediaMetadata() }
                                    1, 2 -> db.longUnplayed(cutoff, index == 2).map { it.toMediaMetadata() }
                                    else -> {
                                        val friday = java.time.LocalDate.now().with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.FRIDAY))
                                        val known = (history + favorites).mapTo(hashSetOf()) { it.id }
                                        discovery.filterNot { it.id in known }.sortedBy { it.id }.shuffled(kotlin.random.Random(friday.toEpochDay()))
                                    }
                                }
                                val items = songs.distinctBy { it.id }.filter {
                                    !RecommendationFilter.unwanted(it.toMediaItem()) && (!AiMusicFilter.isOn || !AiMusicFilter.looksAi(it))
                                }.map { it.toMediaItem() }
                                if (items.isEmpty()) android.widget.Toast.makeText(context, "Для этой подборки пока мало данных", android.widget.Toast.LENGTH_SHORT).show()
                                else player.playQueue(ListQueue(title = name, items = items))
                            } finally { busy = false }
                        }
                    }.padding(horizontal = 14.dp, vertical = 12.dp))
            }
        }
    }
}

// Fixed angular samples for the three harmonics of the wheel.
private val sin1 = FloatArray(121) { sin(it * 6.2831855f / 120 * 1) }
private val cos1 = FloatArray(121) { cos(it * 6.2831855f / 120 * 1) }
private val sin4 = FloatArray(121) { sin(it * 6.2831855f / 120 * 4) }
private val cos4 = FloatArray(121) { cos(it * 6.2831855f / 120 * 4) }
private val sin7 = FloatArray(121) { sin(it * 6.2831855f / 120 * 7) }
private val cos7 = FloatArray(121) { cos(it * 6.2831855f / 120 * 7) }
