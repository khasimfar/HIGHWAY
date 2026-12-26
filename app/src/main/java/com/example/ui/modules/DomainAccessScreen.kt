package com.example.ui.modules

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.theme.*

private data class DomainRouteShortcut(
    val chipLabel: String,
    val title: String,
    val url: String,
    val routeKey: String,
    val chipTag: String
)

private val DOMAIN_ROUTE_SHORTCUTS = listOf(
    DomainRouteShortcut("Public Ticket", "Public Ticket URL (tickets.anamnetworks.com)", DomainAppLinkRouter.PUBLIC_TICKETS_URL, "SERVICE_DESK", "tickets_public"),
    DomainRouteShortcut("Web Ticket QR", "Customer Web Ticket QR Portal", DomainAppLinkRouter.CUSTOMER_WEB_TICKET_URL, "CUSTOMER_QR_PORTAL", "customer_web_ticket"),
    DomainRouteShortcut("Status Check QR", "Customer Ticket Status Check QR", DomainAppLinkRouter.CUSTOMER_TICKET_STATUS_QR_URL, "CUSTOMER_QR_PORTAL", "ticket_status_qr"),
    DomainRouteShortcut("AMC Portal", "CCTV & Networking AMC Portal (4 Free Visits/Mo)", DomainAppLinkRouter.AMC_PORTAL_URL, "AMC_SUPPORT_PORTAL", "amc_portal"),
    DomainRouteShortcut("APK Portal", "APK & Web Portal", "https://tickets.anamnetworks.com/apk", "DOMAIN_APK_ACCESS", "apk"),
    DomainRouteShortcut("Home", "Main Domain Home", "https://tickets.anamnetworks.com", "SERVICE_DESK", "home"),
    DomainRouteShortcut("Barcode", "Barcode & Employee Material", "https://tickets.anamnetworks.com/barcode", "BARCODE_MATERIALS", "barcode"),
    DomainRouteShortcut("Bill", "Barcode GST Billing", "https://tickets.anamnetworks.com/bill", "BARCODE_BILLING", "bill"),
    DomainRouteShortcut("Ticket", "Customer Service Desk", "https://tickets.anamnetworks.com/ticket", "SERVICE_DESK", "ticket"),
    DomainRouteShortcut("Support", "Raise Support Ticket", "https://tickets.anamnetworks.com/support", "SERVICE_DESK", "support"),
    DomainRouteShortcut("Attendance", "Attendance & Shift", "https://tickets.anamnetworks.com/attendance", "ATTENDANCE", "attendance"),
    DomainRouteShortcut("Map", "Live Field Map", "https://tickets.anamnetworks.com/map", "MAP", "map")
)

