package com.example.ui.modules

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddTask
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.PanToolAlt
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ServiceTicket
import com.example.data.TicketPriority
import com.example.data.UserProfile
import com.example.data.UserRole
import com.example.ui.theme.CameraXPhotoCaptureDialog
import com.example.ui.theme.EmptyStateView
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.IndianWhite
import com.example.ui.theme.LocationCaptureButton
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.OnSaffronContainer
import com.example.ui.theme.SaffronContainer
import com.example.ui.theme.StatusBadge
import com.example.ui.theme.StatusRed
import com.example.ui.theme.StatusRedContainer

@Composable
fun TicketsScreen(
    profile: UserProfile,
    tickets: List<ServiceTicket>,
    staffMembers: List<UserProfile>,
    isSubmitting: Boolean,
    onCreateTicket: (
        customerId: String,
        customerName: String,
        employeeId: String,
        assigneeName: String,
        category: String,
        title: String,
        description: String,
        locationLabel: String,
        lat: Double,
        lng: Double,
        priority: String,
        photoUri1: String,
        photoUri2: String
    ) -> Unit,
    onUpdateStatus: (ticketId: String, status: String, completionPhotoUris: List<String>) -> Unit,
    onUploadDailyWork: (ticketId: String, workStatus: String, dailyNote: String, newPhotoUris: List<String>) -> Unit = { _, _, _, _ -> },
    onAssignTicket: (ticketId: String, staffUid: String, staffName: String) -> Unit,
    onClaimTicket: (ticketId: String) -> Unit = {},
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
    companyName: String = "HIGHWAY EYE NETWORK"
) {
    val context = LocalContext.current
    val role = profile.userRole
    var showCreateForm by remember { mutableStateOf(false) }

    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var customerName by remember {
        mutableStateOf(if (role == UserRole.CUSTOMER) profile.name else "")
    }
    var category by remember { mutableStateOf("FIBER_CUT") }
    var priority by remember { mutableStateOf(TicketPriority.MEDIUM.value) }
    var locationLabel by remember { mutableStateOf("Medak Service Corridor") }
    var lat by remember { mutableStateOf(18.0453) }
    var lng by remember { mutableStateOf(78.2608) }
    var photoUri1 by remember { mutableStateOf("") }
    var photoUri2 by remember { mutableStateOf("") }
    var captureRaiseSlot by remember { mutableStateOf<Int?>(null) }
    var selectedStaff by remember { mutableStateOf<UserProfile?>(null) }
    var assignMenuOpenForTicket by remember { mutableStateOf<String?>(null) }

    var closingTicket by remember { mutableStateOf<ServiceTicket?>(null) }
    val closePhotos = remember { mutableStateListOf<String>() }
    var captureClosePhoto by remember { mutableStateOf(false) }
    var dailyWorkTicket by remember { mutableStateOf<ServiceTicket?>(null) }
    var selectedTicketBucket by remember { mutableStateOf(TicketBucket.ALL) }
    val newTicketCount = remember(tickets) {
        tickets.count { legacyTicketBucket(it.status, it.employeeId) == TicketBucket.NEW }
    }
    val pendingTicketCount = remember(tickets) {
        tickets.count { legacyTicketBucket(it.status, it.employeeId) == TicketBucket.PENDING }
    }
    val closedTicketCount = remember(tickets) {
        tickets.count { legacyTicketBucket(it.status, it.employeeId) == TicketBucket.CLOSED }
    }
    val displayedTickets = remember(tickets, selectedTicketBucket) {
        val grouped = groupSortByBucket(tickets) { legacyTicketBucket(it.status, it.employeeId) }
        if (selectedTicketBucket == TicketBucket.ALL) grouped.map { it.first }
        else grouped.filter { it.second == selectedTicketBucket }.map { it.first }
    }
    val firstTicketIdByBucket = remember(displayedTickets, newTicketCount, pendingTicketCount, closedTicketCount) {
        val map = mutableMapOf<String, Pair<TicketBucket, Int>>()
        val seen = mutableSetOf<TicketBucket>()
        val counts = mapOf(
            TicketBucket.NEW to newTicketCount,
            TicketBucket.PENDING to pendingTicketCount,
            TicketBucket.CLOSED to closedTicketCount
        )
        displayedTickets.forEach { t ->
            val b = legacyTicketBucket(t.status, t.employeeId)
            if (seen.add(b)) map[t.id] = b to (counts[b] ?: 0)
        }
        map
    }

    captureRaiseSlot?.let { slot ->
        CameraXPhotoCaptureDialog(
            title = "Live Ticket Photo #$slot (2 Required)",
            subtitle = "Capture live CameraX photo before raising service ticket. Gallery option is disabled.",
            filePrefix = "ticket_raise_p$slot",
            onDismiss = { captureRaiseSlot = null },
            onCaptured = { path ->
                if (slot == 1) photoUri1 = path else photoUri2 = path
                captureRaiseSlot = null
            }
        )
    }

    if (captureClosePhoto && closingTicket != null) {
        val nextIndex = closePhotos.size + 1
        CameraXPhotoCaptureDialog(
            title = "Closing Photo #$nextIndex (2-10 Required)",
            subtitle = "Capture live CameraX verification photo before closing ticket. Gallery option is disabled.",
            filePrefix = "ticket_close_${closingTicket?.id?.take(8)}_$nextIndex",
            onDismiss = { captureClosePhoto = false },
            onCaptured = { path ->
                if (closePhotos.size < 10) {
                    closePhotos.add(path)
                }
                captureClosePhoto = false
            }
        )
    }

    closingTicket?.let { target ->
        AlertDialog(
            onDismissRequest = {
                closingTicket = null
                closePhotos.clear()
            },
            title = { Text("Close Ticket: ${target.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Mandatory Closing Proof: Capture 2 to 10 live CameraX photos. Gallery option is disabled.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (closePhotos.size in 2..10) IndianGreen else NavyBlue
                    )
                    OutlinedButton(
                        onClick = { captureClosePhoto = true },
                        enabled = closePhotos.size < 10,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("ticket_close_camera_button")
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                closePhotos.isEmpty() -> "Capture Photo #1 * (min 2)"
                                closePhotos.size == 1 -> "Capture Photo #2 * (1/2 min)"
                                closePhotos.size < 10 -> "Add Photo #${closePhotos.size + 1} (${closePhotos.size}/10)"
                                else -> "Maximum 10 Photos Captured ✓"
                            }
                        )
                    }
                    if (closePhotos.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (closePhotos.size >= 2) "${closePhotos.size}/10 live photo(s) ready"
                                else "${closePhotos.size}/2 minimum captured — take 1 more photo",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (closePhotos.size >= 2) IndianGreen else StatusRed
                            )
                            TextButton(onClick = { if (closePhotos.isNotEmpty()) closePhotos.removeAt(closePhotos.lastIndex) }) {
                                Text("Remove Last")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (closePhotos.size !in 2..10) {
                            onFeedback("Capture 2 to 10 live CameraX photos before closing (gallery disabled).")
                        } else {
                            onUpdateStatus(target.id, "COMPLETED", closePhotos.toList())
                            closingTicket = null
                            closePhotos.clear()
                        }
                    },
                    enabled = !isSubmitting && closePhotos.size in 2..10,
                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ticket_close_confirm_button")
                ) {
                    Text("Close Ticket (${closePhotos.size}/10)")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        closingTicket = null
                        closePhotos.clear()
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text("Cancel") }
            }
        )
    }

    dailyWorkTicket?.let { target ->
        LegacyDailyWorkProgressDialog(
            ticket = target,
            isSubmitting = isSubmitting,
            onDismiss = { dailyWorkTicket = null },
            onSubmit = { workStatus, dailyNote, photos ->
                onUploadDailyWork(target.id, workStatus, dailyNote, photos)
                dailyWorkTicket = null
            },
            onFeedback = onFeedback
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (role == UserRole.ADMIN || role == UserRole.CUSTOMER || role == UserRole.STAFF || role == UserRole.ACCOUNTS) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when (role) {
                            UserRole.ADMIN -> "Service Tickets"
                            UserRole.STAFF -> "On-Site & Assigned Jobs"
                            UserRole.ACCOUNTS -> "Billing & Service Tickets"
                            UserRole.CUSTOMER -> "My Support Tickets"
                        },
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Button(
                        onClick = { showCreateForm = !showCreateForm },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("toggle_create_ticket_button")
                    ) {
                        Icon(Icons.Default.AddTask, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                showCreateForm -> "Close"
                                role == UserRole.STAFF -> "On-Site Ticket"
                                else -> "New Ticket"
                            }
                        )
                    }
                }
            }
        }

        if (showCreateForm && (role == UserRole.ADMIN || role == UserRole.CUSTOMER || role == UserRole.STAFF)) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (role == UserRole.ADMIN || role == UserRole.STAFF) {
                            OutlinedTextField(
                                value = customerName,
                                onValueChange = { customerName = it },
                                label = { Text("Customer / Enterprise Link Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("ticket_customer_input")
                            )
                        }
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Ticket Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("ticket_title_input")
                        )
                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text("Issue Details") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth().testTag("ticket_desc_input")
                        )
                        Text("Category", style = MaterialTheme.typography.labelLarge)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            listOf("FIBER_CUT", "NEW_CONNECTION", "ROUTER_ISSUE", "MAINTENANCE").forEach { cat ->
                                FilterChip(
                                    selected = category == cat,
                                    onClick = { category = cat },
                                    label = { Text(cat.replace('_', ' ')) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }
                        Text("Priority", style = MaterialTheme.typography.labelLarge)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            TicketPriority.entries.forEach { prio ->
                                val isSelected = priority == prio.value
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { priority = prio.value },
                                    label = {
                                        Text(
                                            text = prio.label,
                                            fontWeight = if (prio == TicketPriority.URGENT || isSelected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = if (prio == TicketPriority.URGENT) StatusRed else NavyBlue,
                                        selectedLabelColor = IndianWhite
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("ticket_priority_${prio.value}")
                                )
                            }
                        }
                        if (role == UserRole.ADMIN && staffMembers.isNotEmpty()) {
                            var staffMenuExpanded by remember { mutableStateOf(false) }
                            Box {
                                OutlinedButton(
                                    onClick = { staffMenuExpanded = true },
                                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(
                                        selectedStaff?.let { "Assign: ${it.name} (${it.employeeId})" }
                                            ?: "Assign Staff (Optional)"
                                    )
                                }
                                DropdownMenu(
                                    expanded = staffMenuExpanded,
                                    onDismissRequest = { staffMenuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Unassigned") },
                                        onClick = { selectedStaff = null; staffMenuExpanded = false }
                                    )
                                    staffMembers.forEach { staff ->
                                        DropdownMenuItem(
                                            text = { Text("${staff.name} (${staff.employeeId})") },
                                            onClick = { selectedStaff = staff; staffMenuExpanded = false }
                                        )
                                    }
                                }
                            }
                        }
                        OutlinedTextField(
                            value = locationLabel,
                            onValueChange = { locationLabel = it },
                            label = { Text("Site Location") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        LocationCaptureButton(
                            onCaptured = { newLat, newLng, lbl ->
                                lat = newLat
                                lng = newLng
                                locationLabel = lbl
                            },
                            onMessage = onFeedback,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "Mandatory: 2 live CameraX photos required to raise ticket (Gallery option disabled).",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (photoUri1.isNotBlank() && photoUri2.isNotBlank()) IndianGreen else NavyBlue,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { captureRaiseSlot = 1 },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("ticket_raise_photo1_button")
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (photoUri1.isBlank()) "Photo #1 *" else "Photo #1 ✓")
                            }
                            OutlinedButton(
                                onClick = { captureRaiseSlot = 2 },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("ticket_raise_photo2_button")
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (photoUri2.isBlank()) "Photo #2 *" else "Photo #2 ✓")
                            }
                        }
                        Button(
                            onClick = {
                                if (title.trim().length < 2 || description.trim().length < 2) {
                                    onFeedback("Enter a ticket title and description.")
                                } else if (photoUri1.isBlank() || photoUri2.isBlank()) {
                                    onFeedback("Capture 2 live CameraX photos before raising a ticket (gallery disabled).")
                                } else {
                                    onCreateTicket(
                                        if (role == UserRole.CUSTOMER || role == UserRole.STAFF) profile.userId else "WALKIN",
                                        customerName.ifBlank { profile.name }.ifBlank { "Walk-in Customer" },
                                        selectedStaff?.userId ?: "",
                                        selectedStaff?.name ?: "",
                                        category,
                                        title,
                                        description,
                                        locationLabel,
                                        lat,
                                        lng,
                                        priority,
                                        photoUri1,
                                        photoUri2
                                    )
                                    title = ""
                                    description = ""
                                    photoUri1 = ""
                                    photoUri2 = ""
                                    showCreateForm = false
                                }
                            },
                            enabled = !isSubmitting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("submit_ticket_button")
                        ) {
                            Text(if (isSubmitting) "Submitting..." else "Submit Ticket (2 Live Photos)")
                        }
                    }
                }
            }
        }

        if (tickets.isNotEmpty()) {
            item {
                TicketBucketFilterBar(
                    selectedBucket = selectedTicketBucket,
                    newCount = newTicketCount,
                    pendingCount = pendingTicketCount,
                    closedCount = closedTicketCount,
                    onSelectBucket = { selectedTicketBucket = it },
                    testTagPrefix = "legacy_ticket_bucket"
                )
            }
        }

        if (tickets.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.ConfirmationNumber,
                    title = "No Tickets Found",
                    subtitle = if (role == UserRole.STAFF) "No service jobs are currently assigned to you."
                    else "Create a service ticket to track highway network maintenance."
                )
            }
        } else if (displayedTickets.isEmpty()) {
            item {
                TicketBucketEmptyCard(bucket = selectedTicketBucket)
            }
        } else {
            items(displayedTickets, key = { it.id }) { ticket ->
                firstTicketIdByBucket[ticket.id]?.let { (sectionBucket, sectionCount) ->
                    TicketBucketSectionHeader(bucket = sectionBucket, count = sectionCount)
                    Spacer(Modifier.height(6.dp))
                }
                val isUrgent = ticket.priority.equals("URGENT", ignoreCase = true) ||
                    ticket.priority.equals("CRITICAL", ignoreCase = true)
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isUrgent) StatusRedContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface
                    ),
                    border = if (isUrgent) BorderStroke(2.dp, StatusRed) else null,
                    elevation = CardDefaults.cardElevation(defaultElevation = if (isUrgent) 4.dp else 1.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isUrgent) {
                            Surface(
                                color = StatusRed,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("legacy_urgent_ticket_highlight_${ticket.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PriorityHigh,
                                        contentDescription = "Urgent ticket",
                                        tint = IndianWhite,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "URGENT PRIORITY",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = IndianWhite
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = ticket.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isUrgent) StatusRed else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            StatusBadge(text = ticket.status)
                        }
                        Text(ticket.description, style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusBadge(text = ticket.priority)
                            Text(
                                text = "${ticket.category.replace('_', ' ')} • ${ticket.customerName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (ticket.assigneeName.isNotBlank()) {
                            Text(
                                text = "Assigned to: ${ticket.assigneeName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = IndianGreen
                            )
                        }
                        if (ticket.locationLabel.isNotBlank()) {
                            Text(
                                text = "Site: ${ticket.locationLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val raiseCount = listOf(ticket.photoUri1, ticket.photoUri2).count { it.isNotBlank() }
                        val dailyCount = ticket.dailyWorkPhotoUris.count { it.isNotBlank() }
                        val closeCount = ticket.completionPhotoUris.count { it.isNotBlank() }
                        if (raiseCount > 0 || dailyCount > 0 || closeCount > 0) {
                            Text(
                                text = "CameraX Proof — Raise: $raiseCount/2 | Daily: $dailyCount/30 | Close: $closeCount/10",
                                style = MaterialTheme.typography.labelSmall,
                                color = NavyBlue
                            )
                        }
                        if (ticket.dailyWorkLogs.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = SaffronContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ticket_daily_logs_${ticket.id}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "Daily Work Progress (${ticket.dailyWorkLogs.size} updates)",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = OnSaffronContainer
                                    )
                                    ticket.dailyWorkLogs.takeLast(3).forEach { entry ->
                                        Text(
                                            text = "• $entry",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OnSaffronContainer
                                        )
                                    }
                                }
                            }
                        }
                        if (role == UserRole.ADMIN && ticket.status != "COMPLETED") {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 4.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (staffMembers.isNotEmpty()) {
                                        Box {
                                            OutlinedButton(
                                                onClick = { assignMenuOpenForTicket = ticket.id },
                                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                            ) {
                                                Text("Assign Staff")
                                            }
                                            DropdownMenu(
                                                expanded = assignMenuOpenForTicket == ticket.id,
                                                onDismissRequest = { assignMenuOpenForTicket = null }
                                            ) {
                                                staffMembers.forEach { staff ->
                                                    DropdownMenuItem(
                                                        text = { Text("${staff.name} (${staff.employeeId})") },
                                                        onClick = {
                                                            onAssignTicket(ticket.id, staff.userId, staff.name)
                                                            assignMenuOpenForTicket = null
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = { dailyWorkTicket = ticket },
                                        enabled = !isSubmitting,
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("ticket_daily_work_button_${ticket.id}")
                                    ) {
                                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Daily Photos / Partial")
                                    }
                                }
                                Button(
                                    onClick = {
                                        closePhotos.clear()
                                        closingTicket = ticket
                                    },
                                    enabled = !isSubmitting,
                                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Close (2-10 Photos)")
                                }
                                OutlinedButton(
                                    onClick = {
                                        launchWhatsAppShareText(
                                            context = context,
                                            phone = "",
                                            message = buildWhatsAppLegacyTicketUpdateMessage(companyName, ticket),
                                            onError = onFeedback
                                        )
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("ticket_wa_update_button_${ticket.id}")
                                ) {
                                    Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp), tint = IndianGreen)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Share Progress on WhatsApp", color = IndianGreen)
                                }
                            }
                        } else if (role == UserRole.STAFF && ticket.status != "COMPLETED") {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 4.dp)
                            ) {
                                if (ticket.employeeId.isBlank() && ticket.status == "PENDING") {
                                    Button(
                                        onClick = { onClaimTicket(ticket.id) },
                                        enabled = !isSubmitting,
                                        colors = ButtonDefaults.buttonColors(containerColor = NavyBlue),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("self_assign_ticket_${ticket.id}")
                                    ) {
                                        Icon(Icons.Default.PanToolAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Self Assign")
                                    }
                                } else {
                                    if (ticket.status == "PENDING") {
                                        OutlinedButton(
                                            onClick = { onUpdateStatus(ticket.id, "IN_PROGRESS", emptyList()) },
                                            enabled = !isSubmitting,
                                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                        ) {
                                            Text("Start Work")
                                        }
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        FilledTonalButton(
                                            onClick = { dailyWorkTicket = ticket },
                                            enabled = !isSubmitting,
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("ticket_daily_work_button_${ticket.id}")
                                        ) {
                                            Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Daily Photos / Partial")
                                        }
                                        Button(
                                            onClick = {
                                                closePhotos.clear()
                                                closingTicket = ticket
                                            },
                                            enabled = !isSubmitting,
                                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                                        ) {
                                            Text("Close Job")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            launchWhatsAppShareText(
                                                context = context,
                                                phone = "",
                                                message = buildWhatsAppLegacyTicketUpdateMessage(companyName, ticket),
                                                onError = onFeedback
                                            )
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("ticket_wa_update_button_${ticket.id}")
                                    ) {
                                        Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp), tint = IndianGreen)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Share Progress on WhatsApp", color = IndianGreen)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegacyDailyWorkProgressDialog(
    ticket: ServiceTicket,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (workStatus: String, dailyNote: String, newPhotoUris: List<String>) -> Unit,
    onFeedback: (String) -> Unit
) {
    var selectedStatus by remember { mutableStateOf("PARTIALLY_COMPLETED") }
    var dailyNote by remember { mutableStateOf("") }
    val batchPhotos = remember { mutableStateListOf<String>() }
    var captureDailyPhoto by remember { mutableStateOf(false) }
    val existingCount = ticket.dailyWorkPhotoUris.count { it.isNotBlank() }
    val remainingSlots = (30 - existingCount - batchPhotos.size).coerceAtLeast(0)

    if (captureDailyPhoto) {
        val nextIndex = existingCount + batchPhotos.size + 1
        CameraXPhotoCaptureDialog(
            title = "Daily Work CameraX Photo #$nextIndex",
            subtitle = "Capture live CameraX progress proof for multi-day or partially completed work. Gallery disabled.",
            filePrefix = "ticket_daily_${ticket.id.take(8)}_$nextIndex",
            onDismiss = { captureDailyPhoto = false },
            onCaptured = { path ->
                if (batchPhotos.size < 6 && (existingCount + batchPhotos.size) < 30) {
                    batchPhotos.add(path)
                }
                captureDailyPhoto = false
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Daily Work: ${ticket.title}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Set status & upload daily CameraX work photos (${existingCount}/30 saved).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = selectedStatus == "PARTIALLY_COMPLETED",
                        onClick = { selectedStatus = "PARTIALLY_COMPLETED" },
                        label = { Text("Partially Completed") },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("legacy_daily_work_status_partial_chip")
                    )
                    FilterChip(
                        selected = selectedStatus == "IN_PROGRESS",
                        onClick = { selectedStatus = "IN_PROGRESS" },
                        label = { Text("In Progress") },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("legacy_daily_work_status_in_progress_chip")
                    )
                }
                OutlinedTextField(
                    value = dailyNote,
                    onValueChange = { dailyNote = it },
                    label = { Text("Daily Work Note / Pending Items") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("legacy_daily_work_note_input")
                )
                OutlinedButton(
                    onClick = { captureDailyPhoto = true },
                    enabled = batchPhotos.size < 6 && remainingSlots > 0,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("legacy_daily_work_camera_button")
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            remainingSlots <= 0 -> "30 Photo Limit Reached"
                            batchPhotos.isEmpty() -> "Capture Daily Photo #1 *"
                            batchPhotos.size < 6 -> "Add Daily Photo #${batchPhotos.size + 1} (${batchPhotos.size}/6)"
                            else -> "6 Batch Photos Ready ✓"
                        }
                    )
                }
                if (batchPhotos.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${batchPhotos.size} live photo(s) queued",
                            style = MaterialTheme.typography.labelSmall,
                            color = IndianGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                        TextButton(onClick = { if (batchPhotos.isNotEmpty()) batchPhotos.removeAt(batchPhotos.lastIndex) }) {
                            Text("Remove Last")
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (batchPhotos.isEmpty()) {
                        onFeedback("Capture at least 1 live CameraX daily work photo (gallery disabled).")
                    } else {
                        onSubmit(selectedStatus, dailyNote.trim(), batchPhotos.toList())
                    }
                },
                enabled = !isSubmitting && batchPhotos.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = NavyBlue),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("legacy_daily_work_submit_button")
            ) {
                Text("Save Daily Photos (${batchPhotos.size})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text("Cancel")
            }
        }
    )
}
