package com.example.ui.modules

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.UserProfile
import com.example.data.UserRole
import java.net.URLEncoder

private const val PKG_CHROME = "com.android.chrome"
private const val PKG_CHROME_REMOTE_DESKTOP = "com.google.chromeremotedesktop"
private const val URL_CHROME_DOWNLOAD = "https://www.google.com/chrome/"
private const val URL_CRD_PLAY_STORE = "https://play.google.com/store/apps/details?id=com.google.chromeremotedesktop"
private const val URL_CRD_SUPPORT = "https://remotedesktop.google.com/support"
private const val URL_CRD_ACCESS = "https://remotedesktop.google.com/access"

@Composable
fun ChromeRemoteSupportScreen(
    profile: UserProfile,
    whatsappSupportPhone: String,
    adminEmail: String = "admin@anamnetworks.com",
    onFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    val isAdmin = profile.userRole == UserRole.ADMIN
    var siteNote by remember { mutableStateOf("") }
    var oneTimeCode by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DesktopWindows,
                            contentDescription = "Chrome Remote Desktop Support",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp)
                        )
                        Column {
                            Text(
                                text = "Google Chrome & Remote Desktop",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = if (isAdmin) {
                                    "Admin mode: assist field staff during CCTV/NVR setup"
                                } else {
                                    "Staff mode: request Admin help via Chrome Remote Desktop"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = "Consent notice",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "Official Google apps handle remote viewing securely. Staff must approve every session with Chrome Remote Desktop's one-time code and can stop sharing anytime. Access codes are never saved in the app database.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Quick Launchers",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Button(
                        onClick = { launchPackageOrUrl(context, PKG_CHROME, URL_CHROME_DOWNLOAD, "Google Chrome", onFeedback) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("remote_open_chrome_button")
                    ) {
                        Icon(Icons.Default.Language, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Open Google Chrome")
                    }
                    Button(
                        onClick = {
                            launchPackageOrUrl(
                                context,
                                PKG_CHROME_REMOTE_DESKTOP,
                                URL_CRD_PLAY_STORE,
                                "Chrome Remote Desktop",
                                onFeedback
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("remote_open_crd_app_button")
                    ) {
                        Icon(Icons.Default.ScreenShare, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Open Chrome Remote Desktop App")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = { openExternalUrl(context, URL_CRD_SUPPORT, onFeedback) },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("remote_open_support_portal_button")
                        ) {
                            Icon(Icons.Default.SupportAgent, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Remote Support")
                        }
                        OutlinedButton(
                            onClick = { openExternalUrl(context, URL_CRD_ACCESS, onFeedback) },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("remote_open_access_portal_button")
                        ) {
                            Icon(Icons.Default.Devices, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Remote Access")
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (isAdmin) "Share Support Steps With Staff" else "Send Support Request To Admin",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "1. Open remotedesktop.google.com/support in Google Chrome (or the Chrome Remote Desktop app).\n" +
                            "2. Under 'Get Support', generate a one-time 12-digit access code.\n" +
                            "3. Share the code below with Admin ($adminEmail) to begin guided camera/NVR setup.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = siteNote,
                        onValueChange = { siteNote = it.take(160) },
                        label = { Text("Customer site / NVR / issue note") },
                        singleLine = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("remote_site_note_input")
                    )
                    OutlinedTextField(
                        value = oneTimeCode,
                        onValueChange = { raw -> oneTimeCode = raw.filter { it.isDigit() || it == ' ' }.take(15) },
                        label = { Text("One-time 12-digit access code (optional)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("remote_access_code_input")
                    )

                    val handoffText = remember(profile.name, profile.employeeId, siteNote, oneTimeCode, isAdmin) {
                        buildString {
                            append("Highway Eye Network — Chrome Remote Desktop Support\n")
                            append(if (isAdmin) "From Admin: " else "Requested by Staff: ")
                            append("${profile.name.ifBlank { profile.email }} (${profile.employeeId})\n")
                            if (siteNote.isNotBlank()) append("Site / Task: ${siteNote.trim()}\n")
                            if (oneTimeCode.isNotBlank()) append("One-time code: ${oneTimeCode.trim()}\n")
                            append("Support portal: $URL_CRD_SUPPORT\n")
                            append("Note: Session requires explicit user approval and expires automatically.")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val digits = whatsappSupportPhone.filter { it.isDigit() }
                                val encoded = URLEncoder.encode(handoffText, "UTF-8")
                                val waUrl = if (digits.length >= 10) {
                                    "https://wa.me/$digits?text=$encoded"
                                } else {
                                    "https://wa.me/?text=$encoded"
                                }
                                launchWhatsAppUrl(context, waUrl, onFeedback)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("remote_share_whatsapp_button")
                        ) {
                            Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share WhatsApp")
                        }
                        OutlinedButton(
                            onClick = {
                                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cb?.setPrimaryClip(ClipData.newPlainText("Chrome Remote Desktop Support", handoffText))
                                onFeedback("Support instructions & code copied to clipboard.")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("remote_copy_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy")
                        }
                    }
                    TextButton(
                        onClick = {
                            val emailIntent = Intent(Intent.ACTION_SENDTO).apply {
                                data = Uri.parse("mailto:$adminEmail")
                                putExtra(Intent.EXTRA_SUBJECT, "Highway Eye Remote Support Request")
                                putExtra(Intent.EXTRA_TEXT, handoffText)
                            }
                            runCatching { context.startActivity(emailIntent) }
                                .onFailure { onFeedback("No email app found on this device.") }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("remote_email_admin_button")
                    ) {
                        Icon(Icons.Default.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Email Support Request to $adminEmail")
                    }
                }
            }
        }
    }
}

private fun launchPackageOrUrl(
    context: Context,
    packageName: String,
    fallbackUrl: String,
    appLabel: String,
    onFeedback: (String) -> Unit
) {
    val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
    if (launchIntent != null) {
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(launchIntent) }
            .onSuccess { onFeedback("Opening $appLabel...") }
            .onFailure { openExternalUrl(context, fallbackUrl, onFeedback) }
    } else {
        onFeedback("$appLabel is not installed — opening download page.")
        openExternalUrl(context, fallbackUrl, onFeedback)
    }
}

private fun openExternalUrl(context: Context, url: String, onFeedback: (String) -> Unit) {
    val chromeIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        setPackage(PKG_CHROME)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val openedInChrome = runCatching { context.startActivity(chromeIntent) }.isSuccess
    if (!openedInChrome) {
        val genericIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(genericIntent) }
            .onFailure { onFeedback("Could not open link: $url") }
    }
}
