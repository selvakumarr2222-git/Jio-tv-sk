package com.omnijtv.app.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Monitors validated internet connectivity so playback can pause retry spam when Wi-Fi drops
 * and automatically resume the current channel the instant connectivity returns.
 */
class InternetWatch(
    context: Context,
    private val onConnectionLost: () -> Unit,
    private val onConnectionRestored: () -> Unit
) {
    private val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val started = AtomicBoolean(false)
    private val wasOffline = AtomicBoolean(false)

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (wasOffline.compareAndSet(true, false)) {
                mainHandler.post { onConnectionRestored() }
            }
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            if (validated && wasOffline.compareAndSet(true, false)) {
                mainHandler.post { onConnectionRestored() }
            }
        }

        override fun onLost(network: Network) {
            if (!isNetworkConnected()) {
                if (wasOffline.compareAndSet(false, true)) {
                    mainHandler.post { onConnectionLost() }
                }
            }
        }
    }

    fun start() {
        if (!started.compareAndSet(false, true)) return
        wasOffline.set(!isNetworkConnected())
        runCatching {
            cm?.registerDefaultNetworkCallback(callback)
        }
    }

    fun stop() {
        if (!started.compareAndSet(true, false)) return
        runCatching {
            cm?.unregisterNetworkCallback(callback)
        }
    }

    fun isNetworkConnected(): Boolean {
        val manager = cm ?: return true
        return runCatching {
            val active = manager.activeNetwork ?: return@runCatching false
            val caps = manager.getNetworkCapabilities(active) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    fun isUnmetered(): Boolean {
        val manager = cm ?: return true
        return runCatching {
            val active = manager.activeNetwork ?: return@runCatching false
            val caps = manager.getNetworkCapabilities(active) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }.getOrDefault(true)
    }
}
