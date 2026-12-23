package com.example.ui.modules

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.CustomerServiceTicket
import com.example.data.TicketReplyEntry
import com.example.data.TicketScheduling
import com.example.data.UserRole
import com.example.data.WhatsAppConfig
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.IndianGreenContainer
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.NavyContainer
import com.example.ui.theme.OnIndianGreenContainer
import com.example.ui.theme.OnSaffronContainer
import com.example.ui.theme.Saffron
import com.example.ui.theme.SaffronContainer

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CustomerRepliesScrollingBanner(
    tickets: List<CustomerServiceTicket>,
    onOpenTicket: (CustomerServiceTicket) -> Unit,
    modifier: Modifier = Modifier
) {
    val repliedTickets = remember(tickets) {
        tickets
            .filter { it.latestReplyMessage.isNotBlank() }
            .sortedByDescending { it.latestReplyAt }
    }
    if (repliedTickets.isEmpty()) return

    val newestTicket = repliedTickets.first()
    val marqueeText = remember(repliedTickets) {
        repliedTickets.joinToString(separator = "   •   ") { ticket ->
            val roleLabel = if (ticket.latestReplyByRole.equals("ACCOUNTS", ignoreCase = true)) {
                "Accounts"
            } else {
                "Admin"
            }
            val sender = ticket.latestReplyByName.ifBlank { roleLabel }
            val time = ticket.formattedLatestReplyAtIst.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
            "[$roleLabel • ${ticket.ticketNumber}] ${ticket.latestReplyMessage} — $sender$time"
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = NavyBlue,
        border = BorderStroke(1.5.dp, Saffron),
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .testTag("customer_reply_scrolling_banner")
            .clickable { onOpenTicket(newestTicket) }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Saffron
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Campaign,
                        contentDescription = "Admin or Accounts reply announcement",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (repliedTickets.size == 1) "REPLY" else "REPLIES (${repliedTickets.size})",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = marqueeText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    modifier = Modifier
                        .fillMaxWidth()
                        .basicMarquee(iterations = Int.MAX_VALUE)
                        .testTag("customer_reply_marquee_text")
                )
                Text(
                    text = "Tap to view full reply history for ${newestTicket.ticketNumber}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.8f),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
internal fun TicketLatestReplyStrip(
    ticket: CustomerServiceTicket,
    modifier: Modifier = Modifier
) {
    if (ticket.latestReplyMessage.isBlank()) return
    val isAccounts = ticket.latestReplyByRole.equals("ACCOUNTS", ignoreCase = true)
    val latestViaWa = ticket.replyHistory.lastOrNull()?.viaWhatsAppApi == true

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isAccounts) SaffronContainer else IndianGreenContainer,
        border = BorderStroke(1.dp, if (isAccounts) Saffron else IndianGreen),
        modifier = modifier
            .fillMaxWidth()
            .testTag("ticket_latest_reply_${ticket.ticketNumber}")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isAccounts) "Accounts Reply" else "Admin Reply",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isAccounts) OnSaffronContainer else OnIndianGreenContainer
                )
                if (latestViaWa) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Verified,
                            contentDescription = "Sent via WhatsApp Business API",
                            tint = IndianGreen,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "WhatsApp API",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = IndianGreen
                        )
                    }
                }
            }
            Text(
                text = ticket.latestReplyMessage,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = if (isAccounts) OnSaffronContainer else OnIndianGreenContainer
            )
            val meta = buildString {
                if (ticket.latestReplyByName.isNotBlank()) append(ticket.latestReplyByName)
                if (ticket.formattedLatestReplyAtIst.isNotBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append(ticket.formattedLatestReplyAtIst)
                }
            }
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = (if (isAccounts) OnSaffronContainer else OnIndianGreenContainer).copy(alpha = 0.85f)
                )
            }
        }
    }
}

