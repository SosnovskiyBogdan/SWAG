package com.mochyy.mochymusic.playback

import android.net.ConnectivityManager
import android.os.SystemClock

/** Rebuffering is stronger evidence than Android's nominal link speed. */
internal object NetworkBudget {
    @Volatile private var recoverAt = 0L
    fun stalled() { recoverAt = SystemClock.elapsedRealtime() + 90000L }
    fun limited(manager: ConnectivityManager): Boolean {
        if (SystemClock.elapsedRealtime() < recoverAt) return true
        val speed = runCatching { manager.getNetworkCapabilities(manager.activeNetwork)?.linkDownstreamBandwidthKbps }.getOrNull()
        return speed != null && speed in 1..512
    }
}
