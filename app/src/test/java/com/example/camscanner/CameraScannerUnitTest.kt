package com.example.camscanner

import com.example.camscanner.data.DeviceCategory
import com.example.camscanner.data.DiscoveredDevice
import com.example.camscanner.reports.ScanReportExporter
import com.example.camscanner.scanner.OnvifXmlParser
import com.example.camscanner.security.NetworkSafetyValidator
import com.example.camscanner.vendor.DeviceIdentifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraScannerUnitTest {

    @Test
    fun buildIpv4Range_acceptsValidPrivateRange() {
        val res = NetworkSafetyValidator.buildIpv4Range("192.168.1.10", "192.168.1.14")
        assertNull(res.error)
        assertEquals(listOf("192.168.1.10", "192.168.1.11", "192.168.1.12", "192.168.1.13", "192.168.1.14"), res.hosts)
    }

    @Test
    fun buildIpv4Range_rejectsReversedInvalidPublicAndOversized() {
        assertNotNull(NetworkSafetyValidator.buildIpv4Range("192.168.1.20", "192.168.1.10").error)
        assertNotNull(NetworkSafetyValidator.buildIpv4Range("999.168.1.1", "192.168.1.10").error)
        assertNotNull(NetworkSafetyValidator.buildIpv4Range("8.8.8.1", "8.8.8.5", requirePrivateSubnet = true).error)
        assertNotNull(NetworkSafetyValidator.buildIpv4Range("192.168.0.1", "192.168.5.1", maxHosts = 1024).error)
    }

    @Test
    fun validateOnvifXAddr_blocksSsrfAndMismatchedHosts() {
        assertNotNull(NetworkSafetyValidator.validateOnvifXAddr("http://192.168.1.50:80/onvif/device_service", "192.168.1.50"))
        assertNull(NetworkSafetyValidator.validateOnvifXAddr("http://8.8.8.8/onvif/device_service", "8.8.8.8"))
        assertNull(NetworkSafetyValidator.validateOnvifXAddr("http://192.168.1.99/onvif/device_service", "192.168.1.50"))
        assertNull(NetworkSafetyValidator.validateOnvifXAddr("http://admin:pass@192.168.1.50/onvif/device_service", "192.168.1.50"))
        assertNull(NetworkSafetyValidator.validateOnvifXAddr("file:///etc/passwd", "192.168.1.50"))
    }

    @Test
    fun rtspCredentialValidation_guardsHostAndRedactsSecrets() {
        val okUri = NetworkSafetyValidator.buildAuthenticatedRtspUri(
            baseUrl = "rtsp://192.168.1.40:554/Streaming/Channels/101",
            username = "tech",
            password = "Secret@123",
            expectedHost = "192.168.1.40"
        )
        assertNotNull(okUri)
        assertTrue(okUri!!.contains("tech:Secret%40123@192.168.1.40:554"))

        val blocked = NetworkSafetyValidator.buildAuthenticatedRtspUri(
            baseUrl = "rtsp://192.168.1.99:554/stream1",
            username = "tech",
            password = "Secret@123",
            expectedHost = "192.168.1.40"
        )
        assertNull(blocked)

        assertEquals(
            "rtsp://192.168.1.40:554/stream1",
            NetworkSafetyValidator.stripUrlCredentials("rtsp://tech:Secret@192.168.1.40:554/stream1")
        )
        val redacted = NetworkSafetyValidator.redactSecrets("Error rtsp://admin:SuperPass@192.168.1.40/live Authorization: Digest abc")
        assertFalse(redacted.contains("SuperPass"))
        assertFalse(redacted.contains("Digest abc"))
    }

    @Test
    fun onvifXmlParser_parsesValidXmlAndRejectsXxe() {
        val probeXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope"
                        xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery">
              <e:Body>
                <d:ProbeMatches>
                  <d:ProbeMatch>
                    <d:XAddrs>http://192.168.1.64:80/onvif/device_service</d:XAddrs>
                    <d:Scopes>onvif://www.onvif.org/name/Hikvision onvif://www.onvif.org/hardware/DS-2CD2143</d:Scopes>
                  </d:ProbeMatch>
                </d:ProbeMatches>
              </e:Body>
            </e:Envelope>
        """.trimIndent()
        val match = OnvifXmlParser.parseWsDiscoveryProbeMatch(probeXml, "192.168.1.64")
        assertNotNull(match)
        assertEquals("http://192.168.1.64:80/onvif/device_service", match!!.xAddrs.first())
        assertEquals("Hikvision", OnvifXmlParser.extractScopeValue(match.scopes, "name"))

        val infoXml = """
            <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope"
                        xmlns:tds="http://www.onvif.org/ver10/device/wsdl">
              <s:Body>
                <tds:GetDeviceInformationResponse>
                  <tds:Manufacturer>Dahua</tds:Manufacturer>
                  <tds:Model>IPC-HDW2431</tds:Model>
                  <tds:FirmwareVersion>2.800.000</tds:FirmwareVersion>
                </tds:GetDeviceInformationResponse>
              </s:Body>
            </s:Envelope>
        """.trimIndent()
        val info = OnvifXmlParser.parseGetDeviceInformation(infoXml, "http://192.168.1.65/onvif/device_service")
        assertNotNull(info)
        assertEquals("Dahua", info!!.manufacturer)
        assertEquals("IPC-HDW2431", info.model)

        val xxeXml = """
            <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <tds:GetDeviceInformationResponse xmlns:tds="http://www.onvif.org/ver10/device/wsdl">
              <tds:Manufacturer>&xxe;</tds:Manufacturer>
            </tds:GetDeviceInformationResponse>
        """.trimIndent()
        assertNull(OnvifXmlParser.parseGetDeviceInformation(xxeXml, "http://192.168.1.65/onvif/device_service"))
    }

    @Test
    fun deviceIdentifier_neverConfirmsBrandFromPortAlone() {
        val portOnly = DeviceIdentifier.identifyFromNetworkSignals(openPorts = listOf(8000, 554))
        assertFalse(portOnly.confirmed)
        assertTrue(portOnly.manufacturer.contains("Unknown", ignoreCase = true))

        val onvifConfirmed = DeviceIdentifier.identifyFromNetworkSignals(
            openPorts = listOf(80, 554),
            onvifManufacturer = "Hikvision",
            onvifModel = "DS-7608NI-K2 NVR"
        )
        assertTrue(onvifConfirmed.confirmed)
        assertEquals(DeviceCategory.NVR, onvifConfirmed.deviceType)
        assertEquals("HIKVISION", onvifConfirmed.adapterKey)
    }

    @Test
    fun csvExporter_escapesFormulasAndStripsSecrets() {
        val csv = ScanReportExporter.buildCsv(
            listOf(
                DiscoveredDevice(
                    ip = "192.168.1.25",
                    openPorts = listOf(80, 554),
                    manufacturer = "=CMD()",
                    model = "Dome-4MP",
                    deviceType = DeviceCategory.IP_CAMERA,
                    onvifXAddr = "http://admin:TopSecret@192.168.1.25/onvif/device_service",
                    rtspAvailable = true,
                    notes = "password=MySecretPass",
                    discoveredAtMs = 1_700_000_000_000L
                )
            )
        )
        assertTrue(csv.startsWith('\uFEFF'))
        assertTrue(csv.contains("'=CMD()"))
        assertFalse(csv.contains("TopSecret"))
        assertFalse(csv.contains("MySecretPass"))
        assertTrue(csv.contains("[REDACTED]"))
    }
}
