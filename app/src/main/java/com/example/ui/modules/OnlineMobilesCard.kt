package com.example.ui.modules

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.OnlineDevice
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.IndianGreenContainer
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.OnIndianGreenContainer
import com.example.ui.theme.Saffron
import kotlinx.coroutines.delay

private enum class PresenceFilterTab(val label: String) {
    ALL("All Online"),
    APK("APK Mobiles"),
    WEB("Web Customers")
}

@Composable
fun OnlineMobilesCard(
    onlineDevices: List<OnlineDevice>,
    modifier: Modifier = Modifier,
    presenceError: String? = null
) {
    var expanded by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf(PresenceFilterTab.ALL) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    val activeDevices = remember(onlineDevices, nowMs) {
        onlineDevices
            .filter { it.isCurrentlyOnline(nowMs) }
            .sortedByDescending { it.lastSeenMs }
    }
    val activeApkDevices = remember(activeDevices) { activeDevices.filter { !it.isWebLogin() } }
    val activeWebDevices = remember(activeDevices) { activeDevices.filter { it.isWebLogin() } }
    val recentOfflineWebLogins = remember(onlineDevices, nowMs) {
        onlineDevices
            .filter { it.isWebLogin() && !it.isCurrentlyOnline(nowMs) }
            .sortedByDescending { it.lastSeenMs }
            .take(8)
    }
    val totalWebSeen = remember(onlineDevices) { onlineDevices.count { it.isWebLogin() } }
    val totalApkSeen = remember(onlineDevices) { onlineDevices.count { !it.isWebLogin() } }

    val adminApkOnline = remember(activeApkDevices) { activeApkDevices.count { it.userRole == "ADMIN" } }
    val staffApkOnline = remember(activeApkDevices) { activeApkDevices.count { it.userRole == "STAFF" } }
    val accountsApkOnline = remember(activeApkDevices) { activeApkDevices.count { it.userRole == "ACCOUNTS" } }

    val filteredActive = remember(selectedTab, activeDevices, activeApkDevices, activeWebDevices) {
        when (selectedTab) {
            PresenceFilterTab.ALL -> activeDevices
            PresenceFilterTab.APK -> activeApkDevices
            PresenceFilterTab.WEB -> activeWebDevices
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "online_pulse")
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "online_dot_alpha"
    )

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = IndianGreenContainer),
        modifier = modifier
            .fillMaxWidth()
            .testTag("online_mobiles_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 64.dp)
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("online_mobiles_toggle_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.PhoneAndroid,
                            contentDescription = "Online mobiles and customer web logins",
                            tint = OnIndianGreenContainer,
                            modifier = Modifier.size(28.dp)
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(9.dp)
                                .alpha(if (activeDevices.isNotEmpty()) dotAlpha else 0.4f)
                                .clip(CircleShape)
                                .background(IndianGreen)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${activeApkDevices.size} APK Online • ${activeWebDevices.size} Web Online",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = OnIndianGreenContainer,
                            modifier = Modifier.testTag("online_mobiles_count_text")
                        )
                        val apkBreakdown = buildList {
                            if (adminApkOnline > 0) add("Admin: $adminApkOnline")
                            if (staffApkOnline > 0) add("Staff: $staffApkOnline")
                            if (accountsApkOnline > 0) add("Accounts: $accountsApkOnline")
                        }.joinToString(" • ").ifBlank { "No APK active" }
                        Text(
                            text = "$apkBreakdown • Web seen: $totalWebSeen",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnIndianGreenContainer.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse online devices list" else "Expand online devices list",
                    tint = OnIndianGreenContainer,
                    modifier = Modifier.size(24.dp)
                )
            }

            // Compact side-by-side summary pills for APK Mobiles vs Customer Web Logins
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            selectedTab = PresenceFilterTab.APK
                            expanded = true
                        }
                        .testTag("presence_pill_apk")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhoneAndroid,
                            contentDescription = null,
                            tint = IndianGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "${activeApkDevices.size} Online",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = NavyBlue
                            )
                            Text(
                                text = "APK Mobiles ($totalApkSeen)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            selectedTab = PresenceFilterTab.WEB
                            expanded = true
                        }
                        .testTag("presence_pill_web")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Language,
                            contentDescription = null,
                            tint = NavyBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "${activeWebDevices.size} Online",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = NavyBlue
                            )
                            Text(
                                text = "Web Customers ($totalWebSeen)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (!presenceError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                        .testTag("online_mobiles_error_banner")
                ) {
                    Text(
                        text = "Presence sync error: $presenceError",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = OnIndianGreenContainer.copy(alpha = 0.2f))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PresenceFilterTab.entries.forEach { tab ->
                            val count = when (tab) {
                                PresenceFilterTab.ALL -> activeDevices.size
                                PresenceFilterTab.APK -> activeApkDevices.size
                                PresenceFilterTab.WEB -> activeWebDevices.size
                            }
                            FilterChip(
                                selected = selectedTab == tab,
                                onClick = { selectedTab = tab },
                                label = { Text("${tab.label} ($count)") },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("presence_filter_${tab.name.lowercase()}")
                            )
                        }
                    }

                    if (filteredActive.isEmpty()) {
                        Text(
                            text = when (selectedTab) {
                                PresenceFilterTab.APK -> "No APK mobile devices active in the last 3 minutes."
                                PresenceFilterTab.WEB -> "No customer web portal logins active right now."
                                PresenceFilterTab.ALL -> "No mobile or web sessions sent a heartbeat in the last 3 minutes."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = OnIndianGreenContainer.copy(alpha = 0.85f)
                        )
                    } else {
                        filteredActive.forEach { dev ->
                            PresenceDeviceRow(
                                dev = dev,
                                nowMs = nowMs,
                                isOnlineNow = true
                            )
                        }
                    }

                    if (selectedTab != PresenceFilterTab.APK && recentOfflineWebLogins.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Recent Customer Web Logins (Offline)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = OnIndianGreenContainer
                        )
                        recentOfflineWebLogins.forEach { dev ->
                            PresenceDeviceRow(
                                dev = dev,
                                nowMs = nowMs,
                                isOnlineNow = false
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PresenceDeviceRow(
    dev: OnlineDevice,
    nowMs: Long,
    isOnlineNow: Boolean
) {
    val isWeb = dev.isWebLogin()
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("online_mobile_item_${dev.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                if (isWeb) {
                    Icon(
                        imageVector = Icons.Default.Language,
                        contentDescription = "Customer web login",
                        tint = if (isOnlineNow) NavyBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (isOnlineNow) IndianGreen else MaterialTheme.colorScheme.outline)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = dev.userName.ifBlank { if (isWeb) "Web Customer" else "Highway Eye User" } +
                            if (dev.employeeId.isNotBlank()) " (${dev.employeeId})" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(dev.deviceModel.ifBlank { if (isWeb) "Web Portal" else "Android Mobile" })
                            if (dev.androidVersion.isNotBlank()) append(" • ${dev.androidVersion}")
                            if (!isWeb && dev.appVersion.isNotBlank()) append(" • v${dev.appVersion}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (isWeb) Saffron.copy(alpha = 0.28f) else NavyBlue.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = if (isWeb) "WEB • ${dev.userRole}" else dev.userRole,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = dev.relativeLastSeenLabel(nowMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isOnlineNow) IndianGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
