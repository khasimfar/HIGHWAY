package com.example.ui.modules

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.AttendanceRecord
import com.example.data.DailySalaryDayStatus
import com.example.data.StaffRegistryEntry
import com.example.data.StaffSalaryDefaults
import com.example.data.UserProfile
import com.example.ui.theme.EmptyStateView
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.IndianGreenContainer
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.OnIndianGreenContainer
import com.example.ui.theme.OnSaffronContainer
import com.example.ui.theme.SaffronContainer
import com.example.ui.theme.StatusBadge
import com.example.ui.theme.StatusRed
import com.example.ui.theme.StatusRedContainer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private sealed interface PendingEmployeeRemoval {
    data class Registry(val entry: StaffRegistryEntry) : PendingEmployeeRemoval
    data class DirectoryUser(val user: UserProfile) : PendingEmployeeRemoval
}

@Composable
fun StaffManagementScreen(
    staffRegistry: List<StaffRegistryEntry>,
    users: List<UserProfile>,
    isSubmitting: Boolean,
    onRegisterStaff: (email: String, name: String, phone: String, empId: String, dept: String) -> Unit,
    onToggleRegistryActive: (email: String, active: Boolean) -> Unit,
    onToggleUserActive: (uid: String, active: Boolean) -> Unit,
    onRemoveStaffInvite: (email: String, claimedUid: String) -> Unit,
    onRemoveUser: (uid: String, email: String) -> Unit,
    onTrackEmployeeLocation: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    onRegisterStaffWithTemp: ((
        email: String,
        name: String,
        phone: String,
        empId: String,
        dept: String,
        isTemporary: Boolean,
        tempDurationHours: Int,
        tempSessionLabel: String
    ) -> Unit)? = null,
    onSetTempLoginState: ((
        email: String,
        claimedUid: String,
        enableLogin: Boolean,
        durationHours: Int,
        sessionLabel: String
    ) -> Unit)? = null,
    onLogoutAllTempStaff: (() -> Unit)? = null,
    attendance: List<AttendanceRecord> = emptyList(),
    onAssignEmployeeRole: ((user: UserProfile, targetRoleKey: String, tempDurationHours: Int) -> Unit)? = null
) {
    var email by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var employeeId by remember { mutableStateOf("") }
    var department by remember { mutableStateOf("Fiber Splicing") }
    var isTemporaryStaff by remember { mutableStateOf(false) }
    var tempDurationHours by remember { mutableIntStateOf(8) }
    var localError by remember { mutableStateOf<String?>(null) }
    var pendingRemoval by remember { mutableStateOf<PendingEmployeeRemoval?>(null) }
    val currentMonthKey = remember { SimpleDateFormat("yyyy-MM", Locale.US).format(Date()) }
    var selectedAttendanceMonth by remember { mutableStateOf(currentMonthKey) }
    val todayKey = remember { StaffSalaryDefaults.currentTodayKey() }
    val currentHour = remember { StaffSalaryDefaults.currentHourOfDay() }
    val (daysInSelectedMonth, _) = remember(selectedAttendanceMonth) {
        workingDaysForMonthKey(selectedAttendanceMonth)
    }

    fun shiftAttMonth(monthKey: String, deltaMonths: Int): String {
        val parts = monthKey.trim().split("-")
        val cal = Calendar.getInstance()
        val year = parts.getOrNull(0)?.toIntOrNull() ?: cal.get(Calendar.YEAR)
        val monthZero = ((parts.getOrNull(1)?.toIntOrNull() ?: (cal.get(Calendar.MONTH) + 1)) - 1).coerceIn(0, 11)
        cal.set(year, monthZero, 1)
        cal.add(Calendar.MONTH, deltaMonths)
        return SimpleDateFormat("yyyy-MM", Locale.US).format(cal.time)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.PersonAdd, contentDescription = null, tint = NavyBlue)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Add Employee (Authorize Gmail)",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Text(
                        text = "Staff & Accounts login is restricted to Admin-authorized @gmail.com IDs only. Set Department to \"Accounts\" to grant Accounts portal access, or choose another department for field Staff access.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it; localError = null },
                        label = { Text("Authorized Gmail ID (@gmail.com)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("staff_email_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it; localError = null },
                            label = { Text("Full Name") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("staff_name_input")
                        )
                        OutlinedTextField(
                            value = employeeId,
                            onValueChange = { employeeId = it; localError = null },
                            label = { Text("Emp ID (EMP-101)") },
                            singleLine = true,
                            modifier = Modifier.weight(0.8f).testTag("staff_emp_id_input")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("Phone") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("staff_phone_input")
                        )
                        OutlinedTextField(
                            value = department,
                            onValueChange = { department = it },
                            label = { Text("Department") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("staff_dept_input")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("Fiber Splicing", "Accounts", "CCTV").forEach { deptOption ->
                            FilterChip(
                                selected = department.equals(deptOption, ignoreCase = true),
                                onClick = { department = deptOption },
                                label = { Text(deptOption) },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("staff_dept_chip_${deptOption.lowercase().replace(' ', '_')}")
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Temporary Staff Login",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = NavyBlue
                            )
                            Text(
                                text = "Auto-expires & Admin can log in / log out anytime.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isTemporaryStaff,
                            onCheckedChange = { isTemporaryStaff = it },
                            modifier = Modifier.testTag("temp_staff_create_switch")
                        )
                    }
                    if (isTemporaryStaff) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(2, 4, 8, 12, 24).forEach { hrs ->
                                FilterChip(
                                    selected = tempDurationHours == hrs,
                                    onClick = { tempDurationHours = hrs },
                                    label = { Text("${hrs}h") },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("temp_duration_${hrs}h")
                                )
                            }
                        }
                    }
                    if (localError != null) {
                        Text(
                            text = localError ?: "",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Button(
                        onClick = {
                            val cleanEmail = email.trim().lowercase()
                            val isValidGmail = cleanEmail.matches(Regex("^[a-z0-9_.+\\-]+@gmail\\.com$"))
                            if (!isValidGmail || name.isBlank() || employeeId.trim().length < 2) {
                                localError = "Enter a valid @gmail.com ID, full name, and Employee ID (2+ chars)."
                            } else {
                                if (onRegisterStaffWithTemp != null) {
                                    onRegisterStaffWithTemp(
                                        email, name, phone, employeeId, department,
                                        isTemporaryStaff, tempDurationHours,
                                        if (isTemporaryStaff) "${tempDurationHours}h Temp Login" else ""
                                    )
                                } else {
                                    onRegisterStaff(email, name, phone, employeeId, department)
                                }
                                email = ""
                                name = ""
                                phone = ""
                                employeeId = ""
                                isTemporaryStaff = false
                            }
                        },
                        enabled = !isSubmitting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("authorize_staff_button")
                    ) {
                        Text(if (isTemporaryStaff) "Add Temporary Staff (${tempDurationHours}h)" else "Add Employee")
                    }
                }
            }
        }

        val tempEntries = staffRegistry.filter { it.isTemporary }
        val tempActiveUsers = users.filter { it.isTemporary && it.role != "ADMIN" }
        if (tempEntries.isNotEmpty() || tempActiveUsers.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth().testTag("temp_staff_control_card")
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
                                    text = "Temporary Staff Login / Logout",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyBlue
                                )
                                val loggedInCount = tempEntries.count { it.isTempAccessCurrentlyValid() }
                                Text(
                                    text = "$loggedInCount active temporary session(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IndianGreen
                                )
                            }
                            if (onLogoutAllTempStaff != null) {
                                OutlinedButton(
                                    onClick = onLogoutAllTempStaff,
                                    enabled = !isSubmitting,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("logout_all_temp_staff_button")
                                ) {
                                    Text("Logout All")
                                }
                            }
                        }
                        tempEntries.forEach { entry ->
                            val isLoggedIn = entry.isTempAccessCurrentlyValid()
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                "${entry.name} (${entry.employeeId})",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                entry.email,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        StatusBadge(text = if (isLoggedIn) "TEMP ON" else "LOGGED OUT")
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                onSetTempLoginState?.invoke(
                                                    entry.email, entry.claimedUid, true, tempDurationHours, "${tempDurationHours}h Temp Login"
                                                )
                                            },
                                            enabled = !isSubmitting && onSetTempLoginState != null,
                                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("temp_login_enable_${entry.employeeId}")
                                        ) { Text("Login (${tempDurationHours}h)") }
                                        OutlinedButton(
                                            onClick = {
                                                onSetTempLoginState?.invoke(
                                                    entry.email, entry.claimedUid, false, 0, "Logged out by Admin"
                                                )
                                            },
                                            enabled = !isSubmitting && onSetTempLoginState != null,
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("temp_logout_disable_${entry.employeeId}")
                                        ) { Text("Logout Temp") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Staff Authorization Registry (${staffRegistry.size})",
                style = MaterialTheme.typography.titleLarge
            )
        }

        if (staffRegistry.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Default.VerifiedUser,
                    title = "No Staff Pre-Authorized",
                    subtitle = "Add your field technicians above to grant role-isolated Staff access."
                )
            }
        } else {
            items(staffRegistry, key = { it.email }) { entry ->
                val canTrack = entry.claimedUid.isNotBlank()
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (canTrack) {
                                        Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .clickable { onTrackEmployeeLocation(entry.claimedUid) }
                                            .testTag("registry_track_employee_${entry.employeeId}")
                                    } else Modifier
                                ),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = entry.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (canTrack) NavyBlue else MaterialTheme.colorScheme.onSurface
                                )
                                if (canTrack) {
                                    Icon(
                                        imageVector = Icons.Default.MyLocation,
                                        contentDescription = "Track ${entry.name} location",
                                        tint = IndianGreen,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                StatusBadge(text = if (canTrack) "CLAIMED" else "INVITED")
                                if (entry.isTemporary) {
                                    StatusBadge(text = if (entry.isTempAccessCurrentlyValid()) "TEMP" else "TEMP OFF")
                                }
                            }
                            Text(entry.email, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${entry.employeeId} • ${entry.department}" + if (canTrack) " • Tap name to track GPS" else "",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = entry.active,
                            onCheckedChange = { onToggleRegistryActive(entry.email, it) },
                            modifier = Modifier.testTag("toggle_registry_${entry.employeeId}")
                        )
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            onClick = { pendingRemoval = PendingEmployeeRemoval.Registry(entry) },
                            enabled = !isSubmitting,
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("remove_registry_${entry.employeeId}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Remove ${entry.name}",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Activated Directory & Roles (${users.size})",
                    style = MaterialTheme.typography.titleLarge
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { selectedAttendanceMonth = shiftAttMonth(selectedAttendanceMonth, -1) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("staff_att_prev_month")
                    ) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "Previous month")
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(
                                text = "Attendance Month: $selectedAttendanceMonth",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = NavyBlue
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { selectedAttendanceMonth = shiftAttMonth(selectedAttendanceMonth, 1) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("staff_att_next_month")
                    ) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "Next month")
                    }
                }
            }
        }

        items(users, key = { it.userId }) { user ->
            val canTrack = user.role != "ADMIN"
            val userMonthEntries = remember(attendance, user.userId, selectedAttendanceMonth, daysInSelectedMonth, todayKey, currentHour) {
                StaffSalaryDefaults.buildDailySalaryEntries(
                    monthKey = selectedAttendanceMonth,
                    daysInMonth = daysInSelectedMonth,
                    staffAttendance = attendance.filter { it.userId == user.userId && it.dateKey.startsWith(selectedAttendanceMonth) },
                    dailyRateInr = 0.0,
                    todayKey = todayKey,
                    currentHourOfDay = currentHour
                )
            }
            val presentDays = userMonthEntries.count { it.status == DailySalaryDayStatus.PRESENT }
            val halfDays = userMonthEntries.count { it.status == DailySalaryDayStatus.HALF_DAY }
            val absentDays = userMonthEntries.count { it.status == DailySalaryDayStatus.ABSENT }
            val activeRoleKey = when {
                user.role == "ACCOUNTS" -> "ACCOUNTS"
                user.isTemporary -> "TEMP_STAFF"
                else -> "STAFF"
            }

            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (canTrack) {
                                        Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .clickable { onTrackEmployeeLocation(user.userId) }
                                            .testTag("directory_track_employee_${user.userId}")
                                    } else Modifier
                                ),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = user.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (canTrack) NavyBlue else MaterialTheme.colorScheme.onSurface
                                )
                                if (canTrack) {
                                    Icon(
                                        imageVector = Icons.Default.MyLocation,
                                        contentDescription = "Track ${user.name} location",
                                        tint = IndianGreen,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                StatusBadge(text = if (user.isTemporary && user.role == "STAFF") "TEMP STAFF" else user.role)
                                if (user.isTemporary) {
                                    StatusBadge(text = if (user.isTempAccessCurrentlyValid()) "TEMP ON" else "TEMP OFF")
                                }
                            }
                            Text(user.email, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${user.employeeId} • ${if (user.active) "Active" else "Suspended"}" +
                                    if (canTrack) " • Tap name to track GPS" else "",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (user.active) IndianGreen else MaterialTheme.colorScheme.error
                            )
                        }
                        if (user.role != "ADMIN") {
                            Switch(
                                checked = user.active,
                                onCheckedChange = { onToggleUserActive(user.userId, it) },
                                modifier = Modifier.testTag("toggle_user_${user.userId}")
                            )
                            Spacer(Modifier.width(4.dp))
                            IconButton(
                                onClick = { pendingRemoval = PendingEmployeeRemoval.DirectoryUser(user) },
                                enabled = !isSubmitting,
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .testTag("remove_user_${user.userId}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Remove ${user.name}",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    // Monthly Attendance summary row
                    if (user.role != "CUSTOMER") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(shape = RoundedCornerShape(8.dp), color = IndianGreenContainer, modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Present: $presentDays",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OnIndianGreenContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                            Surface(shape = RoundedCornerShape(8.dp), color = SaffronContainer, modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Half: $halfDays",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OnSaffronContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                            Surface(shape = RoundedCornerShape(8.dp), color = StatusRedContainer, modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Absent: $absentDays",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = StatusRed,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    // Admin Role Change / Assignment Chips (Staff / Temp Staff / Accounts)
                    if (user.role != "ADMIN" && onAssignEmployeeRole != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Assign / Change Role:",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    "STAFF" to "Staff",
                                    "TEMP_STAFF" to "Temp Staff",
                                    "ACCOUNTS" to "Accounts"
                                ).forEach { (roleKey, roleLabel) ->
                                    FilterChip(
                                        selected = activeRoleKey == roleKey,
                                        enabled = !isSubmitting,
                                        onClick = { onAssignEmployeeRole(user, roleKey, tempDurationHours) },
                                        label = { Text(roleLabel, maxLines = 1) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("assign_role_${user.userId}_${roleKey.lowercase(Locale.US)}")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val removal = pendingRemoval
    if (removal != null) {
        val targetName = when (removal) {
            is PendingEmployeeRemoval.Registry -> removal.entry.name
            is PendingEmployeeRemoval.DirectoryUser -> removal.user.name
        }
        val targetDetail = when (removal) {
            is PendingEmployeeRemoval.Registry -> "${removal.entry.email} (${removal.entry.employeeId})"
            is PendingEmployeeRemoval.DirectoryUser -> "${removal.user.email} • ${removal.user.role}"
        }
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text("Remove Employee?") },
            text = {
                Text(
                    "Remove $targetName ($targetDetail)? This revokes Staff login authorization and removes their directory access."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        when (removal) {
                            is PendingEmployeeRemoval.Registry ->
                                onRemoveStaffInvite(removal.entry.email, removal.entry.claimedUid)
                            is PendingEmployeeRemoval.DirectoryUser ->
                                onRemoveUser(removal.user.userId, removal.user.email)
                        }
                        pendingRemoval = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_remove_employee_button")
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoval = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}
