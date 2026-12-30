package com.mochyy.mochymusic.playback.queues

import android.content.Context

/** Bounded, local-only history. Read and update on IO. */
internal object FlowTaste {
    @Volatile var second = false
        private set
    @Volatile var privateSession = false
    @Volatile private var muted = emptyMap<String, Long>()
    private fun prefix(name: String) = if (second) name + "_alt" else name
    @Volatile private var signals = emptyMap<String, List<Long>>()
    fun cooling(id: String, now: Long = System.currentTimeMillis()) = flowCooling(signals[id].orEmpty(), now)
    fun mutedUntil(id: String) = muted[id] ?: 0L
    @Synchronized fun mute(context: Context, id: String, until: Long) {
        val now = System.currentTimeMillis()
        val updated = (muted + (id to until)).filterValues { it > now }
        val editor = context.getSharedPreferences(prefix("flow_snooze"), 0).edit()
        (muted.keys - updated.keys).forEach { editor.remove(it) }
        if (until > now) editor.putLong(id, until)
        editor.apply()
        muted = updated
    }
    @Synchronized fun switchProfile(context: Context, alternate: Boolean) {
        if (alternate == second) return
        context.getSharedPreferences("swag_profiles", 0).edit().putBoolean("second", alternate).apply()
        session = emptyMap()
        load(context)
    }
    @Volatile var excluded = emptySet<String>()
        private set
    fun blocked(names: List<String>) = names.any { flowArtistKey(it) in excluded }
    @Synchronized fun exclude(context: Context, artist: String, hide: Boolean) {
        val key = flowArtistKey(artist)
        if (key.isBlank()) return
        excluded = if (hide) excluded + key else excluded - key
        context.getSharedPreferences(prefix("flow_rules"), 0).edit().putStringSet("hidden", excluded).apply()
    }
    fun profile() = artists.keys.map { it to artistWeight(it) }.sortedByDescending { it.second }.take(8)
    @Volatile var paused = false
    @Volatile private var stamps = emptyMap<String, Long>()
    @Volatile private var weights = emptyMap<String, Int>()
    @Volatile private var artists = emptyMap<String, Long>()
    @Volatile private var session = emptyMap<String, Pair<Long, Int>>()
    @Volatile private var periods = emptyMap<String, Int>()
    private fun slot() = java.time.LocalTime.now().hour / 6
    fun recentIds() = stamps.entries.sortedByDescending { it.value }.take(32).mapTo(hashSetOf()) { it.key }
    fun knownIds() = stamps.keys.toSet()
    @Synchronized fun reset(context: Context) {
        listOf("flow_taste","flow_artists","flow_rules","flow_period","flow_snooze","flow_signals").forEach {
            context.getSharedPreferences(prefix(it),0).edit().clear().apply()
        }
        session = emptyMap()
        load(context)
    }
    fun weight(id: String): Int {
        val score = weights[id] ?: return 0
        val age = (System.currentTimeMillis() - (stamps[id] ?: 0L)).coerceAtLeast(0L)
        return when {
            age < 86400000L -> if (score >= 8) 2 else score
            age < 7 * 86400000L -> score
            age < 30 * 86400000L -> score * 2 / 3
            else -> score / 3
        }
    }
    fun likesAtThisHour(name: String): Boolean =
        (periods["${slot()}:${flowArtistKey(name)}"] ?: 0) >= 2

