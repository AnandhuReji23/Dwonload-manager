package com.turbo.download.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NetworkState(
    val isConnected: Boolean = true,
    val isWifi: Boolean = false,
    val isCellular: Boolean = false,
    val isMetered: Boolean = false,
    val downstreamBandwidthKbps: Int = 0
) {
    val networkLabel: String
        get() = when {
            !isConnected -> "Offline"
            isWifi -> "Wi-Fi"
            isCellular -> "Mobile Data"
            else -> "Connected"
        }
}

class NetworkMonitor(context: Context) {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _networkState = MutableStateFlow(readCurrentNetworkState())
    val networkState: StateFlow<NetworkState> = _networkState.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _networkState.value = readCurrentNetworkState()
        }

        override fun onLost(network: Network) {
            _networkState.value = readCurrentNetworkState()
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            _networkState.value = buildState(capabilities)
        }
    }

    init {
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, callback)
        }
    }

    fun currentState(): NetworkState {
        val fresh = readCurrentNetworkState()
        _networkState.value = fresh
        return fresh
    }

    fun isDownloadAllowed(wifiOnly: Boolean): Boolean {
        val state = currentState()
        if (!state.isConnected) return false
        if (wifiOnly && !state.isWifi) return false
        return true
    }

    private fun readCurrentNetworkState(): NetworkState {
        val activeNetwork = connectivityManager.activeNetwork ?: return NetworkState(isConnected = false)
        val caps = connectivityManager.getNetworkCapabilities(activeNetwork)
            ?: return NetworkState(isConnected = false)
        return buildState(caps)
    }

    private fun buildState(caps: NetworkCapabilities): NetworkState {
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        return NetworkState(
            isConnected = hasInternet,
            isWifi = isWifi,
            isCellular = isCellular,
            isMetered = isMetered,
            downstreamBandwidthKbps = caps.linkDownstreamBandwidthKbps.coerceAtLeast(0)
        )
    }
}
