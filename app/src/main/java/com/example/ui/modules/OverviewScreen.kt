package com.example.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AttendanceRecord
import com.example.data.CustomerNotification
import com.example.data.CustomerServiceTicket
import com.example.data.DashboardMetrics
import com.example.data.DomainAppLinkRouter
import com.example.data.GstDocument
import com.example.data.GstDocumentType
import com.example.data.OnlineDevice
import com.example.data.PaymentRecord
import com.example.data.SHIFT_DURATION_MS
import com.example.data.ServiceTicket
import com.example.data.SpeedAlertPolicy
import com.example.data.StaffRegistryEntry
import com.example.data.StockAlert
import com.example.data.UserProfile
import com.example.data.UserRole
import com.example.data.formatShiftDuration
import com.example.location.LiveDutyTelemetryUi
import com.example.location.OVERSPEED_THRESHOLD_KMH
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AppModule(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val tag: String
) {
    WHATSAPP_BUSINESS_TICKET("WhatsApp Business Ticket", "Raise & track service tickets via WhatsApp Business", Icons.Default.Forum, "module_whatsapp_business_ticket"),
    SUPER_PHONE_API("Super Phone & Call Logs", "Share staff call logs to Admin & click-to-call", Icons.Default.PhoneInTalk, "module_super_phone_api"),
    LOCAL_NETWORK("Local ISP Topology & NOC", "OLTs, ONUs, fiber map & outages", Icons.Default.Hub, "module_local_network"),
    REMINDERS("Daily Duty Reminders", "All 365 days: 8 AM alarm, 9 AM check-in, lunch & 9 PM home", Icons.Default.Alarm, "module_reminders"),
    SERVICE_DESK("Customer Service Desk", "HEN tickets, CameraX proof & AI calls", Icons.Default.SupportAgent, "module_service_desk"),
    AMC_SUPPORT_PORTAL("AMC Support Portal", "Monthly & Yearly AMC • 4 free visits/mo", Icons.Default.Security, "module_amc_support_portal"),
    MOU_PROFORMA("MOU Agreement PDF", "New customer agreement proforma & PDF", Icons.Default.Description, "module_mou_proforma"),
    AI_DASHBOARD("Ticket & AI Analytics", "Satisfaction KPIs, AI calls & filters", Icons.Default.Analytics, "module_ai_dashboard"),
    SALARY_PAYROLL("Daily Salary & Payroll", "Auto salary calculator, advances & 365-day pay", Icons.Default.AccountBalance, "module_salary_payroll"),
    COMPANY_OFFICES("Company & Offices", "2-Office GPS geofences & audit log", Icons.Default.Domain, "module_company_offices"),
    EMPLOYEES("Employees & Auth", "Staff registration & access", Icons.Default.GroupAdd, "module_employees"),
    ATTENDANCE("Attendance", "365d working calendar, GPS & check-in", Icons.Default.FactCheck, "module_attendance"),
    TICKETS("Service Tickets", "Jobs & customer support", Icons.Default.ConfirmationNumber, "module_tickets"),
    FIBER_CUTS("Fiber Cut Reports", "Core specs & splice logs", Icons.Default.Cable, "module_fiber_cuts"),
    INVENTORY("Inventory", "Network stock & thresholds", Icons.Default.Inventory2, "module_inventory"),
    STOCK_MANAGEMENT("Stock Management", "Dashboard, daily report, ledger & alerts", Icons.Default.Warehouse, "module_stock_management"),
    BARCODE_MATERIALS("Barcode & Material", "Item barcodes & employee material tracking", Icons.Default.QrCodeScanner, "module_barcode_materials"),
    BARCODE_BILLING("Barcode Billing & GST", "Scan barcodes to bill & export GST PDFs", Icons.AutoMirrored.Filled.ReceiptLong, "module_barcode_billing"),
    MATERIALS("Material Requests", "Field equipment requests", Icons.Default.BuildCircle, "module_materials"),
    EXPENSES("Staff Expenses & UPI", "Google Pay, bills & approvals", Icons.Default.TwoWheeler, "module_expenses"),
    GOOGLE_PAY("Google Pay (UPI)", "Direct GPay payment & QR", Icons.Default.AccountBalanceWallet, "module_google_pay"),
    PAYMENTS("Payments", "UPI & cash collections", Icons.Default.Payments, "module_payments"),
    LEAVES("Leave Requests", "Casual & sick leave", Icons.Default.EventBusy, "module_leaves"),
    QR_ACCESS("QR Access Pass", "Customer verification", Icons.Default.QrCode2, "module_qr"),
    OFFLINE_MAPS("Offline Maps", "Download OSM areas & manage storage", Icons.Default.CloudDownload, "module_offline_maps"),
    DOMAIN_APK_ACCESS("Domain & APK Portal", "Access via tickets.anamnetworks.com & share APK", Icons.Default.Language, "module_domain_apk_access"),
    CAMERA_SCANNER("IP Camera Scanner", "LAN scan, ONVIF, RTSP & NVR channels", Icons.Default.Videocam, "module_camera_scanner"),
    REMOTE_SUPPORT("Chrome Remote Support", "Chrome & Remote Desktop staff help", Icons.Default.DesktopWindows, "module_remote_support")
}

