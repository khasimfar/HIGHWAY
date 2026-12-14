package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class AttendanceLocationType(val label: String) {
    OFFICE_1("Office 1"),
    OFFICE_2("Office 2"),
    CUSTOMER_SITE("Customer Site");

    companion object {
        fun fromRaw(raw: String?): AttendanceLocationType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: OFFICE_1
    }
}

@Keep
@IgnoreExtraProperties
data class OfficeLocationConfig(
    @DocumentId val id: String = "",
    val officeKey: String = "office_1",
    val name: String = "Office 1 - Main Hub",
    val address: String = "NH-44 Highway Operations Center",
    val latitude: Double = 28.6139,
    val longitude: Double = 77.2090,
    val radiusMeters: Double = 100.0,
    val active: Boolean = true,
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CompanyConfig(
    @DocumentId val id: String = "",
    val companyName: String = "HIGHWAY EYE NETWORK",
    val office1Address: String = "Office 1 - Highway Operations Hub",
    val office2Address: String = "Office 2 - Regional Fiber Depot",
    val currencyCode: String = "INR",
    val currencySymbol: String = "₹",
    val appLanguage: String = "English",
    val defaultTaxRatePercent: Double = 18.0,
    val businessGstin: String = "",
    val businessState: String = "Delhi",
    val billingMode: String = "GST_AND_NON_GST",
    val businessType: String = "TRADING_AND_SERVICE",
    val bankDetails: String = "",
    val invoicePrefix: String = "HEN",
    val authorizedSignatory: String = "Authorised Signatory",
    val upiId: String = "highwayeye@okicici",
    val anpId: String = "",
    val railwireApiAuthorized: Boolean = false,
    val whatsappSupportPhone: String = "",
    val supportEmail: String = "admin@anamnetworks.com",
    val mailTicketEnabled: Boolean = true,
    val customerConfirmationMailEnabled: Boolean = true,
    val updatedBy: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SalarySetting(
    @DocumentId val id: String = "",
    val staffUid: String = "",
    val staffName: String = "",
    val employeeId: String = "",
    val dailyWageInr: Double = 700.0,
    val halfDayFactor: Double = 0.5,
    val overtimeHourlyRate: Double = 120.0,
    val paidLeaveAllowance: Int = 0,
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SalaryRecord(
    @DocumentId val id: String = "",
    val staffUid: String = "",
    val staffName: String = "",
    val employeeId: String = "",
    val monthKey: String = "",
    val approvedWorkingDays: Double = 0.0,
    val halfDays: Int = 0,
    val paidLeaveDays: Int = 0,
    val unpaidLeaveDays: Int = 0,
    val holidayDays: Int = 0,
    val dailyWageInr: Double = 700.0,
    val overtimeHours: Double = 0.0,
    val overtimeAmount: Double = 0.0,
    val deductions: Double = 0.0,
    val adjustments: Double = 0.0,
    val netSalaryInr: Double = 0.0,
    val status: String = "CALCULATED",
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SalaryPaymentRequest(
    @DocumentId val id: String = "",
    val staffUid: String = "",
    val staffName: String = "",
    val employeeId: String = "",
    val monthKey: String = "",
    val approvedWorkingDays: Double = 0.0,
    val dailyWageInr: Double = 700.0,
    val requestedAmountInr: Double = 0.0,
    val notes: String = "",
    val status: String = "PENDING",
    val paymentReference: String = "",
    val reviewedBy: String = "",
    val reviewedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ServiceEstimate(
    @DocumentId val id: String = "",
    val estimateNumber: String = "",
    val ticketId: String = "",
    val ticketNumber: String = "",
    val customerUid: String = "",
    val customerName: String = "",
    val customerPhone: String = "",
    val customerAddress: String = "",
    val itemDescription: String = "",
    val quantity: Double = 1.0,
    val unitPrice: Double = 0.0,
    val labourCharges: Double = 0.0,
    val additionalCharges: Double = 0.0,
    val discount: Double = 0.0,
    val taxRatePercent: Double = 18.0,
    val grandTotal: Double = 0.0,
    val termsAndConditions: String = "50% advance on approval, balance on work completion.",
    val validityDate: String = "",
    val status: String = "PENDING_ADMIN_APPROVAL",
    val createdBy: String = "",
    val createdByName: String = "",
    val approvedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ServiceInvoice(
    @DocumentId val id: String = "",
    val invoiceNumber: String = "",
    val ticketId: String = "",
    val ticketNumber: String = "",
    val customerUid: String = "",
    val customerName: String = "",
    val customerPhone: String = "",
    val customerAddress: String = "",
    val itemDescription: String = "",
    val quantity: Double = 1.0,
    val rate: Double = 0.0,
    val labourCharges: Double = 0.0,
    val taxRatePercent: Double = 18.0,
    val discount: Double = 0.0,
    val totalAmount: Double = 0.0,
    val paidAmount: Double = 0.0,
    val balanceAmount: Double = 0.0,
    val dueDate: String = "",
    val paymentStatus: String = "PENDING_ADMIN_APPROVAL",
    val createdBy: String = "",
    val createdByName: String = "",
    val approvedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AuditLogEntry(
    @DocumentId val id: String = "",
    val actorUid: String = "",
    val actorRole: String = "",
    val action: String = "",
    val targetCollection: String = "",
    val recordId: String = "",
    val summary: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)
