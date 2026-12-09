package com.example.readmymi.mqtt

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.example.readmymi.AppLogger

interface MqttNetworkMonitor {
    fun isNetworkAvailable(): Boolean
    fun start(onAvailable: () -> Unit, onLost: () -> Unit)
    fun stop()
}

class AndroidMqttNetworkMonitor(context: Context) : MqttNetworkMonitor {
    private val connectivityManager: ConnectivityManager? =
        context.applicationContext.getSystemService(ConnectivityManager::class.java)

    private var registeredCallback: ConnectivityManager.NetworkCallback? = null

    override fun isNetworkAvailable(): Boolean {
        val cm = connectivityManager ?: return true
        val activeNetwork = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    @Synchronized
    override fun start(onAvailable: () -> Unit, onLost: () -> Unit) {
        if (registeredCallback != null) return
        val cm = connectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                onAvailable()
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                if (networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                ) {
                    onAvailable()
                }
            }

            override fun onLost(network: Network) {
                if (!isNetworkAvailable()) {
                    onLost()
                }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(callback)
            registeredCallback = callback
        } catch (e: Exception) {
            AppLogger.log("MQTT", "Failed to register network callback: ${e.javaClass.simpleName}")
        }
    }

    @Synchronized
    override fun stop() {
        val cm = connectivityManager ?: return
        val callback = registeredCallback ?: return
        registeredCallback = null
        try {
            cm.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
        }
    }
}
