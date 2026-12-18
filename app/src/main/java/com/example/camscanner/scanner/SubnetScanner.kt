package com.example.camscanner.scanner

import com.example.camscanner.data.DiscoveredDevice
import com.example.camscanner.data.ScanConfig
import com.example.camscanner.security.NetworkSafetyValidator
import com.example.camscanner.vendor.DeviceIdentifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

/**
 * Authorized local IPv4 TCP port scanner running entirely off the main thread on Dispatchers.IO.
 * Uses bounded concurrency and supports immediate coroutine cancellation.
 */
class SubnetScanner {

    data class ProgressUpdate(
        val scannedHosts: Int,
        val totalHosts: Int,
        val currentHost: String,
        val foundDevices: Int
    )

    suspend fun scanRange(
        config: ScanConfig,
        hosts: List<String>,
        onProgress: (ProgressUpdate) -> Unit,
        onDeviceFound: (DiscoveredDevice) -> Unit
    ): List<DiscoveredDevice> = withContext(Dispatchers.IO) {
        val semaphore = Semaphore(config.concurrency.coerceIn(4, 64))
        val completed = AtomicInteger(0)
        val foundCount = AtomicInteger(0)
        val total = hosts.size
        val results = ArrayList<DiscoveredDevice>()
        val resultsLock = Any()

        coroutineScope {
            hosts.map { ip ->
                async {
                    ensureActive()
                    semaphore.withPermit {
                        ensureActive()
                        val openPorts = probeHostPorts(ip, config.ports, config.timeoutMs)
                        val done = completed.incrementAndGet()
                        if (openPorts.isNotEmpty()) {
                            val banner = if (80 in openPorts || 8080 in openPorts) {
                                grabSafeHttpServerHeader(ip, if (80 in openPorts) 80 else 8080, config.timeoutMs + 150)
                            } else {
                                ""
                            }
                            val match = DeviceIdentifier.identifyFromNetworkSignals(
                                openPorts = openPorts,
                                httpServerBanner = banner
                            )
                            val device = DiscoveredDevice(
                                ip = ip,
                                label = "",
                                openPorts = openPorts,
                                manufacturer = match.manufacturer,
                                model = match.model,
                                firmware = match.firmware,
                                deviceType = match.deviceType,
                                vendorConfirmed = match.confirmed,
                                evidenceSource = match.evidenceSource,
                                adapterKey = match.adapterKey,
                                rtspAvailable = 554 in openPorts,
                                httpServerBanner = banner,
                                notes = match.compatibilityNote
                            )
                            synchronized(resultsLock) { results.add(device) }
                            foundCount.incrementAndGet()
                            onDeviceFound(device)
                        }
                        if (done == 1 || done % 4 == 0 || done == total) {
                            onProgress(ProgressUpdate(done, total, ip, foundCount.get()))
                        }
                    }
                }
            }.awaitAll()
        }

        synchronized(resultsLock) {
            results.sortedBy { NetworkSafetyValidator.parseIpv4ToLong(it.ip) ?: Long.MAX_VALUE }
        }
    }

    private fun probeHostPorts(ip: String, ports: List<Int>, timeoutMs: Int): List<Int> {
        val open = ArrayList<Int>(4)
        for (port in ports) {
            if (isTcpPortOpen(ip, port, timeoutMs)) {
                open.add(port)
            }
        }
        return open
    }

    private fun isTcpPortOpen(ip: String, port: Int, timeoutMs: Int): Boolean {
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs.coerceIn(150, 2000))
                true
            }
        }.getOrDefault(false)
    }

    /**
     * Reads only the HTTP Server header from an unauthenticated HEAD request on the local LAN.
     * Never sends credentials and never follows redirects.
     */
    private fun grabSafeHttpServerHeader(ip: String, port: Int, timeoutMs: Int): String {
        if (!NetworkSafetyValidator.isPrivateOrLocalIpv4(ip)) return ""
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs.coerceIn(200, 1500))
                socket.soTimeout = timeoutMs.coerceIn(200, 1500)
                val req = "HEAD / HTTP/1.1\r\nHost: $ip\r\nConnection: close\r\n\r\n"
                socket.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                socket.getOutputStream().flush()
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                var lines = 0
                while (lines < 20) {
                    val line = reader.readLine() ?: break
                    lines++
                    if (line.isBlank()) break
                    if (line.startsWith("Server:", ignoreCase = true)) {
                        return@runCatching line.substringAfter(':').trim().take(80)
                    }
                }
                ""
            }
        }.getOrDefault("")
    }
}
