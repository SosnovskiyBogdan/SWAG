package com.mochyy.mochymusic.playback.queues

import android.content.Context

/** Bounded, local-only history. Read and update on IO. */
internal object FlowTaste {
    @Volatile private var weights = emptyMap<String, Int>()
    fun weight(id: String) = weights[id] ?: 0
    @Synchronized fun load(context: Context) {
        weights = context.getSharedPreferences("flow_taste", 0).all.mapValues {
            ((it.value as? Long ?: 0L) % 32).toInt() - 10
        }
    }
    @Synchronized fun note(context: Context, id: String, delta: Int) {
        if (id.isBlank() || delta == 0) return
        val prefs = context.getSharedPreferences("flow_taste", 0)
        val old = prefs.getLong(id, 10L)
        val next = ((old % 32).toInt() + delta).coerceIn(0,20)
        val edit = prefs.edit().putLong(id, System.currentTimeMillis() * 32 + next)
        if (!prefs.contains(id) && weights.size >= 400) {
            prefs.all.minByOrNull { it.value as Long }?.let { edit.remove(it.key) }
        }
        edit.apply()
        load(context)
    }
}
