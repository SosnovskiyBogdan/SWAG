package com.mochyy.mochymusic.playback

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator
import kotlinx.coroutines.flow.MutableStateFlow

internal object EngineControl {
    val stats = MutableStateFlow(BufferStats())
    private var meter = BufferMeter()
    @Volatile var enabled = true
        private set

    fun read(context: Context): Boolean =
        context.getSharedPreferences("swag_engine", Context.MODE_PRIVATE).getBoolean("fast_start", true)

    fun configure(context: Context, active: Boolean) {
        context.getSharedPreferences("swag_engine", Context.MODE_PRIVATE).edit().putBoolean("fast_start", active).apply()
        enabled = active
        reset()
    }

    fun initialize(context: Context) {
        enabled = read(context)
        reset()
    }

    fun reset() {
        meter = BufferMeter()
        stats.value = BufferStats()
    }

    fun observe(player: androidx.media3.common.Player, changed: Boolean) {
        meter.event(SystemClock.elapsedRealtime(), player.playbackState == androidx.media3.common.Player.STATE_BUFFERING,
            player.playbackState == androidx.media3.common.Player.STATE_READY, player.playWhenReady, changed)?.let { stats.value = it }
    }
}

// Keep the existing target sizes and recovery thresholds, including travel mode.
internal class EngineLoadControl(private val train: Boolean) : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    if (train) 45000 else 18000, if (train) 150000 else 65000, 1200,
    if (train) 4500 else 3000, (if (train) 12 else 6) * 1024 * 1024, true, 0, false
) {
    private val policy = EnginePolicy()

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val normal = super.shouldStartPlayback(parameters)
        val fast = policy.early(parameters.mediaPeriodId, SystemClock.elapsedRealtime(),
            parameters.bufferedDurationUs, parameters.playbackSpeed, parameters.rebuffering,
            !normal && EngineControl.enabled && !train && parameters.playWhenReady &&
                parameters.targetLiveOffsetUs == C.TIME_UNSET && !parameters.mediaPeriodId.isAd)
        return normal || fast
    }
}
