package com.example.data

import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Calendar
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

    fun observeServiceTickets(role: UserRole): Flow<List<CustomerServiceTicket>> = flow {
        val uid = requireUid()
        when (role) {
            UserRole.ADMIN -> {
                emitAll(
                    db.collection("service_tickets").snapshots().map { snap ->
                        snap.toObjects(CustomerServiceTicket::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.createdAt?.seconds ?: 0L }
                    }.guardErrors(uid, OperationType.LIST, "service_tickets")
                )
            }
            UserRole.STAFF -> {
                val mineFlow = db.collection("service_tickets")
                    .whereEqualTo("assignedStaffUid", uid)
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(CustomerServiceTicket::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }
                    .guardErrors(uid, OperationType.LIST, "service_tickets")
                val poolFlow = db.collection("service_tickets")
                    .whereEqualTo("assignedStaffUid", "")
                    .whereIn("status", listOf("NEW", "AVAILABLE"))
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(CustomerServiceTicket::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }
                    .guardErrors(uid, OperationType.LIST, "service_tickets")
                emitAll(
                    combine(mineFlow, poolFlow) { mine, pool ->
                        (mine + pool)
                            .distinctBy { it.id }
                            .sortedByDescending { it.createdAt?.seconds ?: 0L }
                    }
                )
            }
            UserRole.CUSTOMER -> {
                val uidFlow = db.collection("service_tickets")
                    .whereEqualTo("customerUid", uid)
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(CustomerServiceTicket::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }
                    .guardErrors(uid, OperationType.LIST, "service_tickets")

                val verifiedEmail = auth.currentUser
                    ?.takeIf { it.isEmailVerified }
                    ?.email
                    ?.trim()
                    ?.lowercase(Locale.US)
                    .orEmpty()

                if (verifiedEmail.isNotBlank()) {
                    val emailFlow = db.collection("service_tickets")
                        .whereEqualTo("customerEmail", verifiedEmail)
                        .snapshots()
                        .map { snap ->
                            snap.toObjects(CustomerServiceTicket::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        }
                        .catch { emit(emptyList()) }

                    emitAll(
                        combine(uidFlow, emailFlow) { byUid, byEmail ->
                            (byUid + byEmail)
                                .distinctBy { it.id }
                                .sortedByDescending { it.createdAt?.seconds ?: 0L }
                        }
                    )
                } else {
                    emitAll(
                        uidFlow.map { list ->
                            list.sortedByDescending { it.createdAt?.seconds ?: 0L }
                        }
                    )
                }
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
            UserRole.STAFF -> db.collection("ai_call_logs").whereEqualTo("createdBy", uid)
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
            UserRole.STAFF -> db.collection("customer_feedback").whereEqualTo("assignedStaffUid", uid)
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
        customerEmail: String = ""
    ): Result<String> {
        var path = "service_tickets"
        return try {
            val uid = requireUid()
            require(customerName.trim().isNotEmpty()) { "Customer name is required." }
            require(address.trim().length >= 2) { "Service address is required." }
            require(description.trim().length >= 3) { "Complaint description is required (3+ characters)." }
            val resolvedEmail = customerEmail.trim()
                .ifBlank {
                    if (profile.userRole == UserRole.CUSTOMER) {
                        profile.email.ifBlank { auth.currentUser?.email.orEmpty() }
                    } else ""
                }
                .trim()
                .lowercase(Locale.US)
                .take(150)
            if (resolvedEmail.isNotEmpty()) {
                val emailPattern = Regex("^[a-zA-Z0-9.!#\$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)+$")
                require(emailPattern.matches(resolvedEmail) && !resolvedEmail.contains("..")) {
                    "Enter a valid customer email address or leave blank."
                }
            }
            require(photoUri1.isNotBlank() && photoUri2.isNotBlank()) {
                "Capture 2 live CameraX photos of the fault before submitting a complaint."
            }
            require(latitude != 0.0 || longitude != 0.0) {
                "Capture live GPS location before submitting a complaint."
            }

            val ticketNumber = allocateNextTicketNumber(uid)
            val docRef = db.collection("service_tickets").document()
            path = docRef.path

            val payload = mapOf(
                "ticketNumber" to ticketNumber,
                "customerUid" to uid,
                "customerId" to customerId.ifBlank { profile.employeeId }.take(60),
                "customerName" to customerName.trim().take(100),
                "customerMobile" to customerMobile.trim().take(24),
                "customerEmail" to resolvedEmail,
                "address" to address.trim().take(250),
                "category" to category,
                "description" to description.trim().take(1200),
                "photoUri1" to photoUri1.take(500),
                "photoUri2" to photoUri2.take(500),
                "beforePhotoUri1" to "",
                "beforePhotoUri2" to "",
                "latitude" to latitude,
                "longitude" to longitude,
                "preferredAppointmentTime" to preferredAppointmentTime.ifBlank { "Today 10:00 AM - 01:00 PM" }.take(80),
                "assignedStaffUid" to "",
                "assignedStaffName" to "",
                "priority" to if (category == CustomerServiceCategory.FIBER_CABLE_CUT.label) "HIGH" else "NORMAL",
                "status" to "AVAILABLE",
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

            // Register/refresh customer AI consent directory record
            val customerDocId = if (profile.userRole == UserRole.CUSTOMER) uid else docRef.id
            val customerUserId = if (profile.userRole == UserRole.CUSTOMER) uid else "onsite_${docRef.id.take(24)}"
            db.collection("customers").document(customerDocId).set(
                mapOf(
                    "userId" to customerUserId,
                    "customerCode" to customerId.ifBlank { profile.employeeId }.take(40),
                    "name" to customerName.trim().take(100),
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

            postAlert(
                targetUid = "ADMIN_BROADCAST",
                targetRole = "ADMIN",
                ticketId = docRef.id,
                ticketNumber = ticketNumber,
                title = "New Service Ticket $ticketNumber",
                message = "$customerName reported $category at $address",
                type = "TICKET_NEW"
            )
            postAlert(
                targetUid = "STAFF_BROADCAST",
                targetRole = "STAFF",
                ticketId = docRef.id,
                ticketNumber = ticketNumber,
                title = "Available Ticket $ticketNumber",
                message = "$category at $address is ready for self-pickup.",
                type = "TICKET_AVAILABLE"
            )
            Result.success(ticketNumber)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun createEmailSyncedServiceTicket(
        profile: UserProfile,
        customerName: String,
        customerMobile: String,
        customerEmail: String,
        address: String,
        category: String,
        description: String,
        emailSubject: String
    ): Result<String> {
        var path = "service_tickets"
        return try {
            val uid = requireUid()
            val emailPattern = Regex("^[a-zA-Z0-9.!#\$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)+$")
            val accountEmail = auth.currentUser
                ?.takeIf { it.isEmailVerified }
                ?.email
                ?.trim()
                ?.lowercase(Locale.US)
                .orEmpty()
            val requestedEmail = customerEmail.trim().lowercase(Locale.US).take(150)
            val resolvedEmail = when {
                profile.userRole == UserRole.ADMIN || profile.userRole == UserRole.STAFF -> {
                    if (requestedEmail.isNotEmpty()) requestedEmail else accountEmail
                }
                accountEmail.isNotEmpty() -> accountEmail
                else -> ""
            }
            if (resolvedEmail.isNotEmpty()) {
                require(emailPattern.matches(resolvedEmail) && !resolvedEmail.contains("..")) {
                    "Enter a valid customer email address."
                }
            }
            val cleanDesc = description.trim().ifBlank { "Customer email support inquiry" }
                .let { if (it.length < 3) "$it — email ticket" else it }
                .take(1200)
            val cleanAddr = address.trim().ifBlank { "Reported via Customer Email" }
                .let { if (it.length < 2) "Email Desk" else it }
                .take(250)
            val cleanName = customerName.trim().ifBlank {
                if (resolvedEmail.isNotBlank()) resolvedEmail.substringBefore("@") else profile.name
            }.ifBlank { "Customer" }.take(100)

            val ticketCustomerUid = if (profile.userRole == UserRole.ADMIN &&
                resolvedEmail.isNotEmpty() &&
                resolvedEmail != accountEmail
            ) {
                "MAIL_${Integer.toHexString(resolvedEmail.hashCode()).uppercase(Locale.US)}"
            } else {
                uid
            }

            val ticketNumber = allocateNextTicketNumber(uid, prefixTag = "EM")
            val docRef = db.collection("service_tickets").document()
            path = docRef.path

            val payload = mapOf(
                "ticketNumber" to ticketNumber,
                "customerUid" to ticketCustomerUid.take(128),
                "customerId" to (
                    if (ticketCustomerUid == uid) profile.employeeId.ifBlank { "CUS-${uid.take(6).uppercase(Locale.US)}" }
                    else "MAIL-${ticketNumber.takeLast(4)}"
                    ).take(60),
                "customerName" to cleanName,
                "customerMobile" to customerMobile.trim().take(24),
                "customerEmail" to resolvedEmail,
                "address" to cleanAddr,
                "category" to category.ifBlank { CustomerServiceCategory.INTERNET_NOT_WORKING.label },
                "description" to cleanDesc,
                "photoUri1" to "",
                "photoUri2" to "",
                "beforePhotoUri1" to "",
                "beforePhotoUri2" to "",
                "latitude" to 0.0,
                "longitude" to 0.0,
                "preferredAppointmentTime" to "Today 10:00 AM - 01:00 PM",
                "assignedStaffUid" to "",
                "assignedStaffName" to "",
                "priority" to if (category == CustomerServiceCategory.FIBER_CABLE_CUT.label) "HIGH" else "NORMAL",
                "status" to "AVAILABLE",
                "aiCallConsent" to false,
                "aiOptOut" to true,
                "aiConfirmationStatus" to "OPTED_OUT",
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
                "sourceChannel" to "EMAIL",
                "whatsappSenderPhone" to "",
                "whatsappMessageId" to "",
                "senderEmail" to resolvedEmail,
                "emailSubject" to emailSubject.trim().ifBlank { "New Service Ticket – $category" }.take(250),
                "emailMessageId" to "",
                "createdBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()

            postAlert(
                targetUid = "ADMIN_BROADCAST",
                targetRole = "ADMIN",
                ticketId = docRef.id,
                ticketNumber = ticketNumber,
                title = "Email Service Ticket $ticketNumber",
                message = "$cleanName sent email inquiry ($category)",
                type = "TICKET_NEW"
            )
            postAlert(
                targetUid = "STAFF_BROADCAST",
                targetRole = "STAFF",
                ticketId = docRef.id,
                ticketNumber = ticketNumber,
                title = "Available Email Ticket $ticketNumber",
                message = "$category from $cleanName is ready for pickup.",
                type = "TICKET_AVAILABLE"
            )
            Result.success(ticketNumber)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun createEmailSyncedServiceTicket(
        profile: UserProfile,
        customerName: String,
        customerMobile: String,
        customerEmail: String,
        address: String,
        category: String,
        description: String,
        emailSubject: String
    ): Result<String> {
        var path = "service_tickets"
        return try {
            val uid = requireUid()
            val emailPattern = Regex("^[a-zA-Z0-9.!#\$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)+$")
            val accountEmail = auth.currentUser
                ?.takeIf { it.isEmailVerified }
                ?.email
                ?.trim()
                ?.lowercase(Locale.US)
                .orEmpty()
            val requestedEmail = customerEmail.trim().lowercase(Locale.US).take(150)
            val resolvedEmail = when {
                profile.userRole == UserRole.ADMIN || profile.userRole == UserRole.STAFF -> {
                    if (requestedEmail.isNotEmpty()) requestedEmail else accountEmail
                }
                accountEmail.isNotEmpty() -> accountEmail
                else -> ""
            }
            if (resolvedEmail.isNotEmpty()) {
                require(emailPattern.matches(resolvedEmail) && !resolvedEmail.contains("..")) {
                    "Enter a valid customer email address."
                }
            }
            val cleanDesc = description.trim().ifBlank { "Customer email support inquiry" }
                .let { if (it.length < 3) "$it — email ticket" else it }
                .take(1200)
            val cleanAddr = address.trim().ifBlank { "Reported via Customer Email" }
                .let { if (it.length < 2) "Email Desk" else it }
                .take(250)
            val cleanName = customerName.trim().ifBlank {
                if (resolvedEmail.isNotBlank()) resolvedEmail.substringBefore("@") else profile.name
            }.ifBlank { "Customer" }.take(100)

            val ticketCustomerUid = if (profile.userRole == UserRole.ADMIN &&
                resolvedEmail.isNotEmpty() &&
                resolvedEmail != accountEmail
            ) {
                "MAIL_${Integer.toHexString(resolvedEmail.hashCode()).uppercase(Locale.US)}"
            } else {
                uid
            }

            val ticketNumber = allocateNextTicketNumber(uid, prefixTag = "EM")
            val docRef = db.collection("service_tickets").document()
            path = docRef.path

            val payload = mapOf(
                "ticketNumber" to ticketNumber,
                "customerUid" to ticketCustomerUid.take(128),
                "customerId" to (
                    if (ticketCustomerUid == uid) profile.employeeId.ifBlank { "CUS-${uid.take(6).uppercase(Locale.US)}" }
                    else "MAIL-${ticketNumber.takeLast(4)}"
                    ).take(60),
                "customerName" to cleanName,
                "customerMobile" to customerMobile.trim().take(24),
                "customerEmail" to resolvedEmail,
                "address" to cleanAddr,
                "category" to category.ifBlank { CustomerServiceCategory.INTERNET_NOT_WORKING.label },
                "description" to cleanDesc,
                "photoUri1" to "",
                "photoUri2" to "",
                "beforePhotoUri1" to "",
                "beforePhotoUri2" to "",
                "latitude" to 0.0,
                "longitude" to 0.0,
                "preferredAppointmentTime" to "Today 10:00 AM - 01:00 PM",
                "assignedStaffUid" to "",
                "assignedStaffName" to "",
                "priority" to if (category == CustomerServiceCategory.FIBER_CABLE_CUT.label) "HIGH" else "NORMAL",
                "status" to "AVAILABLE",
                "aiCallConsent" to false,
                "aiOptOut" to true,
                "aiConfirmationStatus" to "OPTED_OUT",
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
                "sourceChannel" to "EMAIL",
                "whatsappSenderPhone" to "",
                "whatsappMessageId" to "",
                "senderEmail" to resolvedEmail,
                "emailSubject" to emailSubject.trim().ifBlank { "New Service Ticket – $category" }.take(250),
                "emailMessageId" to "",
                "createdBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()

            postAlert(
                targetUid = "ADMIN_BROADCAST",
                targetRole = "ADMIN",
                ticketId = docRef.id,
                ticketNumber = ticketNumber,
                title = "Email Service Ticket $ticketNumber",
                message = "$cleanName sent email inquiry ($category)",
                type = "TICKET_NEW"
            )
            postAlert(
                targetUid = "STAFF_BROADCAST",
                targetRole = "STAFF",
                ticketId = docRef.id,
                ticketNumber = ticketNumber,
                title = "Available Email Ticket $ticketNumber",
                message = "$category from $cleanName is ready for pickup.",
                type = "TICKET_AVAILABLE"
            )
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
        etaLabel: String
    ): Result<Unit> {
        val path = "service_tickets/${ticket.id}"
        return try {
            val uid = requireUid()
            db.collection("service_tickets").document(ticket.id).update(
                mapOf(
                    "assignedStaffUid" to staff.userId,
                    "assignedStaffName" to staff.name,
                    "status" to "ASSIGNED",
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
                    "etaLabel" to etaLabel.ifBlank { "Within 60 mins" }.take(80),
                    "status" to "ASSIGNED",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            postAlert(
                targetUid = staff.userId,
                targetRole = "STAFF",
                ticketId = ticket.id,
                ticketNumber = ticket.ticketNumber,
                title = "Assigned: ${ticket.ticketNumber}",
                message = "${ticket.category} for ${ticket.customerName} (${ticket.address})",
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
            postAlert(
                targetUid = ticket.customerUid,
                targetRole = "CUSTOMER",
                ticketId = ticket.id,
                ticketNumber = ticket.ticketNumber,
                title = "Technician Arriving (${ticket.ticketNumber})",
                message = "${ticket.assignedStaffName.ifBlank { "Engineer" }} is arriving at ${ticket.address}.",
                type = "TECH_ARRIVAL"
            )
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
            val ref = db.collection("service_tickets").document(ticket.id)
            db.runTransaction { tx ->
                val snap = tx.get(ref)
                if (!snap.exists()) {
                    throw IllegalStateException("Ticket no longer exists.")
                }
                val currentAssignee = snap.getString("assignedStaffUid") ?: ""
                val currentStatus = snap.getString("status") ?: ""
                if (currentAssignee.isNotBlank() || currentStatus !in listOf("NEW", "AVAILABLE")) {
                    throw IllegalStateException("This ticket has already been claimed by another technician.")
                }
                tx.update(
                    ref,
                    mapOf(
                        "assignedStaffUid" to uid,
                        "assignedStaffName" to staff.name.ifBlank { "Field Technician" }.take(100),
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

    suspend fun completeServiceTicket(
        ticket: CustomerServiceTicket,
        technicianProfile: UserProfile,
        completionNotes: String,
        completionPhotoUris: List<String>,
        customerSignatureData: String,
        customerSignaturePhotoUri: String = ""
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

            db.collection("service_tickets").document(ticket.id).update(
                mapOf(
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
            ).await()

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
}
