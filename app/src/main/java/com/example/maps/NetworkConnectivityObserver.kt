package com.example.maps

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine

/**
 * Observes device network connectivity via Android ConnectivityManager (requires ACCESS_NETWORK_STATE)
 * and computes effective online/offline status for automatic OpenStreetMap / MapLibre switching.
 */
class NetworkConnectivityObserver(context: Context) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _systemOnline = MutableStateFlow(checkCurrentConnectivity())
    val systemOnline: StateFlow<Boolean> = _systemOnline.asStateFlow()

    // Allows deterministic simulation/testing or user-forced offline mode without disabling OS Wi-Fi.
    private val _manualOfflineOverride = MutableStateFlow<Boolean?>(null)
    val manualOfflineOverride: StateFlow<Boolean?> = _manualOfflineOverride.asStateFlow()

    private val _isOnline = MutableStateFlow(checkCurrentConnectivity())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private var callbackRegistered = false
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            refreshConnectivity()
        }

        override fun onLost(network: Network) {
            refreshConnectivity()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            val capable = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            _systemOnline.value = capable || checkCurrentConnectivity()
            recomputeEffectiveOnline()
        }
    }

    init {
        registerCallbackSafely()
        recomputeEffectiveOnline()
    }

    private fun registerCallbackSafely() {
        if (callbackRegistered) return
        val cm = connectivityManager ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(networkCallback)
            callbackRegistered = true
        }
    }

    fun refreshConnectivity(): Boolean {
        val onlineNow = checkCurrentConnectivity()
        _systemOnline.value = onlineNow
        recomputeEffectiveOnline()
        return _isOnline.value
    }

    fun setManualOfflineOverride(forceOffline: Boolean?) {
        _manualOfflineOverride.value = forceOffline
        recomputeEffectiveOnline()
    }

    private fun recomputeEffectiveOnline() {
        val override = _manualOfflineOverride.value
        _isOnline.value = if (override != null) !override else _systemOnline.value
    }

    private fun checkCurrentConnectivity(): Boolean {
        val cm = connectivityManager ?: return false
        return runCatching {
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        }.getOrDefault(false)
    }

    fun unregister() {
        val cm = connectivityManager ?: return
        if (callbackRegistered) {
            runCatching { cm.unregisterNetworkCallback(networkCallback) }
            callbackRegistered = false
        }
    }
}
