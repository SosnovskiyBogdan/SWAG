package com.mochyy.mochymusic.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import com.mochyy.mochymusic.ui.component.BottomSheetState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

internal val lastPlayerMotion = MutableStateFlow("Открой и закрой плеер для замера")

// Count Compose animation intervals only while the sheet moves, never on a resting player.
@Composable
internal fun PlayerMotionProbe(sheet: BottomSheetState) {
    LaunchedEffect(sheet) {
        snapshotFlow { sheet.progress > 0f && sheet.progress < 1f }.collectLatest { moving ->
            if (!moving) return@collectLatest
            val sample = MotionSample()
            try {
                var previous = Float.NaN
                var still = 0
                while (still < 3) {
                    val frame = withFrameNanos { it }
                    val progress = sheet.progress
                    if (progress == previous) {
                        still++
                    } else {
                        still = 0
                        sample.frame(frame)
                    }
                    previous = progress
                }
            } finally {
                if (sample.frames >= 3) {
                    lastPlayerMotion.value = "Плеер · ${sample.fps} FPS · длинных интервалов ${sample.slow} из ${sample.frames} (>33,5 мс)"
                }
            }
        }
    }
}
