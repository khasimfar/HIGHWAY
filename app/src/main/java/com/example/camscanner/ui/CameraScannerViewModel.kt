package com.example.camscanner.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.camscanner.data.CameraScanPorts
import com.example.camscanner.data.CameraScannerDatabase
import com.example.camscanner.data.CameraScannerRepository
import com.example.camscanner.data.CameraScannerSubScreen
import com.example.camscanner.data.DeviceCategory
import com.example.camscanner.data.DiscoveredDevice
import com.example.camscanner.data.NetworkInterfaceInfo
import com.example.camscanner.data.NvrEnumerationResult
import com.example.camscanner.data.SavedCameraEntity
import com.example.camscanner.data.ScanConfig
import com.example.camscanner.data.ScanHistoryEntity
import com.example.camscanner.reports.ScanReportExporter
import com.example.camscanner.rtsp.RtspPlaybackState
import com.example.camscanner.rtsp.RtspPlayerController
import com.example.camscanner.scanner.CameraMacVendorLookup
import com.example.camscanner.scanner.NetworkInfoHelper
import com.example.camscanner.scanner.OnvifDiscoveryClient
import com.example.camscanner.scanner.SubnetScanner
import com.example.camscanner.security.CredentialVault
import com.example.camscanner.security.NetworkSafetyValidator
import com.example.camscanner.vendor.VendorAdapterRegistry
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CameraScannerUiState(
    val activeSubScreen: CameraScannerSubScreen = CameraScannerSubScreen.HOME,
    val networkInfo: NetworkInterfaceInfo = NetworkInterfaceInfo(),
    val scanConfig: ScanConfig = ScanConfig(),
    val isScanning: Boolean = false,
    val scanStatusText: String = "Ready",
    val scanProgressFraction: Float = 0f,
    val scanCurrentHost: String = "",
    val scannedHostsCount: Int = 0,
    val totalHostsCount: Int = 0,
    val discoveredDevices: List<DiscoveredDevice> = emptyList(),
    val onvifDevices: List<DiscoveredDevice> = emptyList(),
    val selectedDevice: DiscoveredDevice? = null,
    val rtspDraftUrl: String = "",
    val isProbingDevice: Boolean = false,
    val nvrResult: NvrEnumerationResult? = null,
    val isEnumeratingNvr: Boolean = false,
    val feedbackMessage: String? = null,
    val isErrorFeedback: Boolean = false
)

class CameraScannerViewModel(application: Application) : AndroidViewModel(application) {

    private val database = CameraScannerDatabase.getInstance(application)
    private val repository = CameraScannerRepository(database.cameraScannerDao())
    val credentialVault = CredentialVault(application)
    private val subnetScanner = SubnetScanner()
    private val onvifClient = OnvifDiscoveryClient(application)
    val rtspController = RtspPlayerController(application)

    private val _uiState = MutableStateFlow(CameraScannerUiState())
    val uiState: StateFlow<CameraScannerUiState> = _uiState.asStateFlow()

    val savedCameras: StateFlow<List<SavedCameraEntity>> = repository.savedCameras
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val scanHistory: StateFlow<List<ScanHistoryEntity>> = repository.scanHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val rtspState: StateFlow<RtspPlaybackState> = rtspController.state

    private var activeScanJob: Job? = null

    init {
        refreshNetwork()
    }

    fun navigateTo(subScreen: CameraScannerSubScreen) {
        if (subScreen != CameraScannerSubScreen.RTSP_LIVE_VIEW) {
            rtspController.pause()
        }
        _uiState.update { it.copy(activeSubScreen = subScreen) }
    }

    fun openDeviceDetails(device: DiscoveredDevice) {
        _uiState.update {
            it.copy(
                selectedDevice = device,
                activeSubScreen = CameraScannerSubScreen.DEVICE_DETAILS,
                nvrResult = null
            )
        }
    }

