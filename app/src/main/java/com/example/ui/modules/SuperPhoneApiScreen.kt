package com.example.ui.modules

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SettingsPhone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.StaffCallLog
import com.example.data.SuperPhoneCallJob
import com.example.data.SuperPhoneConfig
import com.example.data.TicketScheduling
import com.example.data.UserProfile
import com.example.data.UserRole
import com.example.data.launchPhoneDialer
import com.example.ui.theme.EmptyStateView
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.IndianGreenContainer
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.OnIndianGreenContainer
import com.example.ui.theme.StatusBadge

@Composable
fun SuperPhoneApiScreen(
    profile: UserProfile,
    config: SuperPhoneConfig,
    callLogs: List<SuperPhoneCallJob>,
    isBusy: Boolean,
    onSaveConfig: (
        enabled: Boolean,
        providerName: String,
        apiBaseUrl: String,
        callerIdNumber: String,
        accountSid: String,
        autoNotifyOnTicketCreate: Boolean,
        autoCallOnUrgentTicket: Boolean
    ) -> Unit,
    onDispatchCall: (
        customerName: String,
        customerPhone: String,
        ticketId: String,
        ticketNumber: String,
        callType: String,
        messageSummary: String,
        sessionApiToken: String
    ) -> Unit,
    onFeedback: (String) -> Unit,
    sharedStaffCallLogs: List<StaffCallLog> = emptyList(),
    adminWhatsAppPhone: String = "917897898257",
    onShareStaffCallLog: (
        customerName: String,
        customerPhone: String,
        direction: String,
        durationSeconds: Int,
        ticketNumber: String,
        notes: String
    ) -> Unit = { _, _, _, _, _, _ -> },
    onMarkStaffCallLogReviewed: (logId: String, reviewed: Boolean) -> Unit = { _, _ -> },
    onDeleteStaffCallLog: (logId: String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isAdmin = profile.userRole == UserRole.ADMIN

    var enabled by remember(config.enabled) { mutableStateOf(config.enabled) }
    var providerName by remember(config.providerName) { mutableStateOf(config.providerName) }
    var apiBaseUrl by remember(config.apiBaseUrl) { mutableStateOf(config.apiBaseUrl) }
    var callerIdNumber by remember(config.callerIdNumber) { mutableStateOf(config.callerIdNumber) }
    var accountSid by remember(config.accountSid) { mutableStateOf(config.accountSid) }
    var autoNotifyOnTicket by remember(config.autoNotifyOnTicketCreate) { mutableStateOf(config.autoNotifyOnTicketCreate) }
    var autoCallOnUrgent by remember(config.autoCallOnUrgentTicket) { mutableStateOf(config.autoCallOnUrgentTicket) }

    var testPhone by remember { mutableStateOf("") }
    var testCustomerName by remember { mutableStateOf("") }
    var testTicketNo by remember { mutableStateOf("") }
    var testMessage by remember { mutableStateOf("Hello from Highway Eye Network regarding your service ticket.") }
    var sessionApiToken by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (config.enabled) IndianGreenContainer else MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.5.dp, if (config.enabled) IndianGreen else NavyBlue.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth().testTag("super_phone_status_banner")
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = if (config.enabled) Icons.Default.PhoneInTalk else Icons.Default.SettingsPhone,
                        contentDescription = null,
                        tint = if (config.enabled) IndianGreen else NavyBlue,
                        modifier = Modifier.size(32.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (config.enabled) "Super Phone API: ENABLED" else "Super Phone API: DISABLED",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (config.enabled) OnIndianGreenContainer else NavyBlue
                        )
                        Text(
                            text = "${config.providerName} • Caller ID: ${config.callerIdNumber.ifBlank { "Not configured" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (config.enabled) OnIndianGreenContainer else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusBadge(text = if (config.enabled) "ACTIVE" else "OFF")
                }
            }
        }

        item {
            StaffCallLogShareCard(
                profile = profile,
                sharedLogs = sharedStaffCallLogs,
                adminWhatsAppPhone = adminWhatsAppPhone,
                isBusy = isBusy,
                onShareCallLog = onShareStaffCallLog,
                onMarkReviewed = onMarkStaffCallLogReviewed,
                onDeleteLog = onDeleteStaffCallLog,
                onFeedback = onFeedback
            )
        }

        if (isAdmin) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Enable Super Phone API", style = MaterialTheme.typography.titleLarge)
                                Text(
                                    "Connects click-to-call & ticket alert calls via HTTPS API or cloud queue.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = enabled,
                                onCheckedChange = { enabled = it },
                                modifier = Modifier.testTag("super_phone_enabled_switch")
                            )
                        }
                        OutlinedTextField(
                            value = providerName,
                            onValueChange = { providerName = it },
                            label = { Text("Provider Name (Exotel / Knowlarity / Super Phone)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("super_phone_provider_input")
                        )
                        OutlinedTextField(
                            value = apiBaseUrl,
                            onValueChange = { apiBaseUrl = it },
                            label = { Text("HTTPS API Endpoint URL") },
                            placeholder = { Text("https://api.superphone.example/v1/calls") },
                            singleLine = true,
                            supportingText = { Text("Leave blank to queue calls in Firestore & use direct phone dialer.") },
                            modifier = Modifier.fillMaxWidth().testTag("super_phone_url_input")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = callerIdNumber,
                                onValueChange = { callerIdNumber = it },
                                label = { Text("Caller ID / Virtual No.") },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("super_phone_caller_id_input")
                            )
                            OutlinedTextField(
                                value = accountSid,
                                onValueChange = { accountSid = it },
                                label = { Text("Account SID") },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("super_phone_sid_input")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Auto-queue call alert on new ticket", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = autoNotifyOnTicket,
                                onCheckedChange = { autoNotifyOnTicket = it },
                                modifier = Modifier.testTag("super_phone_auto_ticket_switch")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Auto-call alert on Urgent tickets", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = autoCallOnUrgent,
                                onCheckedChange = { autoCallOnUrgent = it },
                                modifier = Modifier.testTag("super_phone_auto_urgent_switch")
                            )
                        }
                        Button(
                            onClick = {
                                onSaveConfig(
                                    enabled,
                                    providerName,
                                    apiBaseUrl,
                                    callerIdNumber,
                                    accountSid,
                                    autoNotifyOnTicket,
                                    autoCallOnUrgent
                                )
                            },
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = NavyBlue),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("save_super_phone_config_button")
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Save Super Phone API Settings")
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Place Super Phone API Call / Dial", style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = testCustomerName,
                            onValueChange = { testCustomerName = it },
                            label = { Text("Customer Name") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("super_phone_call_name_input")
                        )
                        OutlinedTextField(
                            value = testTicketNo,
                            onValueChange = { testTicketNo = it },
                            label = { Text("Ticket # (optional)") },
                            singleLine = true,
                            modifier = Modifier.weight(0.8f).testTag("super_phone_call_ticket_input")
                        )
                    }
                    OutlinedTextField(
                        value = testPhone,
                        onValueChange = { testPhone = it },
                        label = { Text("Customer Phone Number *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("super_phone_call_phone_input")
                    )
                    OutlinedTextField(
                        value = testMessage,
                        onValueChange = { testMessage = it },
                        label = { Text("Call Note / Voice Alert Summary") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("super_phone_call_message_input")
                    )
                    OutlinedTextField(
                        value = sessionApiToken,
                        onValueChange = { sessionApiToken = it },
                        label = { Text("API Bearer Token (optional, session only)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        supportingText = { Text("Never stored in Firestore. Leave blank to queue via cloud outbox.") },
                        modifier = Modifier.fillMaxWidth().testTag("super_phone_token_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                onDispatchCall(
                                    testCustomerName.ifBlank { "Customer" },
                                    testPhone,
                                    "",
                                    testTicketNo,
                                    "CLICK_TO_CALL",
                                    testMessage,
                                    sessionApiToken
                                )
                            },
                            enabled = !isBusy && testPhone.filter { it.isDigit() }.length >= 6,
                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("dispatch_super_phone_call_button")
                        ) {
                            Icon(Icons.Default.PhoneInTalk, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Super Phone API")
                        }
                        OutlinedButton(
                            onClick = { launchPhoneDialer(context, testPhone, onFeedback) },
                            enabled = testPhone.filter { it.isDigit() }.length >= 6,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("direct_phone_dial_button")
                        ) {
                            Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Direct Dial")
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Super Phone Call Logs (${callLogs.size})",
                style = MaterialTheme.typography.titleLarge
            )
        }

        if (callLogs.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.CheckCircle,
                    title = "No Calls Logged Yet",
                    subtitle = "Dispatched Super Phone API calls and ticket call alerts will appear here."
                )
            }
        } else {
            items(callLogs, key = { it.id }) { log ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${log.customerName} (${log.customerPhone})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = NavyBlue
                            )
                            StatusBadge(text = log.status)
                        }
                        Text(
                            text = buildString {
                                append(log.callType)
                                if (log.ticketNumber.isNotBlank()) append(" • ${log.ticketNumber}")
                                if (log.responseCode > 0) append(" • HTTP ${log.responseCode}")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = IndianGreen
                        )
                        Text(
                            text = log.messageSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val istTs = TicketScheduling.formatIstDateTime(log.createdAtIso).ifBlank { log.createdAtIso }
                        Text(
                            text = "By ${log.initiatedByName.ifBlank { "System" }}" + if (istTs.isNotBlank()) " • $istTs" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
