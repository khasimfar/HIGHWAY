package com.example.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.StockAlert
import com.example.data.StockCalculator
import com.example.data.StockCategory
import com.example.data.StockDailyReportRow
import com.example.data.StockDashboardSummary
import com.example.data.StockProduct
import com.example.data.StockRepository
import com.example.data.StockSubScreen
import com.example.data.StockTransaction
import com.example.data.StockTxnType
import com.example.data.SupplierRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class StockViewModel(
    private val repository: StockRepository
) : ViewModel() {

    val products: StateFlow<List<StockProduct>> = repository.observeProducts()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val transactions: StateFlow<List<StockTransaction>> = repository.observeTransactions(400)
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val categories: StateFlow<List<StockCategory>> = repository.observeCategories()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val suppliers: StateFlow<List<SupplierRecord>> = repository.observeSuppliers()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val alerts: StateFlow<List<StockAlert>> = repository.observeAlerts()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _selectedOfficeId = MutableStateFlow("ALL")
    val selectedOfficeId: StateFlow<String> = _selectedOfficeId.asStateFlow()

    private val _activeSubScreen = MutableStateFlow(StockSubScreen.DASHBOARD)
    val activeSubScreen: StateFlow<StockSubScreen> = _activeSubScreen.asStateFlow()

    private val _editingProductId = MutableStateFlow<String?>(null)
    val editingProductId: StateFlow<String?> = _editingProductId.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    val summary: StateFlow<StockDashboardSummary> = combine(
        products, transactions, alerts, selectedOfficeId
    ) { prods, txns, als, office ->
        StockCalculator.buildDashboardSummary(prods, txns, als, office)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StockDashboardSummary())

    val activeAlerts: StateFlow<List<StockAlert>> = alerts.combine(selectedOfficeId) { als, office ->
        als.filter { it.status == "ACTIVE" && (office == "ALL" || it.officeId == office) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun selectOffice(officeId: String) {
        _selectedOfficeId.value = officeId.ifBlank { "ALL" }
    }

    fun navigateTo(screen: StockSubScreen, productId: String? = null) {
        _editingProductId.value = productId
        _activeSubScreen.value = screen
    }

    fun clearFeedback() {
        _feedback.value = null
    }

    fun buildDailyReport(
        dateKey: String,
        officeFilter: String,
        categoryFilter: String,
        supplierFilter: String,
        searchQuery: String
    ): List<StockDailyReportRow> = StockCalculator.buildDailyReport(
        products = products.value,
        transactions = transactions.value,
        dateKey = dateKey,
        officeFilter = officeFilter,
        categoryFilter = categoryFilter,
        supplierFilter = supplierFilter,
        searchQuery = searchQuery
    )

    fun addProduct(
        name: String,
        sku: String,
        barcode: String,
        hsnCode: String,
        category: String,
        brand: String,
        purchasePrice: Double,
        sellingPrice: Double,
        wholesalePrice: Double,
        gstRatePercent: Double,
        openingStock: Double,
        minStockAlert: Double,
        supplierName: String,
        unit: String,
        purchaseDate: String,
        photoUri: String,
        officeId: String,
        allowNegativeStock: Boolean,
        actorUid: String,
        actorName: String,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.addNewProduct(
                name, sku, barcode, hsnCode, category, brand,
                purchasePrice, sellingPrice, wholesalePrice, gstRatePercent,
                openingStock, minStockAlert, supplierName, unit, purchaseDate,
                photoUri, officeId, allowNegativeStock, actorUid, actorName
            )
            _busy.value = false
            res.onSuccess {
                _feedback.value = "Stock item \"$name\" saved successfully."
                onSuccess()
            }.onFailure {
                _feedback.value = "Error: ${it.message ?: "Could not add stock item."}"
            }
        }
    }

    fun editProduct(
        productId: String,
        name: String,
        sku: String,
        barcode: String,
        hsnCode: String,
        category: String,
        brand: String,
        purchasePrice: Double,
        sellingPrice: Double,
        wholesalePrice: Double,
        gstRatePercent: Double,
        minStockAlert: Double,
        supplierName: String,
        unit: String,
        photoUri: String,
        allowNegativeStock: Boolean,
        qtyChangeDelta: Double,
        officeId: String,
        remarks: String,
        actorUid: String,
        actorName: String,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.editProduct(
                productId, name, sku, barcode, hsnCode, category, brand,
                purchasePrice, sellingPrice, wholesalePrice, gstRatePercent,
                minStockAlert, supplierName, unit, photoUri, allowNegativeStock,
                qtyChangeDelta, officeId, remarks, actorUid, actorName
            )
            _busy.value = false
            res.onSuccess {
                _feedback.value = "Updated \"$name\" and logged audit history."
                onSuccess()
            }.onFailure {
                _feedback.value = "Error: ${it.message ?: "Could not update stock item."}"
            }
        }
    }

    fun recordTransaction(
        productId: String,
        officeId: String,
        txnType: StockTxnType,
        quantity: Double,
        unitPriceOverride: Double? = null,
        referenceNo: String,
        dateKey: String = StockCalculator.todayDateKey(),
        supplierNameOverride: String = "",
        remarks: String,
        actorUid: String,
        actorName: String,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.recordStockTransaction(
                productId = productId,
                officeId = officeId,
                txnType = txnType,
                quantity = quantity,
                unitPriceOverride = unitPriceOverride,
                referenceNo = referenceNo,
                dateKey = dateKey,
                supplierNameOverride = supplierNameOverride,
                remarks = remarks,
                actorUid = actorUid,
                actorName = actorName
            )
            _busy.value = false
            res.onSuccess { newQty ->
                _feedback.value = "${txnType.label} saved. Live stock: ${StockCalculator.formatQty(newQty)}"
                onSuccess()
            }.onFailure {
                _feedback.value = "Error: ${it.message ?: "Transaction failed."}"
            }
        }
    }

    fun saveDailySnapshots(rows: List<StockDailyReportRow>, actorUid: String) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.saveDailyReportSnapshots(rows, actorUid)
            _busy.value = false
            res.onSuccess { count ->
                _feedback.value = "Saved $count daily stock snapshot(s)."
            }.onFailure {
                _feedback.value = "Error: ${it.message ?: "Failed to save snapshot."}"
            }
        }
    }

    fun resolveAlert(alertId: String, status: String, adminUid: String) {
        viewModelScope.launch {
            val res = repository.updateAlertStatus(alertId, status, adminUid)
            res.onSuccess { _feedback.value = "Alert marked $status." }
                .onFailure { _feedback.value = "Error: ${it.message}" }
        }
    }

    fun addCategory(name: String, description: String, adminUid: String) {
        viewModelScope.launch {
            repository.addCategory(name, description, adminUid)
                .onSuccess { _feedback.value = "Category \"$name\" saved." }
                .onFailure { _feedback.value = "Error: ${it.message}" }
        }
    }

    fun addSupplier(
        name: String,
        contact: String,
        phone: String,
        email: String,
        address: String,
        gstin: String,
        adminUid: String
    ) {
        viewModelScope.launch {
            repository.addSupplier(name, contact, phone, email, address, gstin, adminUid)
                .onSuccess { _feedback.value = "Supplier \"$name\" saved." }
                .onFailure { _feedback.value = "Error: ${it.message}" }
        }
    }
}
