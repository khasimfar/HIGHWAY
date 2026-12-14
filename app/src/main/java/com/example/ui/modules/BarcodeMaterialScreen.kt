package com.example.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val PRODUCT_CATEGORIES = listOf(
    "NETWORKING", "CABLE", "ROUTER", "SPLICE_CLOSURE", "PATCH_CORD", "CCTV", "TOOL"
)

private val GST_SLABS = listOf(0.0, 5.0, 12.0, 18.0, 28.0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BarcodeMaterialScreen(
    profile: UserProfile,
    products: List<BusinessProduct>,
    movements: List<StockMovement>,
    staffUsers: List<UserProfile>,
    companyConfig: CompanyConfig,
    isBusy: Boolean,
    onSaveProduct: (
        productId: String?,
        name: String,
        sku: String,
        barcode: String,
        hsnCode: String,
        category: String,
        purchasePrice: Double,
        sellingPrice: Double,
        wholesalePrice: Double,
        gstRatePercent: Double,
        unit: String,
        currentStock: Double,
        minStockThreshold: Double,
        officeId: String,
        allowNegativeStock: Boolean,
        onSavedBarcode: (String) -> Unit
    ) -> Unit,
    onDeleteProduct: (productId: String, productName: String) -> Unit,
    onRecordEmployeeMaterial: (
        product: BusinessProduct,
        action: EmployeeMaterialAction,
        qty: Double,
        staffUid: String,
        staffEmpId: String,
        staffName: String,
        siteNotes: String,
        onDone: () -> Unit
    ) -> Unit,
    onAddToBill: (BusinessProduct) -> Unit,
    onOpenBilling: () -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isAdmin = profile.userRole == UserRole.ADMIN
    val sym = companyConfig.currencySymbol

    var selectedTab by remember { mutableIntStateOf(0) }
    var lookupQuery by remember { mutableStateOf("") }
    var identifiedProductId by remember { mutableStateOf<String?>(null) }
    var showCreateEditDialog by remember { mutableStateOf(false) }
    var editingProduct by remember { mutableStateOf<BusinessProduct?>(null) }

    // Camera scanner modes: "IDENTIFY", "TRACKING", "DIALOG"
    var scannerTarget by remember { mutableStateOf<String?>(null) }
    var dialogScannedBarcode by remember { mutableStateOf<String?>(null) }

    // Employee material tracking form state
    val selectableStaff = remember(staffUsers, profile) {
        if (isAdmin) {
            staffUsers.ifEmpty { listOf(profile) }
        } else {
            listOf(profile)
        }
    }
    var selectedStaffUid by remember(selectableStaff, profile.userId) {
        mutableStateOf(
            if (isAdmin) selectableStaff.firstOrNull()?.userId ?: profile.userId else profile.userId
        )
    }
    var trackingProductId by remember(products) {
        mutableStateOf(products.firstOrNull()?.id.orEmpty())
    }
    var trackingAction by remember { mutableStateOf(EmployeeMaterialAction.ISSUE_TO_EMPLOYEE) }
    var trackingQtyText by remember { mutableStateOf("1") }
    var trackingNotes by remember { mutableStateOf("") }

    val holdings = remember(movements, products) {
        BarcodeBillingRepository.computeEmployeeMaterialHoldings(movements, products)
    }
    val visibleHoldings = remember(holdings, isAdmin, profile.userId) {
        if (isAdmin) holdings else holdings.filter { it.staffUid == profile.userId }
    }

    val identifiedProduct = remember(products, identifiedProductId) {
        products.firstOrNull { it.id == identifiedProductId }
    }

    val filteredProducts = remember(products, lookupQuery) {
        val q = lookupQuery.trim()
        if (q.isBlank()) products
        else products.filter {
            it.barcode.contains(q, ignoreCase = true) ||
                it.sku.contains(q, ignoreCase = true) ||
                it.name.contains(q, ignoreCase = true) ||
                it.category.contains(q, ignoreCase = true)
        }
    }

    val totalHeldUnits = remember(visibleHoldings) {
        visibleHoldings.sumOf { it.heldQty }
    }
    val lowStockCount = remember(products) {
        products.count { it.currentStock <= it.minStockThreshold }
    }

    if (scannerTarget != null) {
        val mode = scannerTarget
        CameraXQrScannerDialog(
            title = when (mode) {
                "DIALOG" -> "Scan Item Manufacturer Barcode"
                "TRACKING" -> "Scan Item Barcode for Employee Material"
                else -> "Scan Item Barcode to Identify"
            },
            enableAllBarcodes = true,
            allowGalleryPick = true,
            onDismiss = { scannerTarget = null },
            onScanned = { rawCode ->
                val code = rawCode.trim()
                scannerTarget = null
                when (mode) {
                    "DIALOG" -> {
                        dialogScannedBarcode = code
                    }
                    "TRACKING" -> {
                        val match = BarcodeToolkit.lookupProductByBarcode(products, code)
                        if (match != null) {
                            trackingProductId = match.id
                            onFeedback("Matched ${match.name} ($code).")
                        } else {
                            onFeedback("No catalog item matched barcode \"$code\".")
                        }
                    }
                    else -> {
                        lookupQuery = code
                        val match = BarcodeToolkit.lookupProductByBarcode(products, code)
                        if (match != null) {
                            identifiedProductId = match.id
                            onFeedback("Identified: ${match.name} • Stock ${trimQty(match.currentStock)} ${match.unit}")
                        } else {
                            identifiedProductId = null
                            onFeedback("Barcode \"$code\" not found in catalog.")
                        }
                    }
                }
            }
        )
    }

    if (showCreateEditDialog && isAdmin) {
        ProductBarcodeEditorDialog(
            existing = editingProduct,
            scannedBarcodeOverride = dialogScannedBarcode,
            onConsumeScannedBarcode = { dialogScannedBarcode = null },
            onRequestCameraScan = { scannerTarget = "DIALOG" },
            isBusy = isBusy,
            onDismiss = {
                showCreateEditDialog = false
                editingProduct = null
                dialogScannedBarcode = null
            },
            onSave = { id, name, sku, barcode, hsn, category, pur, sell, wholesale, gst, unit, stock, minStock, officeId, allowNeg ->
                onSaveProduct(
                    id, name, sku, barcode, hsn, category, pur, sell, wholesale, gst,
                    unit, stock, minStock, officeId, allowNeg
                ) { savedCode ->
                    lookupQuery = savedCode
                    showCreateEditDialog = false
                    editingProduct = null
                    dialogScannedBarcode = null
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Header Action Strip & KPIs
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricChipCard(
                        title = "Catalog Items",
                        value = "${products.size}",
                        accent = NavyBlue,
                        modifier = Modifier.weight(1f)
                    )
                    MetricChipCard(
                        title = "Staff Held",
                        value = trimQty(totalHeldUnits),
                        accent = Saffron,
                        modifier = Modifier.weight(1f)
                    )
                    MetricChipCard(
                        title = "Low Stock",
                        value = "$lowStockCount",
                        accent = if (lowStockCount > 0) MaterialTheme.colorScheme.error else IndianGreen,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { scannerTarget = if (selectedTab == 1) "TRACKING" else "IDENTIFY" },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("barcode_scan_identify_button")
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Scan Barcode", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (isAdmin) {
                        OutlinedButton(
                            onClick = {
                                editingProduct = null
                                dialogScannedBarcode = null
                                showCreateEditDialog = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("create_barcode_item_button")
                        ) {
                            Icon(Icons.Default.AddBox, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Create Barcode", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        OutlinedButton(
                            onClick = onOpenBilling,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("jump_to_barcode_billing_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Barcode Bill", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        PrimaryTabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Identify & Items") },
                modifier = Modifier.testTag("tab_identify_items")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Employee Material") },
                modifier = Modifier.testTag("tab_employee_material")
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("Movements Log") },
                modifier = Modifier.testTag("tab_stock_movements")
            )
        }

        when (selectedTab) {
            0 -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Card(shape = RoundedCornerShape(16.dp)) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                "Identify Item by Barcode or SKU",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = lookupQuery,
                                    onValueChange = { lookupQuery = it },
                                    label = { Text("Barcode / SKU / Name") },
                                    singleLine = true,
                                    trailingIcon = {
                                        if (lookupQuery.isNotEmpty()) {
                                            IconButton(onClick = {
                                                lookupQuery = ""
                                                identifiedProductId = null
                                            }) {
                                                Icon(Icons.Default.Clear, contentDescription = "Clear search")
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("barcode_lookup_input")
                                )
                                Button(
                                    onClick = {
                                        val match = BarcodeToolkit.lookupProductByBarcode(products, lookupQuery)
                                            ?: filteredProducts.firstOrNull()
                                        if (match != null) {
                                            identifiedProductId = match.id
                                            onFeedback("Identified ${match.name} (${match.barcode.ifBlank { match.sku }})")
                                        } else {
                                            identifiedProductId = null
                                            onFeedback("No item matched \"$lookupQuery\".")
                                        }
                                    },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 52.dp)
                                        .testTag("barcode_lookup_button")
                                ) {
                                    Text("Identify")
                                }
                            }
                        }
                    }
                }

                if (identifiedProduct != null) {
                    item(key = "identified_${identifiedProduct.id}") {
                        val holders = holdings.filter { it.productId == identifiedProduct.id }
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            )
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
                                        Text(
                                            "IDENTIFIED ITEM",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = IndianGreen,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            identifiedProduct.name,
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            "SKU: ${identifiedProduct.sku} • HSN: ${identifiedProduct.hsnCode} • ${identifiedProduct.category}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    StatusBadge(
                                        text = "${trimQty(identifiedProduct.currentStock)} ${identifiedProduct.unit}"
                                    )
                                }

                                ItemBarcodeCardImage(
                                    barcode = identifiedProduct.barcode.ifBlank { identifiedProduct.sku },
                                    heightDp = 72.dp
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "Sell: $sym${fmt2(identifiedProduct.sellingPrice)} + ${identifiedProduct.gstRatePercent.toInt()}% GST",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "Wholesale: $sym${fmt2(identifiedProduct.wholesalePrice)}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }

                                if (holders.isNotEmpty()) {
                                    Text(
                                        "Held by Staff: " + holders.joinToString(", ") {
                                            "${it.staffName} (${trimQty(it.heldQty)} ${it.unit})"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = NavyBlue,
                                        fontWeight = FontWeight.Medium
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            trackingProductId = identifiedProduct.id
                                            trackingAction = EmployeeMaterialAction.ISSUE_TO_EMPLOYEE
                                            selectedTab = 1
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("identified_issue_material_button")
                                    ) {
                                        Text("Issue Staff", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    FilledTonalButton(
                                        onClick = { onAddToBill(identifiedProduct) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("identified_add_to_bill_button")
                                    ) {
                                        Text("Add to Bill", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            BarcodeToolkit.exportBarcodeLabelPdf(context, identifiedProduct, companyConfig)
                                                .onSuccess { file ->
                                                    BarcodeToolkit.openPdfFile(context, file, "Barcode Sticker PDF")
                                                        .onFailure { onFeedback("Saved label PDF: ${file.name}") }
                                                }
                                                .onFailure { onFeedback(it.message ?: "Label export failed.") }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Label PDF")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            BarcodeToolkit.exportBarcodeLabelPdf(context, identifiedProduct, companyConfig)
                                                .onSuccess { file ->
                                                    BarcodeToolkit.sharePdfFile(
                                                        context,
                                                        file,
                                                        "Barcode Label: ${identifiedProduct.name} (${identifiedProduct.barcode})"
                                                    ).onFailure { onFeedback(it.message ?: "Share failed.") }
                                                }
                                                .onFailure { onFeedback(it.message ?: "Label export failed.") }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Icon(Icons.Default.Share, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Share")
                                    }
                                }
                            }
                        }
                    }
                }

                if (filteredProducts.isEmpty()) {
                    item {
                        EmptyStateView(
                            icon = Icons.Default.QrCode2,
                            title = "No Barcode Items Found",
                            subtitle = if (isAdmin) {
                                "Tap \"Create Barcode\" to register fiber cables, routers, ONTs, or splice closures with EAN-13 / Code-128 barcodes."
                            } else {
                                "Ask Admin to create barcode catalog items."
                            }
                        )
                    }
                } else {
                    items(filteredProducts, key = { it.id }) { prod ->
                        val bc = prod.barcode.ifBlank { prod.sku }
                        val heldByStaff = holdings.filter { it.productId == prod.id }.sumOf { it.heldQty }
                        Card(shape = RoundedCornerShape(16.dp)) {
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
                                            prod.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            "SKU: ${prod.sku} • ${prod.category} • HSN ${prod.hsnCode}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    StatusBadge(
                                        text = "${trimQty(prod.currentStock)} ${prod.unit}"
                                    )
                                }

                                ItemBarcodeCardImage(barcode = bc, heightDp = 54.dp)

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Price: $sym${fmt2(prod.sellingPrice)} (GST ${prod.gstRatePercent.toInt()}%)",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (heldByStaff > 0.0) {
                                        Text(
                                            "With Staff: ${trimQty(heldByStaff)} ${prod.unit}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = NavyBlue,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            trackingProductId = prod.id
                                            trackingAction = EmployeeMaterialAction.ISSUE_TO_EMPLOYEE
                                            selectedTab = 1
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                    ) { Text("Track", maxLines = 1) }

                                    Button(
                                        onClick = { onAddToBill(prod) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                    ) { Text("Bill", maxLines = 1) }

                                    if (isAdmin) {
                                        IconButton(
                                            onClick = {
                                                editingProduct = prod
                                                dialogScannedBarcode = null
                                                showCreateEditDialog = true
                                            },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit ${prod.name}")
                                        }
                                        IconButton(
                                            onClick = { onDeleteProduct(prod.id, prod.name) },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.DeleteOutline,
                                                contentDescription = "Delete ${prod.name}",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            1 -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("employee_material_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    val selectedProd = products.firstOrNull { it.id == trackingProductId } ?: products.firstOrNull()
                    val selectedStaff = selectableStaff.firstOrNull { it.userId == selectedStaffUid }
                        ?: selectableStaff.firstOrNull()
                        ?: profile

                    Card(shape = RoundedCornerShape(18.dp)) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Track Employee Material by Barcode",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                IconButton(
                                    onClick = { scannerTarget = "TRACKING" },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("tracking_scan_barcode_button")
                                ) {
                                    Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan barcode for material")
                                }
                            }

                            if (products.isEmpty()) {
                                Text(
                                    "No barcode catalog items available yet. Create an item first.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            } else {
                                Text("Select Item", style = MaterialTheme.typography.labelLarge)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    products.forEach { prod ->
                                        val isSelected = (selectedProd?.id == prod.id)
                                        FilterChip(
                                            selected = isSelected,
                                            onClick = { trackingProductId = prod.id },
                                            label = {
                                                Text("${prod.name} (${trimQty(prod.currentStock)})")
                                            },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        )
                                    }
                                }

                                if (selectedProd != null) {
                                    ItemBarcodeCardImage(
                                        barcode = selectedProd.barcode.ifBlank { selectedProd.sku },
                                        heightDp = 48.dp
                                    )
                                }

                                Text("Employee", style = MaterialTheme.typography.labelLarge)
                                if (isAdmin) {
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        selectableStaff.forEach { staff ->
                                            FilterChip(
                                                selected = selectedStaff.userId == staff.userId,
                                                onClick = { selectedStaffUid = staff.userId },
                                                label = { Text("${staff.name} (${staff.employeeId})") },
                                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                            )
                                        }
                                    }
                                } else {
                                    AssistChip(
                                        onClick = {},
                                        label = { Text("${profile.name} (${profile.employeeId})") }
                                    )
                                }

                                Text("Material Action", style = MaterialTheme.typography.labelLarge)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    EmployeeMaterialAction.entries.forEach { action ->
                                        FilterChip(
                                            selected = trackingAction == action,
                                            onClick = { trackingAction = action },
                                            label = { Text(action.label) },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        )
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = trackingQtyText,
                                        onValueChange = { trackingQtyText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                                        label = { Text("Qty (${selectedProd?.unit ?: "Nos"})") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(0.42f)
                                            .testTag("employee_material_qty_input")
                                    )
                                    OutlinedTextField(
                                        value = trackingNotes,
                                        onValueChange = { trackingNotes = it },
                                        label = { Text("Ticket / Customer Site") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(0.58f)
                                            .testTag("employee_material_notes_input")
                                    )
                                }

                                Button(
                                    onClick = {
                                        val qty = trackingQtyText.toDoubleOrNull() ?: 0.0
                                        if (selectedProd == null) {
                                            onFeedback("Select a barcode item first.")
                                        } else if (qty <= 0.0) {
                                            onFeedback("Enter a valid quantity > 0.")
                                        } else {
                                            onRecordEmployeeMaterial(
                                                selectedProd,
                                                trackingAction,
                                                qty,
                                                selectedStaff.userId,
                                                selectedStaff.employeeId,
                                                selectedStaff.name,
                                                trackingNotes
                                            ) {
                                                trackingNotes = ""
                                            }
                                        }
                                    },
                                    enabled = !isBusy && selectedProd != null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("submit_employee_material_button")
                                ) {
                                    Text(trackingAction.label)
                                }
                            }
                        }
                    }
                }

                item {
                    Text(
                        "Employee Material Balances (${visibleHoldings.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (visibleHoldings.isEmpty()) {
                    item {
                        EmptyStateView(
                            icon = Icons.Default.BuildCircle,
                            title = "No Material Issued to Employees",
                            subtitle = "Scan an item barcode above and issue it to a field technician to track van/bag stock."
                        )
                    }
                } else {
                    items(visibleHoldings, key = { "${it.staffUid}_${it.productId}" }) { holding ->
                        val prod = products.firstOrNull { it.id == holding.productId }
                        Card(shape = RoundedCornerShape(14.dp)) {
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
                                            "${holding.staffName} (${holding.staffEmpId})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            holding.productName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            "Barcode: ${holding.barcode.ifBlank { holding.sku }}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                    StatusBadge(
                                        text = "Held: ${trimQty(holding.heldQty)} ${holding.unit}"
                                    )
                                }
                                if (holding.lastNotes.isNotBlank()) {
                                    Text(
                                        holding.lastNotes,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (prod != null) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                onRecordEmployeeMaterial(
                                                    prod,
                                                    EmployeeMaterialAction.RETURN_TO_STORE,
                                                    1.0.coerceAtMost(holding.heldQty),
                                                    holding.staffUid,
                                                    holding.staffEmpId,
                                                    holding.staffName,
                                                    "Quick return from field balance"
                                                ) {}
                                            },
                                            enabled = !isBusy,
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 48.dp)
                                        ) { Text("Return 1") }
                                        OutlinedButton(
                                            onClick = {
                                                onRecordEmployeeMaterial(
                                                    prod,
                                                    EmployeeMaterialAction.MARK_CONSUMED,
                                                    1.0.coerceAtMost(holding.heldQty),
                                                    holding.staffUid,
                                                    holding.staffEmpId,
                                                    holding.staffName,
                                                    "Consumed on installation/repair"
                                                ) {}
                                            },
                                            enabled = !isBusy,
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 48.dp)
                                        ) { Text("Used 1") }
                                        Button(
                                            onClick = { onAddToBill(prod) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 48.dp)
                                        ) { Text("Bill") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            2 -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (movements.isEmpty()) {
                    item {
                        EmptyStateView(
                            icon = Icons.Default.History,
                            title = "No Stock Movements Logged",
                            subtitle = "Barcode creations, employee material issues, returns, and sales appear here."
                        )
                    }
                } else {
                    items(movements, key = { it.id }) { mv ->
                        val isOut = mv.qtyDelta < 0
                        val timeText = mv.createdAt?.seconds?.let { sec ->
                            SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date(sec * 1000L))
                        } ?: "Just now"
                        Card(shape = RoundedCornerShape(14.dp)) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        mv.productName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    StatusBadge(
                                        text = "${mv.movementType} ${if (mv.qtyDelta > 0) "+${trimQty(mv.qtyDelta)}" else trimQty(mv.qtyDelta)}"
                                    )
                                }
                                Text(mv.notes.ifBlank { mv.referenceNo }, style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "${mv.referenceNo} • $timeText",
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

@Composable
private fun ProductBarcodeEditorDialog(
    existing: BusinessProduct?,
    scannedBarcodeOverride: String?,
    onConsumeScannedBarcode: () -> Unit,
    onRequestCameraScan: () -> Unit,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        productId: String?,
        name: String,
        sku: String,
        barcode: String,
        hsnCode: String,
        category: String,
        purchasePrice: Double,
        sellingPrice: Double,
        wholesalePrice: Double,
        gstRatePercent: Double,
        unit: String,
        currentStock: Double,
        minStockThreshold: Double,
        officeId: String,
        allowNegativeStock: Boolean
    ) -> Unit
) {
    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var sku by remember(existing?.id) { mutableStateOf(existing?.sku.orEmpty()) }
    var barcode by remember(existing?.id) {
        mutableStateOf(
            existing?.barcode?.takeIf { it.isNotBlank() }
                ?: BarcodeToolkit.generateEan13Barcode()
        )
    }
    var hsnCode by remember(existing?.id) { mutableStateOf(existing?.hsnCode ?: "8517") }
    var category by remember(existing?.id) { mutableStateOf(existing?.category ?: "NETWORKING") }
    var purchasePrice by remember(existing?.id) { mutableStateOf(existing?.purchasePrice?.toString() ?: "0") }
    var sellingPrice by remember(existing?.id) { mutableStateOf(existing?.sellingPrice?.toString() ?: "0") }
    var wholesalePrice by remember(existing?.id) { mutableStateOf(existing?.wholesalePrice?.toString() ?: "0") }
    var gstRate by remember(existing?.id) { mutableStateOf(existing?.gstRatePercent ?: 18.0) }
    var unit by remember(existing?.id) { mutableStateOf(existing?.unit ?: "Nos") }
    var currentStock by remember(existing?.id) { mutableStateOf(existing?.currentStock?.let(::trimQty) ?: "10") }
    var minStock by remember(existing?.id) { mutableStateOf(existing?.minStockThreshold?.let(::trimQty) ?: "3") }
    var allowNegative by remember(existing?.id) { mutableStateOf(existing?.allowNegativeStock ?: false) }

    LaunchedEffect(scannedBarcodeOverride) {
        if (!scannedBarcodeOverride.isNullOrBlank()) {
            barcode = scannedBarcodeOverride
            onConsumeScannedBarcode()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (existing == null) "Create Item & Barcode" else "Edit Item & Barcode")
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Item Name *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("product_name_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = sku,
                        onValueChange = { sku = it.uppercase(Locale.US) },
                        label = { Text("SKU *") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("product_sku_input")
                    )
                    OutlinedTextField(
                        value = hsnCode,
                        onValueChange = { hsnCode = it },
                        label = { Text("HSN") },
                        singleLine = true,
                        modifier = Modifier.weight(0.75f)
                    )
                }

                Text("Category", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PRODUCT_CATEGORIES.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.replace('_', ' ')) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = barcode,
                    onValueChange = { barcode = it },
                    label = { Text("Item Barcode (EAN-13 / Code-128)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("product_barcode_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { barcode = BarcodeToolkit.generateBarcodeForItem(sku, preferEan13 = true) },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("generate_ean13_button")
                    ) { Text("EAN-13", maxLines = 1) }
                    OutlinedButton(
                        onClick = { barcode = BarcodeToolkit.generateBarcodeForItem(sku, preferEan13 = false) },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("generate_code128_button")
                    ) { Text("Code-128", maxLines = 1) }
                    OutlinedButton(
                        onClick = onRequestCameraScan,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                    ) { Text("Scan", maxLines = 1) }
                }

                ItemBarcodeCardImage(barcode = barcode, heightDp = 56.dp)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = purchasePrice,
                        onValueChange = { purchasePrice = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Purchase ₹") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = sellingPrice,
                        onValueChange = { sellingPrice = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Selling ₹") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("product_selling_price_input")
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = currentStock,
                        onValueChange = { currentStock = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Opening Stock") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("product_stock_input")
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("Unit") },
                        singleLine = true,
                        modifier = Modifier.weight(0.8f)
                    )
                }

                Text("GST Rate (%)", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GST_SLABS.forEach { rate ->
                        FilterChip(
                            selected = gstRate == rate,
                            onClick = { gstRate = rate },
                            label = { Text("${rate.toInt()}%") },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val sell = sellingPrice.toDoubleOrNull() ?: 0.0
                    val pur = purchasePrice.toDoubleOrNull() ?: 0.0
                    val wholesale = wholesalePrice.toDoubleOrNull()?.takeIf { it > 0 } ?: sell
                    val stock = currentStock.toDoubleOrNull() ?: 0.0
                    val min = minStock.toDoubleOrNull() ?: 2.0
                    onSave(
                        existing?.id,
                        name,
                        sku,
                        barcode,
                        hsnCode,
                        category,
                        pur,
                        sell,
                        wholesale,
                        gstRate,
                        unit,
                        stock,
                        min,
                        existing?.officeId ?: "office_1",
                        allowNegative
                    )
                },
                enabled = !isBusy && name.trim().length >= 2 && sku.trim().length >= 2,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("save_product_barcode_button")
            ) {
                Text(if (existing == null) "Save Barcode Item" else "Update Item")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun MetricChipCard(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.1f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = accent)
        }
    }
}

private fun trimQty(v: Double): String =
    if (v % 1.0 == 0.0) v.toLong().toString() else String.format(Locale.US, "%.2f", v)

private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
