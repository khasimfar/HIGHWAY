package com.example.data

import com.google.firebase.Firebase
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class CustomerServiceRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUid(): String =
        auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in.")

    private fun <T> Flow<T>.guardErrors(uid: String, op: OperationType, path: String): Flow<T> =
        catch { err ->
            val fsErr = generateSequence(err) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && err is CancellationException) throw err
            if (auth.currentUser?.uid == uid) {
                (fsErr ?: err as? Exception)?.let { handleFirestoreError(it, op, path) }
            }
            throw err
        }

    private fun parseAnyStringList(raw: Any?): List<String> = when (raw) {
        is List<*> -> raw.mapNotNull { item ->
            when (item) {
                is String -> item
                is Map<*, *> -> item["note"]?.toString()
                    ?: item["message"]?.toString()
                    ?: item["summary"]?.toString()
                    ?: item.values.firstOrNull()?.toString()
                null -> null
                else -> item.toString()
            }
        }
        is String -> if (raw.isBlank()) emptyList() else listOf(raw)
        else -> emptyList()
    }

    private fun parseAssignmentHistory(raw: Any?): List<TicketAssignmentHistoryEntry> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            TicketAssignmentHistoryEntry(
                technicianId = m["technicianId"]?.toString().orEmpty(),
                technicianName = m["technicianName"]?.toString().orEmpty(),
                assignedAt = m["assignedAt"]?.toString().orEmpty(),
                assignedByUid = m["assignedByUid"]?.toString().orEmpty(),
                reason = m["reason"]?.toString().orEmpty()
            )
        }
    }

    private fun parseRescheduleHistory(raw: Any?): List<TicketRescheduleHistoryEntry> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            TicketRescheduleHistoryEntry(
                previousStart = m["previousStart"]?.toString().orEmpty(),
                previousEnd = m["previousEnd"]?.toString().orEmpty(),
                newStart = m["newStart"]?.toString().orEmpty(),
                newEnd = m["newEnd"]?.toString().orEmpty(),
                changedAt = m["changedAt"]?.toString().orEmpty(),
                changedByUid = m["changedByUid"]?.toString().orEmpty(),
                reason = m["reason"]?.toString().orEmpty()
            )
        }
    }

    private fun parseReplyHistory(raw: Any?): List<TicketReplyEntry> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            TicketReplyEntry(
                message = m["message"]?.toString().orEmpty(),
                sentByUid = m["sentByUid"]?.toString().orEmpty(),
                sentByName = m["sentByName"]?.toString().orEmpty(),
                sentByRole = m["sentByRole"]?.toString().orEmpty(),
                sentAt = m["sentAt"]?.toString().orEmpty(),
                viaWhatsAppApi = m["viaWhatsAppApi"] as? Boolean ?: false
            )
        }
    }

    private fun parseLong(raw: Any?): Long = when (raw) {
        is Number -> raw.toLong()
        is String -> raw.trim().toLongOrNull() ?: 0L
        else -> 0L
    }

    private fun parseInt(raw: Any?): Int = when (raw) {
        is Number -> raw.toInt()
        is String -> raw.trim().toIntOrNull() ?: 0
        else -> 0
    }

    private fun parseDouble(raw: Any?): Double = when (raw) {
        is Number -> raw.toDouble()
        is String -> raw.trim().toDoubleOrNull() ?: 0.0
        else -> 0.0
    }

    private fun parseServiceTicketDoc(doc: DocumentSnapshot): CustomerServiceTicket? {
        runCatching {
            doc.toObject(CustomerServiceTicket::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?.copy(id = doc.id)
        }.getOrNull()?.let { return it }

        return runCatching {
            val d = doc.data ?: return null
            android.util.Log.w("CustomerServiceRepo", "Fallback parsing service_tickets/${doc.id}")
            CustomerServiceTicket(
                id = doc.id,
                ticketNumber = d["ticketNumber"]?.toString().orEmpty().ifBlank { doc.id },
                customerUid = d["customerUid"]?.toString().orEmpty(),
                customerId = d["customerId"]?.toString().orEmpty(),
                customerName = d["customerName"]?.toString().orEmpty(),
                customerMobile = d["customerMobile"]?.toString().orEmpty(),
                serviceId = d["serviceId"]?.toString().orEmpty(),
                address = d["address"]?.toString().orEmpty(),
                category = d["category"]?.toString().orEmpty().ifBlank { CustomerServiceCategory.INTERNET_NOT_WORKING.label },
                description = d["description"]?.toString().orEmpty(),
                photoUri1 = d["photoUri1"]?.toString().orEmpty(),
                photoUri2 = d["photoUri2"]?.toString().orEmpty(),
                photoUrls = parseAnyStringList(d["photoUrls"]),
                beforePhotoUri1 = d["beforePhotoUri1"]?.toString().orEmpty(),
                beforePhotoUri2 = d["beforePhotoUri2"]?.toString().orEmpty(),
                latitude = parseDouble(d["latitude"]),
                longitude = parseDouble(d["longitude"]),
                preferredAppointmentTime = d["preferredAppointmentTime"]?.toString().orEmpty(),
                preferredSlot = d["preferredSlot"]?.toString().orEmpty(),
                assignedStaffUid = d["assignedStaffUid"]?.toString().orEmpty(),
                assignedStaffName = d["assignedStaffName"]?.toString().orEmpty(),
                assignedTechnicianId = d["assignedTechnicianId"]?.toString().orEmpty(),
                assignedAt = d["assignedAt"]?.toString().orEmpty(),
                scheduledStart = d["scheduledStart"]?.toString().orEmpty(),
                scheduledEnd = d["scheduledEnd"]?.toString().orEmpty(),
                actualCheckInAt = d["actualCheckInAt"]?.toString().orEmpty(),
                assignmentHistory = parseAssignmentHistory(d["assignmentHistory"]),
                rescheduleHistory = parseRescheduleHistory(d["rescheduleHistory"]),
                baseVisitingChargeInr = parseInt(d["baseVisitingChargeInr"]),
                distanceFromMedakKm = parseDouble(d["distanceFromMedakKm"]),
                extraDistanceKm = parseDouble(d["extraDistanceKm"]),
                petrolChargeApplicable = d["petrolChargeApplicable"] as? Boolean ?: false,
                freeServiceApplied = d["freeServiceApplied"] as? Boolean ?: false,
                freeServiceNumber = parseInt(d["freeServiceNumber"]),
                freeServicesRemainingAfter = parseInt(d["freeServicesRemainingAfter"]),
                installationDateIso = d["installationDateIso"]?.toString().orEmpty(),
                chargePolicySummary = d["chargePolicySummary"]?.toString().orEmpty(),
                latestReplyMessage = d["latestReplyMessage"]?.toString().orEmpty(),
                latestReplyByName = d["latestReplyByName"]?.toString().orEmpty(),
                latestReplyByRole = d["latestReplyByRole"]?.toString().orEmpty(),
                latestReplyAt = d["latestReplyAt"]?.toString().orEmpty(),
                replyHistory = parseReplyHistory(d["replyHistory"]),
                priority = d["priority"]?.toString().orEmpty().ifBlank { "NORMAL" },
                status = d["status"]?.toString().orEmpty().ifBlank { "OPEN" },
                resolutionRemarks = d["resolutionRemarks"]?.toString().orEmpty(),
                aiCallConsent = d["aiCallConsent"] as? Boolean ?: true,
                aiOptOut = d["aiOptOut"] as? Boolean ?: false,
                aiConfirmationStatus = d["aiConfirmationStatus"]?.toString().orEmpty().ifBlank { "PENDING" },
                arrivalNotified = d["arrivalNotified"] as? Boolean ?: false,
                dailyWorkPhotoUris = parseAnyStringList(d["dailyWorkPhotoUris"]),
                dailyWorkLogs = parseAnyStringList(d["dailyWorkLogs"]),
                dailyWorkNotes = d["dailyWorkNotes"]?.toString().orEmpty(),
                completionNotes = d["completionNotes"]?.toString().orEmpty(),
                completionPhotoUri1 = d["completionPhotoUri1"]?.toString().orEmpty(),
                completionPhotoUri2 = d["completionPhotoUri2"]?.toString().orEmpty(),
                completionPhotoUris = parseAnyStringList(d["completionPhotoUris"]),
                customerSignatureData = d["customerSignatureData"]?.toString().orEmpty(),
                customerSignaturePhotoUri = d["customerSignaturePhotoUri"]?.toString().orEmpty(),
                completedAtMs = parseLong(d["completedAtMs"]),
                adminApprovalStatus = d["adminApprovalStatus"]?.toString().orEmpty().ifBlank { "PENDING" },
                adminApprovedBy = d["adminApprovedBy"]?.toString().orEmpty(),
                pdfSharedWithCustomer = d["pdfSharedWithCustomer"] as? Boolean ?: false,
                reopenCount = parseInt(d["reopenCount"]),
                railwireTicketId = d["railwireTicketId"]?.toString().orEmpty(),
                railwireSyncStatus = d["railwireSyncStatus"]?.toString().orEmpty().ifBlank { "NOT_CONNECTED" },
                railwireLastSyncMs = parseLong(d["railwireLastSyncMs"]),
                railwireError = d["railwireError"]?.toString().orEmpty(),
                sourceChannel = d["sourceChannel"]?.toString().orEmpty().ifBlank { "APK" },
                whatsappSenderPhone = d["whatsappSenderPhone"]?.toString().orEmpty(),
                whatsappMessageId = d["whatsappMessageId"]?.toString().orEmpty(),
                createdBy = d["createdBy"]?.toString().orEmpty(),
                createdAt = runCatching { doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }.getOrNull(),
                updatedAt = runCatching { doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }.getOrNull()
            )
        }.onFailure { err ->
            android.util.Log.e("CustomerServiceRepo", "Skipped unreadable service ticket ${doc.id}: ${err.message}")
        }.getOrNull()
    }

    fun observeServiceTickets(role: UserRole): Flow<List<CustomerServiceTicket>> = flow {
        val uid = requireUid()
        when (role) {
            UserRole.ADMIN, UserRole.ACCOUNTS -> {
                emitAll(
                    db.collection("service_tickets").snapshots().map { snap ->
                        snap.documents.mapNotNull { parseServiceTicketDoc(it) }
                            .sortedByDescending { it.createdAt?.toDate()?.time ?: it.completedAtMs }
                    }.guardErrors(uid, OperationType.LIST, "service_tickets")
                )
            }
            UserRole.STAFF -> {
                val mineFlow = db.collection("service_tickets")
                    .whereEqualTo("assignedStaffUid", uid)
                    .snapshots()
                    .map { snap ->
                        snap.documents.mapNotNull { parseServiceTicketDoc(it) }
                    }
                    .guardErrors(uid, OperationType.LIST, "service_tickets")
                val poolFlow = db.collection("service_tickets")
                    .whereEqualTo("assignedStaffUid", "")
                    .whereIn("status", listOf("NEW", "AVAILABLE", "OPEN"))
                    .snapshots()
                    .map { snap ->
                        snap.documents.mapNotNull { parseServiceTicketDoc(it) }
                    }
                    .guardErrors(uid, OperationType.LIST, "service_tickets")
                emitAll(
                    combine(mineFlow, poolFlow) { mine, pool ->
                        TicketScheduling.sortTicketsByVisitTime((mine + pool).distinctBy { it.id })
                    }
                )
            }
            UserRole.CUSTOMER -> {
                emitAll(
                    db.collection("service_tickets")
                        .whereEqualTo("customerUid", uid)
                        .snapshots()
                        .map { snap ->
                            snap.documents.mapNotNull { parseServiceTicketDoc(it) }
                                .sortedByDescending { it.createdAt?.toDate()?.time ?: it.completedAtMs }
                        }
                        .guardErrors(uid, OperationType.LIST, "service_tickets")
                )
            }
        }
    }

    fun observeAssignments(isAdmin: Boolean): Flow<List<TicketAssignment>> = flow {
        val uid = requireUid()
        val query = if (isAdmin) db.collection("ticket_assignments")
        else db.collection("ticket_assignments").whereEqualTo("staffUid", uid)
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(TicketAssignment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }.guardErrors(uid, OperationType.LIST, "ticket_assignments")
        )
    }

    fun observeAiCallLogs(role: UserRole): Flow<List<AiCallLog>> = flow {
        val uid = requireUid()
        val query = when (role) {
            UserRole.ADMIN -> db.collection("ai_call_logs")
            UserRole.STAFF, UserRole.ACCOUNTS -> db.collection("ai_call_logs").whereEqualTo("createdBy", uid)
            UserRole.CUSTOMER -> db.collection("ai_call_logs").whereEqualTo("customerUid", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(AiCallLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }.guardErrors(uid, OperationType.LIST, "ai_call_logs")
        )
    }

    fun observeCustomerFeedback(role: UserRole): Flow<List<CustomerFeedback>> = flow {
        val uid = requireUid()
        val query = when (role) {
            UserRole.ADMIN -> db.collection("customer_feedback")
            UserRole.STAFF, UserRole.ACCOUNTS -> db.collection("customer_feedback").whereEqualTo("assignedStaffUid", uid)
            UserRole.CUSTOMER -> db.collection("customer_feedback").whereEqualTo("customerUid", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(CustomerFeedback::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }.guardErrors(uid, OperationType.LIST, "customer_feedback")
        )
    }

    fun observeTechnicianPerformance(isAdmin: Boolean): Flow<List<TechnicianPerformance>> = flow {
        val uid = requireUid()
        if (isAdmin) {
            emitAll(
                db.collection("technician_performance").snapshots().map { snap ->
                    snap.toObjects(TechnicianPerformance::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.completedTickets }
                }.guardErrors(uid, OperationType.LIST, "technician_performance")
            )
        } else {
            emitAll(
                db.collection("technician_performance").document(uid).snapshots().map { snap ->
                    val item = if (snap.exists()) {
                        snap.toObject(TechnicianPerformance::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                    listOfNotNull(item)
                }.guardErrors(uid, OperationType.GET, "technician_performance/$uid")
            )
        }
    }

    private suspend fun allocateNextTicketNumber(uid: String, prefixTag: String = ""): String {
        val year = Calendar.getInstance().get(Calendar.YEAR)
        val counterRef = db.collection("app_settings").document("ticket_counter")
        return try {
            val seq = db.runTransaction { tx ->
                val snap = tx.get(counterRef)
                val next = if (snap.exists()) (snap.getLong("nextNumber") ?: 0L) + 1L else 1L
                tx.set(
                    counterRef,
                    mapOf(
                        "nextNumber" to next,
                        "updatedBy" to uid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                next
            }.await()
            if (prefixTag.isNotBlank()) {
                String.format(Locale.US, "HEN-%d-%s%04d", year, prefixTag, seq)
            } else {
                String.format(Locale.US, "HEN-%d-%05d", year, seq)
            }
        } catch (_: Exception) {
            val fallbackSeq = ((System.currentTimeMillis() / 1000L) % 9999L).coerceAtLeast(1L)
            if (prefixTag.isNotBlank()) {
                String.format(Locale.US, "HEN-%d-%s%04d", year, prefixTag, fallbackSeq)
            } else {
                String.format(Locale.US, "HEN-%d-%05d", year, fallbackSeq)
            }
        }
    }

    suspend fun createServiceTicket(
        profile: UserProfile,
        customerName: String,
        customerId: String,
        customerMobile: String,
        address: String,
        category: String,
        description: String,
        photoUri1: String,
        photoUri2: String,
        latitude: Double,
        longitude: Double,
        preferredAppointmentTime: String,
        aiCallConsent: Boolean,
        priority: String = TicketPriority.MEDIUM.value,
        preferredSlot: String = "",
        assignedTechnician: UserProfile? = null,
        scheduledStartUtc: String = "",
        scheduledEndUtc: String = "",
        freeServiceApplied: Boolean = false,
        freeServiceNumber: Int = 0,
        freeServicesRemainingAfter: Int = 0,
        installationDateIso: String = ""
    ): Result<String> {
        var path = "service_tickets"
        return try {
            val uid = requireUid()
            val resolvedCustomerName = customerName.trim().ifBlank { profile.name.trim() }.ifBlank { "Customer" }.take(100)
            require(address.trim().length >= 2) { "Service address is required." }
            require(description.trim().length >= 3) { "Complaint description is required (3+ characters)." }
            val requiresPhotos = CustomerServiceCategory.fromLabel(category).requiresPhotos
            if (requiresPhotos) {
                require(photoUri1.isNotBlank() && photoUri2.isNotBlank()) {
                    "Capture 1 Site Visit & Maintenance photo and 1 Camera Problem photo before submitting."
                }
            }
            require(latitude != 0.0 || longitude != 0.0) {
                "Live GPS location is mandatory before submitting a customer ticket."
            }

            val resolvedCustomerId = customerId.trim().take(60)
            val resolvedMobileDigits = customerMobile.filter { it.isDigit() }.takeLast(10)
            val ownStaffId = profile.employeeId.trim().uppercase(Locale.US)
            val isCustomerOwnId = resolvedCustomerId.isNotBlank() && !(
                profile.userRole != UserRole.CUSTOMER && (
                    resolvedCustomerId.equals(ownStaffId, ignoreCase = true) ||
                        resolvedCustomerId.equals("ONSITE-$ownStaffId", ignoreCase = true)
                    )
                )
            val closedStatuses = setOf("CLOSED", "COMPLETED", "RESOLVED")
            val candidateDocs = mutableListOf<DocumentSnapshot>()
            when (profile.userRole) {
                UserRole.CUSTOMER -> {
                    candidateDocs += db.collection("service_tickets")
                        .whereEqualTo("customerUid", uid)
                        .get()
                        .await()
                        .documents
                    if (isCustomerOwnId) {
                        candidateDocs += db.collection("service_tickets")
                            .whereEqualTo("customerId", resolvedCustomerId)
                            .get()
                            .await()
                            .documents
                    }
                }
                UserRole.ADMIN, UserRole.ACCOUNTS -> {
                    if (isCustomerOwnId) {
                        candidateDocs += db.collection("service_tickets")
                            .whereEqualTo("customerId", resolvedCustomerId)
                            .get()
                            .await()
                            .documents
                    }
                    if (resolvedMobileDigits.length == 10) {
                        val mobileCandidates = listOf(
                            customerMobile.trim(),
                            resolvedMobileDigits,
                            "+91$resolvedMobileDigits",
                            "91$resolvedMobileDigits"
                        ).distinct().take(10)
                        candidateDocs += db.collection("service_tickets")
                            .whereIn("customerMobile", mobileCandidates)
                            .get()
                            .await()
                            .documents
                    }
                }
                else -> {
                    // Staff can safely query tickets they created without hitting cross-customer list denials.
                    val staffCreated = db.collection("service_tickets")
                        .whereEqualTo("createdBy", uid)
                        .get()
                        .await()
                        .documents
                    candidateDocs += staffCreated.filter { d ->
                        val docId = d.getString("customerId").orEmpty().trim()
                        val docMobile = d.getString("customerMobile").orEmpty().filter { it.isDigit() }.takeLast(10)
                        (isCustomerOwnId && docId.equals(resolvedCustomerId, ignoreCase = true)) ||
                            (resolvedMobileDigits.length == 10 && docMobile == resolvedMobileDigits)
                    }
                }
            }
            val openExisting = candidateDocs.distinctBy { it.id }.firstOrNull { doc ->
                val statusUpper = doc.getString("status").orEmpty().trim().uppercase(Locale.US)
                statusUpper !in closedStatuses
            }
            if (openExisting != null) {
                val existingNum = openExisting.getString("ticketNumber").orEmpty().ifBlank { openExisting.id }
                val existingStatus = openExisting.getString("status").orEmpty().ifBlank { "OPEN" }
                return Result.failure(
                    IllegalStateException(
                        "One ID can have only one open ticket at a time. Ticket $existingNum ($existingStatus) is still open. Please close the old ticket before raising a new one."
                    )
                )
            }

            val resolvedPriority = TicketPriority.normalize(priority).value
            val ticketNumber = allocateNextTicketNumber(uid)
            val docRef = db.collection("service_tickets").document()
            path = docRef.path

            val cleanStartUtc = scheduledStartUtc.trim().take(40)
            val cleanEndUtc = scheduledEndUtc.trim().take(40)
            val resolvedSlot = preferredSlot.trim().take(80)
            val resolvedAppointment = when {
                cleanStartUtc.isNotBlank() && cleanEndUtc.isNotBlank() ->
                    TicketScheduling.formatScheduledWindowIst(cleanStartUtc, cleanEndUtc, preferredAppointmentTime)
                preferredAppointmentTime.isNotBlank() -> preferredAppointmentTime.trim()
                resolvedSlot.isNotBlank() -> resolvedSlot
                else -> {
                    val cal = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1) }
                    SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(cal.time)
                }
            }.take(80)

            val canAssignOnCreate = profile.userRole == UserRole.ADMIN && assignedTechnician != null
            val lockedAssignedAt = if (canAssignOnCreate) TicketScheduling.nowUtcIso() else ""
            val assignedUid = if (canAssignOnCreate) assignedTechnician!!.userId else ""
            val assignedName = if (canAssignOnCreate) assignedTechnician!!.name.take(100) else ""
            val initialHistory = if (canAssignOnCreate) {
                TicketScheduling.historyListToFirestoreMaps(
                    listOf(
                        TicketAssignmentHistoryEntry(
                            technicianId = assignedUid,
                            technicianName = assignedName,
                            assignedAt = lockedAssignedAt,
                            assignedByUid = uid,
                            reason = "Initial assignment on ticket creation"
                        )
                    )
                )
            } else {
                emptyList()
            }

            val cleanInstallDate = installationDateIso.trim().take(40)
            val resolvedWarranty = if (freeServiceApplied) {
                val safeNum = freeServiceNumber.coerceIn(1, ServiceChargePolicy.NEW_INSTALL_FREE_SERVICES_LIMIT)
                NewInstallationWarrantyStatus(
                    isNewInstallationCustomer = true,
                    installationDateIso = cleanInstallDate,
                    usedFreeServices = (safeNum - 1).coerceAtLeast(0),
                    freeServicesRemaining = (freeServicesRemainingAfter + 1).coerceAtLeast(1),
                    isWithinOneYear = true,
                    isEligibleForFreeService = true,
                    serviceNumberIfApplied = safeNum
                )
            } else {
                NewInstallationWarrantyStatus(
                    isNewInstallationCustomer = cleanInstallDate.isNotBlank(),
                    installationDateIso = cleanInstallDate
                )
            }
            val chargeEstimate = ServiceChargePolicy.estimateForTicket(
                category = category,
                latitude = latitude,
                longitude = longitude,
                warranty = resolvedWarranty
            )

            val payload = mapOf(
                "ticketNumber" to ticketNumber,
                "customerUid" to uid,
                "customerId" to customerId.ifBlank { profile.employeeId }.take(60),
                "customerName" to resolvedCustomerName,
                "customerMobile" to customerMobile.trim().take(24),
                "address" to address.trim().take(250),
                "category" to category,
                "description" to description.trim().take(1200),
                "photoUri1" to photoUri1.take(500),
                "photoUri2" to photoUri2.take(500),
                "beforePhotoUri1" to "",
                "beforePhotoUri2" to "",
                "latitude" to latitude,
                "longitude" to longitude,
                "preferredAppointmentTime" to resolvedAppointment,
                "preferredSlot" to resolvedSlot,
                "assignedStaffUid" to assignedUid,
                "assignedStaffName" to assignedName,
                "assignedTechnicianId" to assignedUid,
                "assignedAt" to lockedAssignedAt,
                "scheduledStart" to cleanStartUtc,
                "scheduledEnd" to cleanEndUtc,
                "actualCheckInAt" to "",
                "assignmentHistory" to initialHistory,
                "rescheduleHistory" to emptyList<Map<String, String>>(),
                "baseVisitingChargeInr" to chargeEstimate.baseVisitingChargeInr,
                "distanceFromMedakKm" to chargeEstimate.distanceFromMedakKm,
                "extraDistanceKm" to chargeEstimate.extraDistanceKm,
                "petrolChargeApplicable" to chargeEstimate.petrolChargeApplicable,
                "freeServiceApplied" to chargeEstimate.freeServiceApplied,
                "freeServiceNumber" to chargeEstimate.freeServiceNumber,
                "freeServicesRemainingAfter" to chargeEstimate.freeServicesRemainingAfter,
                "installationDateIso" to cleanInstallDate,
                "chargePolicySummary" to chargeEstimate.summaryText,
                "priority" to resolvedPriority,
                "status" to if (canAssignOnCreate) "ASSIGNED" else "AVAILABLE",
                "aiCallConsent" to aiCallConsent,
                "aiOptOut" to !aiCallConsent,
                "aiConfirmationStatus" to if (aiCallConsent) "PENDING" else "OPTED_OUT",
                "arrivalNotified" to false,
                "dailyWorkPhotoUris" to emptyList<String>(),
                "dailyWorkLogs" to emptyList<String>(),
                "dailyWorkNotes" to "",
                "completionNotes" to "",
                "completionPhotoUri1" to "",
                "completionPhotoUri2" to "",
                "completionPhotoUris" to emptyList<String>(),
                "customerSignatureData" to "",
                "completedAtMs" to 0L,
                "reopenCount" to 0,
                "adminApprovalStatus" to "PENDING",
                "adminApprovedBy" to "",
                "pdfSharedWithCustomer" to false,
                "railwireTicketId" to "",
                "railwireSyncStatus" to "NOT_CONNECTED",
                "railwireLastSyncMs" to 0L,
                "railwireError" to "",
                "sourceChannel" to "APK",
                "whatsappSenderPhone" to "",
                "whatsappMessageId" to "",
                "createdBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()

            // Register/refresh customer AI consent directory record without violating immutable createdBy/createdAt/QR fields
            runCatching {
                val customerDocId = if (profile.userRole == UserRole.CUSTOMER) uid else docRef.id
                val customerUserId = if (profile.userRole == UserRole.CUSTOMER) uid else "onsite_${docRef.id.take(24)}"
                val customerRef = db.collection("customers").document(customerDocId)
                val existingSnap = customerRef.get().await()
                if (!existingSnap.exists()) {
                    customerRef.set(
                        mapOf(
                            "userId" to customerUserId,
                            "customerCode" to customerId.ifBlank { profile.employeeId }.take(40),
                            "name" to resolvedCustomerName,
                            "phone" to customerMobile.trim().take(24),
                            "address" to address.trim().take(250),
                            "planName" to "Fiber Broadband",
                            "aiCallConsent" to aiCallConsent,
                            "aiOptOut" to !aiCallConsent,
                            "preferredLanguage" to "English / Hindi",
                            "createdBy" to uid,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    val ownerUid = existingSnap.getString("userId").orEmpty()
                    val creatorUid = existingSnap.getString("createdBy").orEmpty()
                    if (profile.userRole == UserRole.ADMIN || ownerUid == uid || creatorUid == uid) {
                        customerRef.update(
                            mapOf(
                                "name" to resolvedCustomerName,
                                "phone" to customerMobile.trim().take(24),
                                "address" to address.trim().take(250),
                                "aiCallConsent" to aiCallConsent,
                                "aiOptOut" to !aiCallConsent,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                }
            }

            val navLink = "https://www.google.com/maps/dir/?api=1&destination=${"%.6f".format(Locale.US, latitude)},${"%.6f".format(Locale.US, longitude)}"
            val gpsText = "GPS: ${"%.5f".format(Locale.US, latitude)}, ${"%.5f".format(Locale.US, longitude)}"
            val urgentPrefix = if (resolvedPriority == "URGENT") "[URGENT] " else ""
            postAlert(
                targetUid = "ADMIN_BROADCAST",
                targetRole = "ADMIN",
                ticketId = docRef.id,
                ticketNumber = ticketNumber,
                title = "${urgentPrefix}New Service Ticket $ticketNumber",
                message = "$customerName reported $category ($resolvedPriority) at $address • Tech Reaching: $resolvedAppointment • $gpsText • Nav: $navLink".take(490),
                type = "TICKET_NEW"
            )
            postAlert(
                targetUid = "STAFF_BROADCAST",
                targetRole = "STAFF",
                ticketId = docRef.id,
                ticketNumber = ticketNumber,
                title = "Navigate Customer $ticketNumber ($category)".take(115),
                message = "$customerName • $address • Tech Reaching: $resolvedAppointment • $gpsText • Navigate: $navLink".take(490),
                type = "TICKET_AVAILABLE"
            )
            if (uid.isNotBlank()) {
                runCatching {
                    postAlert(
                        targetUid = uid,
                        targetRole = "CUSTOMER",
                        ticketId = docRef.id,
                        ticketNumber = ticketNumber,
                        title = "Ticket Raised: $ticketNumber",
                        message = "Your $category request ($resolvedPriority) has been registered. Our technician will reach at $resolvedAppointment.".take(490),
                        type = "TICKET_RAISED_CONFIRM"
                    )
                }
            }
            Result.success(ticketNumber)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun assignServiceTicket(
        ticket: CustomerServiceTicket,
        staff: UserProfile,
        etaLabel: String,
        scheduledStartUtc: String = ticket.scheduledStart,
        scheduledEndUtc: String = ticket.scheduledEnd,
        preferredSlot: String = ticket.preferredSlot,
        reason: String = ""
    ): Result<Unit> {
        val path = "service_tickets/${ticket.id}"
        return try {
            val uid = requireUid()
            val nowUtc = TicketScheduling.nowUtcIso()
            val cleanStartUtc = scheduledStartUtc.trim().take(40)
            val cleanEndUtc = scheduledEndUtc.trim().take(40)
            val resolvedSlot = preferredSlot.trim().take(80)
            val resolvedEta = when {
                cleanStartUtc.isNotBlank() && cleanEndUtc.isNotBlank() ->
                    TicketScheduling.formatScheduledWindowIst(cleanStartUtc, cleanEndUtc, etaLabel)
                etaLabel.isNotBlank() -> etaLabel.trim()
                ticket.preferredAppointmentTime.isNotBlank() -> ticket.preferredAppointmentTime.trim()
                else -> "Within 60 mins"
            }.take(80)

            val prevTechId = ticket.effectiveAssignedTechnicianId
            val isReassign = prevTechId.isNotBlank() && prevTechId != staff.userId
            val isFirstAssign = prevTechId.isBlank()
            val isReschedule = ticket.scheduledStart.isNotBlank() &&
                (ticket.scheduledStart != cleanStartUtc || ticket.scheduledEnd != cleanEndUtc) &&
                cleanStartUtc.isNotBlank()

            val lockedAssignedAt = if (isFirstAssign || isReassign || ticket.assignedAt.isBlank()) {
                nowUtc
            } else {
                ticket.assignedAt
            }

            val updatedAssignHistory = ticket.assignmentHistory.toMutableList()
            if (isReassign && prevTechId.isNotBlank() &&
                updatedAssignHistory.none { it.technicianId == prevTechId && it.assignedAt == ticket.assignedAt }
            ) {
                updatedAssignHistory.add(
                    TicketAssignmentHistoryEntry(
                        technicianId = prevTechId,
                        technicianName = ticket.assignedStaffName,
                        assignedAt = ticket.assignedAt.ifBlank { nowUtc },
                        assignedByUid = uid,
                        reason = "Previous technician before reassignment"
                    )
                )
            }
            if (isFirstAssign || isReassign || ticket.assignedAt.isBlank()) {
                updatedAssignHistory.add(
                    TicketAssignmentHistoryEntry(
                        technicianId = staff.userId,
                        technicianName = staff.name,
                        assignedAt = lockedAssignedAt,
                        assignedByUid = uid,
                        reason = reason.trim().ifBlank {
                            if (isReassign) "Technician reassigned" else "Technician assigned"
                        }
                    )
                )
            }

            val updatedRescheduleHistory = ticket.rescheduleHistory.toMutableList()
            if (isReschedule) {
                updatedRescheduleHistory.add(
                    TicketRescheduleHistoryEntry(
                        previousStart = ticket.scheduledStart,
                        previousEnd = ticket.scheduledEnd,
                        newStart = cleanStartUtc,
                        newEnd = cleanEndUtc,
                        changedAt = nowUtc,
                        changedByUid = uid,
                        reason = reason.trim().ifBlank { "Visit window rescheduled" }
                    )
                )
            }

            val nextStatus = when {
                isReschedule && !isFirstAssign && !isReassign &&
                    ticket.status.uppercase(Locale.US) !in listOf("IN_PROGRESS", "PARTIALLY_COMPLETED", "COMPLETED", "COMPLETED_PENDING_APPROVAL", "CLOSED") -> "RESCHEDULED"
                else -> "ASSIGNED"
            }

            db.collection("service_tickets").document(ticket.id).update(
                mapOf(
                    "assignedStaffUid" to staff.userId,
                    "assignedStaffName" to staff.name,
                    "assignedTechnicianId" to staff.userId,
                    "assignedAt" to lockedAssignedAt,
                    "scheduledStart" to cleanStartUtc,
                    "scheduledEnd" to cleanEndUtc,
                    "preferredSlot" to resolvedSlot,
                    "preferredAppointmentTime" to resolvedEta,
                    "assignmentHistory" to TicketScheduling.historyListToFirestoreMaps(updatedAssignHistory),
                    "rescheduleHistory" to TicketScheduling.rescheduleListToFirestoreMaps(updatedRescheduleHistory),
                    "status" to nextStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            db.collection("ticket_assignments").document().set(
                mapOf(
                    "ticketId" to ticket.id,
                    "ticketNumber" to ticket.ticketNumber,
                    "staffUid" to staff.userId,
                    "staffName" to staff.name,
                    "assignedByUid" to uid,
                    "etaLabel" to resolvedEta,
                    "status" to nextStatus,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            val assignedIst = TicketScheduling.formatIstDateTime(lockedAssignedAt)
            postAlert(
                targetUid = staff.userId,
                targetRole = "STAFF",
                ticketId = ticket.id,
                ticketNumber = ticket.ticketNumber,
                title = "${if (isReschedule && !isReassign) "Rescheduled" else "Assigned"}: ${ticket.ticketNumber}",
                message = "${ticket.category} for ${ticket.customerName} (${ticket.address}) • Visit: $resolvedEta • Assigned On: $assignedIst".take(490),
                type = "TICKET_ASSIGNED"
            )
            if (ticket.customerUid.isNotBlank()) {
                postAlert(
                    targetUid = ticket.customerUid,
                    targetRole = "CUSTOMER",
                    ticketId = ticket.id,
                    ticketNumber = ticket.ticketNumber,
                    title = "${if (isReschedule && !isReassign) "Visit Rescheduled" else "Technician Assigned"} (${ticket.ticketNumber})",
                    message = "${staff.name} • Visit: $resolvedEta • Assigned On: $assignedIst".take(490),
                    type = "TICKET_ASSIGNED"
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun recordTechnicianCheckIn(ticket: CustomerServiceTicket): Result<String> {
        val path = "service_tickets/${ticket.id}"
        return try {
            requireUid()
            val checkInUtc = TicketScheduling.nowUtcIso()
            val nextStatus = if (ticket.status.uppercase(Locale.US) in listOf("ASSIGNED", "TECH_EN_ROUTE", "RESCHEDULED", "OPEN", "AVAILABLE", "NEW", "REOPENED", "URGENT")) {
                "IN_PROGRESS"
            } else ticket.status
            db.collection("service_tickets").document(ticket.id).update(
                mapOf(
                    "actualCheckInAt" to checkInUtc,
                    "arrivalNotified" to true,
                    "status" to nextStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            val istLabel = TicketScheduling.formatIstDateTime(checkInUtc)
            val techName = ticket.assignedStaffName.ifBlank { "Engineer" }
            if (ticket.customerUid.isNotBlank()) {
                runCatching {
                    postAlert(
                        targetUid = ticket.customerUid,
                        targetRole = "CUSTOMER",
                        ticketId = ticket.id,
                        ticketNumber = ticket.ticketNumber,
                        title = "Technician Arrived (${ticket.ticketNumber})",
                        message = "$techName has arrived and checked in at your site on $istLabel.".take(490),
                        type = "TECH_ARRIVAL"
                    )
                }
            }
            runCatching {
                postAlert(
                    targetUid = "ADMIN_BROADCAST",
                    targetRole = "ADMIN",
                    ticketId = ticket.id,
                    ticketNumber = ticket.ticketNumber,
                    title = "Technician Arrived (${ticket.ticketNumber})",
                    message = "$techName arrived & checked in at ${ticket.customerName} (${ticket.address}) on $istLabel.".take(490),
                    type = "TECH_ARRIVAL"
                )
            }
            Result.success(checkInUtc)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markTechnicianArrival(ticket: CustomerServiceTicket): Result<Unit> {
        val path = "service_tickets/${ticket.id}"
        return try {
            requireUid()
            db.collection("service_tickets").document(ticket.id).update(
                mapOf(
                    "status" to "TECH_EN_ROUTE",
                    "arrivalNotified" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            val reachedAtLabel = TicketScheduling.formatIstDateTime(TicketScheduling.nowUtcIso())
            val techName = ticket.assignedStaffName.ifBlank { "Engineer" }
            if (ticket.customerUid.isNotBlank()) {
                runCatching {
                    postAlert(
                        targetUid = ticket.customerUid,
                        targetRole = "CUSTOMER",
                        ticketId = ticket.id,
                        ticketNumber = ticket.ticketNumber,
                        title = "Technician Arrived (${ticket.ticketNumber})",
                        message = "$techName has arrived / is reaching ${ticket.address} (Notified: $reachedAtLabel).".take(490),
                        type = "TECH_ARRIVAL"
                    )
                }
            }
            runCatching {
                postAlert(
                    targetUid = "ADMIN_BROADCAST",
                    targetRole = "ADMIN",
                    ticketId = ticket.id,
                    ticketNumber = ticket.ticketNumber,
                    title = "Technician Arrived (${ticket.ticketNumber})",
                    message = "$techName arrived at ${ticket.customerName} (${ticket.address}) — $reachedAtLabel.".take(490),
                    type = "TECH_ARRIVAL"
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun claimAvailableTicket(
        ticket: CustomerServiceTicket,
        staff: UserProfile
    ): Result<Unit> {
        val path = "service_tickets/${ticket.id}"
        return try {
            val uid = requireUid()
            val nowUtc = TicketScheduling.nowUtcIso()
            val staffDisplayName = staff.name.ifBlank { "Field Technician" }.take(100)
            val ref = db.collection("service_tickets").document(ticket.id)
            db.runTransaction { tx ->
                val snap = tx.get(ref)
                if (!snap.exists()) {
                    throw IllegalStateException("Ticket no longer exists.")
                }
                val currentAssignee = snap.getString("assignedStaffUid") ?: ""
                val currentStatus = snap.getString("status") ?: ""
                if (currentAssignee.isNotBlank() || currentStatus !in listOf("NEW", "AVAILABLE", "OPEN")) {
                    throw IllegalStateException("This ticket has already been claimed by another technician.")
                }
                tx.update(
                    ref,
                    mapOf(
                        "assignedStaffUid" to uid,
                        "assignedStaffName" to staffDisplayName,
                        "assignedTechnicianId" to uid,
                        "assignedAt" to nowUtc,
                        "assignmentHistory" to TicketScheduling.historyListToFirestoreMaps(
                            listOf(
                                TicketAssignmentHistoryEntry(
                                    technicianId = uid,
                                    technicianName = staffDisplayName,
                                    assignedAt = nowUtc,
                                    assignedByUid = uid,
                                    reason = "Self-claimed by technician"
                                )
                            )
                        ),
                        "status" to "ASSIGNED",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()

            postAlert(
                targetUid = "ADMIN_BROADCAST",
                targetRole = "ADMIN",
                ticketId = ticket.id,
                ticketNumber = ticket.ticketNumber,
                title = "Ticket Picked Up: ${ticket.ticketNumber}",
                message = "${staff.name} self-claimed ${ticket.category} for ${ticket.customerName}.",
                type = "TICKET_CLAIMED"
            )
            postAlert(
                targetUid = ticket.customerUid,
                targetRole = "CUSTOMER",
                ticketId = ticket.id,
                ticketNumber = ticket.ticketNumber,
                title = "Technician Assigned (${ticket.ticketNumber})",
                message = "${staff.name} accepted your service request.",
                type = "TICKET_ASSIGNED"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun startTicketWorkWithBeforePhotos(
        ticket: CustomerServiceTicket,
        beforePhotoUri1: String,
        beforePhotoUri2: String
    ): Result<Unit> {
        val path = "service_tickets/${ticket.id}"
        return try {
            requireUid()
            require(beforePhotoUri1.isNotBlank()) { "Capture at least 1 live Before-Work CameraX photo first." }
            db.collection("service_tickets").document(ticket.id).update(
                mapOf(
                    "status" to "IN_PROGRESS",
                    "beforePhotoUri1" to beforePhotoUri1.take(500),
                    "beforePhotoUri2" to beforePhotoUri2.take(500),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun uploadDailyTicketWorkProgress(
        ticket: CustomerServiceTicket,
        staffProfile: UserProfile,
        workStatus: String,
        dailyNote: String,
        newPhotoUris: List<String>
    ): Result<Unit> {
        val path = "service_tickets/${ticket.id}"
        return try {
            requireUid()
            val cleanStatus = if (workStatus == "PARTIALLY_COMPLETED") "PARTIALLY_COMPLETED" else "IN_PROGRESS"
            val freshPhotos = newPhotoUris
                .map { it.trim().take(500) }
                .filter { it.isNotBlank() }
                .distinct()
                .take(6)
            require(freshPhotos.isNotEmpty()) {
                "Capture at least 1 live CameraX daily work photo to upload progress."
            }
            val mergedPhotos = (ticket.dailyWorkPhotoUris + freshPhotos)
                .map { it.trim().take(500) }
                .filter { it.isNotBlank() }
                .distinct()
                .take(30)
            val cleanNote = dailyNote.trim()
                .ifBlank {
                    if (cleanStatus == "PARTIALLY_COMPLETED") "Work partially completed on site"
                    else "Daily work progress uploaded"
                }
                .take(180)
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                .format(java.util.Date())
            val statusLabel = if (cleanStatus == "PARTIALLY_COMPLETED") "PARTIALLY COMPLETED" else "IN PROGRESS"
            val entry = "$stamp • $statusLabel • ${staffProfile.name.ifBlank { "Technician" }}: $cleanNote (${freshPhotos.size} photo(s))"
            val mergedLogs = (ticket.dailyWorkLogs + entry).takeLast(30)

            db.collection("service_tickets").document(ticket.id).update(
                mapOf(
                    "status" to cleanStatus,
                    "dailyWorkPhotoUris" to mergedPhotos,
                    "dailyWorkLogs" to mergedLogs,
                    "dailyWorkNotes" to cleanNote.take(1000),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            postAlert(
                targetUid = "ADMIN_BROADCAST",
                targetRole = "ADMIN",
                ticketId = ticket.id,
                ticketNumber = ticket.ticketNumber,
                title = "${if (cleanStatus == "PARTIALLY_COMPLETED") "Partially Completed" else "Daily Progress"}: ${ticket.ticketNumber}",
                message = "${staffProfile.name} uploaded ${freshPhotos.size} daily work photo(s): $cleanNote",
                type = "TICKET_PROGRESS"
            )
            if (ticket.customerUid.isNotBlank() && ticket.customerUid != staffProfile.userId) {
                postAlert(
                    targetUid = ticket.customerUid,
                    targetRole = "CUSTOMER",
                    ticketId = ticket.id,
                    ticketNumber = ticket.ticketNumber,
                    title = "Daily Work Update (${ticket.ticketNumber})",
                    message = "$statusLabel: $cleanNote",
                    type = "TICKET_PROGRESS"
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun saveDailySiteMaterialLog(
        ticket: CustomerServiceTicket,
        staffProfile: UserProfile,
        entry: DailySiteMaterialEntry
    ): Result<Unit> {
        val path = "service_tickets/${ticket.id}"
        return try {
            requireUid()
            require(ticket.id.isNotBlank()) { "Ticket ID missing." }
            require(entry.usedItems.isNotEmpty() || entry.pendingItems.isNotEmpty() || entry.note.isNotBlank()) {
                "Add at least one used item, pending material, or work note."
            }
            val enrichedEntry = entry.copy(
                dateKey = entry.dateKey.trim().ifBlank { todayIstDateKey() },
                updatedBy = staffProfile.name.ifBlank { "Staff" }
            )
            val encoded = DailySiteMaterialHelper.encodeLogEntry(enrichedEntry)
            val mergedLogs = (ticket.dailyWorkLogs + encoded).takeLast(30)
            val nextStatus = if (ticket.status in listOf("ASSIGNED", "OPEN", "NEW", "AVAILABLE", "REOPENED")) {
                "IN_PROGRESS"
            } else {
                ticket.status
            }
            val shortNote = buildString {
                if (enrichedEntry.usedItems.isNotEmpty()) append("Used ${enrichedEntry.usedItems.size} item(s)")
                if (enrichedEntry.pendingItems.isNotEmpty()) {
                    if (isNotEmpty()) append(" • ")
                    append("Pending ${enrichedEntry.pendingItems.size} item(s)")
                }
                if (enrichedEntry.note.isNotBlank()) {
                    if (isNotEmpty()) append(": ")
                    append(enrichedEntry.note.trim())
                }
            }.take(950)

            db.collection("service_tickets").document(ticket.id).update(
                mapOf(
                    "status" to nextStatus,
                    "dailyWorkLogs" to mergedLogs,
                    "dailyWorkNotes" to shortNote,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            runCatching {
                postAlert(
                    targetUid = "ADMIN_BROADCAST",
                    targetRole = "ADMIN",
                    ticketId = ticket.id,
                    ticketNumber = ticket.ticketNumber,
                    title = "Site Material Updated: ${ticket.ticketNumber}",
                    message = "${enrichedEntry.dateKey} (${enrichedEntry.updatedBy}): $shortNote",
                    type = "TICKET_PROGRESS"
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun completeServiceTicket(
        ticket: CustomerServiceTicket,
        technicianProfile: UserProfile,
        completionNotes: String,
        completionPhotoUris: List<String>,
        customerSignatureData: String,
        customerSignaturePhotoUri: String = "",
        requiredMaterialsSummary: String = ""
    ): Result<Unit> {
        val path = "service_tickets/${ticket.id}"
        return try {
            requireUid()
            val validPhotos = completionPhotoUris
                .map { it.trim().take(500) }
                .filter { it.isNotBlank() }
                .distinct()
                .take(10)
            require(completionNotes.trim().length >= 3) { "Enter technician completion work notes." }
            require(validPhotos.size in 2..10) {
                "Capture 2 to 10 live After-Work CameraX photos before submitting completion."
            }
            require(customerSignatureData.isNotBlank()) { "Customer digital signature is required before completion." }

            val updates = mutableMapOf<String, Any>(
                "status" to "COMPLETED_PENDING_APPROVAL",
                "adminApprovalStatus" to "PENDING_REVIEW",
                "completionNotes" to completionNotes.trim().take(1000),
                "completionPhotoUri1" to validPhotos.first(),
                "completionPhotoUri2" to (validPhotos.getOrNull(1) ?: ""),
                "completionPhotoUris" to validPhotos,
                "customerSignatureData" to customerSignatureData.take(8000),
                "customerSignaturePhotoUri" to customerSignaturePhotoUri.trim().take(500),
                "completedAtMs" to System.currentTimeMillis(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (requiredMaterialsSummary.isNotBlank()) {
                updates["resolutionRemarks"] = requiredMaterialsSummary.trim().take(1000)
            }
            db.collection("service_tickets").document(ticket.id).update(updates).await()

            val staffUid = ticket.assignedStaffUid.ifBlank { technicianProfile.userId }
            val staffName = ticket.assignedStaffName.ifBlank { technicianProfile.name }
            updateTechnicianMetric(staffUid, staffName, technicianProfile.employeeId, completedDelta = 1)

            postAlert(
                targetUid = "ADMIN_BROADCAST",
                targetRole = "ADMIN",
                ticketId = ticket.id,
                ticketNumber = ticket.ticketNumber,
                title = "Approval Needed: ${ticket.ticketNumber}",
                message = "$staffName uploaded live after-work photos & customer signature. Review & approve closure.",
                type = "TICKET_PENDING_APPROVAL"
            )
            postAlert(
                targetUid = ticket.customerUid,
                targetRole = "CUSTOMER",
                ticketId = ticket.id,
                ticketNumber = ticket.ticketNumber,
                title = "Work Submitted (${ticket.ticketNumber})",
                message = "Technician finished work. Admin verification is underway before sharing final report.",
                type = "TICKET_COMPLETED"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun adminReviewTicketCompletion(
        ticket: CustomerServiceTicket,
        approved: Boolean,
        sharePdfWithCustomer: Boolean,
        note: String = ""
    ): Result<Unit> {
        val path = "service_tickets/${ticket.id}"
        return try {
            val uid = requireUid()
            if (approved) {
                require(ticket.customerSignatureData.isNotBlank()) {
                    "Customer digital signature is required before Admin approval & closure."
                }
            }
            val newStatus = if (approved) "CLOSED" else "REOPENED"
            val approvalStatus = if (approved) "APPROVED" else "REJECTED"
            val rwConfigSnap = runCatching { db.collection("railwire_config").document("primary").get().await() }.getOrNull()
            val autoCloseSync = rwConfigSnap?.exists() == true && rwConfigSnap.getBoolean("autoSyncOnApprovedClose") == true
            val shouldSyncClose = approved && (ticket.railwireTicketId.isNotBlank() || autoCloseSync)

            val updates = mutableMapOf<String, Any>(
                "status" to newStatus,
                "adminApprovalStatus" to approvalStatus,
                "adminApprovedBy" to uid,
                "pdfSharedWithCustomer" to (approved && sharePdfWithCustomer),
                "reopenCount" to if (approved) ticket.reopenCount else (ticket.reopenCount + 1),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (shouldSyncClose) {
                updates["railwireSyncStatus"] = "PENDING_CLOSE"
            }
            db.collection("service_tickets").document(ticket.id).update(updates).await()

            if (shouldSyncClose) {
                val queueId = "CLOSE_${ticket.id}".take(128)
                db.collection("railwire_sync_queue").document(queueId).set(
                    mapOf(
                        "internalTicketId" to ticket.id,
                        "internalTicketNumber" to ticket.ticketNumber.take(40),
                        "railwireTicketId" to ticket.railwireTicketId.take(80),
                        "operation" to "CLOSE_TICKET",
                        "direction" to "OUTBOUND",
                        "status" to "PENDING",
                        "idempotencyKey" to "close_${ticket.id}_${ticket.completedAtMs}".take(120),
                        "retryCount" to 0,
                        "maxRetries" to 5,
                        "nextRetryAtMs" to 0L,
                        "payloadSummary" to "Admin approved closure with signature (${ticket.ticketNumber})".take(600),
                        "adminApprovedForClose" to true,
                        "lastError" to "",
                        "createdBy" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            if (approved) {
                postAlert(
                    targetUid = ticket.customerUid,
                    targetRole = "CUSTOMER",
                    ticketId = ticket.id,
                    ticketNumber = ticket.ticketNumber,
                    title = "Ticket Closed & Verified (${ticket.ticketNumber})",
                    message = if (sharePdfWithCustomer) "Admin verified closure and shared your Service PDF report with Before/After photos & signature." else "Admin verified work closure.",
                    type = "TICKET_CLOSED"
                )
                if (sharePdfWithCustomer) {
                    val custDigits = ticket.whatsappSenderPhone.ifBlank { ticket.customerMobile }
                        .filter { it.isDigit() }
                        .let { if (it.length == 10) "91$it" else it }
                    if (custDigits.length >= 8) {
                        val beforeCount = listOf(
                            ticket.photoUri1, ticket.photoUri2,
                            ticket.beforePhotoUri1, ticket.beforePhotoUri2
                        ).count { it.isNotBlank() }
                        val afterCount = ticket.completionPhotoUris.ifEmpty {
                            listOf(ticket.completionPhotoUri1, ticket.completionPhotoUri2).filter { it.isNotBlank() }
                        }.size
                        runCatching {
                            db.collection("whatsapp_outbox").document().set(
                                mapOf(
                                    "recipientPhone" to custDigits.take(30),
                                    "recipientName" to ticket.customerName.take(100),
                                    "recipientRole" to "CUSTOMER",
                                    "jobType" to "TICKET_CLOSURE_PDF",
                                    "referenceId" to ticket.id.take(128),
                                    "ticketNumber" to ticket.ticketNumber.take(40),
                                    "messageBody" to ("HIGHWAY EYE NETWORK: Your complaint ${ticket.ticketNumber} (${ticket.category}) is CLOSED. " +
                                        "Your PDF report with $beforeCount Before photo(s), $afterCount After photo(s), & Customer Signature is ready in your app (Service Desk -> Download Closure PDF).").take(2000),
                                    "status" to "PENDING",
                                    "retryCount" to 0,
                                    "maxRetries" to 5,
                                    "nextRetryAtMs" to 0L,
                                    "metaMessageId" to "",
                                    "lastError" to "",
                                    "createdBy" to uid,
                                    "createdAt" to FieldValue.serverTimestamp(),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                        }
                    }
                }
            } else if (ticket.assignedStaffUid.isNotBlank()) {
                postAlert(
                    targetUid = ticket.assignedStaffUid,
                    targetRole = "STAFF",
                    ticketId = ticket.id,
                    ticketNumber = ticket.ticketNumber,
                    title = "Rework Requested: ${ticket.ticketNumber}",
                    message = note.ifBlank { "Admin requested photo/work rework before closure." },
                    type = "TICKET_REOPENED_URGENT"
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun adminQuickResolveTicket(
        ticket: CustomerServiceTicket,
        resolutionNote: String = "Resolved via Admin Live Desk"
    ): Result<Unit> {
        val path = "service_tickets/${ticket.id}"
        return try {
            val uid = requireUid()
            val cleanNote = resolutionNote.trim()
                .ifBlank { ticket.completionNotes.ifBlank { "Resolved via Admin Live Desk" } }
                .take(1000)
            val updates = mapOf(
                "status" to "CLOSED",
                "adminApprovalStatus" to "APPROVED",
                "adminApprovedBy" to uid.take(128),
                "completionNotes" to cleanNote,
                "completedAtMs" to if (ticket.completedAtMs > 0L) ticket.completedAtMs else System.currentTimeMillis(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("service_tickets").document(ticket.id).update(updates).await()

            if (ticket.customerUid.isNotBlank()) {
                postAlert(
                    targetUid = ticket.customerUid,
                    targetRole = "CUSTOMER",
                    ticketId = ticket.id,
                    ticketNumber = ticket.ticketNumber,
                    title = "Ticket Resolved (${ticket.ticketNumber})",
                    message = "Your ${ticket.category} ticket has been marked RESOLVED by Admin.",
                    type = "TICKET_CLOSED"
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun adminToggleShareTicketPdf(ticket: CustomerServiceTicket, share: Boolean): Result<Unit> {
        val path = "service_tickets/${ticket.id}"
        return try {
            requireUid()
            db.collection("service_tickets").document(ticket.id).update(
                mapOf(
                    "pdfSharedWithCustomer" to share,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun adminReopenTicketForEditing(
        adminProfile: UserProfile,
        ticket: CustomerServiceTicket,
        reason: String
    ): Result<Unit> {
        val path = "service_tickets/${ticket.id}"
        return try {
            val uid = requireUid()
            val cleanReason = reason.trim().ifBlank { "Reopened by Admin for editing work changes" }.take(500)
            val stamp = SimpleDateFormat("dd MMM yyyy HH:mm", Locale.US).format(Date())
            val adminName = adminProfile.name.ifBlank { "Admin" }
            val logEntry = "[$stamp] Admin ($adminName) REOPENED ticket for work edits: $cleanReason"
            val updatedLogs = (ticket.dailyWorkLogs + logEntry).takeLast(50)
            val nextReopenCount = (ticket.reopenCount + 1).coerceAtMost(100)
            val updates = mapOf(
                "status" to "REOPENED",
                "adminApprovalStatus" to "PENDING",
                "adminApprovedBy" to "",
                "completedAtMs" to 0L,
                "pdfSharedWithCustomer" to false,
                "reopenCount" to nextReopenCount,
                "dailyWorkLogs" to updatedLogs,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("service_tickets").document(ticket.id).update(updates).await()

            if (ticket.assignedStaffUid.isNotBlank() && ticket.assignedStaffUid != uid) {
                runCatching {
                    postAlert(
                        targetUid = ticket.assignedStaffUid,
                        targetRole = "STAFF",
                        ticketId = ticket.id,
                        ticketNumber = ticket.ticketNumber,
                        title = "Ticket Reopened: ${ticket.ticketNumber}",
                        message = "Admin reopened this ticket for editing work changes: $cleanReason",
                        type = "TICKET_REOPENED"
                    )
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun adminUpdateTicketWorkChanges(
        adminProfile: UserProfile,
        ticket: CustomerServiceTicket,
        description: String,
        dailyWorkNotes: String,
        completionNotes: String,
        resolutionRemarks: String
    ): Result<Unit> {
        val path = "service_tickets/${ticket.id}"
        return try {
            requireUid()
            val stamp = SimpleDateFormat("dd MMM yyyy HH:mm", Locale.US).format(Date())
            val adminName = adminProfile.name.ifBlank { "Admin" }
            val logEntry = "[$stamp] Admin ($adminName) updated ticket work changes."
            val updatedLogs = (ticket.dailyWorkLogs + logEntry).takeLast(50)
            val updates = mapOf(
                "description" to description.trim().take(1500),
                "dailyWorkNotes" to dailyWorkNotes.trim().take(2000),
                "completionNotes" to completionNotes.trim().take(2000),
                "resolutionRemarks" to resolutionRemarks.trim().take(1000),
                "dailyWorkLogs" to updatedLogs,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("service_tickets").document(ticket.id).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun adminDeleteServiceTicket(ticket: CustomerServiceTicket): Result<Unit> {
        val path = "service_tickets/${ticket.id}"
        return try {
            requireUid()
            db.collection("service_tickets").document(ticket.id).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun recordAiCallInteraction(
        ticket: CustomerServiceTicket,
        stage: String,
        consentVerified: Boolean,
        optOutRequested: Boolean,
        dtmfChoice: String,
        outcome: String,
        transcript: String,
        aiSummary: String,
        durationSec: Int,
        retryCount: Int,
        humanCallbackRequested: Boolean
    ): Result<Unit> {
        var path = "ai_call_logs"
        return try {
            val uid = requireUid()
            val ref = db.collection("ai_call_logs").document()
            path = ref.path
            val masked = if (ticket.customerMobile.length >= 4) {
                "******${ticket.customerMobile.takeLast(4)}"
            } else "Verified"

            ref.set(
                mapOf(
                    "ticketId" to ticket.id,
                    "ticketNumber" to ticket.ticketNumber,
                    "customerUid" to ticket.customerUid,
                    "customerName" to ticket.customerName,
                    "phoneMasked" to masked,
                    "callStage" to stage,
                    "consentVerified" to consentVerified,
                    "optOutRequested" to optOutRequested,
                    "dtmfChoice" to dtmfChoice.take(20),
                    "outcome" to outcome,
                    "transcript" to transcript.take(2000),
                    "aiSummary" to aiSummary.take(500),
                    "durationSec" to durationSec.coerceIn(0, 3600),
                    "retryCount" to retryCount.coerceIn(0, 3),
                    "humanCallbackRequested" to humanCallbackRequested,
                    "createdBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()

            val confirmationState = when {
                optOutRequested -> "OPTED_OUT"
                outcome == "CONFIRMED" -> "CONFIRMED"
                outcome == "RESCHEDULED" -> "RESCHEDULE_REQUESTED"
                humanCallbackRequested || outcome == "HUMAN_SUPPORT" -> "HUMAN_CALLBACK"
                else -> ticket.aiConfirmationStatus
            }
            if (stage == "CONFIRMATION" || optOutRequested || humanCallbackRequested) {
                db.collection("service_tickets").document(ticket.id).update(
                    mapOf(
                        "aiConfirmationStatus" to confirmationState,
                        "aiOptOut" to (ticket.aiOptOut || optOutRequested),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            if (humanCallbackRequested) {
                postAlert(
                    targetUid = "ADMIN_BROADCAST",
                    targetRole = "ADMIN",
                    ticketId = ticket.id,
                    ticketNumber = ticket.ticketNumber,
                    title = "Human Callback Requested (${ticket.ticketNumber})",
                    message = "${ticket.customerName} requested human support during AI call ($stage).",
                    type = "CALLBACK_REQUEST"
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    /**
     * Module 7 strict enforcement:
     * 1 = Fully satisfied -> CLOSED + technician performance increment
     * 2 = Partially satisfied -> remains COMPLETED + follow-up Admin alert
     * 3, 4, 5 = Dissatisfied / Revisit / Human Support -> REOPENED + URGENT + alert Admin & Technician + NEVER auto-close
     */
    suspend fun submitSatisfactionFeedback(
        ticket: CustomerServiceTicket,
        option: SatisfactionOption,
        comments: String
    ): Result<Unit> {
        var path = "customer_feedback"
        return try {
            requireUid()
            val reopen = option.triggersReopen
            val feedbackRef = db.collection("customer_feedback").document()
            path = feedbackRef.path
            feedbackRef.set(
                mapOf(
                    "ticketId" to ticket.id,
                    "ticketNumber" to ticket.ticketNumber,
                    "customerUid" to ticket.customerUid,
                    "customerName" to ticket.customerName,
                    "assignedStaffUid" to ticket.assignedStaffUid,
                    "assignedStaffName" to ticket.assignedStaffName,
                    "ratingCode" to option.code,
                    "ratingLabel" to option.label,
                    "comments" to comments.trim().take(1000),
                    "reopenTriggered" to reopen,
                    "urgentEscalated" to reopen,
                    "callbackRequested" to (option.code == 5 || option.code == 2),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()

            when (option.code) {
                1 -> {
                    db.collection("service_tickets").document(ticket.id).update(
                        mapOf(
                            "status" to "CLOSED",
                            "priority" to "NORMAL",
                            "reopenCount" to ticket.reopenCount,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    if (ticket.assignedStaffUid.isNotBlank()) {
                        updateTechnicianMetric(
                            ticket.assignedStaffUid,
                            ticket.assignedStaffName,
                            "",
                            satisfiedDelta = 1,
                            latestRating = 5.0
                        )
                    }
                }
                2 -> {
                    if (ticket.assignedStaffUid.isNotBlank()) {
                        updateTechnicianMetric(
                            ticket.assignedStaffUid,
                            ticket.assignedStaffName,
                            "",
                            partialDelta = 1,
                            latestRating = 3.0
                        )
                    }
                    postAlert(
                        targetUid = "ADMIN_BROADCAST",
                        targetRole = "ADMIN",
                        ticketId = ticket.id,
                        ticketNumber = ticket.ticketNumber,
                        title = "Follow-Up Needed (${ticket.ticketNumber})",
                        message = "${ticket.customerName} was partially satisfied. Schedule follow-up call.",
                        type = "CALLBACK_REQUEST"
                    )
                }
                else -> {
                    db.collection("service_tickets").document(ticket.id).update(
                        mapOf(
                            "status" to "REOPENED",
                            "priority" to "URGENT",
                            "reopenCount" to (ticket.reopenCount + 1),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    if (ticket.assignedStaffUid.isNotBlank()) {
                        updateTechnicianMetric(
                            ticket.assignedStaffUid,
                            ticket.assignedStaffName,
                            "",
                            dissatisfiedDelta = 1,
                            reopenDelta = 1,
                            latestRating = 1.0
                        )
                        postAlert(
                            targetUid = ticket.assignedStaffUid,
                            targetRole = "STAFF",
                            ticketId = ticket.id,
                            ticketNumber = ticket.ticketNumber,
                            title = "URGENT REOPEN: ${ticket.ticketNumber}",
                            message = "${ticket.customerName}: ${option.label}. ${comments.take(120)}",
                            type = "TICKET_REOPENED_URGENT"
                        )
                    }
                    postAlert(
                        targetUid = "ADMIN_BROADCAST",
                        targetRole = "ADMIN",
                        ticketId = ticket.id,
                        ticketNumber = ticket.ticketNumber,
                        title = "URGENT Complaint Reopened: ${ticket.ticketNumber}",
                        message = "${ticket.customerName} selected ${option.label}. Priority escalated to URGENT.",
                        type = "TICKET_REOPENED_URGENT"
                    )
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    private suspend fun updateTechnicianMetric(
        staffUid: String,
        staffName: String,
        employeeId: String,
        completedDelta: Int = 0,
        satisfiedDelta: Int = 0,
        partialDelta: Int = 0,
        dissatisfiedDelta: Int = 0,
        reopenDelta: Int = 0,
        latestRating: Double? = null
    ) {
        if (staffUid.isBlank()) return
        val ref = db.collection("technician_performance").document(staffUid)
        val snap = ref.get().await()
        val prevCompleted = (snap.getLong("completedTickets") ?: 0L).toInt()
        val prevSat = (snap.getLong("satisfiedCount") ?: 0L).toInt()
        val prevPart = (snap.getLong("partialCount") ?: 0L).toInt()
        val prevDis = (snap.getLong("dissatisfiedCount") ?: 0L).toInt()
        val prevReopen = (snap.getLong("reopenCount") ?: 0L).toInt()

        val newSat = prevSat + satisfiedDelta
        val newPart = prevPart + partialDelta
        val newDis = prevDis + dissatisfiedDelta
        val totalRated = newSat + newPart + newDis
        val computedAvg = if (totalRated > 0) {
            ((newSat * 5.0 + newPart * 3.0 + newDis * 1.0) / totalRated).coerceIn(0.0, 5.0)
        } else {
            latestRating ?: (snap.getDouble("avgSatisfactionScore") ?: 5.0)
        }

        ref.set(
            mapOf(
                "staffUid" to staffUid,
                "staffName" to staffName.ifBlank { snap.getString("staffName") ?: "Technician" }.take(100),
                "employeeId" to employeeId.ifBlank { snap.getString("employeeId") ?: "" }.take(40),
                "completedTickets" to (prevCompleted + completedDelta),
                "satisfiedCount" to newSat,
                "partialCount" to newPart,
                "dissatisfiedCount" to newDis,
                "reopenCount" to (prevReopen + reopenDelta),
                "avgSatisfactionScore" to computedAvg,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    private suspend fun postAlert(
        targetUid: String,
        targetRole: String,
        ticketId: String,
        ticketNumber: String,
        title: String,
        message: String,
        type: String
    ) {
        val uid = auth.currentUser?.uid ?: return
        db.collection("customer_notifications").document().set(
            mapOf(
                "targetUid" to targetUid.ifBlank { "ADMIN_BROADCAST" }.take(128),
                "targetRole" to targetRole,
                "ticketId" to ticketId.take(128),
                "ticketNumber" to ticketNumber.take(30),
                "title" to title.take(120),
                "message" to message.take(500),
                "type" to type.take(50),
                "read" to false,
                "createdBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    private suspend fun callManageCustomerQr(dataPayload: JSONObject): JSONObject {
        val currentUser = auth.currentUser ?: throw IllegalStateException("Admin sign-in is required.")
        val idToken = currentUser.getIdToken(false).await().token
            ?: throw IllegalStateException("Unable to read Firebase Auth token.")
        val appCheckToken = runCatching {
            FirebaseAppCheck.getInstance().getAppCheckToken(false).await().token
        }.getOrNull().orEmpty()

        return withContext(Dispatchers.IO) {
            val endpoint = URL("https://us-central1-gen-lang-client-0087227699.cloudfunctions.net/manageCustomerQr")
            val conn = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15000
                readTimeout = 20000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer $idToken")
                if (appCheckToken.isNotBlank()) {
                    setRequestProperty("X-Firebase-AppCheck", appCheckToken)
                }
            }
            try {
                val body = JSONObject().put("data", dataPayload).toString()
                conn.outputStream.use { os ->
                    os.write(body.toByteArray(Charsets.UTF_8))
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val rawResp = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val parsed = runCatching { JSONObject(rawResp) }.getOrNull()
                if (code !in 200..299 || parsed?.has("error") == true) {
                    val errMsg = parsed?.optJSONObject("error")?.optString("message")
                        ?.takeIf { it.isNotBlank() }
                        ?: "Customer QR service error ($code)."
                    throw IllegalStateException(errMsg)
                }
                parsed?.optJSONObject("result") ?: parsed?.optJSONObject("data") ?: JSONObject()
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun listCustomerQrDirectory(): Result<List<CustomerQrDirectoryItem>> = runCatching {
        val result = callManageCustomerQr(JSONObject().put("action", "LIST_CUSTOMERS"))
        val arr = result.optJSONArray("customers")
        buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        CustomerQrDirectoryItem(
                            docId = o.optString("docId"),
                            customerId = o.optString("customerId"),
                            name = o.optString("name"),
                            mobile = o.optString("mobile"),
                            maskedMobile = o.optString("maskedMobile"),
                            serviceId = o.optString("serviceId"),
                            address = o.optString("address"),
                            qrStatus = o.optString("qrStatus", "NONE"),
                            qrUpdatedAtMs = o.optLong("qrUpdatedAtMs", 0L)
                        )
                    )
                }
            }
        }
    }

    suspend fun generateCustomerPortalQr(
        name: String,
        mobile: String,
        customerId: String = "",
        serviceId: String = "",
        address: String = "",
        customerDocId: String = ""
    ): Result<CustomerPortalQrResult> = runCatching {
        val payload = JSONObject()
            .put("action", "UPSERT_AND_GENERATE_QR")
            .put("name", name.trim())
            .put("mobile", mobile.trim())
            .put("customerId", customerId.trim())
            .put("serviceId", serviceId.trim())
            .put("address", address.trim())
            .put("customerDocId", customerDocId.trim())
        val result = callManageCustomerQr(payload)
        CustomerPortalQrResult(
            customerDocId = result.optString("customerDocId"),
            customerId = result.optString("customerId"),
            name = result.optString("name"),
            maskedMobile = result.optString("maskedMobile"),
            serviceId = result.optString("serviceId"),
            qrStatus = result.optString("qrStatus", "ACTIVE"),
            qrUrl = result.optString("qrUrl")
        )
    }

    suspend fun regenerateCustomerPortalQr(customerDocId: String): Result<CustomerPortalQrResult> = runCatching {
        val result = callManageCustomerQr(
            JSONObject()
                .put("action", "REGENERATE_QR")
                .put("customerDocId", customerDocId)
        )
        CustomerPortalQrResult(
            customerDocId = result.optString("customerDocId"),
            customerId = result.optString("customerId"),
            name = result.optString("name"),
            maskedMobile = result.optString("maskedMobile"),
            qrStatus = result.optString("qrStatus", "ACTIVE"),
            qrUrl = result.optString("qrUrl")
        )
    }

    suspend fun deactivateCustomerPortalQr(customerDocId: String): Result<Unit> = runCatching {
        callManageCustomerQr(
            JSONObject()
                .put("action", "DEACTIVATE_QR")
                .put("customerDocId", customerDocId)
        )
        Unit
    }

    suspend fun addTicketReply(
        ticket: CustomerServiceTicket,
        profile: UserProfile,
        replyMessage: String,
        viaWhatsAppApi: Boolean
    ): Result<String> {
        val path = "service_tickets/${ticket.id}"
        return try {
            val uid = requireUid()
            require(profile.userRole == UserRole.ADMIN || profile.userRole == UserRole.ACCOUNTS) {
                "Only Admin or Accounts can send reply messages on tickets."
            }
            val cleanMsg = replyMessage.trim().take(500)
            require(cleanMsg.length >= 2) { "Enter a reply message (at least 2 characters)." }

            val nowUtc = TicketScheduling.nowUtcIso()
            val senderName = profile.name.trim().ifBlank { profile.userRole.label }.take(100)
            val senderRole = if (profile.userRole == UserRole.ACCOUNTS) "ACCOUNTS" else "ADMIN"
            val updatedHistory = (ticket.replyHistory + TicketReplyEntry(
                message = cleanMsg,
                sentByUid = uid,
                sentByName = senderName,
                sentByRole = senderRole,
                sentAt = nowUtc,
                viaWhatsAppApi = viaWhatsAppApi
            )).takeLast(50).map { entry ->
                mapOf(
                    "message" to entry.message.take(500),
                    "sentByUid" to entry.sentByUid.take(128),
                    "sentByName" to entry.sentByName.take(100),
                    "sentByRole" to entry.sentByRole.take(20),
                    "sentAt" to entry.sentAt.take(40),
                    "viaWhatsAppApi" to entry.viaWhatsAppApi
                )
            }

            db.collection("service_tickets").document(ticket.id).update(
                mapOf(
                    "latestReplyMessage" to cleanMsg,
                    "latestReplyByName" to senderName,
                    "latestReplyByRole" to senderRole,
                    "latestReplyAt" to nowUtc,
                    "replyHistory" to updatedHistory,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            if (ticket.customerUid.isNotBlank()) {
                runCatching {
                    db.collection("customer_notifications").document().set(
                        mapOf(
                            "targetUid" to ticket.customerUid,
                            "targetRole" to "CUSTOMER",
                            "ticketId" to ticket.id,
                            "ticketNumber" to ticket.ticketNumber.take(30),
                            "title" to "${if (senderRole == "ACCOUNTS") "Accounts" else "Admin"} Reply: ${ticket.ticketNumber}".take(120),
                            "message" to cleanMsg.take(500),
                            "type" to "TICKET_REPLY",
                            "read" to false,
                            "createdBy" to uid,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Result.success(nowUtc)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }
}
