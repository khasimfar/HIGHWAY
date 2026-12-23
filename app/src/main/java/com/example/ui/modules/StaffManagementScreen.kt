package com.example.ui.modules

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import com.example.data.StaffRegistryEntry
import com.example.data.UserProfile
import com.example.ui.theme.EmptyStateView
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.StatusBadge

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
    modifier: Modifier = Modifier
) {
    var email by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var employeeId by remember { mutableStateOf("") }
    var department by remember { mutableStateOf("Fiber Splicing") }
    var localError by remember { mutableStateOf<String?>(null) }
    var pendingRemoval by remember { mutableStateOf<PendingEmployeeRemoval?>(null) }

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
                                onRegisterStaff(email, name, phone, employeeId, department)
                                email = ""
                                name = ""
                                phone = ""
                                employeeId = ""
                            }
                        },
                        enabled = !isSubmitting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("authorize_staff_button")
                    ) {
                        Text("Add Employee")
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
            Text(
                text = "Activated Directory (${users.size})",
                style = MaterialTheme.typography.titleLarge
            )
        }

        items(users, key = { it.userId }) { user ->
            val canTrack = user.role != "ADMIN"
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
                            StatusBadge(text = user.role)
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
