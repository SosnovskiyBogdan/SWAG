package com.mochyy.mochymusic.playback

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

internal val blockRoamingKey = androidx.datastore.preferences.core.booleanPreferencesKey("swag_block_roaming_downloads")

@Suppress("DEPRECATION")
internal fun ConnectivityManager.activeRoaming(): Boolean {
    val caps = getNetworkCapabilities(activeNetwork)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && caps != null) {
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
    }
    return activeNetworkInfo?.isRoaming == true
}

internal fun ConnectivityManager.observeRoaming() = callbackFlow<Boolean> {
    fun emitCurrent() { trySend(activeRoaming()) }
    val observer = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = emitCurrent()
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = emitCurrent()
        override fun onLost(network: Network) = emitCurrent()
    }
    val registered = runCatching { registerDefaultNetworkCallback(observer) }.isSuccess
    emitCurrent()
    awaitClose { if (registered) runCatching { unregisterNetworkCallback(observer) } }
}.distinctUntilChanged()
