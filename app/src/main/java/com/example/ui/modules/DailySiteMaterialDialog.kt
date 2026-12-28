package com.example.ui.modules

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.*
import com.example.ui.theme.*
import java.util.Locale

@Composable
fun DailySiteMaterialDialog(
    ticket: CustomerServiceTicket,
    products: List<BusinessProduct>,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (DailySiteMaterialEntry) -> Unit,
    onFeedback: (String) -> Unit
) {
    val existingEntries = remember(ticket.dailyWorkLogs) {
        DailySiteMaterialHelper.parseTicketMaterialLogs(ticket)
    }
    var dateKey by remember(ticket.id) { mutableStateOf(todayIstDateKey()) }
    var usedItems by remember(ticket.id) { mutableStateOf<List<SiteMaterialLine>>(emptyList()) }
    var pendingItems by remember(ticket.id) {
        mutableStateOf(DailySiteMaterialHelper.latestPendingMaterials(existingEntries))
    }
    var note by remember(ticket.id) { mutableStateOf("") }

    // Input fields for adding a Used Material line
    var usedName by remember { mutableStateOf("") }
    var usedQty by remember { mutableStateOf("1") }
    var usedUnit by remember { mutableStateOf("Nos") }
    var usedRate by remember { mutableStateOf("") }

    // Input fields for adding a Pending Material line
    var pendingName by remember { mutableStateOf("") }
    var pendingQty by remember { mutableStateOf("1") }
    var pendingUnit by remember { mutableStateOf("Nos") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
                .heightIn(max = 780.dp)
                .testTag("daily_site_material_dialog")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Surface(color = NavyBlue) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.Inventory2, contentDescription = "Daily Site Material", tint = Saffron)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Daily Site Material Update",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = IndianWhite
                            )
                            Text(
                                text = "${ticket.ticketNumber} • ${ticket.customerName} (${ticket.category})",
                                style = MaterialTheme.typography.labelSmall,
                                color = Saffron
                            )
                        }
                    }
                }
                TricolourAccentBar(height = 3.dp)

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = dateKey,
                        onValueChange = { dateKey = it },
                        label = { Text("Date (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("daily_material_date_input")
                    )

                    // Quick product chips for CCTV / Fiber materials
                    if (products.isNotEmpty()) {
                        Text(
                            text = "Quick Add to Used Today",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = NavyBlue
                        )
                        products.take(8).chunked(2).forEach { pair ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                pair.forEach { prod ->
                                    AssistChip(
                                        onClick = {
                                            usedItems = usedItems + SiteMaterialLine(
                                                name = prod.name,
                                                qty = 1.0,
                                                unit = prod.unit.ifBlank { "Nos" },
                                                rate = prod.sellingPrice
                                            )
                                        },
                                        label = { Text("+ ${prod.name}", maxLines = 1) },
                                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    // SECTION 1: Material Used Today
                    Text(
                        text = "1. Material Used Today on Site",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = IndianGreen
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = usedName,
                            onValueChange = { usedName = it },
                            label = { Text("Item Name") },
                            singleLine = true,
                            modifier = Modifier.weight(1.4f).testTag("daily_used_name_input")
                        )
                        OutlinedTextField(
                            value = usedQty,
                            onValueChange = { usedQty = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("Qty") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(0.6f)
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = usedUnit,
                            onValueChange = { usedUnit = it },
                            label = { Text("Unit") },
                            singleLine = true,
                            modifier = Modifier.weight(0.7f)
                        )
                        OutlinedTextField(
                            value = usedRate,
                            onValueChange = { usedRate = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("Rate (₹)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(0.9f)
                        )
                        Button(
                            onClick = {
                                val nm = usedName.trim()
                                val q = usedQty.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 1.0
                                val r = usedRate.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                                if (nm.length >= 2) {
                                    usedItems = usedItems + SiteMaterialLine(nm, q, usedUnit.trim().ifBlank { "Nos" }, r)
                                    usedName = ""
                                    usedQty = "1"
                                    usedRate = ""
                                }
                            },
                            enabled = usedName.trim().length >= 2,
                            colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("daily_add_used_btn")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("Used")
                        }
                    }
                    usedItems.forEachIndexed { idx, line ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = IndianGreenContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${line.name} • ${String.format(Locale.US, "%.1f", line.qty)} ${line.unit}" +
                                        if (line.rate > 0.0) " @ ₹${String.format(Locale.US, "%.0f", line.rate)}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OnIndianGreenContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { usedItems = usedItems.filterIndexed { i, _ -> i != idx } },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove used item", tint = StatusRed)
                                }
                            }
                        }
                    }

                    HorizontalDivider()

                    // SECTION 2: Pending Material on Site
                    Text(
                        text = "2. Pending Material Still Needed on Site",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = StatusRed
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = pendingName,
                            onValueChange = { pendingName = it },
                            label = { Text("Pending Item") },
                            singleLine = true,
                            modifier = Modifier.weight(1.4f).testTag("daily_pending_name_input")
                        )
                        OutlinedTextField(
                            value = pendingQty,
                            onValueChange = { pendingQty = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("Qty") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(0.55f)
                        )
                        OutlinedTextField(
                            value = pendingUnit,
                            onValueChange = { pendingUnit = it },
                            label = { Text("Unit") },
                            singleLine = true,
                            modifier = Modifier.weight(0.65f)
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val nm = pendingName.trim()
                            val q = pendingQty.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 1.0
                            if (nm.length >= 2) {
                                pendingItems = pendingItems + SiteMaterialLine(nm, q, pendingUnit.trim().ifBlank { "Nos" }, 0.0)
                                pendingName = ""
                                pendingQty = "1"
                            }
                        },
                        enabled = pendingName.trim().length >= 2,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("daily_add_pending_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add Pending Material")
                    }
                    pendingItems.forEachIndexed { idx, line ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = StatusRedContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Pending: ${line.name} • ${String.format(Locale.US, "%.1f", line.qty)} ${line.unit}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusRed,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { pendingItems = pendingItems.filterIndexed { i, _ -> i != idx } },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove pending item", tint = StatusRed)
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Daily Site Work Note (No photos needed)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("daily_material_note_input")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) { Text("Cancel") }
                    Button(
                        onClick = {
                            if (usedItems.isEmpty() && pendingItems.isEmpty() && note.isBlank()) {
                                onFeedback("Add at least one used item, pending material, or work note.")
                            } else {
                                onSave(
                                    DailySiteMaterialEntry(
                                        dateKey = dateKey.trim().ifBlank { todayIstDateKey() },
                                        usedItems = usedItems,
                                        pendingItems = pendingItems,
                                        note = note.trim()
                                    )
                                )
                                onDismiss()
                            }
                        },
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = NavyBlue, contentColor = IndianWhite),
                        modifier = Modifier.weight(1.3f).defaultMinSize(minHeight = 48.dp).testTag("daily_material_save_btn")
                    ) {
                        Text("Save Daily Update")
                    }
                }
            }
        }
    }
}
