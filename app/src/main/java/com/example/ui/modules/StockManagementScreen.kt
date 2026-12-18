package com.example.ui.modules

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.StockAlert
import com.example.data.StockCalculator
import com.example.data.StockDashboardSummary
import com.example.data.StockDefaultShops
import com.example.data.StockProduct
import com.example.data.StockSubScreen
import com.example.data.StockTransaction
import com.example.data.StockTxnType
import com.example.data.UserProfile
import com.example.ui.dashboard.StockViewModel
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun StockManagementScreen(
    stockViewModel: StockViewModel,
    profile: UserProfile,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isAdmin = profile.role == "ADMIN"
    val products by stockViewModel.products.collectAsStateWithLifecycle()
    val transactions by stockViewModel.transactions.collectAsStateWithLifecycle()
    val categories by stockViewModel.categories.collectAsStateWithLifecycle()
    val suppliers by stockViewModel.suppliers.collectAsStateWithLifecycle()
    val activeAlerts by stockViewModel.activeAlerts.collectAsStateWithLifecycle()
    val summary by stockViewModel.summary.collectAsStateWithLifecycle()
    val officeFilter by stockViewModel.selectedOfficeId.collectAsStateWithLifecycle()
    val activeSub by stockViewModel.activeSubScreen.collectAsStateWithLifecycle()
    val editingId by stockViewModel.editingProductId.collectAsStateWithLifecycle()
    val busy by stockViewModel.busy.collectAsStateWithLifecycle()
    val feedback by stockViewModel.feedback.collectAsStateWithLifecycle()

    var showCategoryDialog by remember { mutableStateOf(false) }
    var showSupplierDialog by remember { mutableStateOf(false) }
    var localBanner by remember { mutableStateOf<String?>(null) }

    BackHandler {
        if (activeSub != StockSubScreen.DASHBOARD) {
            stockViewModel.navigateTo(StockSubScreen.DASHBOARD)
        } else {
            onBack()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 960.dp)
    ) {
        // Header + Sub-navigation Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    if (activeSub != StockSubScreen.DASHBOARD) stockViewModel.navigateTo(StockSubScreen.DASHBOARD)
                    else onBack()
                },
                modifier = Modifier.testTag("stock_back_button")
            ) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    activeSub.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    if (isAdmin) "Admin Full Access • Synced with Billing" else "Staff Stock View & Billing Sync",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (activeAlerts.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        "${activeAlerts.size} Alerts",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // Location Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = officeFilter == "ALL",
                onClick = { stockViewModel.selectOffice("ALL") },
                label = { Text("All Shops") },
                modifier = Modifier.testTag("stock_office_all_chip")
            )
            StockDefaultShops.SHOPS.forEach { (id, label) ->
                FilterChip(
                    selected = officeFilter == id,
                    onClick = { stockViewModel.selectOffice(id) },
                    label = { Text(label) },
                    modifier = Modifier.testTag("stock_office_${id}_chip")
                )
            }
        }

        // Navigation Tabs covering ALL 10 Screens
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val navItems = buildList {
                add(StockSubScreen.DASHBOARD to "Dashboard")
                add(StockSubScreen.STOCK_LIST to "Stock List")
                if (isAdmin) add(StockSubScreen.ADD_ITEM to "Add Item")
                add(StockSubScreen.DAILY_REPORT to "Daily Report")
                add(StockSubScreen.MOVEMENT_HISTORY to "Ledger")
                add(StockSubScreen.LOW_STOCK_REPORT to "Low Stock")
                if (isAdmin) add(StockSubScreen.STOCK_ADJUSTMENT to "Adjust")
                if (isAdmin) add(StockSubScreen.PURCHASE_ENTRY to "Purchase In")
                add(StockSubScreen.DAMAGED_ENTRY to "Damaged")
            }
            navItems.forEach { (screen, label) ->
                FilterChip(
                    selected = activeSub == screen || (activeSub == StockSubScreen.EDIT_ITEM && screen == StockSubScreen.STOCK_LIST),
                    onClick = { stockViewModel.navigateTo(screen) },
                    label = { Text(label) },
                    modifier = Modifier.testTag("stock_tab_${screen.name.lowercase()}")
                )
            }
        }

        val displayFeedback = localBanner ?: feedback
        if (displayFeedback != null) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (displayFeedback.startsWith("Error")) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    }
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(displayFeedback, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        localBanner = null
                        stockViewModel.clearFeedback()
                    }) { Text("OK") }
                }
            }
        }

        when (activeSub) {
            StockSubScreen.DASHBOARD -> StockDashboardContent(
                summary = summary,
                alerts = activeAlerts,
                isAdmin = isAdmin,
                onNavigate = { stockViewModel.navigateTo(it) },
                onResolveAlert = { id -> stockViewModel.resolveAlert(id, "RESOLVED", profile.userId) },
                onOpenCategories = { showCategoryDialog = true },
                onOpenSuppliers = { showSupplierDialog = true }
            )

            StockSubScreen.STOCK_LIST -> StockListContent(
                products = products,
                officeFilter = officeFilter,
                isAdmin = isAdmin,
                lowStockOnly = false,
                onEditItem = { stockViewModel.navigateTo(StockSubScreen.EDIT_ITEM, it.id) },
                onQuickAdd = { stockViewModel.navigateTo(StockSubScreen.ADD_ITEM) }
            )

            StockSubScreen.LOW_STOCK_REPORT -> StockListContent(
                products = products,
                officeFilter = officeFilter,
                isAdmin = isAdmin,
                lowStockOnly = true,
                onEditItem = { stockViewModel.navigateTo(StockSubScreen.EDIT_ITEM, it.id) },
                onQuickAdd = { stockViewModel.navigateTo(StockSubScreen.PURCHASE_ENTRY) }
            )

            StockSubScreen.ADD_ITEM -> StockAddEditItemForm(
                existing = null,
                categories = categories,
                suppliers = suppliers,
                busy = busy,
                defaultOfficeId = officeFilter,
                onSaveNew = { name, sku, bc, hsn, cat, brand, buy, sell, ws, gst, open, min, sup, unit, date, photo, office, neg ->
                    stockViewModel.addProduct(
                        name, sku, bc, hsn, cat, brand, buy, sell, ws, gst,
                        open, min, sup, unit, date, photo, office, neg,
                        profile.userId, profile.name
                    ) { stockViewModel.navigateTo(StockSubScreen.STOCK_LIST) }
                },
                onSaveEdit = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                onCancel = { stockViewModel.navigateTo(StockSubScreen.STOCK_LIST) }
            )

            StockSubScreen.EDIT_ITEM -> {
                val target = products.firstOrNull { it.id == editingId }
                StockAddEditItemForm(
                    existing = target,
                    categories = categories,
                    suppliers = suppliers,
                    busy = busy,
                    defaultOfficeId = officeFilter,
                    onSaveNew = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onSaveEdit = { id, name, sku, bc, hsn, cat, brand, buy, sell, ws, gst, min, sup, unit, photo, neg, delta, office, remarks ->
                        stockViewModel.editProduct(
                            id, name, sku, bc, hsn, cat, brand, buy, sell, ws, gst,
                            min, sup, unit, photo, neg, delta, office, remarks,
                            profile.userId, profile.name
                        ) { stockViewModel.navigateTo(StockSubScreen.STOCK_LIST) }
                    },
                    onCancel = { stockViewModel.navigateTo(StockSubScreen.STOCK_LIST) }
                )
            }

            StockSubScreen.DAILY_REPORT -> StockDailyReportScreen(
                products = products,
                transactions = transactions,
                officeFilter = officeFilter,
                isAdmin = isAdmin,
                onSaveSnapshots = { rows -> stockViewModel.saveDailySnapshots(rows, profile.userId) },
                onMessage = { msg -> localBanner = msg }
            )

            StockSubScreen.MOVEMENT_HISTORY -> StockLedgerContent(
                transactions = transactions,
                officeFilter = officeFilter
            )

            StockSubScreen.STOCK_ADJUSTMENT -> StockTransactionEntryForm(
                modeTitle = "Stock Adjustment & Returns",
                products = products,
                allowedTypes = listOf(
                    StockTxnType.ADJUSTMENT_ADD,
                    StockTxnType.ADJUSTMENT_REDUCE,
                    StockTxnType.SALES_RETURN,
                    StockTxnType.SUPPLIER_RETURN
                ),
                defaultOfficeId = officeFilter,
                busy = busy,
                onSubmit = { pid, office, type, qty, price, ref, sup, rem ->
                    stockViewModel.recordTransaction(
                        productId = pid, officeId = office, txnType = type, quantity = qty,
                        unitPriceOverride = price, referenceNo = ref, supplierNameOverride = sup,
                        remarks = rem, actorUid = profile.userId, actorName = profile.name
                    ) { stockViewModel.navigateTo(StockSubScreen.MOVEMENT_HISTORY) }
                },
                onCancel = { stockViewModel.navigateTo(StockSubScreen.DASHBOARD) }
            )

            StockSubScreen.PURCHASE_ENTRY -> StockTransactionEntryForm(
                modeTitle = "Purchase Stock Entry",
                products = products,
                allowedTypes = listOf(StockTxnType.PURCHASE),
                defaultOfficeId = officeFilter,
                busy = busy,
                onSubmit = { pid, office, type, qty, price, ref, sup, rem ->
                    stockViewModel.recordTransaction(
                        productId = pid, officeId = office, txnType = type, quantity = qty,
                        unitPriceOverride = price, referenceNo = ref, supplierNameOverride = sup,
                        remarks = rem, actorUid = profile.userId, actorName = profile.name
                    ) { stockViewModel.navigateTo(StockSubScreen.MOVEMENT_HISTORY) }
                },
                onCancel = { stockViewModel.navigateTo(StockSubScreen.DASHBOARD) }
            )

            StockSubScreen.DAMAGED_ENTRY -> StockTransactionEntryForm(
                modeTitle = "Damaged Stock & Return Entry",
                products = products,
                allowedTypes = listOf(
                    StockTxnType.DAMAGED,
                    StockTxnType.SALES_RETURN,
                    StockTxnType.SUPPLIER_RETURN
                ),
                defaultOfficeId = officeFilter,
                busy = busy,
                onSubmit = { pid, office, type, qty, price, ref, sup, rem ->
                    stockViewModel.recordTransaction(
                        productId = pid, officeId = office, txnType = type, quantity = qty,
                        unitPriceOverride = price, referenceNo = ref, supplierNameOverride = sup,
                        remarks = rem, actorUid = profile.userId, actorName = profile.name
                    ) { stockViewModel.navigateTo(StockSubScreen.MOVEMENT_HISTORY) }
                },
                onCancel = { stockViewModel.navigateTo(StockSubScreen.DASHBOARD) }
            )
        }
    }

    if (showCategoryDialog) {
        var catName by remember { mutableStateOf("") }
        var catDesc by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCategoryDialog = false },
            title = { Text("Add Stock Category") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = catName, onValueChange = { catName = it }, label = { Text("Category Name") }, singleLine = true)
                    OutlinedTextField(value = catDesc, onValueChange = { catDesc = it }, label = { Text("Description") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    stockViewModel.addCategory(catName, catDesc, profile.userId)
                    showCategoryDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showCategoryDialog = false }) { Text("Close") } }
        )
    }

    if (showSupplierDialog) {
        var supName by remember { mutableStateOf("") }
        var supPhone by remember { mutableStateOf("") }
        var supGstin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSupplierDialog = false },
            title = { Text("Add Supplier") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = supName, onValueChange = { supName = it }, label = { Text("Supplier Name") }, singleLine = true)
                    OutlinedTextField(value = supPhone, onValueChange = { supPhone = it }, label = { Text("Phone") }, singleLine = true)
                    OutlinedTextField(value = supGstin, onValueChange = { supGstin = it }, label = { Text("GSTIN (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    stockViewModel.addSupplier(supName, "", supPhone, "", "", supGstin, profile.userId)
                    showSupplierDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showSupplierDialog = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun StockDashboardContent(
    summary: StockDashboardSummary,
    alerts: List<StockAlert>,
    isAdmin: Boolean,
    onNavigate: (StockSubScreen) -> Unit,
    onResolveAlert: (String) -> Unit,
    onOpenCategories: () -> Unit,
    onOpenSuppliers: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 8 Summary KPI Cards
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    StockKpiCard("Total Items", summary.totalItems.toString(), Modifier.weight(1f))
                    StockKpiCard("Total Stock Qty", StockCalculator.formatQty(summary.totalQuantity), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    StockKpiCard("Purchase Value", "₹${String.format(Locale.US, "%.0f", summary.totalPurchaseValue)}", Modifier.weight(1f))
                    StockKpiCard("Selling Value", "₹${String.format(Locale.US, "%.0f", summary.totalSellingValue)}", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    StockKpiCard("Low Stock", summary.lowStockCount.toString(), Modifier.weight(1f), warn = summary.lowStockCount > 0)
                    StockKpiCard("Out of Stock", summary.outOfStockCount.toString(), Modifier.weight(1f), critical = summary.outOfStockCount > 0)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    StockKpiCard("Today's Stock In", "+${StockCalculator.formatQty(summary.todayStockIn)}", Modifier.weight(1f))
                    StockKpiCard("Today's Stock Out", "-${StockCalculator.formatQty(summary.todayStockOut)}", Modifier.weight(1f))
                }
            }
        }

        // Quick Actions Grid
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Quick Actions", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    StockWrapRow(horizontalSpacing = 8.dp, verticalSpacing = 8.dp) {
                        if (isAdmin) {
                            AssistChip(onClick = { onNavigate(StockSubScreen.ADD_ITEM) }, label = { Text("Add Item") }, leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(16.dp)) })
                            AssistChip(onClick = { onNavigate(StockSubScreen.PURCHASE_ENTRY) }, label = { Text("Purchase Entry") }, leadingIcon = { Icon(Icons.Default.ShoppingCart, null, Modifier.size(16.dp)) })
                            AssistChip(onClick = { onNavigate(StockSubScreen.STOCK_ADJUSTMENT) }, label = { Text("Adjust Stock") }, leadingIcon = { Icon(Icons.Default.Tune, null, Modifier.size(16.dp)) })
                        }
                        AssistChip(onClick = { onNavigate(StockSubScreen.DAMAGED_ENTRY) }, label = { Text("Damaged / Return") }, leadingIcon = { Icon(Icons.Default.BrokenImage, null, Modifier.size(16.dp)) })
                        AssistChip(onClick = { onNavigate(StockSubScreen.DAILY_REPORT) }, label = { Text("Daily Report") }, leadingIcon = { Icon(Icons.Default.Assessment, null, Modifier.size(16.dp)) })
                        AssistChip(onClick = { onNavigate(StockSubScreen.MOVEMENT_HISTORY) }, label = { Text("Ledger") }, leadingIcon = { Icon(Icons.Default.History, null, Modifier.size(16.dp)) })
                        AssistChip(onClick = { onNavigate(StockSubScreen.LOW_STOCK_REPORT) }, label = { Text("Low Stock") }, leadingIcon = { Icon(Icons.Default.Warning, null, Modifier.size(16.dp)) })
                        if (isAdmin) {
                            AssistChip(onClick = onOpenCategories, label = { Text("+ Category") })
                            AssistChip(onClick = onOpenSuppliers, label = { Text("+ Supplier") })
                        }
                    }
                }
            }
        }

        // Automatic Alerts Banner
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.NotificationsActive, contentDescription = "Stock alerts", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                Text("Active Stock Alerts (${alerts.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
        }

        if (alerts.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.CheckCircle, contentDescription = "All clear", tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text("All stock levels look healthy!", color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
            }
        } else {
            itemsIndexed(alerts.take(25), key = { idx, it -> "${it.id.ifBlank { "alert" }}_$idx" }) { _, alert ->
                val bg = when (alert.severity) {
                    "CRITICAL" -> MaterialTheme.colorScheme.errorContainer
                    "WARNING" -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                }
                Card(colors = CardDefaults.cardColors(containerColor = bg), shape = RoundedCornerShape(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(alert.alertType.replace('_', ' '), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            Text(alert.message, style = MaterialTheme.typography.bodySmall)
                        }
                        if (isAdmin) {
                            TextButton(onClick = { onResolveAlert(alert.id) }) { Text("Resolve") }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun StockKpiCard(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    warn: Boolean = false,
    critical: Boolean = false
) {
    val bg = when {
        critical -> MaterialTheme.colorScheme.errorContainer
        warn -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val fg = when {
        critical -> MaterialTheme.colorScheme.onErrorContainer
        warn -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = bg), shape = RoundedCornerShape(14.dp)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.8f))
            Spacer(Modifier.height(2.dp))
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = fg)
        }
    }
}

@Composable
private fun StockListContent(
    products: List<StockProduct>,
    officeFilter: String,
    isAdmin: Boolean,
    lowStockOnly: Boolean,
    onEditItem: (StockProduct) -> Unit,
    onQuickAdd: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(products, officeFilter, lowStockOnly, query) {
        val q = query.trim().lowercase(Locale.US)
        products.filter { p ->
            val bal = p.balanceAt(officeFilter)
            val passesLow = !lowStockOnly || bal <= 0.0 || (p.minStockAlert > 0.0 && bal <= p.minStockAlert)
            val passesQuery = q.isBlank() ||
                p.name.lowercase(Locale.US).contains(q) ||
                p.sku.lowercase(Locale.US).contains(q) ||
                p.barcode.lowercase(Locale.US).contains(q) ||
                p.category.lowercase(Locale.US).contains(q) ||
                p.supplierName.lowercase(Locale.US).contains(q)
            p.active && passesLow && passesQuery
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(if (lowStockOnly) "Search low / out of stock..." else "Search item, SKU, barcode, supplier...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("stock_list_search_input")
                )
                if (isAdmin) {
                    Button(onClick = onQuickAdd, modifier = Modifier.testTag("stock_list_add_btn")) {
                        Icon(Icons.Default.Add, contentDescription = "Add", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Inventory2, contentDescription = null)
                        Text(if (lowStockOnly) "No low-stock or out-of-stock items!" else "No stock items found. Add your first item.")
                    }
                }
            }
        } else {
            itemsIndexed(filtered, key = { idx, it -> "${it.id.ifBlank { "prod" }}_$idx" }) { _, p ->
                val bal = p.balanceAt(officeFilter)
                val out = bal <= 0.0
                val low = !out && p.minStockAlert > 0.0 && bal <= p.minStockAlert
                val badgeBg = when {
                    out -> MaterialTheme.colorScheme.errorContainer
                    low -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> MaterialTheme.colorScheme.secondaryContainer
                }
                val badgeFg = when {
                    out -> MaterialTheme.colorScheme.onErrorContainer
                    low -> MaterialTheme.colorScheme.onTertiaryContainer
                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(p.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("SKU: ${p.sku} • ${p.category} ${if (p.brand.isNotBlank()) "• ${p.brand}" else ""}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "Buy ₹${String.format(Locale.US, "%.0f", p.purchasePrice)}  •  Sell ₹${String.format(Locale.US, "%.0f", p.sellingPrice)}  •  Min ${StockCalculator.formatQty(p.minStockAlert)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (p.supplierName.isNotBlank()) {
                                Text("Supplier: ${p.supplierName}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Surface(color = badgeBg, shape = RoundedCornerShape(8.dp)) {
                                Text(
                                    "${StockCalculator.formatQty(bal)} ${p.unit}",
                                    color = badgeFg,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            if (isAdmin) {
                                OutlinedButton(
                                    onClick = { onEditItem(p) },
                                    modifier = Modifier.testTag("stock_edit_item_${p.id}")
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit item", modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Edit")
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun StockLedgerContent(
    transactions: List<StockTransaction>,
    officeFilter: String
) {
    var query by remember { mutableStateOf("") }
    val timeFmt = remember { SimpleDateFormat("dd MMM HH:mm", Locale.US) }
    val filtered = remember(transactions, officeFilter, query) {
        val q = query.trim().lowercase(Locale.US)
        transactions.filter { t ->
            (officeFilter == "ALL" || t.officeId == officeFilter) &&
                (q.isBlank() ||
                    t.productName.lowercase(Locale.US).contains(q) ||
                    t.referenceNo.lowercase(Locale.US).contains(q) ||
                    t.transactionType.lowercase(Locale.US).contains(q) ||
                    t.performedByName.lowercase(Locale.US).contains(q))
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search ledger by item, ref #, type, user...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search ledger") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("stock_ledger_search_input")
            )
        }
        if (filtered.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text("No stock movement history yet.", modifier = Modifier.padding(20.dp))
                }
            }
        } else {
            itemsIndexed(filtered, key = { idx, it -> "${it.id.ifBlank { "txn" }}_$idx" }) { _, t ->
                val added = t.qtyAdded > 0.0
                val removed = t.qtyRemoved > 0.0
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(t.productName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(
                                when {
                                    added -> "+${StockCalculator.formatQty(t.qtyAdded)}"
                                    removed -> "-${StockCalculator.formatQty(t.qtyRemoved)}"
                                    else -> "EDIT"
                                },
                                color = when {
                                    added -> MaterialTheme.colorScheme.primary
                                    removed -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            "${t.transactionType.replace('_', ' ')} • ${StockDefaultShops.labelFor(t.officeId)} • ${t.createdAt?.toDate()?.let { timeFmt.format(it) } ?: t.dateKey}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "Prev: ${StockCalculator.formatQty(t.previousQty)}  →  New: ${StockCalculator.formatQty(t.newQty)}  •  Ref: ${t.referenceNo.ifBlank { "-" }}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "By: ${t.performedByName.ifBlank { t.performedByUid.take(8) }} • ${t.remarks}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/**
 * Binary-safe wrapping row built on core Compose Layout.
 * Avoids FlowRow NoSuchMethodError caused by mismatched transitive foundation-layout versions.
 */
@Composable
internal fun StockWrapRow(
    modifier: Modifier = Modifier,
    horizontalSpacing: Dp = 8.dp,
    verticalSpacing: Dp = 4.dp,
    content: @Composable () -> Unit
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val hGap = horizontalSpacing.roundToPx()
        val vGap = verticalSpacing.roundToPx()
        val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        val rows = mutableListOf<MutableList<Pair<androidx.compose.ui.layout.Placeable, Int>>>()
        var currentRow = mutableListOf<Pair<androidx.compose.ui.layout.Placeable, Int>>()
        var rowWidth = 0
        var rowHeight = 0
        var totalHeight = 0
        var widestRow = 0
        val rowHeights = mutableListOf<Int>()

        measurables.forEach { measurable ->
            val placeable = measurable.measure(childConstraints)
            val neededWidth = if (currentRow.isEmpty()) placeable.width else rowWidth + hGap + placeable.width
            if (currentRow.isNotEmpty() && neededWidth > maxWidth) {
                rows.add(currentRow)
                rowHeights.add(rowHeight)
                widestRow = maxOf(widestRow, rowWidth)
                totalHeight += rowHeight + vGap
                currentRow = mutableListOf()
                rowWidth = 0
                rowHeight = 0
            }
            val x = if (currentRow.isEmpty()) 0 else rowWidth + hGap
            currentRow.add(placeable to x)
            rowWidth = x + placeable.width
            rowHeight = maxOf(rowHeight, placeable.height)
        }
        if (currentRow.isNotEmpty()) {
            rows.add(currentRow)
            rowHeights.add(rowHeight)
            widestRow = maxOf(widestRow, rowWidth)
            totalHeight += rowHeight
        }

        val layoutWidth = if (constraints.hasBoundedWidth) {
            widestRow.coerceIn(constraints.minWidth, constraints.maxWidth)
        } else {
            widestRow.coerceAtLeast(constraints.minWidth)
        }
        val layoutHeight = totalHeight.coerceIn(constraints.minHeight, constraints.maxHeight)

        layout(layoutWidth, layoutHeight) {
            var y = 0
            rows.forEachIndexed { idx, row ->
                row.forEach { (placeable, x) ->
                    placeable.placeRelative(x, y)
                }
                y += rowHeights[idx] + vGap
            }
        }
    }
}

