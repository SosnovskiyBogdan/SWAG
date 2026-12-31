package com.mochyy.mochymusic.ui.screens

import androidx.compose.animation.core.*
import androidx.datastore.preferences.core.edit
import com.mochyy.mochymusic.ui.screens.settings.setAdaptiveWave
import com.mochyy.mochymusic.constants.CrossmixStyleKey
import com.mochyy.mochymusic.constants.CrossmixMode
import com.mochyy.mochymusic.constants.transitionModeOf
import com.mochyy.mochymusic.crossmix.CrossmixStyle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import kotlinx.coroutines.launch
import com.mochyy.mochymusic.playback.queues.flowSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import com.mochyy.mochymusic.R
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
    val sessionMode = remember { prefs.getInt("flow_mode", 0).coerceIn(0, 13) }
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
    var novelty by remember { mutableFloatStateOf(prefs.getInt("discovery", 40).coerceIn(0, 100).toFloat()) }
    var explanation by rememberSaveable { mutableStateOf(false) }
    var reason by rememberSaveable { mutableStateOf("") }
    val modes = remember {
        (0..13).map { index ->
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
    val offlineDb = com.mochyy.mochymusic.LocalDatabase.current
    val offlineScope = rememberCoroutineScope()
    var offlineJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    if (editing) FlowSetup(auto = false) { editing = false }
    var preparing by remember { mutableStateOf(false) }
    val settings by context.dataStore.data.collectAsState(initial = null)
    val favoriteNames = remember(settings?.get(FlowArtists)) { settings?.get(FlowArtists).orEmpty().map(::flowArtistKey).toSet() }
    val clean = settings?.get(HideExplicitKey) == true
    val hideVideo = settings?.get(com.mochyy.mochymusic.constants.HideVideoSongsKey) == true
    fun chosen(item: MediaMetadata) = item.artists.any { flowArtistKey(it.name) in favoriteNames }
    fun begin(network: Boolean, downloads: List<MediaMetadata>, starters: List<MediaMetadata> = emptyList()) {
        val recent = history.take(24).mapTo(hashSetOf()) { it.id }
        recent.addAll(used)
        recent.addAll(FlowTaste.recentIds())
        val known = (favorites + history).distinctBy { it.id }
        val familiar = (if (network) known + downloads else known + downloads.filter { it.liked })
            .mapTo(hashSetOf()) { it.id } + FlowTaste.knownIds()
        val target = flowDiscoveryTarget(mode, novelty.toInt())
        val preferred = if (mode != 1) (known + discovery + starters + downloads).filter { it.liked || chosen(it) }.mapTo(hashSetOf()) { it.id } else emptySet<String>()
        if (mode == 1) recent.addAll(known.map { it.id })
        val candidates = when (mode) {
            1 -> discovery.shuffled() + known.shuffled()
            2 -> known.shuffled() + discovery.shuffled()
            7 -> known.asReversed() + discovery
            else -> blendDiscovery(known.shuffled(), discovery.shuffled(), novelty.toInt())
        }
        val hideAi = AiMusicFilter.isOn
        val pool = (starters + candidates + downloads + listOfNotNull(current)).distinctBy { it.id }.filter {
            it.id.isNotBlank() && (!clean || !it.explicit) && (!hideVideo || !it.isVideoSong) && !RecommendationFilter.unwanted(it.toMediaItem()) &&
                (!hideAi || !AiMusicFilter.looksAi(it))
        }
        val deviceIds = downloads.mapTo(hashSetOf()) { it.id }
        val playable = if (network) pool else pool.filter { it.localUri != null || it.id in deviceIds }
        val available = playable.filterNot { song -> FlowTaste.mutedUntil(song.id) > System.currentTimeMillis() || FlowTaste.blocked(song.artists.map { it.name }) }.distinctBy { recordingKey(it.title, it.artists.firstOrNull()?.name.orEmpty(), it.id) }
        // A one-song offline library must still be playable.
        val fresh = available.filterNot { FlowTaste.cooling(it.id) }
        val distinct = if (fresh.size < 8) fresh + available.filter { FlowTaste.cooling(it.id) } else fresh
        val choices = distinct.filter { it.id !in used && it.id != current?.id }
        val candidatesForMode = when (mode) {
            in 3..7, in 9..13 -> choices.filter { song -> starters.any { it.id == song.id } }
            2 -> choices.filter { (it.liked || chosen(it)) && it.id !in recent }.ifEmpty { choices.filter { it.liked } }
            else -> choices.filterNot { it.id in recent }
        }.ifEmpty { choices }
        val currentArtist = current?.artists?.firstOrNull()?.name?.let(::flowArtistKey)
        val varied = candidatesForMode.filter { item ->
            val artist = item.artists.firstOrNull()?.name?.let(::flowArtistKey)
            (artist.isNullOrEmpty() || artist != currentArtist) && FlowTaste.weight(item.id) > -8
        }.ifEmpty { candidatesForMode }
        val seed = flowReserve(varied, 10) { it.artists.firstOrNull()?.name.orEmpty() }.asSequence()
            .withIndex().maxByOrNull { (index, item) ->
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
        if (network && distinct.any { it.localUri == null && !it.id.startsWith("LOCAL_") }) {
            player.playQueue(YouTubeQueue.flow(seed, recent, preferred, target, familiar, clean, distinct))
        } else {
            val order = FlowOrder(recent, preferred, FlowTaste::artistWeight, target, familiar, FlowTaste::weight)
            order.pairBonus = player.service::flowPairScore
            val pick = listOf(seed) + distinct.filter { it.id != seed.id }
            val items = order.arrange(pick.take(1), { it.id }, { it.artists.firstOrNull()?.name.orEmpty() }) +
                order.arrange(pick.drop(1), { it.id }, { it.artists.firstOrNull()?.name.orEmpty() })
            player.playQueue(ListQueue(title = "FLOW", items = items.map { it.toMediaItem() }).apply {
                personalFlow = true
                localSession = FlowSession(seed.id, familiar, target).also { it.pairBonus = player.service::flowPairScore }
            })
        }
    }

    fun setBalance(value: Int) {
        novelty = value.toFloat()
        prefs.edit().putInt("discovery", value).apply()
        if (active && lastMode == mode) player.service.flowRanking?.retune(player.player, value)
    }

    fun start() {
        offlineJob?.cancel()
        preparing = true
        val before = player.mediaMetadata.value?.id
        val requested = mode
        offlineJob = offlineScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                val connected = requested != 8 && online && !OfflineMode.isOn && player.service.flowConnected
                val device = async { flowSource { offlineDb.flowDeviceTracks().map { it.toMediaMetadata() } } }
                val library = async { flowSource { if (connected) offlineDb.flowLibrarySample().map { it.toMediaMetadata() } else emptyList() } }
                val starters = when {
                    requested == 7 -> flowSource { offlineDb.longUnplayed(System.currentTimeMillis() - 30L * 86400000L, false).map { it.toMediaMetadata() } }
                    !connected -> emptyList()
                    else -> {
                        val mood = flowScenarios[requested]?.second
                        val names = settings?.let { starterArtists(it) }.orEmpty()
                        val source = history + favorites + discovery
                        val enough = source.distinctBy { it.id }.size >= 15 &&
                            source.mapNotNull { it.artists.firstOrNull()?.name?.let(::flowArtistKey) }.distinct().size >= 5
                        val timeQuery = flowTimeQuery(java.time.LocalTime.now().hour)
                        val queries = when {
                            mood != null -> listOf(mood)
                            enough && (names.isEmpty() || source.count { chosen(it) } >= 3) -> emptyList()
                            names.isNotEmpty() && !enough && names.size < 3 && requested == 0 && novelty > 0f ->
                                names + timeQuery
                            names.isNotEmpty() -> names.take(4)
                            !enough && library.await().size < 8 -> listOf(timeQuery, "новая музыка")
                            else -> emptyList()
                        }
                        queries.map { term -> async { flowSource {
                            val results = kotlinx.coroutines.withTimeoutOrNull(3200L) {
                                CatalogBackend.search(term, SearchFilter.FILTER_SONG).getOrNull()?.items
                            }.orEmpty().filterIsInstance<SongItem>().filter { song ->
                                !song.isVideoSong && (!clean || !song.explicit) && !RecommendationFilter.unwanted(song) &&
                                    (mood != null || names.isEmpty() || term == timeQuery || song.artists.any { flowArtistKey(it.name) == flowArtistKey(term) })
                            }
                            results.shuffled().take(if (queries.size == 1) 16 else 6).map { it.toMediaMetadata() }
                        } } }.awaitAll().flatten().shuffled()
                    }
                }
                val local = device.await()
                val reserve = library.await()
                if (requested == mode && before == player.mediaMetadata.value?.id) {
                    val network = connected && !OfflineMode.isOn && player.service.flowConnected
                    begin(network, if (network) reserve + local else local, starters)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                android.widget.Toast.makeText(context, "Не удалось запустить FLOW. Попробуй ещё раз", android.widget.Toast.LENGTH_SHORT).show()
            } finally {
                if (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job] == offlineJob) preparing = false
            }
        }
        offlineJob?.start()
    }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(32.dp)).background(Brush.linearGradient(listOf(Color(0xFF191726), androidx.compose.ui.graphics.lerp(surface,Color(0xFF282342),.72f), Color(0xFF341C32)))).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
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
                    target = if (available && bands.all { it.isFinite() }) ((bands[0] + bands[1] + bands[2]) / 3f).coerceIn(0f,1f) else 0f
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
        val canResume = resumeFlow(active, playing, mode, lastMode)
        val action = when {
            preparing -> "Собираем…"
            pause -> "Пауза"
            canResume -> "Продолжить"
            else -> "Слушать"
        }
        val line = remember { Path() }
        val ribbon = remember(cloud) { Brush.horizontalGradient(listOf(Color(0x008099FF),
            Color(0xFF8888FF), cloud, Color(0xFFFF7B97))) }
        Box(Modifier.fillMaxWidth().heightIn(min = if (compact) 104.dp else 154.dp)) {
            if (!compact) Canvas(Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val t = phase.value
                val energy = pulse.floatValue
                val stroke = Stroke(1.25.dp.toPx(), cap = StrokeCap.Round)
                val lift = sin(t) * .08f
                val drift = cos(t) * .09f
                repeat(23) { i ->
                    val n = i / 22f
                    line.reset()
                    line.moveTo(.28f*w, h*(.78f - .16f*n))
                    line.cubicTo(w*.55f,h*(.78f + n*.36f),w*(.56f+drift),h*(.06f + lift + n*.76f),w*.76f,h*(.24f + n*.48f))
                    line.cubicTo(w*.86f,h*(.33f + n*.24f), w*.93f,h*(1.02f - n*.76f - energy*.09f), w*1.12f,h*(.38f + n*.28f))
                    drawPath(line, ribbon, alpha = .42f + .48f*n, style = stroke)
                }
            }
            IconButton(onClick = { tuning = !tuning }, modifier = Modifier.align(Alignment.TopEnd)
                .clip(CircleShape).background(Color(0xC01C1928))) {
                Icon(painterResource(R.drawable.tune), if (tuning) "Свернуть параметры FLOW" else "Параметры FLOW",
                    tint = if (tuning) cloud else Color.White)
            }
            Column(Modifier.fillMaxWidth().padding(end = 54.dp, top = 4.dp)) {
                Text(modes[mode], color = Color.White, fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 23.sp else 30.sp, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                val summary = when {
                    active && mode == lastMode -> listOfNotNull(current?.title, current?.artists?.firstOrNull()?.name).joinToString(" · ")
                    !online || mode == 8 || OfflineMode.isOn -> "Музыка на устройстве"
                    mode == 1 -> "Больше новых треков"
                    mode == 2 -> "Любимые песни и артисты"
                    mode == 7 -> "Давно не слушал"
                    else -> "По твоему вкусу · ${novelty.toInt()}% открытий"
                }
                Text(summary, color = Color.White.copy(.87f), fontSize = 14.sp,
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp).fillMaxWidth(.84f))
                Spacer(Modifier.height(if (compact) 10.dp else 28.dp))
                Row(Modifier.clip(CircleShape).background(Color.White)
                    .clickable(enabled = !preparing && settings != null, role = Role.Button, onClickLabel = action) {
                        tap()
                        if (canResume) player.togglePlayPause() else start()
                    }.heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (preparing) androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.Black)
                    else Icon(painterResource(if (pause) R.drawable.pause else R.drawable.play), null,
                        modifier = Modifier.size(20.dp), tint = Color.Black)
                    Spacer(Modifier.width(6.dp))
                    Text(action, color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (tuning) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Режим", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                androidx.compose.material3.TextButton(enabled = !preparing, onClick = { start(); tuning = false }) {
                    Text("Новый микс", color = Color(0xFFFFA1B3))
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                modes.forEachIndexed { index, text ->
                    Text(text, fontSize = 13.sp, maxLines = 1, color = if (mode == index) Color.Black else Color.White,
                        modifier = Modifier.clip(CircleShape).background(if (mode == index) lime else Color(0xFF28292F))
                            .clickable(role = Role.Button) { if (mode != index) { tap(); offlineJob?.cancel(); if (active && lastMode < 0) lastMode = mode; mode = index; prefs.edit().putInt("flow_mode", mode).apply(); if (active && playing) start() } }
                            .padding(horizontal = 12.dp, vertical = 11.dp))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.TextButton(onClick = { tap(); editing = true }) {
                    Text("Вкусы и плеер", color = Color(0xFFFFA1B3))
                }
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
                    val artist = song.artists.firstOrNull()?.name.orEmpty()
                    val detail = if (FlowTaste.likesAtThisHour(artist)) {
                        " В это время суток ты часто слушаешь $artist."
                    } else ""
                    Text("${song.title} · $explanationText$detail", color = Color.White, fontSize = 13.sp)
                }
            }
            Column {
                    val target = flowDiscoveryTarget(mode, novelty.toInt())
                    Text("Цель микса · $target% нового, ${100 - target}% знакомого", color = Color.White, fontSize = 13.sp)
                    if (mode == 1 || mode == 2) {
                        Text("В этом режиме баланс задан автоматически", color = Color.White.copy(.75f), fontSize = 12.sp)
                    } else {
                    androidx.compose.material3.Slider(value = novelty, onValueChange = { novelty = it },
                        valueRange = 0f..100f, steps = 9, onValueChangeFinished = { setBalance(novelty.toInt()) })
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(10 to "Знакомое", 50 to "Поровну", 90 to "Открытия").forEach { (value, label) ->
                            val picked = novelty.toInt() == value
                            Text(label, fontSize = 13.sp, color = if (picked) Color.Black else Color.White,
                                modifier = Modifier.clip(CircleShape).background(if (picked) lime else Color(0xFF28292F))
                                    .clickable(role = Role.Button) { tap(); setBalance(value) }
                                    .padding(horizontal = 12.dp, vertical = 13.dp))
                        }
                    }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val relay = settings?.let { transitionModeOf(it) == CrossmixMode.CROSSMIX &&
                            it[CrossmixStyleKey] == CrossmixStyle.Relay.name } == true
                        Column(Modifier.weight(1f)) {
                            Text("Перелив · DJ", color = Color.White)
                            Text("Следующий трек входит по биту за 4–8 тактов до конца · все очереди", fontSize = 12.sp, color = Color.White.copy(.74f))
                        }
                        androidx.compose.material3.Switch(relay, { on ->
                            offlineScope.launch { context.dataStore.edit { it.setAdaptiveWave(on, true) } }
                        })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val adaptive = settings?.let { transitionModeOf(it) == CrossmixMode.CROSSMIX &&
                            it[CrossmixStyleKey] == CrossmixStyle.WaveAuto.name } == true
                        Column(Modifier.weight(1f)) {
                            Text("Волна · Авто", color = Color.White)
                            Text("Сведение для всех очередей · 2, 4 или 8 тактов", fontSize = 12.sp, color = Color.White.copy(.74f))
                        }
                        androidx.compose.material3.Switch(adaptive, { on ->
                            offlineScope.launch { context.dataStore.edit { it.setAdaptiveWave(on) } }
                        })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Компактный вид", color = Color.White, modifier = Modifier.weight(1f))
                        androidx.compose.material3.Switch(compact, { compact = it; prefs.edit().putBoolean("compact", it).apply() })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Приостановить обучение FLOW до перезапуска", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        androidx.compose.material3.Switch(privacy, { privacy = it; FlowTaste.paused = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Приватный сеанс до перезапуска · без локальной истории и обучения", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        androidx.compose.material3.Switch(incognito, { incognito = it; FlowTaste.privateSession = it })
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
                                        (!clean || !it.explicit) && (!hideVideo || !it.isVideoSong) && !RecommendationFilter.unwanted(it.toMediaItem()) && (!AiMusicFilter.isOn || !AiMusicFilter.looksAi(it))
                                    }.map { it.toMediaItem() }
                                    if (items.isEmpty()) android.widget.Toast.makeText(context, "Для этой подборки пока мало данных", android.widget.Toast.LENGTH_SHORT).show()
                                    else player.playQueue(ListQueue(title = name, items = items))
                                } finally { busy = false }
                            }
                        }.padding(horizontal = 14.dp, vertical = 12.dp))
                }
            }
            androidx.compose.material3.TextButton(onClick = { tuning = false }) { Text("Готово", color = Color.White) }
        }
    }
}
