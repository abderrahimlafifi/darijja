package com.mytube.app.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Tracks whether the device currently has a validated internet connection. */
@Singleton
class ConnectivityObserver @Inject constructor(@ApplicationContext context: Context) {

    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val validNetworks = mutableSetOf<Network>()
    private val _isOnline = MutableStateFlow(checkNow())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    init {
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    synchronized(validNetworks) {
                        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                            validNetworks += network
                        } else {
                            validNetworks -= network
                        }
                        _isOnline.value = validNetworks.isNotEmpty()
                    }
                }

                override fun onLost(network: Network) {
                    synchronized(validNetworks) {
                        validNetworks -= network
                        _isOnline.value = validNetworks.isNotEmpty() || checkNow()
                    }
                }
            })
        }
    }

    fun checkNow(): Boolean {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
