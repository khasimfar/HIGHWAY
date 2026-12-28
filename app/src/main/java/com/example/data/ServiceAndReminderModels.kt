package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ReminderType(
    val hour: Int,
    val minute: Int,
    val timeLabel: String,
    val title: String,
    val message: String,
    val deepLinkRoute: String
) {
    WAKE_UP_8AM(
        hour = 8,
        minute = 0,
        timeLabel = "08:00 AM",
        title = "Wake Up Alarm",
        message = "Good morning! Wake up. Get ready for HIGHWAY EYE NETWORK office duty.",
        deepLinkRoute = "REMINDERS"
    ),
    CHECK_IN_9AM(
        hour = 9,
        minute = 0,
        timeLabel = "09:00 AM",
        title = "Office Check-In",
        message = "Your office duty starts at 9:00 AM. Please check in with selfie, GPS & bike odometer.",
        deepLinkRoute = "ATTENDANCE"
    ),
    OFFICE_CALL_9AM(
        hour = 9,
        minute = 0,
        timeLabel = "09:00 AM",
        title = "Office Call Reminder",
        message = "Are you coming to office today?",
        deepLinkRoute = "REMINDERS"
    ),
    LUNCH_1PM(
        hour = 13,
        minute = 0,
        timeLabel = "01:00 PM",
        title = "Lunch Reminder",
        message = "HIGHWAY EYE NETWORK: It is time for lunch. Please have your lunch.",
        deepLinkRoute = "REMINDERS"
    ),
    CHECK_OUT_7PM(
        hour = 19,
        minute = 0,
        timeLabel = "07:00 PM",
        title = "Office Check-Out",
        message = "Your duty time is completed. Please check out now with bike odometer & GPS.",
        deepLinkRoute = "ATTENDANCE"
    ),
    HOME_ARRIVAL_9PM(
        hour = 21,
        minute = 0,
        timeLabel = "09:00 PM",
        title = "Home Arrival Check",
        message = "Have you reached your home safely?",
        deepLinkRoute = "REMINDERS"
    );

    companion object {
        fun fromRaw(raw: String?): ReminderType =
            entries.firstOrNull { it.name == raw } ?: WAKE_UP_8AM
    }
}

enum class CustomerServiceCategory(val label: String) {
    NEW_CCTV_INSTALLATION("New CCTV Installation"),
    NEW_INTERNET_CONNECTION("New Internet Connection"),
    SITE_VISIT_MAINTENANCE("Site Visit & Maintenance"),
    CAMERAS_PROBLEM("Cameras Problem"),
    INTERNET_PROBLEM("Internet Problem"),
    INTERNET_NOT_WORKING("Internet not working"),
    SLOW_INTERNET("Slow internet"),
    FREQUENT_DISCONNECTION("Frequent Disconnection"),
    ROUTER_PROBLEM("Router problem"),
    CCTV_CAMERA_PROBLEM("CCTV camera problem"),
    CCTV_INSTALLATION("CCTV installation"),
    NETWORKING_PROBLEM("Networking problem"),
    FIBER_CABLE_CUT("Fiber cable cut"),
    FIBER_MAINTENANCE("Fiber maintenance"),
    WIFI_PROBLEM("Wi-Fi Problem"),
    OTHER_COMPLAINTS("Other complaints");

    val requiresPhotos: Boolean
        get() = when (this) {
            NEW_CCTV_INSTALLATION,
            NEW_INTERNET_CONNECTION,
            CCTV_INSTALLATION,
            INTERNET_PROBLEM,
            INTERNET_NOT_WORKING,
            SLOW_INTERNET,
            FREQUENT_DISCONNECTION,
            WIFI_PROBLEM,
            ROUTER_PROBLEM -> false
            else -> true
        }

