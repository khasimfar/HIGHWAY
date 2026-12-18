package com.example.camscanner.security

import java.net.URI
import java.net.URLEncoder

/**
 * Pure Kotlin validators preventing invalid IP scans, SSRF via untrusted ONVIF XAddr values,
 * and accidental credential leakage in URLs, logs, or CSV exports.
 */
object NetworkSafetyValidator {

    const val DEFAULT_MAX_SCAN_ADDRESSES = 1024
    const val ABSOLUTE_MAX_SCAN_ADDRESSES = 4096

    fun parseIpv4ToLong(ip: String): Long? {
        val parts = ip.trim().split('.')
        if (parts.size != 4) return null
        var result = 0L
        for (part in parts) {
            if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return null
            val num = part.toIntOrNull() ?: return null
            if (num !in 0..255) return null
            result = (result shl 8) or num.toLong()
        }
        return result
    }

    fun longToIpv4(value: Long): String {
        val v = value and 0xFFFFFFFFL
        return "${(v ushr 24) and 0xFF}.${(v ushr 16) and 0xFF}.${(v ushr 8) and 0xFF}.${v and 0xFF}"
    }

    fun isValidIpv4(ip: String): Boolean = parseIpv4ToLong(ip) != null

    /**
     * Allows private RFC1918 LAN addresses, link-local (169.254.0.0/16), and loopback (127.0.0.0/8).
     * Rejects public internet, multicast, and broadcast ranges to prevent unauthorized external probing.
     */
    fun isPrivateOrLocalIpv4(ip: String): Boolean {
        val value = parseIpv4ToLong(ip) ?: return false
        val a = ((value ushr 24) and 0xFF).toInt()
        val b = ((value ushr 16) and 0xFF).toInt()
        return when {
            a == 10 -> true
            a == 172 && b in 16..31 -> true
            a == 192 && b == 168 -> true
            a == 169 && b == 254 -> true
            a == 127 -> true
            else -> false
        }
    }

    data class IpRangeResult(
        val hosts: List<String> = emptyList(),
        val error: String? = null
    )

    fun buildIpv4Range(
        startIp: String,
        endIp: String,
        maxHosts: Int = DEFAULT_MAX_SCAN_ADDRESSES,
        requirePrivateSubnet: Boolean = true
    ): IpRangeResult {
        val safeMax = maxHosts.coerceIn(1, ABSOLUTE_MAX_SCAN_ADDRESSES)
        val start = parseIpv4ToLong(startIp)
            ?: return IpRangeResult(error = "Enter a valid start IPv4 address (e.g. 192.168.1.1).")
        val end = parseIpv4ToLong(endIp)
            ?: return IpRangeResult(error = "Enter a valid end IPv4 address (e.g. 192.168.1.254).")
        if (end < start) {
            return IpRangeResult(error = "End IP must be greater than or equal to Start IP.")
        }
        val count = end - start + 1L
        if (count > safeMax) {
            return IpRangeResult(
                error = "Range contains $count addresses (exceeds safe limit of $safeMax). Narrow the range."
            )
        }
        if (requirePrivateSubnet && (!isPrivateOrLocalIpv4(startIp) || !isPrivateOrLocalIpv4(endIp))) {
            return IpRangeResult(
                error = "Only local/private LAN IPv4 ranges (10.x, 172.16-31.x, 192.168.x, 169.254.x) are allowed."
            )
        }
        val hosts = ArrayList<String>(count.toInt())
        var cur = start
        while (cur <= end) {
            hosts.add(longToIpv4(cur))
            cur++
        }
        return IpRangeResult(hosts = hosts)
    }

    fun calculateSubnetRange(localIp: String, prefixLength: Int, maxHosts: Int = DEFAULT_MAX_SCAN_ADDRESSES): IpRangeResult {
        val ipVal = parseIpv4ToLong(localIp)
            ?: return IpRangeResult(error = "Invalid local IPv4 address.")
        val clampedPrefix = prefixLength.coerceIn(16, 32)
        val mask = if (clampedPrefix == 0) 0L else (0xFFFFFFFFL shl (32 - clampedPrefix)) and 0xFFFFFFFFL
        val network = ipVal and mask
        val broadcast = network or (mask.inv() and 0xFFFFFFFFL)
        val start = if (clampedPrefix <= 30) network + 1L else network
        val end = if (clampedPrefix <= 30) broadcast - 1L else broadcast
        val safeEnd = minOf(end, start + maxHosts.coerceIn(1, ABSOLUTE_MAX_SCAN_ADDRESSES) - 1L)
        return buildIpv4Range(longToIpv4(start), longToIpv4(safeEnd), maxHosts = maxHosts, requirePrivateSubnet = true)
    }

