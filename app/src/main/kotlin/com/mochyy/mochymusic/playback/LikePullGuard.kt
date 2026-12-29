package com.mochyy.mochymusic.playback

/** The remote snapshot may be older than a manual edit made while it was loading. */
internal object LikePullGuard {
    private val active = mutableListOf<MutableSet<String>>()

    @Synchronized fun edited(id: String) {
        active.forEach { it.add(id) }
    }

    suspend fun <T> watch(block: suspend (Set<String>) -> T): T {
        val changes = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        synchronized(this) { active.add(changes) }
        return try {
            block(changes)
        } finally {
            synchronized(this) { active.removeAll { it === changes } }
        }
    }
}