    companion object {
        val HIGHLIGHTED_CATEGORIES: List<CustomerServiceCategory> = listOf(
            NEW_CCTV_INSTALLATION,
            NEW_INTERNET_CONNECTION,
            SITE_VISIT_MAINTENANCE,
            CAMERAS_PROBLEM,
            INTERNET_PROBLEM
        )

        fun fromLabel(label: String?): CustomerServiceCategory {
            val clean = label?.trim().orEmpty()
            if (clean.equals("Fiber Cable Damage", ignoreCase = true)) return FIBER_CABLE_CUT
            if (clean.equals("Other", ignoreCase = true)) return OTHER_COMPLAINTS
            return entries.firstOrNull { it.label.equals(clean, ignoreCase = true) } ?: OTHER_COMPLAINTS
        }
    }
}

enum class TicketPriority(val value: String, val label: String) {
    LOW("LOW", "Low"),
    MEDIUM("MEDIUM", "Medium"),
    HIGH("HIGH", "High"),
    URGENT("URGENT", "Urgent");

    companion object {
        fun normalize(raw: String?): TicketPriority {
            return when (raw?.trim()?.uppercase()) {
                "LOW" -> LOW
                "MEDIUM", "NORMAL" -> MEDIUM
                "HIGH" -> HIGH
                "URGENT", "CRITICAL" -> URGENT
                else -> MEDIUM
            }
        }
    }
}

enum class SatisfactionOption(val code: Int, val label: String, val triggersReopen: Boolean) {
    FULLY_SATISFIED(1, "1 - Fully satisfied", false),
    PARTIALLY_SATISFIED(2, "2 - Partially satisfied", false),
    NOT_SATISFIED(3, "3 - Not satisfied", true),
    TECHNICIAN_REVISIT(4, "4 - Request technician revisit", true),
    HUMAN_SUPPORT(5, "5 - Speak to human support", true);

    companion object {
        fun fromCode(code: Int): SatisfactionOption =
            entries.firstOrNull { it.code == code } ?: NOT_SATISFIED
    }
}