    fun openRtspForDevice(device: DiscoveredDevice?, suggestedUrl: String = "") {
        val saved = device?.let { d -> savedCameras.value.firstOrNull { it.ip == d.ip } }
        val url = suggestedUrl.ifBlank {
            saved?.rtspTemplateUrl.orEmpty()
        }.ifBlank {
            if (device != null) "rtsp://${device.ip}:554/stream1" else "rtsp://192.168.1.10:554/stream1"
        }
        _uiState.update {
            it.copy(
                selectedDevice = device ?: it.selectedDevice,
                rtspDraftUrl = NetworkSafetyValidator.stripUrlCredentials(url),
                activeSubScreen = CameraScannerSubScreen.RTSP_LIVE_VIEW
            )
        }
    }

    fun openNvrForDevice(device: DiscoveredDevice) {
        _uiState.update {
            it.copy(
                selectedDevice = device,
                nvrResult = null,
                activeSubScreen = CameraScannerSubScreen.NVR_CHANNELS
            )
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackMessage = null, isErrorFeedback = false) }
    }

    private fun showMessage(msg: String, isError: Boolean = false) {
        _uiState.update { it.copy(feedbackMessage = msg, isErrorFeedback = isError) }
    }

    fun refreshNetwork() {
        val info = NetworkInfoHelper.detectActiveNetwork(getApplication())
        _uiState.update { state ->
            val updatedConfig = if (state.scanConfig.autoDetectSubnet && info.isConnected) {
                state.scanConfig.copy(
                    startIp = info.suggestedStartIp,
                    endIp = info.suggestedEndIp
                )
            } else {
                state.scanConfig
            }
            state.copy(networkInfo = info, scanConfig = updatedConfig)
        }
    }

    fun updateScanConfig(transform: (ScanConfig) -> ScanConfig) {
        _uiState.update { it.copy(scanConfig = transform(it.scanConfig)) }
    }

    fun startSubnetScan() {
        if (_uiState.value.isScanning) return
        val state = _uiState.value
        val net = NetworkInfoHelper.detectActiveNetwork(getApplication())
        val config = state.scanConfig

        val rangeResult = if (config.autoDetectSubnet) {
            if (!net.isConnected || net.localIp.isBlank()) {
                showMessage("Connect to a local Wi-Fi or Ethernet network first, or switch to manual IP range.", isError = true)
                return
            }
            NetworkSafetyValidator.calculateSubnetRange(
                localIp = net.localIp,
                prefixLength = net.prefixLength,
                maxHosts = config.maxAddresses
            )
        } else {
            NetworkSafetyValidator.buildIpv4Range(
                startIp = config.startIp,
                endIp = config.endIp,
                maxHosts = config.maxAddresses,
                requirePrivateSubnet = true
            )
        }

        if (rangeResult.error != null || rangeResult.hosts.isEmpty()) {
            showMessage(rangeResult.error ?: "Invalid IPv4 scan range.", isError = true)
            return
        }
        if (config.ports.isEmpty()) {
            showMessage("Select at least one TCP port to scan.", isError = true)
            return
        }

        val hosts = rangeResult.hosts
        val targetLabel = "${hosts.first()} - ${hosts.last()} (${hosts.size} hosts)"

        _uiState.update {
            it.copy(
                networkInfo = net,
                isScanning = true,
                scanStatusText = "Scanning $targetLabel",
                scanProgressFraction = 0f,
                scannedHostsCount = 0,
                totalHostsCount = hosts.size,
                scanCurrentHost = hosts.first(),
                discoveredDevices = emptyList()
            )
        }

        activeScanJob = viewModelScope.launch {
            try {
                val results = subnetScanner.scanRange(
                    config = config,
                    hosts = hosts,
                    onProgress = { progress ->
                        val frac = if (progress.totalHosts > 0) {
                            progress.scannedHosts.toFloat() / progress.totalHosts.toFloat()
                        } else {
                            0f
                        }
                        _uiState.update {
                            it.copy(
                                scanProgressFraction = frac,
                                scannedHostsCount = progress.scannedHosts,
                                totalHostsCount = progress.totalHosts,
                                scanCurrentHost = progress.currentHost,
                                scanStatusText = "Scanning ${progress.scannedHosts}/${progress.totalHosts} (${progress.foundDevices} found)"
                            )
                        }
                    },
                    onDeviceFound = { device ->
                        _uiState.update { current ->
                            val merged = (current.discoveredDevices.filterNot { it.ip == device.ip } + device)
                                .sortedBy { NetworkSafetyValidator.parseIpv4ToLong(it.ip) ?: Long.MAX_VALUE }
                            current.copy(discoveredDevices = merged)
                        }
                    }
                )
                repository.recordScanHistory(
                    scanType = "SUBNET_SCAN",
                    networkType = net.transportType,
                    targetRange = targetLabel,
                    devices = results,
                    notes = "Ports: ${config.ports.joinToString(" ")}"
                )
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        scanProgressFraction = 1f,
                        discoveredDevices = results,
                        scanStatusText = "Scan complete: ${results.size} device(s) found"
                    )
                }
                showMessage("Scan finished. Found ${results.size} responding device(s).")
            } catch (_: kotlinx.coroutines.CancellationException) {
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        scanStatusText = "Scan cancelled (${it.discoveredDevices.size} found)"
                    )
                }
                showMessage("Network scan cancelled.")
            } catch (e: Exception) {
                val msg = NetworkSafetyValidator.redactSecrets(e.message ?: "Scan failed.")
                _uiState.update {
                    it.copy(isScanning = false, scanStatusText = "Scan error")
                }
                showMessage(msg, isError = true)
            }
        }
    }

    fun startAllIpSeriesScan(filterMacAfter: String = "") {
        if (_uiState.value.isScanning) return
        val net = NetworkInfoHelper.detectActiveNetwork(getApplication())
        val config = _uiState.value.scanConfig.copy(
            scanAllIpSeries = true,
            macLookupQuery = filterMacAfter.ifBlank { _uiState.value.scanConfig.macLookupQuery }
        )
        if (config.ports.isEmpty()) {
            showMessage("Select at least one TCP port to scan.", isError = true)
            return
        }
        val activePrefix = net.localIp.takeIf { it.count { ch -> ch == '.' } == 3 }
            ?.substringBeforeLast('.')
        val subnetPrefixes = buildList {
            if (!activePrefix.isNullOrBlank()) add(activePrefix)
            addAll(CameraScanPorts.COMMON_CAMERA_SUBNETS)
        }.distinct()
        val totalHosts = subnetPrefixes.size * 254
        val targetLabel = "All IP Series (${subnetPrefixes.size} subnets: ${subnetPrefixes.joinToString(", ") { "$it.x" }})"

        _uiState.update {
            it.copy(
                networkInfo = net,
                scanConfig = config,
                isScanning = true,
                scanStatusText = "Scanning $targetLabel",
                scanProgressFraction = 0f,
                scannedHostsCount = 0,
                totalHostsCount = totalHosts,
                scanCurrentHost = "${subnetPrefixes.first()}.1",
                discoveredDevices = emptyList()
            )
        }

        activeScanJob = viewModelScope.launch {
            try {
                val results = subnetScanner.scanMultipleSubnets(
                    config = config,
                    subnetPrefixes = subnetPrefixes,
                    onProgress = { progress ->
                        val frac = if (progress.totalHosts > 0) {
                            progress.scannedHosts.toFloat() / progress.totalHosts.toFloat()
                        } else {
                            0f
                        }
                        _uiState.update {
                            it.copy(
                                scanProgressFraction = frac,
                                scannedHostsCount = progress.scannedHosts,
                                totalHostsCount = progress.totalHosts,
                                scanCurrentHost = progress.currentHost,
                                scanStatusText = "All-series ${progress.scannedHosts}/${progress.totalHosts} (${progress.foundDevices} found)"
                            )
                        }
                    },
                    onDeviceFound = { device ->
                        _uiState.update { current ->
                            val merged = (current.discoveredDevices.filterNot { it.ip == device.ip } + device)
                                .sortedBy { NetworkSafetyValidator.parseIpv4ToLong(it.ip) ?: Long.MAX_VALUE }
                            current.copy(discoveredDevices = merged)
                        }
                    }
                )
                repository.recordScanHistory(
                    scanType = "ALL_IP_SERIES_SCAN",
                    networkType = net.transportType,
                    targetRange = targetLabel,
                    devices = results,
                    notes = "Ports: ${config.ports.joinToString(" ")}"
                )
                val macQ = CameraMacVendorLookup.normalizeHex(config.macLookupQuery)
                val macMatchCount = if (macQ.isNotEmpty()) {
                    results.count { CameraMacVendorLookup.matchesQuery(it.macAddress, macQ) }
                } else {
                    0
                }
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        scanProgressFraction = 1f,
                        discoveredDevices = results,
                        scanStatusText = if (macQ.isNotEmpty()) {
                            "All-series scan done: $macMatchCount MAC match(es) out of ${results.size} device(s)"
                        } else {
                            "All-series scan complete: ${results.size} device(s) found"
                        }
                    )
                }
                showMessage(
                    if (macQ.isNotEmpty()) {
                        "All-series scan finished: $macMatchCount match(es) for MAC ${config.macLookupQuery}."
                    } else {
                        "All-series scan finished. Found ${results.size} device(s) across ${subnetPrefixes.size} IP series."
                    }
                )
            } catch (_: kotlinx.coroutines.CancellationException) {
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        scanStatusText = "All-series scan cancelled (${it.discoveredDevices.size} found)"
                    )
                }
                showMessage("All-series scan cancelled.")
            } catch (e: Exception) {
                val msg = NetworkSafetyValidator.redactSecrets(e.message ?: "Scan failed.")
                _uiState.update {
                    it.copy(isScanning = false, scanStatusText = "Scan error")
                }
                showMessage(msg, isError = true)
            }
        }
    }

    fun findCameraByMac(rawMac: String) {
        val cleanedHex = CameraMacVendorLookup.normalizeHex(rawMac)
        _uiState.update { it.copy(scanConfig = it.scanConfig.copy(macLookupQuery = rawMac.trim())) }
        if (cleanedHex.length < 4) {
            showMessage("Enter at least 4 hex characters of the camera MAC address.", isError = true)
            return
        }

        val currentMatch = _uiState.value.discoveredDevices.firstOrNull {
            CameraMacVendorLookup.matchesQuery(it.macAddress, cleanedHex)
        }
        if (currentMatch != null) {
            showMessage("Found ${currentMatch.ip} (${currentMatch.manufacturer}) matching MAC ${currentMatch.macAddress}.")
            return
        }

        val savedMatch = savedCameras.value.firstOrNull {
            CameraMacVendorLookup.matchesQuery(it.macAddress, cleanedHex)
        }
        if (savedMatch != null) {
            val dev = savedMatch.toDiscoveredDevice()
            _uiState.update { state ->
                val merged = (state.discoveredDevices.filterNot { it.ip == dev.ip } + dev)
                    .sortedBy { NetworkSafetyValidator.parseIpv4ToLong(it.ip) ?: Long.MAX_VALUE }
                state.copy(discoveredDevices = merged)
            }
            showMessage("Found saved camera ${dev.ip} matching MAC ${dev.macAddress}.")
            return
        }

        val arpMatches = subnetScanner.readArpTable().entries.filter { (_, mac) ->
            CameraMacVendorLookup.matchesQuery(mac, cleanedHex)
        }
        if (arpMatches.isNotEmpty()) {
            val added = arpMatches.map { (ip, mac) ->
                val oui = CameraMacVendorLookup.lookup(mac)
                DiscoveredDevice(
                    ip = ip,
                    manufacturer = oui?.vendor ?: "Unknown",
                    deviceType = if (oui?.likelyCamera == true) DeviceCategory.IP_CAMERA else DeviceCategory.POSSIBLE_CAMERA,
                    evidenceSource = "ARP table MAC lookup",
                    adapterKey = oui?.adapterKey ?: "GENERIC",
                    macAddress = mac,
                    notes = "Matched directly from local ARP table by MAC query."
                )
            }
            _uiState.update { state ->
                val merged = (state.discoveredDevices.filterNot { existing -> added.any { it.ip == existing.ip } } + added)
                    .sortedBy { NetworkSafetyValidator.parseIpv4ToLong(it.ip) ?: Long.MAX_VALUE }
                state.copy(
                    discoveredDevices = merged,
                    scanStatusText = "MAC match found in ARP cache: ${added.joinToString { it.ip }}"
                )
            }
            showMessage("Matched ${added.size} device(s) in ARP table for MAC $rawMac.")
            return
        }

        showMessage("MAC not in current cache. Scanning all IP camera series...")
        startAllIpSeriesScan(filterMacAfter = rawMac.trim())
    }

    fun startOnvifDiscovery() {
        if (_uiState.value.isScanning) return
        val net = NetworkInfoHelper.detectActiveNetwork(getApplication())
        _uiState.update {
            it.copy(
                networkInfo = net,
                isScanning = true,
                scanStatusText = "Sending ONVIF WS-Discovery multicast (239.255.255.250:3702)...",
                onvifDevices = emptyList()
            )
        }
        activeScanJob = viewModelScope.launch {
            try {
                val devices = onvifClient.discoverDevices(timeoutMs = 3800)
                repository.recordScanHistory(
                    scanType = "ONVIF_DISCOVERY",
                    networkType = net.transportType,
                    targetRange = "239.255.255.250:3702",
                    devices = devices,
                    notes = "WS-Discovery multicast probe"
                )
                _uiState.update { state ->
                    val merged = LinkedHashMap<String, DiscoveredDevice>()
                    state.discoveredDevices.forEach { merged[it.ip] = it }
                    devices.forEach { d ->
                        val prev = merged[d.ip]
                        merged[d.ip] = if (prev != null) {
                            prev.copy(
                                onvifXAddr = d.onvifXAddr,
                                manufacturer = if (d.vendorConfirmed) d.manufacturer else prev.manufacturer,
                                model = d.model.ifBlank { prev.model },
                                deviceType = d.deviceType,
                                vendorConfirmed = d.vendorConfirmed || prev.vendorConfirmed,
                                evidenceSource = d.evidenceSource,
                                openPorts = (prev.openPorts + d.openPorts).distinct().sorted()
                            )
                        } else {
                            d
                        }
                    }
                    state.copy(
                        isScanning = false,
                        onvifDevices = devices,
                        discoveredDevices = merged.values.sortedBy {
                            NetworkSafetyValidator.parseIpv4ToLong(it.ip) ?: Long.MAX_VALUE
                        },
                        scanStatusText = "ONVIF discovery complete: ${devices.size} device(s)"
                    )
                }
                showMessage(
                    if (devices.isEmpty()) {
                        "No ONVIF devices replied. Confirm Wi-Fi multicast is allowed on the router."
                    } else {
                        "Found ${devices.size} ONVIF device(s)."
                    }
                )
            } catch (_: kotlinx.coroutines.CancellationException) {
                _uiState.update {
                    it.copy(isScanning = false, scanStatusText = "ONVIF discovery cancelled")
                }
            } catch (e: Exception) {
                val msg = NetworkSafetyValidator.redactSecrets(e.message ?: "ONVIF discovery failed.")
                _uiState.update {
                    it.copy(isScanning = false, scanStatusText = "ONVIF discovery failed")
                }
                showMessage(msg, isError = true)
            }
        }
    }

    fun cancelScan() {
        activeScanJob?.cancel()
        activeScanJob = null
    }

    fun probeOnvifDeviceInfo(
        device: DiscoveredDevice,
        xAddrInput: String,
        username: String,
        password: String
    ) {
        val xAddr = xAddrInput.trim().ifBlank { "http://${device.ip}/onvif/device_service" }
        _uiState.update { it.copy(isProbingDevice = true) }
        viewModelScope.launch {
            val result = onvifClient.fetchDeviceInformation(
                xAddr = xAddr,
                expectedHost = device.ip,
                username = username,
                password = password
            )
            _uiState.update { it.copy(isProbingDevice = false) }
            result.fold(
                onSuccess = { info ->
                    if (info.authRequired) {
                        showMessage(info.note, isError = true)
                        return@fold
                    }
                    val updated = device.copy(
                        manufacturer = info.manufacturer.ifBlank { device.manufacturer },
                        model = info.model.ifBlank { device.model },
                        firmware = info.firmwareVersion.ifBlank { device.firmware },
                        onvifXAddr = info.xAddr,
                        vendorConfirmed = info.manufacturer.isNotBlank(),
                        evidenceSource = "ONVIF GetDeviceInformation",
                        notes = "Confirmed via ONVIF SOAP response."
                    )
                    applyUpdatedDevice(updated)
                    showMessage("ONVIF info loaded: ${updated.manufacturer} ${updated.model}".trim())
                },
                onFailure = { err ->
                    showMessage(NetworkSafetyValidator.redactSecrets(err.message ?: "ONVIF query failed."), isError = true)
                }
            )
        }
    }

    fun probeVendorAdapter(
        device: DiscoveredDevice,
        adapterKey: String,
        port: Int,
        username: String,
        password: String
    ) {
        val adapter = VendorAdapterRegistry.byKey(adapterKey)
        if (adapter == null) {
            showMessage("Select a supported vendor adapter.", isError = true)
            return
        }
        if (username.isBlank()) {
            showMessage("Enter authorized device username and password first.", isError = true)
            return
        }
        _uiState.update { it.copy(isProbingDevice = true) }
        viewModelScope.launch {
            val result = adapter.fetchDeviceInfo(device.ip, port, username, password)
            _uiState.update { it.copy(isProbingDevice = false) }
            result.fold(
                onSuccess = { match ->
                    val updated = device.copy(
                        manufacturer = match.manufacturer,
                        model = match.model.ifBlank { device.model },
                        firmware = match.firmware.ifBlank { device.firmware },
                        deviceType = match.deviceType,
                        vendorConfirmed = match.confirmed,
                        evidenceSource = match.evidenceSource,
                        adapterKey = match.adapterKey,
                        notes = match.compatibilityNote
                    )
                    applyUpdatedDevice(updated)
                    showMessage("Verified via ${adapter.displayName}: ${updated.model.ifBlank { updated.manufacturer }}")
                },
                onFailure = { err ->
                    showMessage(NetworkSafetyValidator.redactSecrets(err.message ?: "Vendor API request failed."), isError = true)
                }
            )
        }
    }

    fun enumerateNvrChannels(
        device: DiscoveredDevice,
        adapterKey: String,
        port: Int,
        username: String,
        password: String
    ) {
        val adapter = VendorAdapterRegistry.byKey(adapterKey)
        if (adapter == null) {
            showMessage("Select a vendor adapter first.", isError = true)
            return
        }
        if (adapter.supportsDocumentedNvrEnumeration && username.isBlank()) {
            showMessage("Enter authorized NVR username and password to enumerate channels.", isError = true)
            return
        }
        _uiState.update { it.copy(isEnumeratingNvr = true, nvrResult = null) }
        viewModelScope.launch {
            val res = adapter.enumerateNvrChannels(device.ip, port, username, password)
            _uiState.update { it.copy(isEnumeratingNvr = false, nvrResult = res) }
            showMessage(res.message, isError = !res.supported)
        }
    }

    fun saveDevice(
        device: DiscoveredDevice,
        label: String,
        notes: String = device.notes,
        rtspTemplateUrl: String = "",
        storeCredentialsEncrypted: Boolean = false,
        username: String = "",
        password: String = ""
    ) {
        viewModelScope.launch {
            val cleanTemplate = NetworkSafetyValidator.stripUrlCredentials(rtspTemplateUrl)
            var credStored = credentialVault.hasCredential(device.ip)
            if (storeCredentialsEncrypted && username.isNotBlank()) {
                credStored = credentialVault.saveCredential(device.ip, username, password)
            }
            val updated = device.copy(label = label.trim(), notes = notes.trim())
            repository.saveDevice(
                device = updated,
                rtspTemplateUrl = cleanTemplate,
                hasStoredCredential = credStored
            )
            applyUpdatedDevice(updated)
            showMessage(
                if (storeCredentialsEncrypted && credStored) {
                    "Saved ${updated.label.ifBlank { updated.ip }} (credentials encrypted in Keystore)."
                } else {
                    "Saved ${updated.label.ifBlank { updated.ip }} to device list."
                }
            )
        }
    }

    fun deleteSavedDevice(ip: String) {
        viewModelScope.launch {
            repository.deleteSavedDevice(ip)
            credentialVault.deleteCredential(ip)
            showMessage("Removed $ip and cleared any stored credentials.")
        }
    }

    fun clearStoredCredential(ip: String) {
        credentialVault.deleteCredential(ip)
        val existing = savedCameras.value.firstOrNull { it.ip == ip }
        if (existing != null) {
            viewModelScope.launch {
                repository.saveDevice(
                    device = existing.toDiscoveredDevice(),
                    rtspTemplateUrl = existing.rtspTemplateUrl,
                    hasStoredCredential = false
                )
            }
        }
        showMessage("Deleted encrypted credentials for $ip.")
    }

    fun playRtsp(
        url: String,
        username: String,
        password: String,
        expectedHost: String?,
        rememberEncrypted: Boolean
    ) {
        val cleanUrl = NetworkSafetyValidator.stripUrlCredentials(url)
        _uiState.update { it.copy(rtspDraftUrl = cleanUrl) }
        val targetHost = expectedHost?.takeIf { it.isNotBlank() }
        if (rememberEncrypted && !targetHost.isNullOrBlank() && username.isNotBlank()) {
            credentialVault.saveCredential(targetHost, username, password)
        }
        rtspController.play(
            baseRtspUrl = url,
            username = username,
            password = password,
            expectedHost = targetHost
        )
    }

    fun exportSavedDevicesCsv(context: Context) {
        val list = savedCameras.value.map { it.toDiscoveredDevice() }
        if (list.isEmpty()) {
            showMessage("No saved devices to export yet.", isError = true)
            return
        }
        val csv = ScanReportExporter.buildCsv(list, "Saved Highway Eye devices (no credentials included)")
        ScanReportExporter.exportAndShareCsv(context, "highway_eye_saved_cameras", csv)
            .onSuccess { showMessage("CSV exported (zero passwords included).") }
            .onFailure { showMessage("CSV export failed: ${it.message}", isError = true) }
    }

    fun exportCurrentScanCsv(context: Context) {
        val list = _uiState.value.discoveredDevices
        if (list.isEmpty()) {
            showMessage("Run a scan first before exporting results.", isError = true)
            return
        }
        val csv = ScanReportExporter.buildCsv(list, _uiState.value.scanStatusText)
        ScanReportExporter.exportAndShareCsv(context, "highway_eye_scan_results", csv)
            .onSuccess { showMessage("Scan CSV exported (zero passwords included).") }
            .onFailure { showMessage("CSV export failed: ${it.message}", isError = true) }
    }

    fun exportHistoryEntryCsv(context: Context, entry: ScanHistoryEntity) {
        val csv = ScanReportExporter.buildHistoryCsv(entry)
        ScanReportExporter.exportAndShareCsv(context, "highway_eye_report_${entry.id}", csv)
            .onSuccess { showMessage("Report CSV ready to share.") }
            .onFailure { showMessage("Export failed: ${it.message}", isError = true) }
    }

    fun deleteHistoryEntry(id: Long) {
        viewModelScope.launch { repository.deleteScanHistory(id) }
    }

    private fun applyUpdatedDevice(updated: DiscoveredDevice) {
        _uiState.update { state ->
            val updatedList = state.discoveredDevices.map { if (it.ip == updated.ip) updated else it }
            state.copy(
                selectedDevice = if (state.selectedDevice?.ip == updated.ip) updated else state.selectedDevice,
                discoveredDevices = updatedList
            )
        }
    }

    override fun onCleared() {
        activeScanJob?.cancel()
        rtspController.release()
        super.onCleared()
    }
}