    fun artistWeight(name: String): Int {
        val key = flowArtistKey(name)
        if (key.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val record = artists[key] ?: 10L
        val days = (now - record / 32).coerceAtLeast(0) / 86400000L
        val longTerm = ((record % 32).toInt() - 10) / (if (days < 7) 2 else if (days < 60) 4 else 10)
        val current = session[key]?.takeIf { now - it.first in 0L..1800000L }?.second ?: 0
        return (longTerm + current + (periods["${slot()}:$key"] ?: 0).coerceIn(-2,2)).coerceIn(-4, 4)
    }
    @Synchronized fun noteArtist(context: Context, name: String, delta: Int) {
        val key = flowArtistKey(name)
        if (privateSession || paused || key.isBlank()) return
        val now = System.currentTimeMillis()
        val signals = session.filterValues { now - it.first in 0L..1800000L }
        session = signals + (key to (now to ((signals[key]?.second ?: 0) + delta.signum()).coerceIn(-2, 2)))
        val prefs = context.getSharedPreferences(prefix("flow_artists"), 0)
        val old = prefs.getLong(key, 10L)
        val score = if (now - old / 32 > 60L * 86400000L) 10 else (old % 32).toInt()
        val edit = prefs.edit().putLong(key, now * 32 + (score + delta.signum()).coerceIn(0, 20))
        if (artists.size >= 200 && key !in artists) artists.minByOrNull { it.value }?.let { edit.remove(it.key) }
        edit.apply()
        artists = prefs.all.mapNotNull { (k,v) -> (v as? Long)?.let { k to it } }.toMap()
        val bucket = "${slot()}:$key"
        val next = ((periods[bucket] ?: 0) + delta.signum()).coerceIn(-4,4)
        val periodEdit = context.getSharedPreferences(prefix("flow_period"),0).edit().putInt(bucket,next)
        val stale = periods.keys.filter { it.substringAfter(':') !in artists }
        stale.forEach { periodEdit.remove(it) }
        periods = (periods - stale.toSet()) + (bucket to next)
        periodEdit.apply()
    }
    private fun Int.signum() = compareTo(0)
    @Synchronized fun load(context: Context) {
        second = context.getSharedPreferences("swag_profiles", 0).getBoolean("second", false)
        muted = context.getSharedPreferences(prefix("flow_snooze"), 0).all.mapNotNull { (k,v) ->
            (v as? Long)?.let { k to it }
        }.toMap()
        excluded = context.getSharedPreferences(prefix("flow_rules"), 0).getStringSet("hidden", emptySet()).orEmpty().mapTo(hashSetOf(), ::flowArtistKey)
        artists = context.getSharedPreferences(prefix("flow_artists"), 0).all.mapNotNull { (k,v) -> (v as? Long)?.let { k to it } }.toMap()
        periods = context.getSharedPreferences(prefix("flow_period"),0).all.mapNotNull { (k,v) -> (v as? Int)?.let { k to it } }.toMap()
        signals = context.getSharedPreferences(prefix("flow_signals"), 0).all.mapValues { (_, raw) ->
            (raw as? String)?.split(',')?.mapNotNull { it.toLongOrNull() }?.takeLast(6).orEmpty()
        }
        val rows = context.getSharedPreferences(prefix("flow_taste"), 0).all
        stamps = rows.mapValues { (it.value as? Long ?: 0L) / 32 }
        weights = rows.mapValues {
            ((it.value as? Long ?: 0L) % 32).toInt() - 10
        }
    }
    @Synchronized fun note(context: Context, id: String, delta: Int) {
        if (privateSession || paused || id.isBlank() || delta == 0) return
        val prefs = context.getSharedPreferences(prefix("flow_taste"), 0)
        val old = prefs.getLong(id, 10L)
        val next = ((old % 32).toInt() + delta).coerceIn(0,20)
        val now = System.currentTimeMillis()
        val edit = prefs.edit().putLong(id, now * 32 + next)
        val stale = if (id !in weights && weights.size >= 400) stamps.minByOrNull { it.value }?.key else null
        if (stale != null) edit.remove(stale)
        edit.apply()
        val updated = flowSignals(signals[id].orEmpty(), delta, now)
        val changes = context.getSharedPreferences(prefix("flow_signals"), 0).edit()
        if (stale != null) changes.remove(stale)
        if (updated.isEmpty()) changes.remove(id) else changes.putString(id, updated.joinToString(","))
        changes.apply()
        signals = (if (stale == null) signals else signals - stale) + (id to updated)
        weights = (if (stale == null) weights else weights - stale) + (id to (next - 10))
        stamps = (if (stale == null) stamps else stamps - stale) + (id to now)
    }
}