@Keep
@IgnoreExtraProperties
data class EmployeeReminderRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val employeeId: String = "",
    val employeeName: String = "",
    val reminderType: String = ReminderType.WAKE_UP_8AM.name,
    val hour: Int = 8,
    val minute: Int = 0,
    val enabled: Boolean = true,
    val snoozeCount: Int = 0,
    val lastAction: String = "SCHEDULED",
    val lastActionAtMs: Long = 0L,
    val note: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class EmployeeDailyStatus(
    @DocumentId val id: String = "",
    val userId: String = "",
    val employeeId: String = "",
    val employeeName: String = "",
    val dateKey: String = "",
    val wakeUpStatus: String = "PENDING",
    val wakeUpTimeMs: Long = 0L,
    val officeCallResponse: String = "PENDING",
    val officeCallNotes: String = "",
    val lunchStartMs: Long = 0L,
    val lunchEndMs: Long = 0L,
    val lunchDurationMinutes: Int = 0,
    val checkOutTimeMs: Long = 0L,
    val liveTrackingActive: Boolean = false,
    val homeArrivalStatus: String = "PENDING",
    val homeArrivalTimeMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CustomerDirectoryEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val customerCode: String = "",
    val customerId: String = "",
    val name: String = "",
    val phone: String = "",
    val mobile: String = "",
    val serviceId: String = "",
    val address: String = "",
    val planName: String = "Fiber Broadband",
    val aiCallConsent: Boolean = true,
    val aiOptOut: Boolean = false,
    val preferredLanguage: String = "English / Hindi",
    val qrStatus: String = "NONE",
    val qrUpdatedAtMs: Long = 0L,
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class CustomerQrDirectoryItem(
    val docId: String = "",
    val customerId: String = "",
    val name: String = "",
    val mobile: String = "",
    val maskedMobile: String = "",
    val serviceId: String = "",
    val address: String = "",
    val qrStatus: String = "NONE",
    val qrUpdatedAtMs: Long = 0L
)

data class CustomerPortalQrResult(
    val customerDocId: String = "",
    val customerId: String = "",
    val name: String = "",
    val maskedMobile: String = "",
    val serviceId: String = "",
    val qrStatus: String = "ACTIVE",
    val qrUrl: String = ""
)

@Keep
@IgnoreExtraProperties
data class TicketReplyEntry(
    val message: String = "",
    val sentByUid: String = "",
    val sentByName: String = "",
    val sentByRole: String = "",
    val sentAt: String = "",
    val viaWhatsAppApi: Boolean = false
)

@Keep
@IgnoreExtraProperties
data class CustomerServiceTicket(
    @DocumentId val id: String = "",
    val ticketNumber: String = "",
    val customerUid: String = "",
    val customerId: String = "",
    val customerName: String = "",
    val customerMobile: String = "",
    val serviceId: String = "",
    val address: String = "",
    val category: String = CustomerServiceCategory.INTERNET_NOT_WORKING.label,
    val description: String = "",
    val photoUri1: String = "",
    val photoUri2: String = "",
    val photoUrls: List<String> = emptyList(),
    val beforePhotoUri1: String = "",
    val beforePhotoUri2: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val preferredAppointmentTime: String = "Today 10:00 AM - 01:00 PM",
    val preferredSlot: String = "",
    val assignedStaffUid: String = "",
    val assignedStaffName: String = "",
    val assignedTechnicianId: String = "",
    val assignedAt: String = "",
    val scheduledStart: String = "",
    val scheduledEnd: String = "",
    val actualCheckInAt: String = "",
    val assignmentHistory: List<TicketAssignmentHistoryEntry> = emptyList(),
    val rescheduleHistory: List<TicketRescheduleHistoryEntry> = emptyList(),
    val baseVisitingChargeInr: Int = 0,
    val distanceFromMedakKm: Double = 0.0,
    val extraDistanceKm: Double = 0.0,
    val petrolChargeApplicable: Boolean = false,
    val freeServiceApplied: Boolean = false,
    val freeServiceNumber: Int = 0,
    val freeServicesRemainingAfter: Int = 0,
    val installationDateIso: String = "",
    val chargePolicySummary: String = "",
    val latestReplyMessage: String = "",
    val latestReplyByName: String = "",
    val latestReplyByRole: String = "",
    val latestReplyAt: String = "",
    val replyHistory: List<TicketReplyEntry> = emptyList(),
    val priority: String = "NORMAL",
    val status: String = "AVAILABLE",
    val resolutionRemarks: String = "",
    val aiCallConsent: Boolean = true,
    val aiOptOut: Boolean = false,
    val aiConfirmationStatus: String = "PENDING",
    val arrivalNotified: Boolean = false,
    val dailyWorkPhotoUris: List<String> = emptyList(),
    val dailyWorkLogs: List<String> = emptyList(),
    val dailyWorkNotes: String = "",
    val completionNotes: String = "",
    val completionPhotoUri1: String = "",
    val completionPhotoUri2: String = "",
    val completionPhotoUris: List<String> = emptyList(),
    val customerSignatureData: String = "",
    val customerSignaturePhotoUri: String = "",
    val completedAtMs: Long = 0L,
    val adminApprovalStatus: String = "PENDING",
    val adminApprovedBy: String = "",
    val pdfSharedWithCustomer: Boolean = false,
    val reopenCount: Int = 0,
    val railwireTicketId: String = "",
    val railwireSyncStatus: String = "NOT_CONNECTED",
    val railwireLastSyncMs: Long = 0L,
    val railwireError: String = "",
    val sourceChannel: String = "APK",
    val whatsappSenderPhone: String = "",
    val whatsappMessageId: String = "",
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val effectiveAssignedTechnicianId: String
        get() = assignedTechnicianId.ifBlank { assignedStaffUid }

    val formattedScheduledVisitIst: String
        get() = TicketScheduling.formatScheduledWindowIst(
            scheduledStartUtc = scheduledStart,
            scheduledEndUtc = scheduledEnd,
            fallback = preferredAppointmentTime
        )

    val formattedAssignedOnIst: String
        get() = TicketScheduling.formatIstDateTime(assignedAt)

    val formattedCheckInIst: String
        get() = TicketScheduling.formatIstDateTime(actualCheckInAt)

    val formattedCreatedAtIst: String
        get() = createdAt?.let { TicketScheduling.formatIstDateTime(TicketScheduling.epochMillisToUtcIso(it.toDate().time)) }.orEmpty()

    val formattedLatestReplyAtIst: String
        get() = TicketScheduling.formatIstDateTime(latestReplyAt)

    val resolvedChargeEstimate: ServiceChargeEstimate
        get() {
            val warranty = if (freeServiceApplied) {
                NewInstallationWarrantyStatus(
                    isNewInstallationCustomer = true,
                    installationDateIso = installationDateIso,
                    usedFreeServices = (freeServiceNumber - 1).coerceAtLeast(0),
                    freeServicesRemaining = (freeServicesRemainingAfter + 1).coerceAtLeast(1),
                    isWithinOneYear = true,
                    isEligibleForFreeService = true,
                    serviceNumberIfApplied = freeServiceNumber.coerceIn(1, ServiceChargePolicy.NEW_INSTALL_FREE_SERVICES_LIMIT),
                    statusNote = "Free Service #$freeServiceNumber/${ServiceChargePolicy.NEW_INSTALL_FREE_SERVICES_LIMIT} applied • Fuel charges applicable"
                )
            } else {
                NewInstallationWarrantyStatus(
                    isNewInstallationCustomer = installationDateIso.isNotBlank(),
                    installationDateIso = installationDateIso
                )
            }
            return ServiceChargePolicy.estimateForTicket(
                category = category,
                latitude = latitude,
                longitude = longitude,
                warranty = warranty
            )
        }

    fun isUrgentTicket(): Boolean =
        priority.equals("URGENT", ignoreCase = true) || status.equals("URGENT", ignoreCase = true)
}

@Keep
@IgnoreExtraProperties
data class TicketAssignment(
    @DocumentId val id: String = "",
    val ticketId: String = "",
    val ticketNumber: String = "",
    val staffUid: String = "",
    val staffName: String = "",
    val assignedByUid: String = "",
    val etaLabel: String = "",
    val status: String = "ASSIGNED",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AiCallLog(
    @DocumentId val id: String = "",
    val ticketId: String = "",
    val ticketNumber: String = "",
    val customerUid: String = "",
    val customerName: String = "",
    val phoneMasked: String = "",
    val callStage: String = "CONFIRMATION",
    val consentVerified: Boolean = true,
    val optOutRequested: Boolean = false,
    val dtmfChoice: String = "",
    val outcome: String = "CONFIRMED",
    val transcript: String = "",
    val aiSummary: String = "",
    val durationSec: Int = 0,
    val retryCount: Int = 0,
    val humanCallbackRequested: Boolean = false,
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CustomerFeedback(
    @DocumentId val id: String = "",
    val ticketId: String = "",
    val ticketNumber: String = "",
    val customerUid: String = "",
    val customerName: String = "",
    val assignedStaffUid: String = "",
    val assignedStaffName: String = "",
    val ratingCode: Int = 1,
    val ratingLabel: String = "",
    val comments: String = "",
    val reopenTriggered: Boolean = false,
    val urgentEscalated: Boolean = false,
    val callbackRequested: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class TechnicianPerformance(
    @DocumentId val id: String = "",
    val staffUid: String = "",
    val staffName: String = "",
    val employeeId: String = "",
    val completedTickets: Int = 0,
    val satisfiedCount: Int = 0,
    val partialCount: Int = 0,
    val dissatisfiedCount: Int = 0,
    val reopenCount: Int = 0,
    val avgSatisfactionScore: Double = 0.0,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CustomerNotification(
    @DocumentId val id: String = "",
    val targetUid: String = "",
    val targetRole: String = "CUSTOMER",
    val ticketId: String = "",
    val ticketNumber: String = "",
    val title: String = "",
    val message: String = "",
    val type: String = "TICKET_NEW",
    val read: Boolean = false,
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class AdminAiDashboardMetrics(
    val totalTickets: Int = 0,
    val newTickets: Int = 0,
    val assignedTickets: Int = 0,
    val activeTickets: Int = 0,
    val completedTickets: Int = 0,
    val closedTickets: Int = 0,
    val reopenedTickets: Int = 0,
    val urgentTickets: Int = 0,
    val satisfactionRatePercent: Int = 100,
    val aiCallsCompleted: Int = 0,
    val missedAiCalls: Int = 0,
    val callbackRequests: Int = 0
)