    /**
     * Validates an untrusted ONVIF XAddr URL before issuing SOAP requests.
     * Enforces http/https scheme, valid port, no embedded credentials, and matching approved LAN host.
     */
    fun validateOnvifXAddr(xAddr: String, expectedHost: String? = null): URI? {
        val trimmed = xAddr.trim()
        if (trimmed.isEmpty() || trimmed.length > 512) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (!uri.rawUserInfo.isNullOrEmpty()) return null
        val host = uri.host?.trim()?.lowercase() ?: return null
        if (!isPrivateOrLocalIpv4(host) && !host.endsWith(".local")) return null
        if (!expectedHost.isNullOrBlank() && host != expectedHost.trim().lowercase()) return null
        val port = uri.port
        if (port != -1 && port !in 1..65535) return null
        return uri
    }

    /**
     * Validates a technician-supplied RTSP URL and prevents sending credentials to unexpected hosts.
     */
    fun validateRtspUrl(rawUrl: String, expectedHost: String? = null): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.length > 512) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "rtsp" && scheme != "rtsps") return null
        val host = uri.host?.trim()?.lowercase() ?: return null
        if (host.isBlank()) return null
        if (!expectedHost.isNullOrBlank() && host != expectedHost.trim().lowercase()) return null
        val port = uri.port
        if (port != -1 && port !in 1..65535) return null
        return trimmed
    }

    /**
     * Builds an RTSP playback URI with credentials attached ONLY in memory for Media3.
     * Rejects mismatched hosts so credentials are never transmitted to an unrelated server.
     */
    fun buildAuthenticatedRtspUri(
        baseUrl: String,
        username: String,
        password: String,
        expectedHost: String? = null
    ): String? {
        val clean = validateRtspUrl(baseUrl, expectedHost) ?: return null
        val uri = runCatching { URI(clean) }.getOrNull() ?: return null
        if (username.isBlank()) return stripUrlCredentials(clean)
        val encodedUser = URLEncoder.encode(username.trim(), "UTF-8").replace("+", "%20")
        val encodedPass = URLEncoder.encode(password, "UTF-8").replace("+", "%20")
        val portPart = if (uri.port != -1) ":${uri.port}" else ""
        val pathPart = uri.rawPath.orEmpty()
        val queryPart = if (!uri.rawQuery.isNullOrEmpty()) "?${uri.rawQuery}" else ""
        return "${uri.scheme}://$encodedUser:$encodedPass@${uri.host}$portPart$pathPart$queryPart"
    }

    /**
     * Removes any embedded user:password@ from URLs before showing in UI, logs, Room, or CSV.
     */
    fun stripUrlCredentials(rawUrl: String): String {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return rawUrl.replace(Regex("://[^@/]+@"), "://***@")
        val scheme = uri.scheme ?: return rawUrl
        val host = uri.host ?: return rawUrl.replace(Regex("://[^@/]+@"), "://***@")
        val portPart = if (uri.port != -1) ":${uri.port}" else ""
        val pathPart = uri.rawPath.orEmpty()
        val queryPart = if (!uri.rawQuery.isNullOrEmpty()) "?${uri.rawQuery}" else ""
        return "$scheme://$host$portPart$pathPart$queryPart"
    }

    fun redactSecrets(text: String): String = text
        .replace(Regex("(rtsp[s]?|http[s]?)://[^@/\\s]+@"), "$1://***@")
        .replace(Regex("(?i)(authorization\\s*[:=]\\s*)[^\\r\\n]+"), "$1[REDACTED]")
        .replace(Regex("(?i)(password\\s*[:=]\\s*)[^&\\s,;]+"), "$1[REDACTED]")
}
