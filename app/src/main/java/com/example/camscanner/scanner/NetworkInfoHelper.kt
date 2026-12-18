package com.example.camscanner.scanner

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.camscanner.data.NetworkInterfaceInfo
import com.example.camscanner.security.NetworkSafetyValidator
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Detects active Wi-Fi or Ethernet interface and local IPv4 subnet without requiring
 * location permissions. MAC address is shown as "Not available" where Android restricts access.
 */
object NetworkInfoHelper {

    fun detectActiveNetwork(context: Context): NetworkInterfaceInfo {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNetwork = cm?.activeNetwork
        val caps = activeNetwork?.let { cm.getNetworkCapabilities(it) }

        val transportLabel = when {
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "Ethernet"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Cellular (LAN scan unavailable)"
            activeNetwork != null -> "Other Network"
            else -> "Disconnected"
        }

        val isLanTransport = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true

        var localIp = ""
        var prefixLen = 24

        // First try ConnectivityManager LinkProperties (API 23+, no location permission required)
        val linkProps = activeNetwork?.let { cm.getLinkProperties(it) }
        if (linkProps != null) {
            val ipv4 = linkProps.linkAddresses.firstOrNull { addr ->
                addr.address is Inet4Address &&
                    !addr.address.isLoopbackAddress &&
                    NetworkSafetyValidator.isPrivateOrLocalIpv4(addr.address.hostAddress.orEmpty())
            }
            if (ipv4 != null) {
                localIp = ipv4.address.hostAddress.orEmpty()
                prefixLen = ipv4.prefixLength.coerceIn(16, 30)
            }
        }

        // Fallback to java.net.NetworkInterface iteration if LinkProperties lacked an IPv4 address
        if (localIp.isBlank()) {
            runCatching {
                val ifaces = NetworkInterface.getNetworkInterfaces()
                while (ifaces != null && ifaces.hasMoreElements()) {
                    val iface = ifaces.nextElement()
                    if (!iface.isUp || iface.isLoopback) continue
                    val addr = iface.interfaceAddresses.firstOrNull { ia ->
                        ia.address is Inet4Address &&
                            !ia.address.isLoopbackAddress &&
                            NetworkSafetyValidator.isPrivateOrLocalIpv4(ia.address.hostAddress.orEmpty())
                    }
                    if (addr != null) {
                        localIp = addr.address.hostAddress.orEmpty()
                        prefixLen = addr.networkPrefixLength.toInt().coerceIn(16, 30)
                        break
                    }
                }
            }
        }

        val range = if (localIp.isNotBlank()) {
            NetworkSafetyValidator.calculateSubnetRange(localIp, prefixLen)
        } else {
            NetworkSafetyValidator.IpRangeResult()
        }

        return NetworkInterfaceInfo(
            transportType = transportLabel,
            localIp = localIp,
            prefixLength = prefixLen,
            suggestedStartIp = range.hosts.firstOrNull() ?: "192.168.1.1",
            suggestedEndIp = range.hosts.lastOrNull() ?: "192.168.1.254",
            macAddressLabel = "Not available", // Restricted to system apps on modern Android
            isConnected = isLanTransport && localIp.isNotBlank()
        )
    }
}