@Composable
fun OverviewScreen(
    profile: UserProfile,
    metrics: DashboardMetrics,
    attendance: List<AttendanceRecord>,
    tickets: List<ServiceTicket>,
    onOpenModule: (AppModule) -> Unit,
    onOpenMap: () -> Unit,
    modifier: Modifier = Modifier,
    serviceTickets: List<CustomerServiceTicket> = emptyList(),
    onClaimServiceTicket: (CustomerServiceTicket) -> Unit = {},
    onClaimLegacyTicket: (String) -> Unit = {},
    isSubmitting: Boolean = false,
    companyName: String = "HIGHWAY EYE NETWORK",
    whatsappSupportPhone: String = "",
    onRaiseTicketFromQrPrefill: (ScannedQrTicketData) -> Unit = {},
    liveTelemetry: LiveDutyTelemetryUi = LiveDutyTelemetryUi(),
    speedAlertPolicy: SpeedAlertPolicy = SpeedAlertPolicy(),
    gpsDisabledAlerts: List<CustomerNotification> = emptyList(),
    speedAlerts: List<CustomerNotification> = emptyList(),
    onRequestLocationPermission: () -> Unit = {},
    onMarkAlertRead: (String) -> Unit = {},
    onTrackEmployeeLocation: (String) -> Unit = {},
    onNavigateRoute: (String) -> Unit = {},
    standaloneSpeedGuardEnabled: Boolean = false,
    onToggleStandaloneSpeedGuard: (Boolean) -> Unit = {},
    onFeedback: (String) -> Unit = {},
    stockAlerts: List<StockAlert> = emptyList(),
    onClearGpsDisabledLogs: (() -> Unit)? = null,
    onClearOverspeedLogs: (() -> Unit)? = null,
    staffRegistry: List<StaffRegistryEntry> = emptyList(),
    users: List<UserProfile> = emptyList(),
    onSignOutTempSession: (() -> Unit)? = null,
    onGenerateEstimation: () -> Unit = {},
    onGenerateInvoice: () -> Unit = {},
    gstDocuments: List<GstDocument> = emptyList(),
    payments: List<PaymentRecord> = emptyList(),
    onlineDevices: List<OnlineDevice> = emptyList(),
    presenceError: String? = null,
    serviceTicketsError: String? = null
) {
    val context = LocalContext.current
    val role = profile.userRole
    val availableModules = when (role) {
        UserRole.ADMIN -> listOf(
            AppModule.CAMERA_SCANNER,
            AppModule.REMOTE_SUPPORT,
            AppModule.STOCK_MANAGEMENT,
            AppModule.BARCODE_MATERIALS,
            AppModule.BARCODE_BILLING,
            AppModule.WHATSAPP_BUSINESS_TICKET,
            AppModule.SUPER_PHONE_API,
            AppModule.SERVICE_DESK,
            AppModule.AMC_SUPPORT_PORTAL,
            AppModule.MOU_PROFORMA,
            AppModule.LOCAL_NETWORK,
            AppModule.AI_DASHBOARD,
            AppModule.SALARY_PAYROLL,
            AppModule.COMPANY_OFFICES,
            AppModule.OFFLINE_MAPS,
            AppModule.REMINDERS,
            AppModule.EMPLOYEES,
            AppModule.ATTENDANCE,
            AppModule.TICKETS,
            AppModule.FIBER_CUTS,
            AppModule.INVENTORY,
            AppModule.MATERIALS,
            AppModule.GOOGLE_PAY,
            AppModule.PAYMENTS,
            AppModule.EXPENSES,
            AppModule.LEAVES,
            AppModule.QR_ACCESS,
            AppModule.DOMAIN_APK_ACCESS
        )
        UserRole.STAFF -> listOf(
            AppModule.CAMERA_SCANNER,
            AppModule.REMOTE_SUPPORT,
            AppModule.STOCK_MANAGEMENT,
            AppModule.BARCODE_MATERIALS,
            AppModule.BARCODE_BILLING,
            AppModule.WHATSAPP_BUSINESS_TICKET,
            AppModule.SUPER_PHONE_API,
            AppModule.SERVICE_DESK,
            AppModule.AMC_SUPPORT_PORTAL,
            AppModule.MOU_PROFORMA,
            AppModule.LOCAL_NETWORK,
            AppModule.OFFLINE_MAPS,
            AppModule.REMINDERS,
            AppModule.SALARY_PAYROLL,
            AppModule.ATTENDANCE,
            AppModule.TICKETS,
            AppModule.FIBER_CUTS,
            AppModule.MATERIALS,
            AppModule.GOOGLE_PAY,
            AppModule.EXPENSES,
            AppModule.PAYMENTS,
            AppModule.LEAVES,
            AppModule.QR_ACCESS,
            AppModule.DOMAIN_APK_ACCESS
        )
        UserRole.ACCOUNTS -> listOf(
            AppModule.BARCODE_BILLING,
            AppModule.WHATSAPP_BUSINESS_TICKET,
            AppModule.SUPER_PHONE_API,
            AppModule.PAYMENTS,
            AppModule.EXPENSES,
            AppModule.GOOGLE_PAY,
            AppModule.SALARY_PAYROLL,
            AppModule.STOCK_MANAGEMENT,
            AppModule.INVENTORY,
            AppModule.BARCODE_MATERIALS,
            AppModule.SERVICE_DESK,
            AppModule.AMC_SUPPORT_PORTAL,
            AppModule.MOU_PROFORMA,
            AppModule.TICKETS,
            AppModule.ATTENDANCE,
            AppModule.REMINDERS,
            AppModule.LEAVES,
            AppModule.DOMAIN_APK_ACCESS
        )
        UserRole.CUSTOMER -> listOf(
            AppModule.WHATSAPP_BUSINESS_TICKET,
            AppModule.SERVICE_DESK,
            AppModule.BARCODE_BILLING,
            AppModule.TICKETS,
            AppModule.PAYMENTS,
            AppModule.QR_ACCESS,
            AppModule.DOMAIN_APK_ACCESS
        )
    }

    val nowMs by produceState(initialValue = System.currentTimeMillis(), attendance) {
        while (true) {
            value = System.currentTimeMillis()
            kotlinx.coroutines.delay(15_000L)
        }
    }
    val todayKey = remember(nowMs) { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs)) }
    var showWhatsAppTicketQrDialog by remember { mutableStateOf(false) }
    var showQrScannerDialog by remember { mutableStateOf(false) }
    var scannedQrResult by remember { mutableStateOf<ScannedQrTicketData?>(null) }

    if (showWhatsAppTicketQrDialog) {
        WhatsAppTicketQrDialog(
            profile = profile,
            companyName = companyName,
            defaultSupportPhone = whatsappSupportPhone,
            onDismiss = { showWhatsAppTicketQrDialog = false },
            onProceedToInAppTicket = { prefill ->
                showWhatsAppTicketQrDialog = false
                onRaiseTicketFromQrPrefill(prefill)
            },
            onOpenScanner = {
                showWhatsAppTicketQrDialog = false
                showQrScannerDialog = true
            },
            onFeedback = onFeedback
        )
    }

    if (showQrScannerDialog) {
        CameraXQrScannerDialog(
            title = "Scan App, Customer or WhatsApp QR",
            subtitle = "Scan tickets.anamnetworks.com QR, WhatsApp Support QR, Customer Pass QR, or Router/ONT sticker.",
            onDismiss = { showQrScannerDialog = false },
            onScanned = { raw ->
                showQrScannerDialog = false
                val domainRoute = DomainAppLinkRouter.resolveRouteFromRawQr(raw)
                if (domainRoute == "CUSTOMER_QR_PORTAL") {
                    onFeedback("Opening Customer Web Ticket / Status Portal...")
                    DomainAppLinkRouter.openUrlInBrowser(context, raw)
                } else if (domainRoute != null) {
                    onFeedback("Opening ${raw.trim()}")
                    onNavigateRoute(domainRoute)
                } else {
                    scannedQrResult = parseScannedTicketQr(raw)
                }
            }
        )
    }

    scannedQrResult?.let { scanned ->
        ScannedQrTicketResultDialog(
            scanned = scanned,
            defaultSupportPhone = whatsappSupportPhone,
            companyName = companyName,
            profile = profile,
            onDismiss = { scannedQrResult = null },
            onScanAgain = {
                scannedQrResult = null
                showQrScannerDialog = true
            },
            onRaiseTicketInApp = { prefill ->
                scannedQrResult = null
                onRaiseTicketFromQrPrefill(prefill)
            },
            onFeedback = onFeedback
        )
    }
    val myAttendance = attendance.filter { it.userId == profile.userId }
    val openCheckIn = myAttendance.firstOrNull { it.status == "CHECKED_IN" }
    val activeFieldStaff = remember(attendance) {
        attendance
            .filter { it.status == "CHECKED_IN" }
            .sortedByDescending { it.lastSpeedKmh }
    }

    val unassignedService = remember(serviceTickets) {
        serviceTickets.filter { it.assignedStaffUid.isBlank() && it.status in listOf("NEW", "AVAILABLE", "OPEN") }
    }
    val unassignedLegacy = remember(tickets) {
        tickets.filter { it.employeeId.isBlank() && it.status == "PENDING" }
    }
    val combinedActiveTickets = metrics.activeTickets + serviceTickets.count {
        it.status !in listOf("CLOSED", "COMPLETED")
    }
    val combinedPendingTickets = metrics.pendingTickets + unassignedService.size
    val billableInvoices = remember(gstDocuments) {
        gstDocuments.filter {
            it.docType != GstDocumentType.ESTIMATE_QUOTATION.name &&
                it.status != "CANCELLED"
        }
    }
    val totalBilledAmount = remember(billableInvoices) { billableInvoices.sumOf { it.grandTotal } }
    val totalPaidAmount = remember(billableInvoices) { billableInvoices.sumOf { it.paidAmount } }
    val totalDueAmount = remember(billableInvoices) { billableInvoices.sumOf { it.balanceDue.coerceAtLeast(0.0) } }
    val pendingInvoices = remember(billableInvoices) {
        billableInvoices.filter { it.balanceDue > 0.01 }.sortedByDescending { it.balanceDue }
    }
    val pendingLegacyPayments = remember(payments) {
        payments.filter { it.status !in listOf("PAID", "COMPLETED", "CANCELLED") }
    }
    val combinedPendingPaymentsCount = pendingInvoices.size + pendingLegacyPayments.size
    data class CustomerPaymentSummary(
        val customerName: String,
        val phone: String,
        val billCount: Int,
        val totalBilled: Double,
        val totalPaid: Double,
        val totalDue: Double
    )
    val customerPaymentSummaries = remember(billableInvoices) {
        billableInvoices
            .groupBy { it.partyName.trim().ifBlank { "Walk-in Customer" }.lowercase(Locale.US) }
            .values
            .map { docs ->
                val first = docs.first()
                CustomerPaymentSummary(
                    customerName = first.partyName.trim().ifBlank { "Walk-in Customer" },
                    phone = docs.firstOrNull { it.partyPhone.isNotBlank() }?.partyPhone.orEmpty(),
                    billCount = docs.size,
                    totalBilled = docs.sumOf { it.grandTotal },
                    totalPaid = docs.sumOf { it.paidAmount },
                    totalDue = docs.sumOf { it.balanceDue.coerceAtLeast(0.0) }
                )
            }
            .sortedWith(compareByDescending<CustomerPaymentSummary> { it.totalDue }.thenByDescending { it.totalBilled })
    }
    val staffTodayAttendance = metrics.todayAttendance.takeIf { it > 0 }
        ?: attendance.count { it.userId == profile.userId && it.dateKey == todayKey }
    val staffMyActiveJobs = serviceTickets.count {
        it.assignedStaffUid == profile.userId && it.status !in listOf("CLOSED", "COMPLETED")
    } + tickets.count {
        it.employeeId == profile.userId && it.status != "COMPLETED"
    }

    val scrollingAlertText = remember(unassignedService, unassignedLegacy, serviceTickets, tickets) {
        val parts = mutableListOf<String>()
        unassignedService.forEach { t ->
            val ref = t.ticketNumber.ifBlank { t.id.take(6) }
            val place = t.address.ifBlank { "Customer site" }
            parts += "NEW TICKET $ref (${t.priority}): ${t.category} • ${t.customerName.ifBlank { "Subscriber" }} @ $place [Tap to Self Assign]"
        }
        unassignedLegacy.forEach { t ->
            val place = t.locationLabel.ifBlank { "Field location" }
            parts += "RAISED TICKET (${t.priority}): ${t.title.ifBlank { t.category }} • ${t.customerName.ifBlank { "Customer" }} @ $place [Tap to Self Assign]"
        }
        if (parts.isEmpty()) {
            serviceTickets.filter { it.status !in listOf("CLOSED", "COMPLETED") }.take(4).forEach { t ->
                val ref = t.ticketNumber.ifBlank { t.id.take(6) }
                parts += "ACTIVE TICKET $ref (${t.status}): ${t.category} • ${t.customerName}"
            }
            tickets.filter { it.status != "COMPLETED" }.take(4).forEach { t ->
                parts += "ACTIVE JOB (${t.status}): ${t.title.ifBlank { t.category }} • ${t.customerName}"
            }
        }
        parts.joinToString("   •••   ")
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = NavyBlue),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "HIGHWAY EYE NETWORK",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Saffron
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = profile.name.ifBlank { profile.email },
                                style = MaterialTheme.typography.headlineSmall,
                                color = IndianWhite
                            )
                            Text(
                                text = "${role.label} Portal • ${profile.employeeId}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = IndianWhite.copy(alpha = 0.85f)
                            )
                        }
                        StatusBadge(text = role.name)
                    }
                    Spacer(Modifier.height(14.dp))
                    TricolourAccentBar(height = 4.dp)
                }
            }
        }

        // Live Online Mobiles (APK Heartbeat) + Customer Web Logins + Complaints Summary on Dashboard
        if (role == UserRole.ADMIN) {
            item {
                OnlineMobilesCard(
                    onlineDevices = onlineDevices,
                    presenceError = presenceError
                )
            }
            item {
                DashboardCustomerComplaintsCard(
                    serviceTickets = serviceTickets,
                    serviceTicketsError = serviceTicketsError,
                    onOpenServiceDesk = { onOpenModule(AppModule.SERVICE_DESK) }
                )
            }
            item {
                val tempEntries = remember(staffRegistry) { staffRegistry.filter { it.isTemporary } }
                val activeTempCount = remember(tempEntries) { tempEntries.count { it.isTempAccessCurrentlyValid() } }
                val activeTempUsersCount = remember(users) {
                    users.count { it.isTemporary && it.role != "ADMIN" && it.isTempAccessCurrentlyValid() }
                }
                val liveActiveTemp = maxOf(activeTempCount, activeTempUsersCount)
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SaffronContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("overview_temp_employee_login_card")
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
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Default.Badge,
                                    contentDescription = "Temporary Employee Login",
                                    tint = OnSaffronContainer
                                )
                                Column {
                                    Text(
                                        text = "Temporary Employee Login (Separate)",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = OnSaffronContainer
                                    )
                                    Text(
                                        text = "Active: $liveActiveTemp • Registered: ${tempEntries.size}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = OnSaffronContainer.copy(alpha = 0.9f)
                                    )
                                }
                            }
                            Button(
                                onClick = { onOpenModule(AppModule.EMPLOYEES) },
                                colors = ButtonDefaults.buttonColors(containerColor = NavyBlue, contentColor = IndianWhite),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("overview_temp_employee_login_btn")
                            ) {
                                Text("Manage")
                            }
                        }
                        if (tempEntries.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                tempEntries.take(8).forEach { entry ->
                                    val valid = entry.isTempAccessCurrentlyValid()
                                    AssistChip(
                                        onClick = { onOpenModule(AppModule.EMPLOYEES) },
                                        label = {
                                            Text(
                                                "${entry.name.ifBlank { entry.email }} • ${if (valid) "ON" else "OFF"}",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "Create time-limited logins for temporary staff with instant Admin logout control.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OnSaffronContainer.copy(alpha = 0.9f)
                            )
                        }
                    }
                }
            }
        } else if (profile.isTemporary) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SaffronContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("overview_temp_session_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Temporary Employee Session",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = OnSaffronContainer
                            )
                            Text(
                                text = profile.tempSessionLabel.ifBlank { "Time-limited staff access enabled by Admin" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = OnSaffronContainer.copy(alpha = 0.9f)
                            )
                        }
                        if (onSignOutTempSession != null) {
                            OutlinedButton(
                                onClick = onSignOutTempSession,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("overview_temp_sign_out_btn")
                            ) {
                                Text("Log Out")
                            }
                        }
                    }
                }
            }
        }

        if (role != UserRole.CUSTOMER) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { onOpenModule(AppModule.DOMAIN_APK_ACCESS) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("overview_domain_qr_access_button")
                    ) {
                        Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("QR & tickets.anamnetworks.com", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(
                        onClick = { showQrScannerDialog = true },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("overview_quick_scan_qr_button")
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan App or Ticket QR", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan QR")
                    }
                }
            }
        }

        if (role == UserRole.ADMIN || role == UserRole.STAFF) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { onOpenModule(AppModule.WHATSAPP_BUSINESS_TICKET) },
                        colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1.2f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("overview_whatsapp_business_ticket_button")
                    ) {
                        Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("WA Business Ticket", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(
                        onClick = { onOpenModule(AppModule.SERVICE_DESK) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(0.95f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("overview_service_desk_quick_button")
                    ) {
                        Icon(Icons.Default.SupportAgent, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (role == UserRole.STAFF) "On-Site Ticket" else "Service Desk",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (role == UserRole.ADMIN || role == UserRole.ACCOUNTS) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onGenerateEstimation,
                        colors = ButtonDefaults.buttonColors(containerColor = Saffron, contentColor = NavyBlue),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("dashboard_generate_estimation_btn")
                    ) {
                        Icon(Icons.Default.RequestQuote, contentDescription = "Generate Estimation", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Generate Estimation", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = onGenerateInvoice,
                        colors = ButtonDefaults.buttonColors(containerColor = NavyBlue, contentColor = IndianWhite),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("dashboard_generate_invoice_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = "Generate Invoice", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Generate Invoice", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        if ((role == UserRole.ADMIN || role == UserRole.STAFF) && scrollingAlertText.isNotBlank()) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (unassignedService.isNotEmpty() || unassignedLegacy.isNotEmpty()) StatusRedContainer else SaffronContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onOpenModule(
                                if (unassignedService.isNotEmpty() || serviceTickets.any { it.status !in listOf("CLOSED", "COMPLETED") }) {
                                    AppModule.SERVICE_DESK
                                } else {
                                    AppModule.TICKETS
                                }
                            )
                        }
                        .testTag("overview_ticket_alert_ticker")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = if (unassignedService.isNotEmpty() || unassignedLegacy.isNotEmpty()) StatusRed else NavyBlue,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.Campaign,
                                    contentDescription = "Live ticket alert",
                                    tint = IndianWhite,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (unassignedService.isNotEmpty() || unassignedLegacy.isNotEmpty()) "ALERT" else "LIVE",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = IndianWhite
                                )
                            }
                        }
                        Text(
                            text = scrollingAlertText,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (unassignedService.isNotEmpty() || unassignedLegacy.isNotEmpty()) StatusRed else OnSaffronContainer,
                            maxLines = 1,
                            modifier = Modifier
                                .weight(1f)
                                .basicMarquee(iterations = Int.MAX_VALUE)
                        )
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Open raised tickets",
                            tint = if (unassignedService.isNotEmpty() || unassignedLegacy.isNotEmpty()) StatusRed else OnSaffronContainer
                        )
                    }
                }
            }
        }

        if (role == UserRole.ADMIN) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Live Operations Overview",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    TextButton(
                        onClick = onOpenMap,
                        modifier = Modifier.testTag("overview_open_map_button")
                    ) {
                        Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Live Map")
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricCard(
                            title = "Total Employees",
                            value = metrics.totalEmployees.toString(),
                            icon = Icons.Default.People,
                            accentColor = NavyBlue,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("metric_card_total_employees"),
                            onClick = { onOpenModule(AppModule.EMPLOYEES) }
                        )
                        MetricCard(
                            title = "Active Tickets",
                            value = combinedActiveTickets.toString(),
                            icon = Icons.Default.ConfirmationNumber,
                            accentColor = Saffron,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("metric_card_active_tickets"),
                            onClick = {
                                onOpenModule(
                                    if (serviceTickets.any { it.status !in listOf("CLOSED", "COMPLETED") }) {
                                        AppModule.SERVICE_DESK
                                    } else {
                                        AppModule.TICKETS
                                    }
                                )
                            }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricCard(
                            title = "Pending Tickets",
                            value = combinedPendingTickets.toString(),
                            icon = Icons.Default.PendingActions,
                            accentColor = StatusAmber,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("metric_card_pending_tickets"),
                            onClick = {
                                onOpenModule(
                                    if (unassignedService.isNotEmpty()) AppModule.SERVICE_DESK else AppModule.TICKETS
                                )
                            }
                        )
                        MetricCard(
                            title = "Completed Projects",
                            value = metrics.completedProjects.toString(),
                            icon = Icons.Default.TaskAlt,
                            accentColor = IndianGreen,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("metric_card_completed_projects"),
                            onClick = { onOpenModule(AppModule.FIBER_CUTS) }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricCard(
                            title = "Pending Payments",
                            value = combinedPendingPaymentsCount.toString(),
                            icon = Icons.Default.AccountBalanceWallet,
                            accentColor = StatusRed,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("metric_card_pending_payments"),
                            onClick = {
                                onOpenModule(if (pendingInvoices.isNotEmpty()) AppModule.BARCODE_BILLING else AppModule.PAYMENTS)
                            }
                        )
                        MetricCard(
                            title = "Today's Attendance",
                            value = metrics.todayAttendance.toString(),
                            icon = Icons.Default.HowToReg,
                            accentColor = IndianGreen,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("metric_card_today_attendance"),
                            onClick = { onOpenModule(AppModule.ATTENDANCE) }
                        )
                    }
                }
            }

            if (billableInvoices.isNotEmpty() || pendingLegacyPayments.isNotEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dashboard_customer_paid_due_card")
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Customer Payments (Paid & Due)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyBlue
                                )
                                TextButton(
                                    onClick = { onOpenModule(AppModule.BARCODE_BILLING) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("View Bills") }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = NavyContainer,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text("Billed", style = MaterialTheme.typography.labelLarge, color = NavyBlue)
                                        Text(
                                            "₹${String.format(Locale.US, "%.0f", totalBilledAmount)}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = NavyBlue
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = IndianGreenContainer,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text("Paid", style = MaterialTheme.typography.labelLarge, color = OnIndianGreenContainer)
                                        Text(
                                            "₹${String.format(Locale.US, "%.0f", totalPaidAmount)}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = IndianGreen
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (totalDueAmount > 0.01) StatusRedContainer else IndianGreenContainer,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text(
                                            "Due",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (totalDueAmount > 0.01) StatusRed else OnIndianGreenContainer
                                        )
                                        Text(
                                            "₹${String.format(Locale.US, "%.0f", totalDueAmount)}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (totalDueAmount > 0.01) StatusRed else IndianGreen
                                        )
                                    }
                                }
                            }
                            customerPaymentSummaries.take(6).forEach { row ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = row.customerName,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${row.billCount} bill(s)" + if (row.phone.isNotBlank()) " • ${row.phone}" else "",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = "Paid: ₹${String.format(Locale.US, "%.0f", row.totalPaid)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = IndianGreen,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = if (row.totalDue > 0.01) "Due: ₹${String.format(Locale.US, "%.0f", row.totalDue)}" else "PAID",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (row.totalDue > 0.01) StatusRed else IndianGreen,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (pendingInvoices.isNotEmpty() || pendingLegacyPayments.isNotEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = StatusRedContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dashboard_pending_payments_card")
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
                                    text = "Pending Payments ($combinedPendingPaymentsCount)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = StatusRed
                                )
                                FilledTonalButton(
                                    onClick = {
                                        onOpenModule(if (pendingInvoices.isNotEmpty()) AppModule.BARCODE_BILLING else AppModule.PAYMENTS)
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("Collect") }
                            }
                            pendingInvoices.take(5).forEach { inv ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = IndianWhite,
                                    modifier = Modifier.fillMaxWidth().clickable { onOpenModule(AppModule.BARCODE_BILLING) }
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                "${inv.partyName.ifBlank { "Customer" }} • ${inv.docNumber}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                "Total ₹${String.format(Locale.US, "%.0f", inv.grandTotal)} • Paid ₹${String.format(Locale.US, "%.0f", inv.paidAmount)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            "Due ₹${String.format(Locale.US, "%.0f", inv.balanceDue)}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = StatusRed
                                        )
                                    }
                                }
                            }
                            pendingLegacyPayments.take(3).forEach { pay ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = IndianWhite,
                                    modifier = Modifier.fillMaxWidth().clickable { onOpenModule(AppModule.PAYMENTS) }
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "${pay.customerName.ifBlank { pay.customerId }} (${pay.status})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            "₹${String.format(Locale.US, "%.0f", pay.amountInr)}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = StatusRed
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (stockAlerts.isNotEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenModule(AppModule.STOCK_MANAGEMENT) }
                            .testTag("overview_stock_alerts_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Default.Warehouse,
                                contentDescription = "Stock alerts",
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Stock Alerts (${stockAlerts.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = stockAlerts.firstOrNull()?.message.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Open stock management",
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            val unreadGpsAlerts = gpsDisabledAlerts.filter { !it.read }
            if (unreadGpsAlerts.isNotEmpty()) {
                item {
                    var confirmClearGps by remember { mutableStateOf(false) }
                    if (confirmClearGps) {
                        AlertDialog(
                            onDismissRequest = { confirmClearGps = false },
                            title = { Text("Clear GPS Disabled Logs?") },
                            text = { Text("Delete all ${gpsDisabledAlerts.size} GPS disabled alert log(s)? This cannot be undone.") },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        confirmClearGps = false
                                        onClearGpsDisabledLogs?.invoke()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = StatusRed),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("Clear Logs") }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = { confirmClearGps = false },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("Cancel") }
                            }
                        )
                    }
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = StatusRedContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("overview_gps_disabled_alerts_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.GpsOff, contentDescription = "GPS Disabled Alert", tint = StatusRed)
                                    Text(
                                        text = "Employee GPS Disabled Alerts (${unreadGpsAlerts.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = StatusRed
                                    )
                                }
                                StatusBadge(text = "GPS OFF")
                            }
                            if (onClearGpsDisabledLogs != null) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(
                                        onClick = { confirmClearGps = true },
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("overview_clear_gps_logs_button")
                                    ) {
                                        Icon(Icons.Default.DeleteSweep, contentDescription = "Clear GPS logs", tint = StatusRed, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Clear Logs", color = StatusRed, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            unreadGpsAlerts.take(3).forEach { alert ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = IndianWhite,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 48.dp)
                                                .clickable(enabled = alert.createdBy.isNotBlank()) {
                                                    onTrackEmployeeLocation(alert.createdBy)
                                                }
                                                .testTag("overview_gps_alert_track_${alert.id}"),
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Text(
                                                text = alert.title.ifBlank { "GPS Disabled Alert" },
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = StatusRed
                                            )
                                            Text(
                                                text = alert.message,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = TextBlack
                                            )
                                        }
                                        TextButton(
                                            onClick = { onMarkAlertRead(alert.id) },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        ) { Text("Ack") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val unreadSpeedAlerts = speedAlerts.filter { !it.read }
            if (unreadSpeedAlerts.isNotEmpty()) {
                item {
                    var confirmClearSpeed by remember { mutableStateOf(false) }
                    if (confirmClearSpeed) {
                        AlertDialog(
                            onDismissRequest = { confirmClearSpeed = false },
                            title = { Text("Clear Overspeed Logs?") },
                            text = { Text("Delete all ${speedAlerts.size} overspeed alert log(s) and reset shift overspeed counters? This cannot be undone.") },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        confirmClearSpeed = false
                                        onClearOverspeedLogs?.invoke()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = StatusRed),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("Clear Logs") }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = { confirmClearSpeed = false },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("Cancel") }
                            }
                        )
                    }
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = StatusRedContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("overview_speed_alerts_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Speed, contentDescription = "Employee Overspeed Alert", tint = StatusRed)
                                    Text(
                                        text = "Overspeed Push Alerts (${unreadSpeedAlerts.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = StatusRed
                                    )
                                }
                                StatusBadge(text = "OVERSPEED")
                            }
                            if (onClearOverspeedLogs != null) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(
                                        onClick = { confirmClearSpeed = true },
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("overview_clear_overspeed_logs_button")
                                    ) {
                                        Icon(Icons.Default.DeleteSweep, contentDescription = "Clear overspeed logs", tint = StatusRed, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Clear Logs", color = StatusRed, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            unreadSpeedAlerts.take(3).forEach { alert ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = IndianWhite,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 48.dp)
                                                .clickable(enabled = alert.createdBy.isNotBlank()) {
                                                    onTrackEmployeeLocation(alert.createdBy)
                                                }
                                                .testTag("overview_speed_alert_track_${alert.id}"),
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Text(
                                                text = alert.title.ifBlank { "Overspeed Alert" },
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = StatusRed
                                            )
                                            Text(
                                                text = alert.message,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = TextBlack
                                            )
                                        }
                                        TextButton(
                                            onClick = { onMarkAlertRead(alert.id) },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        ) { Text("Ack") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                val maxLiveSpd = activeFieldStaff.maxOfOrNull { it.lastSpeedKmh } ?: 0.0
                val totalLiveGpsKm = activeFieldStaff.sumOf { it.gpsDistanceKm.coerceAtLeast(0.0) }
                val pendingApprovalsCount = attendance.count { it.approvalStatus == "PENDING" }
                val hasOverspeedStaff = speedAlertPolicy.speedAlertsEnabled &&
                    activeFieldStaff.any {
                        speedAlertPolicy.isAlertEnabledFor(it.userId) &&
                            it.lastSpeedKmh > speedAlertPolicy.step2AlertKmh
                    }
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (hasOverspeedStaff) StatusRedContainer else NavyContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenModule(AppModule.ATTENDANCE) }
                        .testTag("admin_live_speed_summary_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = if (hasOverspeedStaff) Icons.Default.Warning else Icons.Default.Speed,
                                    contentDescription = "Live Employee Odometer and Speed",
                                    tint = if (hasOverspeedStaff) StatusRed else NavyBlue
                                )
                                Column {
                                    Text(
                                        text = "Live Employee Odometer & Speed",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (hasOverspeedStaff) StatusRed else OnNavyContainer
                                    )
                                    val alertPolicyTag = when {
                                        !speedAlertPolicy.odometerTrackingEnabled -> "Odometer OFF"
                                        !speedAlertPolicy.speedAlertsEnabled -> "Alerts OFF"
                                        speedAlertPolicy.steppedAlertsEnabled ->
                                            "Stepped ${speedAlertPolicy.step1WarningKmh}/${speedAlertPolicy.step2AlertKmh}/${speedAlertPolicy.step3CriticalKmh} km/h"
                                        else -> "Limit ${speedAlertPolicy.step2AlertKmh} km/h"
                                    }
                                    Text(
                                        text = if (activeFieldStaff.isEmpty()) {
                                            "No active shifts • $alertPolicyTag • $pendingApprovalsCount pending approval"
                                        } else {
                                            "${activeFieldStaff.size} live • Top ${"%.0f".format(Locale.US, maxLiveSpd)} km/h • +${"%.1f".format(Locale.US, totalLiveGpsKm)} km • $alertPolicyTag"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (hasOverspeedStaff) StatusRed else OnNavyContainer.copy(alpha = 0.9f)
                                    )
                                }
                            }
                            StatusBadge(
                                text = when {
                                    hasOverspeedStaff -> "SPEED ALERT"
                                    pendingApprovalsCount > 0 -> "$pendingApprovalsCount APPROVE"
                                    else -> "${activeFieldStaff.size} LIVE"
                                }
                            )
                        }
                        if (activeFieldStaff.isNotEmpty()) {
                            activeFieldStaff.take(4).forEach { rec ->
                                val totalOdo = rec.startOdometerKm.toDouble() + rec.gpsDistanceKm
                                val elapsedMs = if (rec.checkInTimeMs > 0L) (nowMs - rec.checkInTimeMs).coerceAtLeast(0L) else 0L
                                val isOver = speedAlertPolicy.isAlertEnabledFor(rec.userId) &&
                                    rec.lastSpeedKmh > speedAlertPolicy.step2AlertKmh
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = IndianWhite,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onTrackEmployeeLocation(rec.userId) }
                                        .testTag("overview_track_employee_${rec.userId}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 48.dp)
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.MyLocation,
                                                contentDescription = "Track ${rec.employeeName} location",
                                                tint = IndianGreen,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "${rec.employeeName} • ${formatShiftDuration(elapsedMs)}/10h",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isOver) StatusRed else NavyBlue,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Text(
                                            text = "${"%.1f".format(Locale.US, rec.lastSpeedKmh)} km/h • Odo ${"%.1f".format(Locale.US, totalOdo)} km",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isOver) StatusRed else IndianGreen
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else if (role == UserRole.STAFF) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (openCheckIn != null) IndianGreenContainer else SaffronContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenModule(AppModule.ATTENDANCE) }
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (openCheckIn != null) Icons.Default.CheckCircle else Icons.Default.Schedule,
                            contentDescription = null,
                            tint = if (openCheckIn != null) IndianGreen else OnSaffronContainer,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val elapsedMs = if (openCheckIn != null && openCheckIn.checkInTimeMs > 0L) {
                                (nowMs - openCheckIn.checkInTimeMs).coerceAtLeast(0L)
                            } else 0L
                            Text(
                                text = if (openCheckIn != null) {
                                    "Shift Active (${formatShiftDuration(elapsedMs)} • Auto Out 9 PM)"
                                } else {
                                    "Ready to Check In"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (openCheckIn != null) OnIndianGreenContainer else OnSaffronContainer
                            )
                            val liveTripKm = if (openCheckIn != null && liveTelemetry.hasGpsFix) {
                                maxOf(openCheckIn.gpsDistanceKm, liveTelemetry.gpsTripDistanceKm)
                            } else openCheckIn?.gpsDistanceKm ?: 0.0
                            val liveSpeedKmh = if (openCheckIn != null && liveTelemetry.hasGpsFix) {
                                liveTelemetry.currentSpeedKmh
                            } else openCheckIn?.lastSpeedKmh ?: 0.0
                            val isOverspeed = liveSpeedKmh > OVERSPEED_THRESHOLD_KMH
                            Text(
                                text = if (openCheckIn != null) {
                                    "Checked in at ${openCheckIn.checkInAddress} • GPS +${"%.2f".format(Locale.US, liveTripKm)} km • ${"%.0f".format(Locale.US, liveSpeedKmh)} km/h" +
                                        if (isOverspeed) " (OVERSPEED >60!)" else " • Auto Out 9:00 PM"
                                } else {
                                    "Check in before 1:00 PM (auto absent at 13:00) • Auto check-out at 9:00 PM daily"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = when {
                                    openCheckIn != null && isOverspeed -> StatusRed
                                    openCheckIn != null -> OnIndianGreenContainer
                                    else -> OnSaffronContainer
                                }
                            )
                        }
                        FilledTonalButton(
                            onClick = { onOpenModule(AppModule.ATTENDANCE) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("staff_quick_attendance_button")
                        ) {
                            Text(if (openCheckIn != null) "Check Out" else "Check In")
                        }
                    }
                }
            }

            item {
                Box(modifier = Modifier.fillMaxWidth().testTag("staff_overview_odometer_card")) {
                    ActiveGpsOdometerCard(
                        activeShift = openCheckIn,
                        liveTelemetry = liveTelemetry,
                        onRequestLocationPermission = onRequestLocationPermission,
                        nowMs = nowMs,
                        speedAlertPolicy = speedAlertPolicy,
                        showBackgroundGuardToggle = true,
                        standaloneSpeedGuardEnabled = standaloneSpeedGuardEnabled,
                        onToggleStandaloneSpeedGuard = onToggleStandaloneSpeedGuard
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricCard(
                            title = "Open Ticket Pool",
                            value = (unassignedService.size + unassignedLegacy.size).toString(),
                            icon = Icons.Default.NotificationsActive,
                            accentColor = StatusRed,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("staff_metric_open_tickets"),
                            onClick = {
                                onOpenModule(
                                    if (unassignedService.isNotEmpty() || serviceTickets.isNotEmpty()) {
                                        AppModule.SERVICE_DESK
                                    } else {
                                        AppModule.TICKETS
                                    }
                                )
                            }
                        )
                        MetricCard(
                            title = "My Active Jobs",
                            value = staffMyActiveJobs.toString(),
                            icon = Icons.Default.ConfirmationNumber,
                            accentColor = Saffron,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("staff_metric_my_jobs"),
                            onClick = { onOpenModule(AppModule.TICKETS) }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricCard(
                            title = "Today's Attendance",
                            value = staffTodayAttendance.toString(),
                            icon = Icons.Default.HowToReg,
                            accentColor = IndianGreen,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("staff_metric_today_attendance"),
                            onClick = { onOpenModule(AppModule.ATTENDANCE) }
                        )
                        MetricCard(
                            title = "Duty Reminders",
                            value = "Daily",
                            icon = Icons.Default.Alarm,
                            accentColor = NavyBlue,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("staff_metric_reminders"),
                            onClick = { onOpenModule(AppModule.REMINDERS) }
                        )
                    }
                }
            }
        } else {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.QrCode2,
                            contentDescription = null,
                            tint = NavyBlue,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Customer Service & QR Access",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${tickets.count { it.status != "COMPLETED" }} active tickets • Pass ${profile.employeeId}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(
                            onClick = { onOpenModule(AppModule.QR_ACCESS) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("customer_open_qr_button")
                        ) {
                            Text("Show QR")
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = IndianGreenContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Raise Service Ticket via WhatsApp Business",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = OnIndianGreenContainer
                        )
                        Text(
                            text = "Submit a service ticket directly with WhatsApp Business, share Ticket QR, or scan your Router/Customer pass.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = OnIndianGreenContainer
                        )
                        Button(
                            onClick = { onOpenModule(AppModule.WHATSAPP_BUSINESS_TICKET) },
                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("customer_whatsapp_business_ticket_button")
                        ) {
                            Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Raise Service Ticket (WhatsApp Business)", fontWeight = FontWeight.Bold)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            FilledTonalButton(
                                onClick = { showWhatsAppTicketQrDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("customer_whatsapp_qr_ticket_button")
                            ) {
                                Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("WA Business QR", fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = { showQrScannerDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = NavyBlue, contentColor = IndianWhite),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("customer_scan_qr_ticket_button")
                            ) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Scan QR", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth().testTag("overview_web_ticket_status_qr_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Customer Web Ticket & Ticket Status QR",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = NavyBlue
                        )
                        Text(
                            text = "Open the web ticket form or check your live ticket status via Mobile OTP & QR.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    DomainAppLinkRouter.openUrlInBrowser(context, DomainAppLinkRouter.CUSTOMER_WEB_TICKET_URL)
                                        .onFailure { onFeedback(it.message ?: "Unable to open browser.") }
                                },
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("overview_web_ticket_portal_button")
                            ) {
                                Text("Web Ticket", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            FilledTonalButton(
                                onClick = {
                                    DomainAppLinkRouter.openUrlInBrowser(context, DomainAppLinkRouter.CUSTOMER_TICKET_STATUS_QR_URL)
                                        .onFailure { onFeedback(it.message ?: "Unable to open browser.") }
                                },
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("overview_ticket_status_portal_button")
                            ) {
                                Text("Check Status", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = { onOpenModule(AppModule.DOMAIN_APK_ACCESS) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("overview_domain_qr_access_button")
                ) {
                    Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Access App & APK via QR (tickets.anamnetworks.com)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if ((role == UserRole.ADMIN || role == UserRole.STAFF) && (unassignedService.isNotEmpty() || unassignedLegacy.isNotEmpty())) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Open Raised Tickets (All Staff Pool)",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    StatusBadge(text = "${unassignedService.size + unassignedLegacy.size} OPEN")
                }
            }

            items(unassignedService.take(6), key = { "svc_pool_${it.id}" }) { ticket ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("overview_open_service_ticket_${ticket.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${ticket.ticketNumber.ifBlank { "HEN-TICKET" }} • ${ticket.category}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${ticket.customerName.ifBlank { "Subscriber" }} • ${ticket.address.ifBlank { "Customer premises" }}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            StatusBadge(text = ticket.priority)
                        }
                        if (ticket.description.isNotBlank()) {
                            Text(
                                text = ticket.description,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (role == UserRole.STAFF) {
                                Button(
                                    onClick = { onClaimServiceTicket(ticket) },
                                    enabled = !isSubmitting,
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("overview_claim_service_${ticket.id}")
                                ) {
                                    Icon(Icons.Default.PanToolAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Self Assign", fontWeight = FontWeight.Bold)
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = { onOpenModule(AppModule.SERVICE_DESK) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Open Service Desk")
                                }
                            }
                        }
                    }
                }
            }

            items(unassignedLegacy.take(6), key = { "leg_pool_${it.id}" }) { ticket ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("overview_open_legacy_ticket_${ticket.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ticket.title.ifBlank { ticket.category },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${ticket.customerName.ifBlank { "Customer" }} • ${ticket.locationLabel.ifBlank { "Field location" }}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            StatusBadge(text = ticket.priority)
                        }
                        if (ticket.description.isNotBlank()) {
                            Text(
                                text = ticket.description,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (role == UserRole.STAFF) {
                            Button(
                                onClick = { onClaimLegacyTicket(ticket.id) },
                                enabled = !isSubmitting,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("overview_claim_legacy_${ticket.id}")
                            ) {
                                Icon(Icons.Default.PanToolAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Self Assign Ticket", fontWeight = FontWeight.Bold)
                            }
                        } else {
                            FilledTonalButton(
                                onClick = { onOpenModule(AppModule.TICKETS) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Open Tickets Queue")
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Operations Modules",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        items(availableModules, key = { it.name }) { module ->
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenModule(module) }
                    .testTag(module.tag)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 64.dp)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = module.icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = module.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = module.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Open ${module.title}",
                        tint = IndianGreen
                    )
                }
            }
        }
    }
}

@Composable
private fun DashboardCustomerComplaintsCard(
    serviceTickets: List<CustomerServiceTicket>,
    serviceTicketsError: String?,
    onOpenServiceDesk: () -> Unit
) {
    val closedStatuses = remember { setOf("CLOSED", "COMPLETED", "RESOLVED") }
    val openTickets = remember(serviceTickets) {
        serviceTickets.filter { it.status.trim().uppercase(Locale.US) !in closedStatuses }
    }
    val webCount = remember(serviceTickets) {
        serviceTickets.count {
            it.sourceChannel.equals("WEB_PORTAL", true) ||
                it.sourceChannel.equals("CUSTOMER_QR_PORTAL", true)
        }
    }
    val apkCount = remember(serviceTickets) {
        serviceTickets.count { it.sourceChannel.equals("APK", true) || it.sourceChannel.isBlank() }
    }
    val waCount = remember(serviceTickets) {
        serviceTickets.count { it.sourceChannel.equals("WHATSAPP", true) }
    }
    val unassignedCount = remember(openTickets) {
        openTickets.count { it.assignedStaffUid.isBlank() }
    }
    val previewTickets = remember(openTickets, serviceTickets) {
        (if (openTickets.isNotEmpty()) openTickets else serviceTickets).take(5)
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("overview_customer_complaints_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.SupportAgent,
                        contentDescription = "Customer complaints",
                        tint = NavyBlue,
                        modifier = Modifier.size(24.dp)
                    )
                    Column {
                        Text(
                            text = "Customer Complaints (Web & APK)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = NavyBlue
                        )
                        Text(
                            text = "${openTickets.size} Open • ${serviceTickets.size} Total • $unassignedCount Unassigned",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(
                    onClick = onOpenServiceDesk,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("overview_complaints_view_all_btn")
                ) {
                    Text("View All")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Triple("Web", webCount, NavyBlue),
                    Triple("APK", apkCount, IndianGreen),
                    Triple("WhatsApp", waCount, Saffron)
                ).forEach { (label, count, accent) ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = accent.copy(alpha = 0.12f),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = count.toString(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = accent
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (!serviceTicketsError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Complaints load error: $serviceTicketsError",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            } else if (previewTickets.isEmpty()) {
                Text(
                    text = "No web or APK customer complaints recorded yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                previewTickets.forEach { t ->
                    val channelShort = when (t.sourceChannel.uppercase(Locale.US)) {
                        "WEB_PORTAL" -> "WEB"
                        "CUSTOMER_QR_PORTAL" -> "WEB QR"
                        "WHATSAPP" -> "WA"
                        "EMAIL" -> "EMAIL"
                        else -> "APK"
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenServiceDesk)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${t.ticketNumber.ifBlank { t.id.take(8) }} • ${t.customerName.ifBlank { "Customer" }}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${t.category}${if (t.address.isNotBlank()) " • ${t.address}" else ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                StatusBadge(text = channelShort)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = t.status,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

