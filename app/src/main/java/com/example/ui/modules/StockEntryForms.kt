package com.example.ui.modules

import android.app.DatePickerDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.StockCalculator
import com.example.data.StockCategory
import com.example.data.StockDefaultShops
import com.example.data.StockProduct
import com.example.data.StockTxnType
import com.example.data.StockUnits
import com.example.data.SupplierRecord
import com.example.ui.theme.CameraXQrScannerDialog
import java.io.ByteArrayOutputStream
import java.util.Calendar
import java.util.Locale

private fun encodePickedPhotoThumbnail(context: android.content.Context, uri: Uri): String {
    return runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val original = BitmapFactory.decodeStream(stream) ?: return ""
            val maxDim = 320
            val scale = minOf(1f, maxDim.toFloat() / maxOf(original.width, original.height).toFloat())
            val w = (original.width * scale).toInt().coerceAtLeast(1)
            val h = (original.height * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(original, w, h, true)
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 70, out)
            "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } ?: ""
    }.getOrDefault("")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StockAddEditItemForm(
    existing: StockProduct?,
    categories: List<StockCategory>,
    suppliers: List<SupplierRecord>,
    busy: Boolean,
    defaultOfficeId: String,
    onSaveNew: (
        name: String, sku: String, barcode: String, hsn: String, category: String, brand: String,
        buyPrice: Double, sellPrice: Double, wholesalePrice: Double, gstPct: Double,
        openingQty: Double, minAlert: Double, supplier: String, unit: String,
        purchaseDate: String, photoUri: String, officeId: String, allowNeg: Boolean
    ) -> Unit,
    onSaveEdit: (
        productId: String, name: String, sku: String, barcode: String, hsn: String, category: String, brand: String,
        buyPrice: Double, sellPrice: Double, wholesalePrice: Double, gstPct: Double,
        minAlert: Double, supplier: String, unit: String, photoUri: String,
        allowNeg: Boolean, qtyDelta: Double, officeId: String, remarks: String
    ) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isEdit = existing != null
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var sku by remember(existing) { mutableStateOf(existing?.sku.orEmpty()) }
    var barcode by remember(existing) { mutableStateOf(existing?.barcode.orEmpty()) }
    var hsn by remember(existing) { mutableStateOf(existing?.hsnCode.orEmpty()) }
    var category by remember(existing) { mutableStateOf(existing?.category.orEmpty().ifBlank { "CCTV Cameras" }) }
    var brand by remember(existing) { mutableStateOf(existing?.brand.orEmpty()) }
    var buyPrice by remember(existing) { mutableStateOf(existing?.purchasePrice?.toString().orEmpty()) }
    var sellPrice by remember(existing) { mutableStateOf(existing?.sellingPrice?.toString().orEmpty()) }
    var wholesalePrice by remember(existing) { mutableStateOf(existing?.wholesalePrice?.toString().orEmpty()) }
    var gstPct by remember(existing) { mutableStateOf((existing?.gstRatePercent ?: 18.0).toString()) }
    var openingQty by remember(existing) { mutableStateOf(existing?.openingStock?.toString().orEmpty().ifBlank { "0" }) }
    var minAlert by remember(existing) { mutableStateOf((existing?.minStockAlert ?: 5.0).toString()) }
    var supplier by remember(existing) { mutableStateOf(existing?.supplierName.orEmpty()) }
    var unit by remember(existing) { mutableStateOf(existing?.unit.orEmpty().ifBlank { "Piece" }) }
    var purchaseDate by remember(existing) { mutableStateOf(existing?.purchaseDate.orEmpty().ifBlank { StockCalculator.todayDateKey() }) }
    var photoUri by remember(existing) { mutableStateOf(existing?.photoUri.orEmpty()) }
    var officeId by remember(existing, defaultOfficeId) {
        mutableStateOf(
            existing?.defaultOfficeId?.ifBlank { "office_1" }
                ?: if (defaultOfficeId == "ALL") "office_1" else defaultOfficeId
        )
    }
    var allowNeg by remember(existing) { mutableStateOf(existing?.allowNegativeStock ?: false) }
    var qtyDeltaStr by remember { mutableStateOf("0") }
    var editRemarks by remember { mutableStateOf("") }
    var showScanner by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            photoUri = encodePickedPhotoThumbnail(context, uri)
        }
    }

    if (showScanner) {
        CameraXQrScannerDialog(
            title = "Scan Item Barcode",
            subtitle = "Scan EAN-13, Code-128, UPC, or QR label for this item.",
            onDismiss = { showScanner = false },
            onScanned = { code ->
                barcode = code.trim()
                if (sku.isBlank()) sku = code.trim().take(24)
                showScanner = false
            },
            enableAllBarcodes = true,
            allowGalleryPick = true
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (isEdit) "Edit Stock Item" else "Add New Stock Item",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (isEdit && existing != null) {
                        Text(
                            "Live Stock: ${StockCalculator.formatQty(existing.currentStock)} ${existing.unit} (Opening ${StockCalculator.formatQty(existing.openingStock)} + In ${StockCalculator.formatQty(existing.purchasedStock)} + S.Ret ${StockCalculator.formatQty(existing.salesReturnStock)} - Sold ${StockCalculator.formatQty(existing.soldStock)} - Dmg ${StockCalculator.formatQty(existing.damagedStock)} - Sup.R ${StockCalculator.formatQty(existing.supplierReturnStock)})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Item Name *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("stock_item_name_input")
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = sku,
                            onValueChange = { sku = it.uppercase() },
                            label = { Text("Item Code / SKU *") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("stock_item_sku_input")
                        )
                        OutlinedTextField(
                            value = barcode,
                            onValueChange = { barcode = it },
                            label = { Text("Barcode") },
                            singleLine = true,
                            trailingIcon = {
                                IconButton(onClick = { showScanner = true }, modifier = Modifier.testTag("stock_scan_barcode_btn")) {
                                    Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan barcode")
                                }
                            },
                            modifier = Modifier.weight(1.2f).testTag("stock_item_barcode_input")
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = category,
                            onValueChange = { category = it },
                            label = { Text("Category *") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("stock_item_category_input")
                        )
                        OutlinedTextField(
                            value = brand,
                            onValueChange = { brand = it },
                            label = { Text("Brand") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("stock_item_brand_input")
                        )
                    }

                    if (categories.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            categories.take(8).forEach { cat ->
                                FilterChip(
                                    selected = category.equals(cat.name, ignoreCase = true),
                                    onClick = { category = cat.name },
                                    label = { Text(cat.name) }
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = buyPrice,
                            onValueChange = { buyPrice = it },
                            label = { Text("Purchase Price ₹ *") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("stock_item_buy_price_input")
                        )
                        OutlinedTextField(
                            value = sellPrice,
                            onValueChange = { sellPrice = it },
                            label = { Text("Selling Price ₹ *") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("stock_item_sell_price_input")
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = wholesalePrice,
                            onValueChange = { wholesalePrice = it },
                            label = { Text("Wholesale ₹") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = hsn,
                            onValueChange = { hsn = it },
                            label = { Text("HSN Code") },
                            singleLine = true,
                            modifier = Modifier.weight(0.9f)
                        )
                        OutlinedTextField(
                            value = gstPct,
                            onValueChange = { gstPct = it },
                            label = { Text("GST %") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(0.7f)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (!isEdit) {
                            OutlinedTextField(
                                value = openingQty,
                                onValueChange = { openingQty = it },
                                label = { Text("Opening Stock *") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("stock_item_opening_qty_input")
                            )
                        } else {
                            OutlinedTextField(
                                value = qtyDeltaStr,
                                onValueChange = { qtyDeltaStr = it },
                                label = { Text("Add/Reduce Qty (+/-)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("stock_edit_qty_delta_input")
                            )
                        }
                        OutlinedTextField(
                            value = minAlert,
                            onValueChange = { minAlert = it },
                            label = { Text("Min Alert Qty") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("stock_item_min_alert_input")
                        )
                    }

                    Text("Unit", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        StockUnits.ALL.forEach { u ->
                            FilterChip(
                                selected = unit == u,
                                onClick = { unit = u },
                                label = { Text(u) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = supplier,
                        onValueChange = { supplier = it },
                        label = { Text("Supplier Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("stock_item_supplier_input")
                    )
                    if (suppliers.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            suppliers.take(6).forEach { sup ->
                                FilterChip(
                                    selected = supplier.equals(sup.name, ignoreCase = true),
                                    onClick = { supplier = sup.name },
                                    label = { Text(sup.name) }
                                )
                            }
                        }
                    }

                    Text("Shop Location", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StockDefaultShops.SHOPS.forEach { (id, label) ->
                            FilterChip(
                                selected = officeId == id,
                                onClick = { officeId = id },
                                label = { Text(label) }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = {
                                val cal = Calendar.getInstance()
                                DatePickerDialog(
                                    context,
                                    { _, y, m, d ->
                                        purchaseDate = String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)
                                    },
                                    cal.get(Calendar.YEAR),
                                    cal.get(Calendar.MONTH),
                                    cal.get(Calendar.DAY_OF_MONTH)
                                ).show()
                            },
                            modifier = Modifier.testTag("stock_item_date_btn")
                        ) {
                            Icon(Icons.Default.CalendarToday, contentDescription = "Purchase date", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(purchaseDate)
                        }

                        OutlinedButton(
                            onClick = {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            modifier = Modifier.testTag("stock_item_photo_btn")
                        ) {
                            Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Pick item photo", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (photoUri.isNotBlank()) "Photo Added" else "Optional Photo")
                        }
                    }

                    if (isEdit) {
                        OutlinedTextField(
                            value = editRemarks,
                            onValueChange = { editRemarks = it },
                            label = { Text("Edit Remarks (Audit Trail)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("stock_edit_remarks_input")
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = allowNeg, onCheckedChange = { allowNeg = it })
                        Text("Allow negative stock during emergency billing", style = MaterialTheme.typography.bodySmall)
                    }

                    if (errorMsg != null) {
                        Text(errorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                            Text("Cancel")
                        }
                        Button(
                            enabled = !busy,
                            onClick = {
                                val buy = buyPrice.toDoubleOrNull() ?: 0.0
                                val sell = sellPrice.toDoubleOrNull() ?: 0.0
                                if (name.isBlank() || sku.isBlank()) {
                                    errorMsg = "Enter both Item Name and SKU."
                                    return@Button
                                }
                                errorMsg = null
                                if (isEdit && existing != null) {
                                    onSaveEdit(
                                        existing.id, name, sku, barcode, hsn, category, brand,
                                        buy, sell, wholesalePrice.toDoubleOrNull() ?: 0.0,
                                        gstPct.toDoubleOrNull() ?: 18.0, minAlert.toDoubleOrNull() ?: 0.0,
                                        supplier, unit, photoUri, allowNeg,
                                        qtyDeltaStr.toDoubleOrNull() ?: 0.0, officeId, editRemarks
                                    )
                                } else {
                                    onSaveNew(
                                        name, sku, barcode, hsn, category, brand,
                                        buy, sell, wholesalePrice.toDoubleOrNull() ?: 0.0,
                                        gstPct.toDoubleOrNull() ?: 18.0, openingQty.toDoubleOrNull() ?: 0.0,
                                        minAlert.toDoubleOrNull() ?: 5.0, supplier, unit,
                                        purchaseDate, photoUri, officeId, allowNeg
                                    )
                                }
                            },
                            modifier = Modifier.weight(1.4f).testTag("stock_save_item_btn")
                        ) {
                            Icon(Icons.Default.Save, contentDescription = "Save item", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isEdit) "Save Changes" else "Save Stock Item")
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StockTransactionEntryForm(
    modeTitle: String,
    products: List<StockProduct>,
    allowedTypes: List<StockTxnType>,
    defaultOfficeId: String,
    busy: Boolean,
    onSubmit: (
        productId: String,
        officeId: String,
        txnType: StockTxnType,
        quantity: Double,
        unitPriceOverride: Double?,
        referenceNo: String,
        supplierOverride: String,
        remarks: String
    ) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedProduct by remember(products) { mutableStateOf(products.firstOrNull()) }
    var productMenuOpen by remember { mutableStateOf(false) }
    var txnType by remember(allowedTypes) { mutableStateOf(allowedTypes.first()) }
    var officeId by remember(defaultOfficeId) {
        mutableStateOf(if (defaultOfficeId == "ALL") "office_1" else defaultOfficeId)
    }
    var qtyStr by remember { mutableStateOf("") }
    var priceStr by remember { mutableStateOf("") }
    var refNo by remember { mutableStateOf("") }
    var supplierStr by remember { mutableStateOf("") }
    var remarks by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(modeTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                    ExposedDropdownMenuBox(
                        expanded = productMenuOpen,
                        onExpandedChange = { productMenuOpen = it }
                    ) {
                        OutlinedTextField(
                            value = selectedProduct?.let { "${it.name} (${StockCalculator.formatQty(it.balanceAt(officeId))} ${it.unit})" }
                                ?: "Select Stock Item",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Select Item *") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = productMenuOpen) },
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                                .testTag("stock_txn_product_dropdown")
                        )
                        ExposedDropdownMenu(
                            expanded = productMenuOpen,
                            onDismissRequest = { productMenuOpen = false }
                        ) {
                            products.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text("${p.name} • ${p.sku} (${StockCalculator.formatQty(p.balanceAt(officeId))} ${p.unit})") },
                                    onClick = {
                                        selectedProduct = p
                                        if (supplierStr.isBlank()) supplierStr = p.supplierName
                                        productMenuOpen = false
                                    }
                                )
                            }
                        }
                    }

                    if (allowedTypes.size > 1) {
                        Text("Transaction Type", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            allowedTypes.forEach { t ->
                                FilterChip(
                                    selected = txnType == t,
                                    onClick = { txnType = t },
                                    label = { Text(t.label) }
                                )
                            }
                        }
                    }

                    Text("Shop Location", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StockDefaultShops.SHOPS.forEach { (id, label) ->
                            FilterChip(
                                selected = officeId == id,
                                onClick = { officeId = id },
                                label = { Text(label) }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = qtyStr,
                            onValueChange = { qtyStr = it },
                            label = { Text("Quantity *") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("stock_txn_qty_input")
                        )
                        if (txnType == StockTxnType.PURCHASE) {
                            OutlinedTextField(
                                value = priceStr,
                                onValueChange = { priceStr = it },
                                label = { Text("Unit Cost ₹") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = refNo,
                        onValueChange = { refNo = it },
                        label = { Text(if (txnType == StockTxnType.PURCHASE) "Purchase Bill No." else "Reference / Invoice No.") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("stock_txn_ref_input")
                    )

                    if (txnType == StockTxnType.PURCHASE || txnType == StockTxnType.SUPPLIER_RETURN) {
                        OutlinedTextField(
                            value = supplierStr,
                            onValueChange = { supplierStr = it },
                            label = { Text("Supplier Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    OutlinedTextField(
                        value = remarks,
                        onValueChange = { remarks = it },
                        label = { Text("Remarks / Reason *") },
                        modifier = Modifier.fillMaxWidth().testTag("stock_txn_remarks_input")
                    )

                    if (errorMsg != null) {
                        Text(errorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("Cancel") }
                        Button(
                            enabled = !busy && selectedProduct != null,
                            onClick = {
                                val prod = selectedProduct ?: return@Button
                                val qty = qtyStr.toDoubleOrNull() ?: 0.0
                                if (qty <= 0.0) {
                                    errorMsg = "Enter a valid quantity greater than 0."
                                    return@Button
                                }
                                errorMsg = null
                                onSubmit(
                                    prod.id,
                                    officeId,
                                    txnType,
                                    qty,
                                    priceStr.toDoubleOrNull(),
                                    refNo.ifBlank { "${txnType.name}-${System.currentTimeMillis() % 10000}" },
                                    supplierStr,
                                    remarks.ifBlank { txnType.label }
                                )
                            },
                            modifier = Modifier.weight(1.4f).testTag("stock_txn_submit_btn")
                        ) {
                            Text("Record ${txnType.label}")
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
