package com.example.st200flink.wifi

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.PatternMatcher
import androidx.annotation.RequiresApi

class CameraWifiConnector(
    private val context: Context,
) {
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    @SuppressLint("MissingPermission")
    @RequiresApi(Build.VERSION_CODES.Q)
    fun connectToCameraWifi(
        ssidPrefixes: List<String>,
        onAvailable: () -> Unit,
        onUnavailable: () -> Unit,
        onLost: () -> Unit,
    ): ConnectivityManager.NetworkCallback {
        val prefix = ssidPrefixes.firstOrNull()?.ifBlank { "ST200" } ?: "ST200"

        val specifier = WifiNetworkSpecifier.Builder()
            .setSsidPattern(
                PatternMatcher(
                    prefix,
                    PatternMatcher.PATTERN_PREFIX
                )
            )
            .build()

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .setNetworkSpecifier(specifier)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                connectivityManager.bindProcessToNetwork(network)
                onAvailable()
            }

            override fun onUnavailable() {
                onUnavailable()
            }

            override fun onLost(network: Network) {
                connectivityManager.bindProcessToNetwork(null)
                onLost()
            }
        }

        connectivityManager.requestNetwork(request, callback)
        return callback
    }

    fun disconnect(callback: ConnectivityManager.NetworkCallback?) {
        if (callback == null) return

        try {
            connectivityManager.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
        }

        // Do not always unbind here while testing.
        // Unbinding can make Android leave the camera Wi-Fi.
        // connectivityManager.bindProcessToNetwork(null)
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun currentWifiSsid(): String? {
        val wifiManager =
            context.applicationContext
                .getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager

        val rawSsid = wifiManager.connectionInfo?.ssid ?: return null

        val cleanedSsid = rawSsid
            .removePrefix("\"")
            .removeSuffix("\"")

        return cleanedSsid.takeIf {
            it.isNotBlank() && it != "<unknown ssid>"
        }
    }

    fun isConnectedToCameraWifi(prefixes: List<String>): Boolean {
        val ssid = currentWifiSsid() ?: return false

        return prefixes.any { prefix ->
            ssid.startsWith(prefix, ignoreCase = true)
        }
    }

    fun bindToNetwork(network: Network) {
        connectivityManager.bindProcessToNetwork(network)
    }

    fun unbindFromNetwork() {
        connectivityManager.bindProcessToNetwork(null)
    }
}