@Composable
fun DomainAccessScreen(
    profile: UserProfile,
    onNavigateRoute: (String) -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val isAdmin = profile.userRole == UserRole.ADMIN
    val fingerprints = remember(context) {
        DomainAppLinkRouter.readAppSigningSha256Fingerprints(context)
    }
    val assetLinksJson = remember(context, fingerprints) {
        DomainAppLinkRouter.buildAssetLinksJson(context.packageName, fingerprints)
    }
    var showAssetLinksPreview by remember { mutableStateOf(false) }
    var selectedQrIndex by remember { mutableStateOf(0) }
    var showAccessQrScanner by remember { mutableStateOf(false) }
    val selectedShortcut = DOMAIN_ROUTE_SHORTCUTS[selectedQrIndex.coerceIn(0, DOMAIN_ROUTE_SHORTCUTS.lastIndex)]

    if (showAccessQrScanner) {
        CameraXQrScannerDialog(
            title = "Scan Anam Networks QR",
            subtitle = "Point camera at any tickets.anamnetworks.com or highwayeye:// QR code to open directly.",
            onDismiss = { showAccessQrScanner = false },
            onScanned = { raw ->
                showAccessQrScanner = false
                val route = DomainAppLinkRouter.resolveRouteFromRawQr(raw)
                if (route == "CUSTOMER_QR_PORTAL") {
                    onFeedback("Opening Customer Web Ticket / Status Portal...")
                    DomainAppLinkRouter.openUrlInBrowser(context, raw)
                } else if (route != null) {
                    onFeedback("Opening ${raw.trim()}")
                    onNavigateRoute(route)
                } else {
                    onFeedback("Scanned code is not a supported Anam Networks link: $raw")
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("domain_access_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Language, contentDescription = null, tint = NavyBlue)
                        Text(
                            text = DomainAppLinkRouter.PRIMARY_DOMAIN,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = NavyBlue
                        )
                    }
                    Text(
                        text = "Choose any tickets.anamnetworks.com route below to generate, scan, share as PNG, or print as a PDF QR poster.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TricolourAccentBar(height = 4.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DOMAIN_ROUTE_SHORTCUTS.forEachIndexed { idx, shortcut ->
                            FilterChip(
                                selected = selectedQrIndex == idx,
                                onClick = { selectedQrIndex = idx },
                                label = { Text(shortcut.chipLabel) },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("qr_target_chip_${shortcut.chipTag}")
                            )
                        }
                    }

                    QrCodeImage(
                        content = selectedShortcut.url,
                        sizeDp = 180.dp
                    )
                    Text(
                        text = selectedShortcut.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue
                    )
                    Text(
                        text = selectedShortcut.url,
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = FontFamily.Monospace,
                        color = IndianGreen,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("selected_domain_qr_url")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                DomainAppLinkRouter.openUrlInBrowser(context, selectedShortcut.url)
                                    .onFailure { onFeedback(it.message ?: "Unable to open browser.") }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("open_domain_portal_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open Domain", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(selectedShortcut.url))
                                onFeedback("Copied ${selectedShortcut.url}")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("copy_domain_link_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy Link", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                DomainAppLinkRouter.exportDomainQrPngToCache(
                                    context = context,
                                    url = selectedShortcut.url,
                                    title = "HIGHWAY EYE • ${selectedShortcut.chipLabel.uppercase()}"
                                ).onSuccess { pngFile ->
                                    onFeedback("Saved QR PNG: ${pngFile.name}")
                                    DomainAppLinkRouter.shareFileViaChooser(
                                        context = context,
                                        file = pngFile,
                                        mimeType = "image/png",
                                        subject = "Access ${selectedShortcut.title}: ${selectedShortcut.url}"
                                    )
                                }.onFailure { onFeedback(it.message ?: "Failed to export QR PNG.") }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("share_domain_qr_png_button")
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share QR PNG", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(
                            onClick = {
                                DomainAppLinkRouter.exportDomainQrPdfPoster(
                                    context = context,
                                    url = selectedShortcut.url,
                                    title = "HIGHWAY EYE • ${selectedShortcut.title}"
                                ).onSuccess { pdfFile ->
                                    onFeedback("Saved QR PDF Poster: ${pdfFile.name}")
                                    DomainAppLinkRouter.shareFileViaChooser(
                                        context = context,
                                        file = pdfFile,
                                        mimeType = "application/pdf",
                                        subject = "Highway Eye QR Poster (${selectedShortcut.url})"
                                    )
                                }.onFailure { onFeedback(it.message ?: "Failed to export QR PDF.") }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("export_domain_qr_pdf_button")
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("QR Poster PDF", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    FilledTonalButton(
                        onClick = {
                            launchWhatsAppShareText(
                                context = context,
                                phone = "",
                                message = buildWhatsAppDomainShareMessage(
                                    companyName = "HIGHWAY EYE NETWORK",
                                    routeTitle = selectedShortcut.title,
                                    url = selectedShortcut.url
                                ),
                                onError = onFeedback
                            )
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = IndianGreenContainer,
                            contentColor = OnIndianGreenContainer
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("share_domain_whatsapp_button")
                    ) {
                        Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share App & APK Link on WhatsApp", fontWeight = FontWeight.SemiBold)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { showAccessQrScanner = true },
                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("scan_domain_qr_button")
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Scan Access QR", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = {
                                val shareText = "Access Highway Eye Network App & Web Portal:\n" +
                                    "${selectedShortcut.url}\n" +
                                    "Direct APK: ${DomainAppLinkRouter.APK_DOWNLOAD_URL}"
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                    putExtra(Intent.EXTRA_SUBJECT, "Highway Eye APK - tickets.anamnetworks.com")
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(sendIntent, "Share Domain Link"))
                                }.onFailure { onFeedback("Unable to share link.") }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("share_domain_qr_button")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share Link", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Direct Domain Deep Links (Android App Links)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Supported hosts: tickets.anamnetworks.com, anamnetwork.online & highwayeye://",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    DOMAIN_ROUTE_SHORTCUTS.forEach { shortcut ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(shortcut.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        shortcut.url,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(shortcut.url))
                                        onFeedback("Copied ${shortcut.url}")
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy ${shortcut.url}")
                                }
                                IconButton(
                                    onClick = {
                                        val msg = "HIGHWAY EYE NETWORK — ${shortcut.title}\nOpen Link: ${shortcut.url}"
                                        launchWhatsAppUrl(context, buildWhatsAppShareUrl("917300100108", msg), onFeedback)
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("wa_share_route_${shortcut.chipTag}")
                                ) {
                                    Icon(Icons.Default.Forum, contentDescription = "Share ${shortcut.title} on WhatsApp", tint = IndianGreen)
                                }
                                TextButton(
                                    onClick = {
                                        if (shortcut.routeKey == "CUSTOMER_QR_PORTAL") {
                                            DomainAppLinkRouter.openUrlInBrowser(context, shortcut.url)
                                                .onFailure { onFeedback(it.message ?: "Unable to open browser.") }
                                        } else {
                                            onNavigateRoute(shortcut.routeKey)
                                        }
                                    },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag(
                                            if (shortcut.routeKey == "CUSTOMER_QR_PORTAL") {
                                                "test_route_${shortcut.chipTag}"
                                            } else {
                                                "test_route_${shortcut.routeKey.lowercase()}"
                                            }
                                        )
                                ) {
                                    Text("Open")
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "APK Export & Domain Hosting Setup",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        StatusBadge(text = if (isAdmin) "ADMIN" else profile.role)
                    }

                    Text(
                        "Package ID: ${context.packageName}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        "Signing SHA-256: ${fingerprints.firstOrNull() ?: "Unavailable on emulator/test runtime"}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace
                    )

                    Button(
                        onClick = {
                            DomainAppLinkRouter.exportApkBundleToCache(context)
                                .onSuccess { apkFile ->
                                    DomainAppLinkRouter.shareFileViaChooser(
                                        context = context,
                                        file = apkFile,
                                        mimeType = "application/vnd.android.package-archive",
                                        subject = "Upload to ${DomainAppLinkRouter.APK_DOWNLOAD_URL}"
                                    ).onFailure { onFeedback(it.message ?: "Unable to share APK.") }
                                }
                                .onFailure { onFeedback(it.message ?: "APK export failed.") }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("export_share_apk_button")
                    ) {
                        Icon(Icons.Default.Android, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Export / Share Installed APK for Hosting")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(assetLinksJson))
                                showAssetLinksPreview = true
                                onFeedback("Copied .well-known/assetlinks.json")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("copy_assetlinks_button")
                        ) {
                            Text("assetlinks.json", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                DomainAppLinkRouter.exportDomainWebBundleToCache(context)
                                    .onSuccess { (_, htmlFile) ->
                                        DomainAppLinkRouter.shareFileViaChooser(
                                            context = context,
                                            file = htmlFile,
                                            mimeType = "text/html",
                                            subject = "Upload portal index.html to tickets.anamnetworks.com"
                                        ).onFailure { onFeedback("Saved portal bundle in cache.") }
                                    }
                                    .onFailure { onFeedback(it.message ?: "Export failed.") }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("export_portal_html_button")
                        ) {
                            Text("Portal HTML", maxLines = 1)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            DomainAppLinkRouter.openAppLinksVerificationSettings(context)
                                .onFailure { onFeedback("Open Settings > Apps > Highway Eye > Open by default.") }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("open_app_link_settings_button")
                    ) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Verify Default Domain Handling on Device")
                    }

                    if (showAssetLinksPreview) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "Host at: ${DomainAppLinkRouter.ASSET_LINKS_URL}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    assetLinksJson,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
