package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class UserRole(val label: String) {
    ADMIN("Admin"),
    STAFF("Staff"),
    ACCOUNTS("Accounts"),
    CUSTOMER("Customer");

    companion object {
        fun fromRaw(raw: String?): UserRole =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CUSTOMER
    }
}

enum class TravelMode(
    val value: String,
    val label: String,
    val speedLimitKmh: Int?
) {
    BIKE("BIKE", "Bike", 60),
    CAR("CAR", "Car", 80),
    BUS("BUS", "Bus", null),
    TRAIN("TRAIN", "Train", null);

    val hasSpeedLimit: Boolean get() = speedLimitKmh != null
    val limitLabel: String
        get() = if (speedLimitKmh != null) "Max $speedLimitKmh km/h" else "No Speed Limit"

    companion object {
        fun fromRaw(raw: String?): TravelMode =
            entries.firstOrNull { it.value.equals(raw?.trim(), ignoreCase = true) } ?: BIKE
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val email: String = "",
    val phone: String = "",
    val role: String = "CUSTOMER",
    val active: Boolean = true,
    val employeeId: String = "",
    val isTemporary: Boolean = false,
    val tempAccessEnabled: Boolean = false,
    val tempSessionActive: Boolean = false,
    val tempExpiresAtMs: Long = 0L,
    val tempSessionLabel: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val userRole: UserRole get() = UserRole.fromRaw(role)
    fun isTempAccessCurrentlyValid(nowMs: Long = System.currentTimeMillis()): Boolean =
        !isTemporary || (active && tempAccessEnabled && (tempExpiresAtMs == 0L || nowMs <= tempExpiresAtMs))
}

@Keep
@IgnoreExtraProperties
data class StaffRegistryEntry(
    @DocumentId val id: String = "",
    val email: String = "",
    val name: String = "",
    val phone: String = "",
    val employeeId: String = "",
    val department: String = "",
    val active: Boolean = true,
    val claimedUid: String = "",
    val createdBy: String = "",
    val isTemporary: Boolean = false,
    val tempAccessEnabled: Boolean = false,
    val tempSessionActive: Boolean = false,
    val tempExpiresAtMs: Long = 0L,
    val tempSessionLabel: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun isTempAccessCurrentlyValid(nowMs: Long = System.currentTimeMillis()): Boolean =
        !isTemporary || (active && tempAccessEnabled && (tempExpiresAtMs == 0L || nowMs <= tempExpiresAtMs))
}

@Keep
@IgnoreExtraProperties
data class AttendanceRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val employeeId: String = "",
    val employeeName: String = "",
    val dateKey: String = "",
    val checkInTimeMs: Long = 0L,
    val checkOutTimeMs: Long = 0L,
    val checkInLat: Double = 0.0,
    val checkInLng: Double = 0.0,
    val checkInAddress: String = "",
    val checkOutLat: Double = 0.0,
    val checkOutLng: Double = 0.0,
    val checkOutAddress: String = "",
    val selfieNote: String = "",
    val status: String = "CHECKED_IN",
    val locationType: String = "OFFICE_1",
    val targetSiteId: String = "office_1",
    val distanceMeters: Double = 0.0,
    val geofenceStatus: String = "VERIFIED",
    val mockLocationFlagged: Boolean = false,
    val adminCorrectionNote: String = "",
    val startOdometerKm: Long = 0L,
    val gpsDistanceKm: Double = 0.0,
    val liveLatitude: Double = 0.0,
    val liveLongitude: Double = 0.0,
    val lastSpeedKmh: Double = 0.0,
    val maxSpeedKmh: Double = 0.0,
    val overspeedCount: Int = 0,
    val lastTelemetryAtMs: Long = 0L,
    val approvalStatus: String = "PENDING",
    val approvedBy: String = "",
    val approvedAtMs: Long = 0L,
    val markedByUid: String = "",
    val travelMode: String = "BIKE",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ServiceTicket(
    @DocumentId val id: String = "",
    val customerId: String = "",
    val customerName: String = "",
    val employeeId: String = "",
    val assigneeName: String = "",
    val category: String = "MAINTENANCE",
    val title: String = "",
    val description: String = "",
    val locationLabel: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val priority: String = "MEDIUM",
    val status: String = "PENDING",
    val photoUri1: String = "",
    val photoUri2: String = "",
    val dailyWorkPhotoUris: List<String> = emptyList(),
    val dailyWorkLogs: List<String> = emptyList(),
    val completionPhotoUris: List<String> = emptyList(),
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FiberCutReport(
    @DocumentId val id: String = "",
    val technicianId: String = "",
    val technicianName: String = "",
    val customerName: String = "",
    val routeSection: String = "",
    val cableType: String = "",
    val coreColour: String = "",
    val numberOfCores: Long = 24L,
    val numberOfJoints: Long = 0L,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val beforePhotoNote: String = "",
    val afterPhotoNote: String = "",
    val status: String = "REPORTED",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class InventoryItem(
    @DocumentId val id: String = "",
    val name: String = "",
    val sku: String = "",
    val category: String = "CABLE",
    val quantity: Long = 0L,
    val unit: String = "pcs",
    val minThreshold: Long = 5L,
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MaterialRequest(
    @DocumentId val id: String = "",
    val userId: String = "",
    val staffName: String = "",
    val itemName: String = "",
    val quantity: Long = 1L,
    val unit: String = "pcs",
    val notes: String = "",
    val status: String = "PENDING",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

enum class ExpenseCategory(val label: String) {
    PETROL("Petrol"),
    VEHICLE_MAINTENANCE("Vehicle Maintenance"),
    FOOD("Food"),
    TRAVEL("Travel"),
    NETWORKING_MATERIALS("Networking Materials"),
    FIBER_CABLE_MATERIALS("Fiber Cable Materials"),
    CCTV_EQUIPMENT("CCTV Equipment"),
    EMERGENCY_PURCHASES("Emergency Purchases"),
    OTHER_EXPENSES("Other Expenses");

    companion object {
        fun fromRaw(raw: String?): ExpenseCategory =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: OTHER_EXPENSES
    }
}

enum class ExpensePaymentMethod(val label: String) {
    GOOGLE_PAY("Google Pay"),
    UPI("Other UPI App"),
    CASH("Cash"),
    CARD("Company Card"),
    COMPANY_TRANSFER("Bank Transfer");

    companion object {
        fun fromRaw(raw: String?): ExpensePaymentMethod =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UPI
    }
}

enum class UpiPaymentStatus(val label: String) {
    NOT_APPLICABLE("Cash / Non-UPI"),
    INITIATED("Initiated"),
    CLIENT_REPORTED_SUCCESS("Client Reported Success (Unverified)"),
    FAILED("Failed"),
    CANCELLED("Cancelled"),
    UNKNOWN("Unknown / Pending Verification");

    companion object {
        fun fromRaw(raw: String?): UpiPaymentStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

@Keep
@IgnoreExtraProperties
data class ExpenseRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val employeeId: String = "",
    val employeeName: String = "",
    val category: String = "PETROL",
    val amount: Double = 0.0,
    val odometerKm: Long = 0L,
    val description: String = "",
    val paymentMethod: String = "GOOGLE_PAY",
    val upiPayeeId: String = "",
    val transactionReference: String = "",
    val upiStatus: String = "NOT_APPLICABLE",
    val billPhotoPath: String = "",
    val receiptUrl: String = "",
    val expenseDate: String = "",
    @ServerTimestamp val submittedAt: Timestamp? = null,
    val approvalStatus: String = "PENDING",
    val approvedBy: String = "",
    @ServerTimestamp val approvedAt: Timestamp? = null,
    val rejectionReason: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UpiConfig(
    @DocumentId val id: String = "",
    val companyUpiId: String = "7300100108@ptaxis",
    val payeeName: String = "SYED KHASIM",
    val defaultNote: String = "HIGHWAY EYE NETWORK",
    val updatedBy: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PaymentRecord(
    @DocumentId val id: String = "",
    val customerId: String = "",
    val customerName: String = "",
    val collectedByUid: String = "",
    val collectedByName: String = "",
    val amountInr: Double = 0.0,
    val mode: String = "UPI",
    val referenceNo: String = "",
    val status: String = "PENDING",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LeaveRequest(
    @DocumentId val id: String = "",
    val userId: String = "",
    val staffName: String = "",
    val leaveType: String = "CASUAL",
    val startDate: String = "",
    val endDate: String = "",
    val reason: String = "",
    val status: String = "PENDING",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class DashboardMetrics(
    val totalEmployees: Int = 0,
    val activeTickets: Int = 0,
    val pendingTickets: Int = 0,
    val completedProjects: Int = 0,
    val pendingPayments: Int = 0,
    val todayAttendance: Int = 0
)

@Keep
@IgnoreExtraProperties
data class SpeedAlertPolicy(
    @DocumentId val id: String = "speed_alert_policy",
    val odometerTrackingEnabled: Boolean = true,
    val speedAlertsEnabled: Boolean = true,
    val steppedAlertsEnabled: Boolean = true,
    val step1WarningKmh: Int = 40,
    val step2AlertKmh: Int = 60,
    val step3CriticalKmh: Int = 80,
    val disabledStaffUids: List<String> = emptyList(),
    val updatedBy: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun isAlertEnabledFor(uid: String): Boolean =
        odometerTrackingEnabled && speedAlertsEnabled && uid !in disabledStaffUids
}

@Keep
@IgnoreExtraProperties
data class StaffLocationRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val employeeId: String = "",
    val employeeName: String = "",
    val shiftId: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val speedKmh: Double = 0.0,
    val gpsDistanceKm: Double = 0.0,
    val timestampMs: Long = 0L,
    val trackingActive: Boolean = false,
    val mockLocationFlagged: Boolean = false,
    val checkInLat: Double = 0.0,
    val checkInLng: Double = 0.0,
    val checkOutLat: Double = 0.0,
    val checkOutLng: Double = 0.0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MapTileProviderConfig(
    @DocumentId val id: String = "map_config",
    val providerName: String = "OpenFreeMap Liberty (OSM Vector)",
    val styleUrl: String = DEFAULT_OSM_STYLE_URL,
    val attributionText: String = "© OpenStreetMap contributors",
    val maxOfflineZoom: Int = 14,
    val maxOfflineTiles: Int = 3000,
    val updatedBy: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    companion object {
        const val DEFAULT_OSM_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
        const val BRIGHT_OSM_STYLE_URL = "https://tiles.openfreemap.org/styles/bright"
        const val POSITRON_OSM_STYLE_URL = "https://tiles.openfreemap.org/styles/positron"
    }
}