@Composable
internal fun TicketReplyHistoryTimeline(
    replyHistory: List<TicketReplyEntry>
) {
    if (replyHistory.isEmpty()) return
    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Default.History,
            contentDescription = null,
            tint = IndianGreen,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "Admin / Accounts Replies (${replyHistory.size})",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = IndianGreen,
            modifier = Modifier.testTag("detail_reply_history_header")
        )
    }
    replyHistory.asReversed().forEachIndexed { idx, entry ->
        val isAccounts = entry.sentByRole.equals("ACCOUNTS", ignoreCase = true)
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (isAccounts) SaffronContainer else IndianGreenContainer,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("detail_reply_history_item_$idx")
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${if (isAccounts) "ACCOUNTS" else "ADMIN"} • ${entry.sentByName.ifBlank { entry.sentByRole }}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isAccounts) OnSaffronContainer else OnIndianGreenContainer
                    )
                    if (entry.viaWhatsAppApi) {
                        Text(
                            text = "WhatsApp API",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = IndianGreen
                        )
                    }
                }
                Text(
                    text = entry.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isAccounts) OnSaffronContainer else OnIndianGreenContainer
                )
                val tsIst = TicketScheduling.formatIstDateTime(entry.sentAt).ifBlank { entry.sentAt }
                if (tsIst.isNotBlank()) {
                    Text(
                        text = tsIst,
                        style = MaterialTheme.typography.labelSmall,
                        color = (if (isAccounts) OnSaffronContainer else OnIndianGreenContainer).copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}

@Composable
internal fun TicketReplyDialog(
    ticket: CustomerServiceTicket,
    senderRole: UserRole,
    waConfig: WhatsAppConfig,
    isBusy: Boolean,
    onFeedback: (String) -> Unit,
    onDismiss: () -> Unit,
    onSend: (message: String, sendViaWhatsAppApi: Boolean, sessionBearerToken: String) -> Unit
) {
    val context = LocalContext.current
    val customerPhone = ticket.whatsappSenderPhone.ifBlank { ticket.customerMobile }
    var replyText by remember(ticket.id) { mutableStateOf("") }
    var sendViaWhatsAppApi by remember(ticket.id) { mutableStateOf(customerPhone.isNotBlank()) }
    var sessionBearerToken by remember(ticket.id) { mutableStateOf("") }
    val roleLabel = if (senderRole == UserRole.ACCOUNTS) "Accounts" else "Admin"
    val canSubmit = replyText.trim().length >= 2 && !isBusy

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "$roleLabel Reply • ${ticket.ticketNumber}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = NavyBlue
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = NavyContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "${ticket.customerName} (${customerPhone.ifBlank { "No mobile" }})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = NavyBlue
                        )
                        Text(
                            text = "${ticket.category} • ${ticket.description}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NavyBlue,
                            maxLines = 2
                        )
                    }
                }

                OutlinedTextField(
                    value = replyText,
                    onValueChange = { if (it.length <= 500) replyText = it },
                    label = { Text("Reply message for customer dashboard *") },
                    placeholder = { Text("e.g., Technician will arrive by 4 PM with replacement router") },
                    minLines = 3,
                    maxLines = 5,
                    supportingText = { Text("${replyText.length}/500 • Scrolls on customer's dashboard") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ticket_reply_input")
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = IndianGreenContainer,
                    border = BorderStroke(1.dp, IndianGreen.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Send via WhatsApp Business API",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = OnIndianGreenContainer
                                )
                                Text(
                                    text = if (customerPhone.isNotBlank()) {
                                        "Target: $customerPhone • Phone ID: ${waConfig.phoneNumberId.ifBlank { "Cloud Queue" }}"
                                    } else {
                                        "No customer mobile saved on this ticket"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OnIndianGreenContainer
                                )
                            }
                            Switch(
                                checked = sendViaWhatsAppApi,
                                onCheckedChange = { sendViaWhatsAppApi = it },
                                enabled = customerPhone.isNotBlank(),
                                modifier = Modifier.testTag("ticket_reply_whatsapp_api_switch")
                            )
                        }
                        if (sendViaWhatsAppApi && customerPhone.isNotBlank()) {
                            OutlinedTextField(
                                value = sessionBearerToken,
                                onValueChange = { sessionBearerToken = it },
                                label = { Text("Meta Bearer Token (optional, session only)") },
                                placeholder = { Text("Leave blank to queue via Cloud Function outbox") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                supportingText = {
                                    Text("Graph ${waConfig.graphVersion.ifBlank { "v22.0" }} • Never stored in Firestore")
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ticket_reply_wa_token_input")
                            )
                        }
                    }
                }

                if (customerPhone.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            val body = replyText.trim().ifBlank { "Update on your ticket ${ticket.ticketNumber}." }
                            launchWhatsAppShareText(
                                context = context,
                                phone = customerPhone,
                                message = "$roleLabel Reply [${ticket.ticketNumber}]: $body",
                                onError = onFeedback
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("ticket_reply_direct_wa_button")
                    ) {
                        Icon(Icons.Default.Forum, contentDescription = null, tint = IndianGreen, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open in WhatsApp App (Fallback)", color = IndianGreen)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSend(
                        replyText.trim(),
                        sendViaWhatsAppApi && customerPhone.isNotBlank(),
                        sessionBearerToken.trim()
                    )
                },
                enabled = canSubmit,
                colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("submit_ticket_reply_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (sendViaWhatsAppApi && customerPhone.isNotBlank()) "Send Reply & WA API" else "Send Reply")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("cancel_ticket_reply_button")
            ) {
                Text("Cancel")
            }
        }
    )
}
