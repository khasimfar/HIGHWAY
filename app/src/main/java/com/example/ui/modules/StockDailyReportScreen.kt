package com.example.ui.modules

import android.app.DatePickerDialog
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.example.data.StockCalculator
import com.example.data.StockDailyReportRow
import com.example.data.StockDefaultShops
import com.example.data.StockProduct
import com.example.data.StockReportExporter
import com.example.data.StockTransaction
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StockDailyReportScreen(
    products: List<StockProduct>,
    transactions: List<StockTransaction>,
    officeFilter: String,
    isAdmin: Boolean,
    onSaveSnapshots: (List<StockDailyReportRow>) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedDate by remember { mutableStateOf(StockCalculator.todayDateKey()) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("ALL") }
    var selectedSupplier by remember { mutableStateOf("ALL") }

    val categories = remember(products) {
        listOf("ALL") + products.map { it.category }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val suppliers = remember(products) {
        listOf("ALL") + products.map { it.supplierName }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val rows = remember(products, transactions, selectedDate, officeFilter, selectedCategory, selectedSupplier, searchQuery) {
        StockCalculator.buildDailyReport(
            products = products,
            transactions = transactions,
            dateKey = selectedDate,
            officeFilter = officeFilter,
            categoryFilter = selectedCategory,
            supplierFilter = selectedSupplier,
            searchQuery = searchQuery
        )
    }

    val officeLabel = if (officeFilter == "ALL") "All Shops" else StockDefaultShops.labelFor(officeFilter)
    val totalPurchaseVal = rows.sumOf { it.totalPurchaseValue }
    val totalSellingVal = rows.sumOf { it.totalSellingValue }
    val lowCount = rows.count { it.isLowStock }
    val outCount = rows.count { it.isOutOfStock }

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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Daily Stock Report", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Date: $selectedDate • $officeLabel", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(
                            onClick = {
                                val cal = Calendar.getInstance()
                                DatePickerDialog(
                                    context,
                                    { _, y, m, d ->
                                        selectedDate = String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)
                                    },
                                    cal.get(Calendar.YEAR),
                                    cal.get(Calendar.MONTH),
                                    cal.get(Calendar.DAY_OF_MONTH)
                                ).show()
                            },
                            modifier = Modifier.testTag("stock_report_date_button")
                        ) {
                            Icon(Icons.Default.CalendarToday, contentDescription = "Select date", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(selectedDate)
                        }
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Search item name / SKU / barcode") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("stock_report_search_input")
                    )

                    Text("Category Filter", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        categories.take(10).forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                label = { Text(if (cat == "ALL") "All" else cat) },
                                modifier = Modifier.testTag("stock_report_cat_$cat")
                            )
                        }
                    }

                    if (suppliers.size > 1) {
                        Text("Supplier Filter", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            suppliers.take(8).forEach { sup ->
                                FilterChip(
                                    selected = selectedSupplier == sup,
                                    onClick = { selectedSupplier = sup },
                                    label = { Text(if (sup == "ALL") "All Suppliers" else sup) },
                                    modifier = Modifier.testTag("stock_report_sup_$sup")
                                )
                            }
                        }
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                StockReportExporter.exportDailyReportPdf(context, selectedDate, officeLabel, rows)
                                    .onSuccess { onMessage("PDF ready to share/save.") }
                                    .onFailure { onMessage("PDF export failed: ${it.message}") }
                            },
                            modifier = Modifier.testTag("stock_report_export_pdf_btn")
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = "Export PDF", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export PDF")
                        }
                        OutlinedButton(
                            onClick = {
                                StockReportExporter.exportDailyReportCsv(context, selectedDate, officeLabel, rows)
                                    .onSuccess { onMessage("Excel CSV ready to share/open.") }
                                    .onFailure { onMessage("Excel export failed: ${it.message}") }
                            },
                            modifier = Modifier.testTag("stock_report_export_excel_btn")
                        ) {
                            Icon(Icons.Default.TableChart, contentDescription = "Export Excel", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export Excel")
                        }
                        OutlinedButton(
                            onClick = {
                                StockReportExporter.printDailyReport(context, selectedDate, officeLabel, rows)
                            },
                            modifier = Modifier.testTag("stock_report_print_btn")
                        ) {
                            Icon(Icons.Default.Print, contentDescription = "Print report", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Print")
                        }
                        if (isAdmin) {
                            OutlinedButton(
                                onClick = { onSaveSnapshots(rows) },
                                modifier = Modifier.testTag("stock_report_snapshot_btn")
                            ) {
                                Icon(Icons.Default.CloudDone, contentDescription = "Save snapshot", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Save Cloud Snapshot")
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReportMiniStat("Purchase Val", "₹${String.format(Locale.US, "%.0f", totalPurchaseVal)}", Modifier.weight(1f))
                ReportMiniStat("Selling Val", "₹${String.format(Locale.US, "%.0f", totalSellingVal)}", Modifier.weight(1f))
                ReportMiniStat("Low / Out", "$lowCount / $outCount", Modifier.weight(1f))
            }
        }

        if (rows.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "No stock items match your selected filters.",
                        modifier = Modifier.padding(20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(rows, key = { it.id }) { r ->
                val badgeBg = when {
                    r.isOutOfStock -> MaterialTheme.colorScheme.errorContainer
                    r.isLowStock -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> MaterialTheme.colorScheme.secondaryContainer
                }
                val badgeFg = when {
                    r.isOutOfStock -> MaterialTheme.colorScheme.onErrorContainer
                    r.isLowStock -> MaterialTheme.colorScheme.onTertiaryContainer
                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                }
                val badgeLabel = when {
                    r.isOutOfStock -> "OUT"
                    r.isLowStock -> "LOW"
                    else -> "OK"
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(r.productName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("${r.sku} • ${r.category} • ${r.supplierName.ifBlank { "No supplier" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Surface(color = badgeBg, shape = RoundedCornerShape(8.dp)) {
                                Text(badgeLabel, color = badgeFg, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                            }
                        }

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Open: ${StockCalculator.formatQty(r.openingStock)}", style = MaterialTheme.typography.bodySmall)
                            Text("In: +${StockCalculator.formatQty(r.purchasedQty)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            Text("Sold: -${StockCalculator.formatQty(r.soldQty)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            Text("Sales Ret: +${StockCalculator.formatQty(r.salesReturnQty)}", style = MaterialTheme.typography.bodySmall)
                            Text("Supp Ret: -${StockCalculator.formatQty(r.supplierReturnQty)}", style = MaterialTheme.typography.bodySmall)
                            Text("Damaged: -${StockCalculator.formatQty(r.damagedQty)}", style = MaterialTheme.typography.bodySmall)
                            if (r.adjustmentNetQty != 0.0) {
                                Text("Adj: ${if (r.adjustmentNetQty > 0) "+" else ""}${StockCalculator.formatQty(r.adjustmentNetQty)}", style = MaterialTheme.typography.bodySmall)
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "Closing: ${StockCalculator.formatQty(r.closingStock)} ${r.unit}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Buy ₹${String.format(Locale.US, "%.0f", r.totalPurchaseValue)} • Sell ₹${String.format(Locale.US, "%.0f", r.totalSellingValue)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun ReportMiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}
