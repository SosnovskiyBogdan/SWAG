package com.mochyy.mochymusic

internal fun requestedLike(previous: Boolean, desired: Boolean?): Boolean = desired ?: !previous

internal fun flowSeeds(artists: List<String>, suggestions: List<String>): List<String> =
    (artists + suggestions).map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }

internal fun showFlowInvite(auto: Boolean, completed: Boolean): Boolean = !auto || !completed
