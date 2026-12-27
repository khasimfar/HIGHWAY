package com.example.ui.modules

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DomainAppLinkRouter
import com.example.data.UserProfile
import com.example.data.UserRole
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.Saffron
import com.example.ui.theme.StatusRed
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random

private const val AMC_PREFS_NAME = "cctv_amc_support_portal"
private const val AMC_TICKETS_KEY = "amc_tickets_json_v1"
const val AMC_FREE_VISITS_PER_MONTH = 4

private val AMC_PLANS = listOf("Monthly Maintenance", "Yearly AMC")
private val AMC_PRIORITIES = listOf("Normal", "Urgent", "Critical")
private val AMC_CATEGORIES = listOf(
    "CCTV Camera",
    "DVR/NVR Recording",
    "Hard Disk/Storage",
    "Networking/Wi-Fi",
    "PoE Switch/Cabling",
    "Power/UPS"
)
private val AMC_STATUS_FILTERS = listOf("All", "Open", "In Progress", "Resolved")
private val AMC_PLAN_FILTERS = listOf("All", "Monthly Maintenance", "Yearly AMC")

data class AmcServiceTicket(
    val id: String,
    val customerName: String,
    val contactNumber: String,
    val plan: String,
    val category: String,
    val priority: String,
    val description: String,
    val status: String,
    val visitNumber: Int,
    val petrolExtra: Boolean,
    val monthKey: String,
    val createdAtMs: Long,
    val createdByEmail: String = "",
    val createdByUid: String = ""
)

private val istTimeZone: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

private fun amcMonthKey(timeMs: Long = System.currentTimeMillis()): String =
    SimpleDateFormat("yyyy-MM", Locale.US).apply { timeZone = istTimeZone }.format(Date(timeMs))

private fun amcMonthLabel(timeMs: Long = System.currentTimeMillis()): String =
    SimpleDateFormat("MMMM yyyy", Locale.US).apply { timeZone = istTimeZone }.format(Date(timeMs))

private fun amcFormatDateTime(timeMs: Long): String =
    SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).apply { timeZone = istTimeZone }.format(Date(timeMs))

private fun amcNormalizeName(name: String): String =
    name.trim().lowercase(Locale.US).replace(Regex("\\s+"), " ")

private fun generateAmcTicketId(existing: List<AmcServiceTicket>): String {
    val year = SimpleDateFormat("yyyy", Locale.US).apply { timeZone = istTimeZone }.format(Date())
    repeat(20) {
        val candidate = "TKT-$year-${Random.nextInt(1000, 10000)}"
        if (existing.none { it.id == candidate }) return candidate
    }
    return "TKT-$year-${System.currentTimeMillis() % 10000}"
}

private fun loadAmcTickets(context: Context): List<AmcServiceTicket> {
    val raw = context.getSharedPreferences(AMC_PREFS_NAME, Context.MODE_PRIVATE)
        .getString(AMC_TICKETS_KEY, null) ?: return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(
                    AmcServiceTicket(
                        id = obj.optString("id"),
                        customerName = obj.optString("customerName"),
                        contactNumber = obj.optString("contactNumber"),
                        plan = obj.optString("plan", "Monthly Maintenance"),
                        category = obj.optString("category", "CCTV Camera"),
                        priority = obj.optString("priority", "Normal"),
                        description = obj.optString("description"),
                        status = obj.optString("status", "Open"),
                        visitNumber = obj.optInt("visitNumber", 1),
                        petrolExtra = obj.optBoolean("petrolExtra", false),
                        monthKey = obj.optString("monthKey", amcMonthKey()),
                        createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                        createdByEmail = obj.optString("createdByEmail", ""),
                        createdByUid = obj.optString("createdByUid", "")
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}

private fun saveAmcTickets(context: Context, tickets: List<AmcServiceTicket>) {
    val arr = JSONArray()
    tickets.forEach { t ->
        arr.put(
            JSONObject().apply {
                put("id", t.id)
                put("customerName", t.customerName)
                put("contactNumber", t.contactNumber)
                put("plan", t.plan)
                put("category", t.category)
                put("priority", t.priority)
                put("description", t.description)
                put("status", t.status)
                put("visitNumber", t.visitNumber)
                put("petrolExtra", t.petrolExtra)
                put("monthKey", t.monthKey)
                put("createdAtMs", t.createdAtMs)
                put("createdByEmail", t.createdByEmail)
                put("createdByUid", t.createdByUid)
            }
        )
    }
    context.getSharedPreferences(AMC_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(AMC_TICKETS_KEY, arr.toString())
        .apply()
}

private fun buildAmcWhatsAppSummary(ticket: AmcServiceTicket): String {
    val visitText = if (ticket.petrolExtra) {
        "Extra Visit #${ticket.visitNumber} (Petrol / Conveyance Charges Applicable)"
    } else {
        "Free Visit ${ticket.visitNumber} of $AMC_FREE_VISITS_PER_MONTH (Included in Plan)"
    }
    return """
        *CCTV & Networking Service Ticket*
        ━━━━━━━━━━━━━━━━━━━━
        *Ticket ID:* ${ticket.id}
        *Status:* ${ticket.status}
        *Date/Time:* ${amcFormatDateTime(ticket.createdAtMs)}

        *Client / Site:* ${ticket.customerName}
        *Contact:* ${ticket.contactNumber}
        *Plan:* ${ticket.plan}
        *Category:* ${ticket.category}
        *Priority:* ${ticket.priority}
        *Visit Status:* $visitText

        *Issue Description:*
        ${ticket.description}
        ━━━━━━━━━━━━━━━━━━━━
        _Service range: 10 km from Medak & 10 km from Chegunta. Petrol charges apply beyond 10 km._
        _Thank you for choosing Highway Eye Network CCTV & Networking Maintenance Support._
    """.trimIndent()
}

private fun buildAmcCsv(tickets: List<AmcServiceTicket>): String {
    val header = "Ticket ID,Customer Name,Contact,Plan,Category,Priority,Status,Visit #,Petrol Extra,Date/Time,Issue Description"
    val rows = tickets.map { t ->
        fun csvEscape(s: String) = "\"${s.replace("\"", "\"\"").replace("\n", " ")}\""
        listOf(
            t.id,
            csvEscape(t.customerName),
            csvEscape(t.contactNumber),
            csvEscape(t.plan),
            csvEscape(t.category),
            t.priority,
            t.status,
            t.visitNumber.toString(),
            if (t.petrolExtra) "Yes" else "No",
            csvEscape(amcFormatDateTime(t.createdAtMs)),
            csvEscape(t.description)
        ).joinToString(",")
    }
    return (listOf(header) + rows).joinToString("\n")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmcSupportPortalScreen(
    profile: UserProfile,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val currentUid = profile.userId.ifBlank { profile.id }
    val isSignedIn = currentUid.isNotBlank()

    if (!isSignedIn) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(24.dp)
                .testTag("amc_login_required_gate"),
            contentAlignment = Alignment.Center
        ) {
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Login required",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = "Login Required to Access AMC Portal",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Please sign in with your account first to raise CCTV & Networking AMC service tickets and track 4 free visits per month.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { DomainAppLinkRouter.openUrlInBrowser(context, DomainAppLinkRouter.AMC_PORTAL_URL) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("amc_gate_open_web_login_btn")
                    ) {
                        Text("Open Web AMC Portal Login")
                    }
                }
            }
        }
        return
    }

    val scope = rememberCoroutineScope()
    val db = remember(context) {
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    }
    val canViewAll = profile.userRole == UserRole.ADMIN ||
        profile.userRole == UserRole.STAFF ||
        profile.userRole == UserRole.ACCOUNTS

    var tickets by remember { mutableStateOf(loadAmcTickets(context)) }
    var syncStatus by remember { mutableStateOf("Syncing live AMC tickets from cloud...") }
    var syncIsError by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var customerName by remember { mutableStateOf("") }
    var contactNumber by remember { mutableStateOf("") }
    var selectedPlan by remember { mutableStateOf(AMC_PLANS.first()) }
    var selectedPriority by remember { mutableStateOf(AMC_PRIORITIES.first()) }
    var selectedCategory by remember { mutableStateOf(AMC_CATEGORIES.first()) }
    var description by remember { mutableStateOf("") }

    var searchQuery by remember { mutableStateOf("") }
    var selectedBucket by remember { mutableStateOf(TicketBucket.ALL) }
    var planFilter by remember { mutableStateOf("All") }
    var pendingDeleteTicket by remember { mutableStateOf<AmcServiceTicket?>(null) }

    DisposableEffect(currentUid, canViewAll) {
        val query = if (canViewAll) {
            db.collection("amc_tickets")
        } else {
            db.collection("amc_tickets").whereEqualTo("createdByUid", currentUid)
        }
        val registration = query.addSnapshotListener { snap, err ->
            if (err != null) {
                syncIsError = true
                syncStatus = "Sync error: ${err.localizedMessage ?: "Unable to load cloud tickets"}"
                return@addSnapshotListener
            }
            if (snap != null) {
                val cloudTickets = snap.documents.map { d ->
                    val createdMs = d.getLong("createdAtMs")
                        ?: d.getTimestamp("createdAt")?.toDate()?.time
                        ?: System.currentTimeMillis()
                    AmcServiceTicket(
                        id = d.getString("ticketId").orEmpty().ifBlank { d.id },
                        customerName = d.getString("customerName").orEmpty(),
                        contactNumber = d.getString("contactNumber").orEmpty(),
                        plan = d.getString("plan").orEmpty().ifBlank { "Monthly Maintenance" },
                        category = d.getString("category").orEmpty().ifBlank { "CCTV Camera" },
                        priority = d.getString("priority").orEmpty().ifBlank { "Normal" },
                        description = d.getString("description").orEmpty(),
                        status = d.getString("status").orEmpty().ifBlank { "Open" },
                        visitNumber = (d.getLong("visitNumber") ?: 1L).toInt().coerceIn(1, 100),
                        petrolExtra = d.getBoolean("petrolExtra") ?: false,
                        monthKey = d.getString("monthKey").orEmpty().ifBlank { amcMonthKey(createdMs) },
                        createdAtMs = createdMs,
                        createdByEmail = d.getString("createdByEmail").orEmpty(),
                        createdByUid = d.getString("createdByUid").orEmpty()
                    )
                }.sortedByDescending { it.createdAtMs }
                tickets = cloudTickets
                saveAmcTickets(context, cloudTickets)
                syncIsError = false
                syncStatus = "Live cloud sync active (${cloudTickets.size} ticket${if (cloudTickets.size == 1) "" else "s"}) • Web & Android"
            }
        }
        onDispose { registration.remove() }
    }

    val currentMonthKey = remember { amcMonthKey() }
    val currentMonthText = remember { amcMonthLabel() }

    val existingCustomers = remember(tickets) {
        tickets.map { it.customerName }.distinct().take(8)
    }

    val customerUsedThisMonth = remember(tickets, customerName, currentMonthKey) {
        val target = amcNormalizeName(customerName)
        if (target.isBlank()) 0
        else tickets.count { amcNormalizeName(it.customerName) == target && it.monthKey == currentMonthKey }
    }

    val openCount = remember(tickets) {
        tickets.count { it.status == "Open" || it.status == "In Progress" }
    }

    val monthTotalVisits = remember(tickets, currentMonthKey) {
        tickets.count { it.monthKey == currentMonthKey }
    }

    val anyPetrolThisMonth = remember(tickets, currentMonthKey) {
        tickets.any { it.monthKey == currentMonthKey && it.petrolExtra }
    }

    val isCustomerTyped = customerName.trim().isNotEmpty()
    val petrolBadgeApplicable = if (isCustomerTyped) {
        customerUsedThisMonth >= AMC_FREE_VISITS_PER_MONTH
    } else {
        anyPetrolThisMonth
    }

    val baseFilteredTickets = remember(tickets, searchQuery, planFilter) {
        val q = searchQuery.trim().lowercase(Locale.US)
        tickets.filter { t ->
            (planFilter == "All" || t.plan == planFilter) &&
                (q.isEmpty() ||
                    t.id.lowercase(Locale.US).contains(q) ||
                    t.customerName.lowercase(Locale.US).contains(q) ||
                    t.contactNumber.lowercase(Locale.US).contains(q) ||
                    t.category.lowercase(Locale.US).contains(q) ||
                    t.description.lowercase(Locale.US).contains(q))
        }
    }
    val newCount = remember(baseFilteredTickets) {
        baseFilteredTickets.count { amcTicketBucket(it.status) == TicketBucket.NEW }
    }
    val pendingCount = remember(baseFilteredTickets) {
        baseFilteredTickets.count { amcTicketBucket(it.status) == TicketBucket.PENDING }
    }
    val closedCount = remember(baseFilteredTickets) {
        baseFilteredTickets.count { amcTicketBucket(it.status) == TicketBucket.CLOSED }
    }
    val filteredTickets = remember(baseFilteredTickets, selectedBucket) {
        val grouped = groupSortByBucket(baseFilteredTickets) { amcTicketBucket(it.status) }
        if (selectedBucket == TicketBucket.ALL) grouped.map { it.first }
        else grouped.filter { it.second == selectedBucket }.map { it.first }
    }
    val firstAmcIdByBucket = remember(filteredTickets, newCount, pendingCount, closedCount) {
        val map = mutableMapOf<String, Pair<TicketBucket, Int>>()
        val seen = mutableSetOf<TicketBucket>()
        val counts = mapOf(
            TicketBucket.NEW to newCount,
            TicketBucket.PENDING to pendingCount,
            TicketBucket.CLOSED to closedCount
        )
        filteredTickets.forEach { t ->
            val b = amcTicketBucket(t.status)
            if (seen.add(b)) map[t.id] = b to (counts[b] ?: 0)
        }
        map
    }

    pendingDeleteTicket?.let { toDelete ->
        AlertDialog(
            onDismissRequest = { pendingDeleteTicket = null },
            icon = { Icon(Icons.Default.DeleteForever, contentDescription = null, tint = StatusRed) },
            title = { Text("Delete Service Ticket?") },
            text = { Text("Are you sure you want to permanently delete ticket ${toDelete.id}?") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteTicket = null
                        scope.launch {
                            runCatching {
                                db.collection("amc_tickets").document(toDelete.id).delete().await()
                            }.onSuccess {
                                onFeedback("Ticket ${toDelete.id} deleted.")
                            }.onFailure { err ->
                                onFeedback(err.localizedMessage ?: "Only Admin can delete AMC tickets.")
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusRed),
                    modifier = Modifier.testTag("amc_confirm_delete_btn")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteTicket = null },
                    modifier = Modifier.testTag("amc_cancel_delete_btn")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("amc_support_portal_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header & Stats
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Icon(
                                imageVector = Icons.Default.Videocam,
                                contentDescription = "AMC Support Portal",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(10.dp).size(26.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "CCTV & Networking Support Portal",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Monthly & Yearly AMC • 4 Free Visits / Month",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AssistChip(
                            onClick = {},
                            label = { Text(currentMonthText, maxLines = 1) },
                            leadingIcon = { Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.testTag("amc_month_chip")
                        )
                        TextButton(
                            onClick = { DomainAppLinkRouter.openUrlInBrowser(context, DomainAppLinkRouter.AMC_PORTAL_URL) },
                            modifier = Modifier.testTag("amc_open_web_portal_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Web Portal")
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = IndianGreen.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth().testTag("amc_signed_in_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = IndianGreen, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Logged in as ${profile.email.ifBlank { profile.name }} (${profile.role})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Text(
                        text = syncStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (syncIsError) StatusRed else IndianGreen,
                        modifier = Modifier.testTag("amc_sync_status_text")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AmcStatTile(
                            label = "TOTAL TICKETS",
                            value = tickets.size.toString(),
                            modifier = Modifier.weight(1f)
                        )
                        AmcStatTile(
                            label = "OPEN / ACTIVE",
                            value = openCount.toString(),
                            accent = Saffron,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AmcStatTile(
                            label = if (isCustomerTyped) "SITE VISITS" else "MONTH VISITS",
                            value = if (isCustomerTyped) {
                                val capped = minOf(customerUsedThisMonth, AMC_FREE_VISITS_PER_MONTH)
                                val extra = if (customerUsedThisMonth > AMC_FREE_VISITS_PER_MONTH) " (+${customerUsedThisMonth - AMC_FREE_VISITS_PER_MONTH})" else ""
                                "$capped / $AMC_FREE_VISITS_PER_MONTH Free$extra"
                            } else {
                                "$monthTotalVisits logged"
                            },
                            modifier = Modifier.weight(1f)
                        )
                        AmcStatTile(
                            label = "PETROL / CONVEYANCE",
                            value = when {
                                isCustomerTyped && petrolBadgeApplicable -> "Charges Applicable"
                                !isCustomerTyped && petrolBadgeApplicable -> "Extra Visits Active"
                                else -> "Within 4 Free Visits"
                            },
                            accent = if (petrolBadgeApplicable) Saffron else IndianGreen,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        if (profile.userRole == UserRole.ADMIN) {
            item {
                AmcCustomerAdminCard(
                    profile = profile,
                    onFeedback = onFeedback
                )
            }
        }

        // Raise New Ticket Form
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Raise New Service Ticket",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    if (isCustomerTyped) {
                        if (customerUsedThisMonth >= AMC_FREE_VISITS_PER_MONTH) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Saffron.copy(alpha = 0.16f),
                                modifier = Modifier.fillMaxWidth().testTag("amc_visit_warning_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = Saffron)
                                    Column {
                                        Text(
                                            text = "4 Free Visits Completed — Petrol / Conveyance Charges Applicable",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "${customerName.trim()} has used $customerUsedThisMonth visit(s) this month. Next visit is #${customerUsedThisMonth + 1}.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth().testTag("amc_visit_info_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = "Free Visit ${customerUsedThisMonth + 1} of $AMC_FREE_VISITS_PER_MONTH for \"${customerName.trim()}\" this month.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = customerName,
                        onValueChange = { customerName = it },
                        label = { Text("Customer / Site Name *") },
                        placeholder = { Text("e.g. Sri Sai Apartments, Block A") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("amc_customer_name_input")
                    )

                    if (existingCustomers.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            existingCustomers.forEach { existing ->
                                FilterChip(
                                    selected = amcNormalizeName(customerName) == amcNormalizeName(existing),
                                    onClick = { customerName = existing },
                                    label = { Text(existing, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = contactNumber,
                        onValueChange = { contactNumber = it },
                        label = { Text("Contact Number *") },
                        placeholder = { Text("e.g. 9876543210") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth().testTag("amc_contact_input")
                    )

                    AmcDropdownField(
                        label = "Maintenance Plan",
                        options = AMC_PLANS,
                        selected = selectedPlan,
                        onSelect = { selectedPlan = it },
                        testTag = "amc_plan_dropdown"
                    )
                    AmcDropdownField(
                        label = "Priority",
                        options = AMC_PRIORITIES,
                        selected = selectedPriority,
                        onSelect = { selectedPriority = it },
                        testTag = "amc_priority_dropdown"
                    )
                    AmcDropdownField(
                        label = "Service Category",
                        options = AMC_CATEGORIES,
                        selected = selectedCategory,
                        onSelect = { selectedCategory = it },
                        testTag = "amc_category_dropdown"
                    )

                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Issue Description *") },
                        placeholder = { Text("Describe the camera/network issue, location, or error...") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth().testTag("amc_description_input")
                    )

                    Button(
                        enabled = !isSubmitting,
                        onClick = {
                            val cleanName = customerName.trim()
                            val cleanPhone = contactNumber.trim()
                            val cleanDesc = description.trim()
                            if (cleanName.isEmpty() || cleanPhone.isEmpty() || cleanDesc.isEmpty()) {
                                onFeedback("Please fill in Customer Name, Contact Number, and Issue Description.")
                                return@Button
                            }
                            if (cleanPhone.length < 6) {
                                onFeedback("Please enter a valid contact number (at least 6 digits).")
                                return@Button
                            }
                            val visitNum = (customerUsedThisMonth + 1).coerceIn(1, 100)
                            val petrolExtra = visitNum > AMC_FREE_VISITS_PER_MONTH
                            val nowMs = System.currentTimeMillis()
                            val ticketId = generateAmcTicketId(tickets)
                            val payload = hashMapOf<String, Any>(
                                "ticketId" to ticketId,
                                "customerName" to cleanName.take(120),
                                "contactNumber" to cleanPhone.take(30),
                                "plan" to selectedPlan,
                                "category" to selectedCategory,
                                "priority" to selectedPriority,
                                "description" to cleanDesc.take(1500),
                                "status" to "Open",
                                "visitNumber" to visitNum,
                                "petrolExtra" to petrolExtra,
                                "monthKey" to amcMonthKey(nowMs),
                                "createdAtMs" to nowMs,
                                "createdByEmail" to profile.email.take(150),
                                "createdByUid" to currentUid,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                            isSubmitting = true
                            scope.launch {
                                runCatching {
                                    db.collection("amc_tickets").document(ticketId).set(payload).await()
                                    val adminNotif = hashMapOf<String, Any>(
                                        "targetUid" to "ADMIN_BROADCAST",
                                        "targetRole" to "ADMIN",
                                        "ticketId" to ticketId,
                                        "ticketNumber" to ticketId,
                                        "title" to "New AMC Ticket ($ticketId)".take(120),
                                        "message" to "$cleanName ($cleanPhone) • $selectedPlan • $selectedCategory • Visit #$visitNum${if (petrolExtra) " (Petrol Extra)" else ""}".take(500),
                                        "type" to "TICKET_NEW",
                                        "read" to false,
                                        "createdBy" to currentUid,
                                        "createdAt" to FieldValue.serverTimestamp(),
                                        "updatedAt" to FieldValue.serverTimestamp()
                                    )
                                    val staffNotif = hashMapOf<String, Any>(
                                        "targetUid" to "STAFF_BROADCAST",
                                        "targetRole" to "STAFF",
                                        "ticketId" to ticketId,
                                        "ticketNumber" to ticketId,
                                        "title" to "AMC Visit $ticketId ($selectedCategory)".take(120),
                                        "message" to "$cleanName ($cleanPhone) • $cleanDesc".take(500),
                                        "type" to "TICKET_AVAILABLE",
                                        "read" to false,
                                        "createdBy" to currentUid,
                                        "createdAt" to FieldValue.serverTimestamp(),
                                        "updatedAt" to FieldValue.serverTimestamp()
                                    )
                                    runCatching { db.collection("customer_notifications").add(adminNotif).await() }
                                    runCatching { db.collection("customer_notifications").add(staffNotif).await() }
                                }.onSuccess {
                                    description = ""
                                    onFeedback(
                                        if (petrolExtra) "Ticket $ticketId saved & synced — Extra Visit #$visitNum (Petrol charges applicable)."
                                        else "Ticket $ticketId saved & synced — Free Visit $visitNum/$AMC_FREE_VISITS_PER_MONTH."
                                    )
                                }.onFailure { err ->
                                    onFeedback(err.localizedMessage ?: "Could not submit AMC ticket. Please retry.")
                                }
                                isSubmitting = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("amc_submit_ticket_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (isSubmitting) "Submitting..." else "Submit Service Ticket")
                    }
                }
            }
        }

        // Active Tickets Header & Filters
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Active Tickets & History",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedButton(
                            onClick = {
                                if (tickets.isEmpty()) {
                                    onFeedback("No tickets to export.")
                                } else {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/csv"
                                        putExtra(Intent.EXTRA_SUBJECT, "CCTV Service Tickets ($currentMonthKey).csv")
                                        putExtra(Intent.EXTRA_TEXT, buildAmcCsv(tickets))
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Export AMC Tickets CSV"))
                                }
                            },
                            modifier = Modifier.testTag("amc_export_csv_btn")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("CSV")
                        }
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search ID, client, issue...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("amc_search_input")
                    )

                    TicketBucketFilterBar(
                        selectedBucket = selectedBucket,
                        newCount = newCount,
                        pendingCount = pendingCount,
                        closedCount = closedCount,
                        onSelectBucket = { selectedBucket = it },
                        testTagPrefix = "amc_bucket"
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AMC_PLAN_FILTERS.forEach { plan ->
                            FilterChip(
                                selected = planFilter == plan,
                                onClick = { planFilter = plan },
                                label = { Text(if (plan == "Monthly Maintenance") "Monthly" else if (plan == "Yearly AMC") "Yearly" else "All Plans") }
                            )
                        }
                    }
                }
            }
        }

        if (filteredTickets.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.ConfirmationNumber, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("No service tickets found", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Raise a new ticket above or adjust your filters.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filteredTickets, key = { it.id }) { ticket ->
                firstAmcIdByBucket[ticket.id]?.let { (sectionBucket, sectionCount) ->
                    TicketBucketSectionHeader(bucket = sectionBucket, count = sectionCount)
                    Spacer(Modifier.height(6.dp))
                }
                AmcTicketCard(
                    ticket = ticket,
                    canDelete = profile.userRole == UserRole.ADMIN,
                    onUpdateStatus = { newStatus ->
                        scope.launch {
                            runCatching {
                                db.collection("amc_tickets").document(ticket.id)
                                    .update(
                                        mapOf(
                                            "status" to newStatus,
                                            "updatedAt" to FieldValue.serverTimestamp()
                                        )
                                    ).await()
                            }.onSuccess {
                                onFeedback("Ticket ${ticket.id} marked as $newStatus.")
                            }.onFailure { err ->
                                onFeedback(err.localizedMessage ?: "Could not update ticket status.")
                            }
                        }
                    },
                    onCopyWhatsApp = {
                        clipboard.setText(AnnotatedString(buildAmcWhatsAppSummary(ticket)))
                        onFeedback("WhatsApp summary for ${ticket.id} copied!")
                    },
                    onSendWhatsApp = {
                        val targetPhone = ticket.contactNumber.ifBlank { "917300100108" }
                        launchWhatsAppUrl(
                            context,
                            buildWhatsAppShareUrl(targetPhone, buildAmcWhatsAppSummary(ticket)),
                            onFeedback
                        )
                    },
                    onDelete = { pendingDeleteTicket = ticket }
                )
            }
        }

        // Policy reminder footer
        item {
            Text(
                text = "Policy: Monthly & Yearly AMC plans include 4 free on-site visits per month. Additional visits beyond 4 incur petrol/conveyance charges. Service range: 10 km from Medak & 10 km from Chegunta (petrol charges apply beyond 10 km).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun AmcStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: androidx.compose.ui.graphics.Color? = null
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = accent ?: MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AmcDropdownField(
    label: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    testTag: String
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .testTag(testTag)
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun AmcTicketCard(
    ticket: AmcServiceTicket,
    canDelete: Boolean,
    onUpdateStatus: (String) -> Unit,
    onCopyWhatsApp: () -> Unit,
    onSendWhatsApp: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = ticket.id,
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = amcFormatDateTime(ticket.createdAtMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AssistChip(onClick = {}, label = { Text(ticket.status) })
                AssistChip(
                    onClick = {},
                    label = {
                        Text(
                            if (ticket.petrolExtra) "Extra Visit #${ticket.visitNumber} - Petrol Extra"
                            else "Free Visit ${ticket.visitNumber}/$AMC_FREE_VISITS_PER_MONTH"
                        )
                    }
                )
                AssistChip(onClick = {}, label = { Text("${ticket.priority} Priority") })
            }

            Text(ticket.customerName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                text = "${ticket.contactNumber} • ${ticket.plan} • ${ticket.category}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = ticket.description,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (ticket.status != "In Progress") {
                    OutlinedButton(onClick = { onUpdateStatus("In Progress") }) {
                        Text("In Progress")
                    }
                }
                if (ticket.status != "Resolved") {
                    FilledTonalButton(onClick = { onUpdateStatus("Resolved") }) {
                        Text("Resolve")
                    }
                }
                FilledTonalButton(
                    onClick = onSendWhatsApp,
                    modifier = Modifier.testTag("amc_send_wa_btn")
                ) {
                    Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("WhatsApp")
                }
                OutlinedButton(onClick = onCopyWhatsApp) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy Summary")
                }
                if (canDelete) {
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(contentColor = StatusRed)
                    ) {
                        Text("Delete")
                    }
                }
            }
        }
    }
}
