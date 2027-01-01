package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToLong

class EnterpriseRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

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

    fun observeOffices(): Flow<List<OfficeLocationConfig>> = flow {
        val uid = requireUid()
        emitAll(
            db.collection("offices")
                .snapshots()
                .map { snap ->
                    val list = snap.toObjects(
                        OfficeLocationConfig::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.officeKey }
                    if (list.isNotEmpty()) list
                    else listOf(
                        OfficeLocationConfig(
                            id = "office_1",
                            officeKey = "office_1",
                            name = "Office 1 - Medak Hub",
                            address = "Medak Town, Telangana",
                            latitude = ServiceChargePolicy.MEDAK_HUB_LAT,
                            longitude = ServiceChargePolicy.MEDAK_HUB_LNG,
                            radiusMeters = 100.0
                        ),
                        OfficeLocationConfig(
                            id = "office_2",
                            officeKey = "office_2",
                            name = "Office 2 - Chegunta Depot",
                            address = "Chegunta, Medak District, Telangana",
                            latitude = ServiceChargePolicy.CHEGUNTA_HUB_LAT,
                            longitude = ServiceChargePolicy.CHEGUNTA_HUB_LNG,
                            radiusMeters = 100.0
                        )
                    )
                }
                .guardErrors(uid, OperationType.LIST, "offices")
        )
    }

    fun observeCompanyConfig(): Flow<CompanyConfig> = flow {
        val uid = requireUid()
        emitAll(
            db.collection("app_settings").document("company_config")
                .snapshots()
                .map { snap ->
                    val rawConfig = if (snap.exists()) {
                        snap.toObject(CompanyConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?: CompanyConfig(id = "company_config")
                    } else {
                        CompanyConfig(id = "company_config")
                    }
                    val normalizedState = rawConfig.businessState.trim().let {
                        if (it.isBlank() || it.equals("Delhi", ignoreCase = true)) "Telangana" else it
                    }
                    rawConfig.copy(
                        upiId = UpiPaymentHelper.resolveCompanyUpiId(rawConfig.upiId),
                        businessState = normalizedState
                    )
                }
                .distinctUntilChanged { old, new ->
                    old.companyName == new.companyName &&
                        old.whatsappSupportPhone == new.whatsappSupportPhone &&
                        old.upiId == new.upiId &&
                        old.anpId == new.anpId &&
                        old.currencyCode == new.currencyCode &&
                        old.businessState == new.businessState &&
                        old.office1Address == new.office1Address &&
                        old.office2Address == new.office2Address
                }
                .guardErrors(uid, OperationType.GET, "app_settings/company_config")
        )
    }

    fun observeSalarySettings(isAdmin: Boolean): Flow<List<SalarySetting>> = flow {
        val uid = requireUid()
        val query = if (isAdmin) {
            db.collection("salary_settings")
        } else {
            db.collection("salary_settings").whereEqualTo("staffUid", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(SalarySetting::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedBy { it.staffName.lowercase(Locale.US) }
            }.guardErrors(uid, OperationType.LIST, "salary_settings")
        )
    }

    fun observeSalaryRecords(isAdmin: Boolean): Flow<List<SalaryRecord>> = flow {
        val uid = requireUid()
        val query = if (isAdmin) {
            db.collection("salary_records")
        } else {
            db.collection("salary_records").whereEqualTo("staffUid", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(SalaryRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.monthKey }
            }.guardErrors(uid, OperationType.LIST, "salary_records")
        )
    }

    fun observePaymentRequests(isAdmin: Boolean): Flow<List<SalaryPaymentRequest>> = flow {
        val uid = requireUid()
        val query = if (isAdmin) {
            db.collection("payment_requests")
        } else {
            db.collection("payment_requests").whereEqualTo("staffUid", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(SalaryPaymentRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }.guardErrors(uid, OperationType.LIST, "payment_requests")
        )
    }

    fun observeAuditLogs(): Flow<List<AuditLogEntry>> = flow {
        val uid = requireUid()
        emitAll(
            db.collection("audit_logs")
                .snapshots()
                .map { snap ->
                    snap.toObjects(AuditLogEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                        .take(100)
                }
                .guardErrors(uid, OperationType.LIST, "audit_logs")
        )
    }

    suspend fun saveOfficeConfig(
        officeKey: String,
        name: String,
        address: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Double,
        active: Boolean = true
    ): Result<Unit> {
        val cleanKey = if (officeKey == "office_2") "office_2" else "office_1"
        val docPath = "offices/$cleanKey"
        return try {
            val uid = requireUid()
            require(name.trim().length in 2..100) { "Office name must be 2–100 characters." }
            require(address.trim().length in 3..240) { "Office address is required." }
            require(radiusMeters in 20.0..5000.0) { "Geofence radius must be 20m–5000m." }
            require(latitude in -90.0..90.0 && longitude in -180.0..180.0) { "Invalid GPS coordinates." }

            val docRef = db.collection("offices").document(cleanKey)
            val existingSnap = runCatching { docRef.get().await() }.getOrNull()
            val updatePayload = mapOf(
                "officeKey" to cleanKey,
                "name" to name.trim().take(100),
                "address" to address.trim().take(240),
                "latitude" to latitude,
                "longitude" to longitude,
                "radiusMeters" to radiusMeters,
                "active" to active,
                "updatedBy" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existingSnap != null && existingSnap.exists()) {
                docRef.update(updatePayload).await()
            } else {
                docRef.set(updatePayload + ("createdAt" to FieldValue.serverTimestamp())).await()
            }

            runCatching {
                writeAuditLog(
                    actorRole = "ADMIN",
                    action = "UPDATE_OFFICE_GEOFENCE",
                    targetCollection = "offices",
                    recordId = cleanKey,
                    summary = "Updated $name (${radiusMeters.toInt()}m) at $latitude, $longitude"
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveCompanyConfig(
        companyName: String,
        office1Address: String,
        office2Address: String,
        currencyCode: String,
        appLanguage: String,
        defaultTaxRatePercent: Double,
        businessGstin: String = "",
        businessState: String = "Telangana",
        billingMode: String = "GST_AND_NON_GST",
        businessType: String = "TRADING_AND_SERVICE",
        bankDetails: String = "",
        invoicePrefix: String = "HEN",
        authorizedSignatory: String = "Authorised Signatory",
        upiId: String = "7300100108@ptaxis",
        anpId: String = "",
        railwireApiAuthorized: Boolean = false,
        whatsappSupportPhone: String? = null
    ): Result<Unit> {
        val docPath = "app_settings/company_config"
        return try {
            val uid = requireUid()
            require(companyName.trim().length in 2..120) { "Company name must be 2–120 characters." }
            val cleanCurrency = if (currencyCode.uppercase(Locale.US) == "USD") "USD" else "INR"
            val symbol = if (cleanCurrency == "USD") "$" else "₹"
            val cleanPrefix = invoicePrefix.trim().uppercase(Locale.US).replace(Regex("[^A-Z0-9]"), "").ifBlank { "HEN" }.take(10)
            val docRef = db.collection("app_settings").document("company_config")
            val existingSnap = runCatching { docRef.get().await() }.getOrNull()
            val resolvedSupportPhone = whatsappSupportPhone?.trim()?.take(30)
                ?: existingSnap?.getString("whatsappSupportPhone").orEmpty()

            docRef.set(
                mapOf(
                    "companyName" to companyName.trim().take(120),
                    "office1Address" to office1Address.trim().take(240),
                    "office2Address" to office2Address.trim().take(240),
                    "currencyCode" to cleanCurrency,
                    "currencySymbol" to symbol,
                    "appLanguage" to appLanguage.trim().ifBlank { "English" }.take(40),
                    "defaultTaxRatePercent" to defaultTaxRatePercent.coerceIn(0.0, 50.0),
                    "businessGstin" to businessGstin.trim().uppercase(Locale.US).take(20),
                    "businessState" to businessState.trim().ifBlank { "Telangana" }.take(60),
                    "billingMode" to billingMode.trim().ifBlank { "GST_AND_NON_GST" }.take(40),
                    "businessType" to businessType.trim().ifBlank { "TRADING_AND_SERVICE" }.take(40),
                    "bankDetails" to bankDetails.trim().take(240),
                    "invoicePrefix" to cleanPrefix,
                    "authorizedSignatory" to authorizedSignatory.trim().ifBlank { "Authorised Signatory" }.take(80),
                    "upiId" to upiId.trim().take(100),
                    "anpId" to anpId.trim().take(60),
                    "railwireApiAuthorized" to railwireApiAuthorized,
                    "whatsappSupportPhone" to resolvedSupportPhone,
                    "updatedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            runCatching {
                writeAuditLog(
                    actorRole = "ADMIN",
                    action = "UPDATE_COMPANY_SETTINGS",
                    targetCollection = "app_settings",
                    recordId = "company_config",
                    summary = "Updated company profile: $companyName ($cleanCurrency / ${businessState.trim()})"
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveSalarySetting(
        staff: UserProfile,
        dailyWageInr: Double,
        halfDayFactor: Double,
        overtimeHourlyRate: Double,
        paidLeaveAllowance: Int
    ): Result<Unit> {
        val docPath = "salary_settings/${staff.userId}"
        return try {
            val uid = requireUid()
            require(staff.userId.isNotBlank()) { "Select a staff member." }
            require(dailyWageInr in 50.0..50000.0) { "Daily wage must be between ₹50 and ₹50,000." }
            val docRef = db.collection("salary_settings").document(staff.userId)
            val existing = docRef.get().await()
            val payload = hashMapOf<String, Any>(
                "staffUid" to staff.userId,
                "staffName" to staff.name.ifBlank { staff.email }.ifBlank { "Staff" }.take(100),
                "employeeId" to staff.employeeId.take(40),
                "dailyWageInr" to dailyWageInr,
                "halfDayFactor" to halfDayFactor.coerceIn(0.25, 0.75),
                "overtimeHourlyRate" to overtimeHourlyRate.coerceIn(0.0, 10000.0),
                "paidLeaveAllowance" to paidLeaveAllowance.coerceIn(0, 15),
                "updatedBy" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existing.exists()) {
                docRef.update(payload).await()
            } else {
                payload["createdAt"] = FieldValue.serverTimestamp()
                docRef.set(payload).await()
            }
            writeAuditLog(
                actorRole = "ADMIN",
                action = "SET_DAILY_WAGE",
                targetCollection = "salary_settings",
                recordId = staff.userId,
                summary = "Daily wage set to ₹${dailyWageInr.toInt()} for ${staff.name}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun generateMonthlySalaryRecord(
        staff: UserProfile,
        monthKey: String,
        approvedWorkingDays: Double,
        halfDays: Int,
        paidLeaveDays: Int,
        unpaidLeaveDays: Int,
        holidayDays: Int,
        dailyWageInr: Double,
        overtimeHours: Double,
        overtimeHourlyRate: Double,
        deductions: Double,
        adjustments: Double
    ): Result<Double> {
        val recordId = "${staff.userId}_${monthKey.trim()}"
        val docPath = "salary_records/$recordId"
        return try {
            val uid = requireUid()
            require(monthKey.matches(Regex("^\\d{4}-\\d{2}$"))) { "Month must use YYYY-MM format." }
            require(dailyWageInr in 50.0..50000.0) { "Daily wage must be between ₹50 and ₹50,000." }
            val safeApprovedDays = approvedWorkingDays.coerceIn(0.0, 31.0)
            val safeHalfDays = halfDays.coerceIn(0, 31)
            val safePaidLeave = paidLeaveDays.coerceIn(0, 31)
            val safeUnpaidLeave = unpaidLeaveDays.coerceIn(0, 31)
            val safeHoliday = holidayDays.coerceIn(0, 31)
            val effectiveDays = (safeApprovedDays + safePaidLeave + safeHoliday).coerceAtLeast(0.0)
            val basePay = effectiveDays * dailyWageInr
            val overtimeAmt = (overtimeHours * overtimeHourlyRate).coerceAtLeast(0.0)
            val net = ((basePay + overtimeAmt + adjustments - deductions) * 100.0).roundToLong() / 100.0
            val safeNet = net.coerceAtLeast(0.0)

            val docRef = db.collection("salary_records").document(recordId)
            val existing = docRef.get().await()
            val payload = hashMapOf<String, Any>(
                "staffUid" to staff.userId,
                "staffName" to staff.name.ifBlank { staff.email }.ifBlank { "Staff" }.take(100),
                "employeeId" to staff.employeeId.take(40),
                "monthKey" to monthKey,
                "approvedWorkingDays" to safeApprovedDays,
                "halfDays" to safeHalfDays,
                "paidLeaveDays" to safePaidLeave,
                "unpaidLeaveDays" to safeUnpaidLeave,
                "holidayDays" to safeHoliday,
                "dailyWageInr" to dailyWageInr,
                "overtimeHours" to overtimeHours.coerceAtLeast(0.0),
                "overtimeAmount" to overtimeAmt,
                "deductions" to deductions.coerceAtLeast(0.0),
                "adjustments" to adjustments,
                "netSalaryInr" to safeNet,
                "status" to "CALCULATED",
                "createdBy" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existing.exists()) {
                docRef.update(payload).await()
            } else {
                payload["createdAt"] = FieldValue.serverTimestamp()
                docRef.set(payload).await()
            }

            writeAuditLog(
                actorRole = "ADMIN",
                action = "CALCULATE_SALARY",
                targetCollection = "salary_records",
                recordId = recordId,
                summary = "Calculated $monthKey payroll for ${staff.name}: ₹$safeNet (${approvedWorkingDays}d)"
            )
            Result.success(safeNet)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun submitSalaryPaymentRequest(
        staff: UserProfile,
        monthKey: String,
        approvedWorkingDays: Double,
        dailyWageInr: Double,
        requestedAmountInr: Double,
        notes: String
    ): Result<Unit> {
        val cleanMonth = monthKey.trim()
        val requestId = "${staff.userId}_$cleanMonth"
        val docPath = "payment_requests/$requestId"
        return try {
            val uid = requireUid()
            require(staff.userId == uid || staff.role == "ADMIN") { "Unauthorized salary request." }
            require(cleanMonth.matches(Regex("^\\d{4}-\\d{2}$"))) { "Month must use YYYY-MM format." }
            require(requestedAmountInr > 0.0) { "Requested salary amount must be greater than ₹0." }

            val existingSnap = db.collection("payment_requests").document(requestId).get().await()
            if (existingSnap.exists()) {
                val status = existingSnap.getString("status") ?: "PENDING"
                if (status != "REJECTED") {
                    return Result.failure(
                        IllegalStateException("A salary payment request for $cleanMonth already exists ($status). Duplicate payout prevented.")
                    )
                }
            }

            db.collection("payment_requests").document(requestId).set(
                mapOf(
                    "staffUid" to uid,
                    "staffName" to staff.name.take(100),
                    "employeeId" to staff.employeeId.take(40),
                    "monthKey" to cleanMonth,
                    "approvedWorkingDays" to approvedWorkingDays.coerceAtLeast(0.0),
                    "dailyWageInr" to dailyWageInr,
                    "requestedAmountInr" to requestedAmountInr,
                    "notes" to notes.trim().take(300),
                    "status" to "PENDING",
                    "paymentReference" to "",
                    "reviewedBy" to "",
                    "reviewedAtMs" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            writeAuditLog(
                actorRole = "STAFF",
                action = "SUBMIT_SALARY_REQUEST",
                targetCollection = "payment_requests",
                recordId = requestId,
                summary = "${staff.name} requested ₹${requestedAmountInr.toInt()} payout for $cleanMonth"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun reviewSalaryPaymentRequest(
        request: SalaryPaymentRequest,
        newStatus: String,
        paymentReference: String
    ): Result<Unit> {
        val docPath = "payment_requests/${request.id}"
        return try {
            val uid = requireUid()
            require(newStatus in listOf("APPROVED", "PAID", "REJECTED")) { "Invalid status." }
            if (newStatus == "PAID") {
                require(paymentReference.trim().length >= 3) { "Enter UPI/bank payout reference before marking Paid." }
            }
            val nowMs = System.currentTimeMillis()
            db.collection("payment_requests").document(request.id).update(
                mapOf(
                    "status" to newStatus,
                    "paymentReference" to paymentReference.trim().take(100),
                    "reviewedBy" to uid,
                    "reviewedAtMs" to nowMs,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            if (newStatus == "PAID") {
                val salaryDoc = db.collection("salary_records").document("${request.staffUid}_${request.monthKey}")
                val salarySnap = salaryDoc.get().await()
                if (salarySnap.exists()) {
                    salaryDoc.update(
                        mapOf("status" to "PAID", "updatedAt" to FieldValue.serverTimestamp())
                    ).await()
                }
            }

            writeAuditLog(
                actorRole = "ADMIN",
                action = "REVIEW_SALARY_REQUEST",
                targetCollection = "payment_requests",
                recordId = request.id,
                summary = "$newStatus payout ₹${request.requestedAmountInr.toInt()} for ${request.staffName} (${request.monthKey})"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun adminSetAttendanceForDate(
        adminProfile: UserProfile,
        targetStaff: UserProfile,
        dateKey: String,
        status: String,
        note: String = ""
    ): Result<Unit> {
        val cleanDate = dateKey.trim()
        val mappedStatus = when (status.trim().uppercase(Locale.US)) {
            "PRESENT", "CHECKED_OUT", "CHECKED_IN" -> "CHECKED_OUT"
            "HALF_DAY" -> "HALF_DAY"
            "ABSENT" -> "ABSENT"
            else -> return Result.failure(IllegalArgumentException("Invalid status: $status"))
        }
        val docId = "admin_${targetStaff.userId}_$cleanDate"
        val docPath = "attendance/$docId"
        return try {
            val adminUid = requireUid()
            require(adminProfile.userRole == UserRole.ADMIN) { "Only Admin can edit calendar attendance." }
            require(targetStaff.userId.isNotBlank()) { "Select a registered staff member first." }
            require(cleanDate.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$"))) { "Invalid date format." }

            val parts = cleanDate.split("-")
            val y = parts[0].toInt()
            val m = parts[1].toInt() - 1
            val d = parts[2].toInt()
            val checkInCal = Calendar.getInstance().apply {
                set(y, m, d, 10, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val checkOutCal = Calendar.getInstance().apply {
                set(y, m, d, 18, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val nowMs = System.currentTimeMillis()
            val ref = db.collection("attendance").document(docId)
            val existing = ref.get().await()
            val createdAtValue: Any = if (existing.exists()) {
                existing.getTimestamp("createdAt") ?: FieldValue.serverTimestamp()
            } else {
                FieldValue.serverTimestamp()
            }
            val statusLabel = when (mappedStatus) {
                "CHECKED_OUT" -> "PRESENT"
                "HALF_DAY" -> "HALF DAY"
                else -> "ABSENT"
            }
            val safeEmpId = targetStaff.employeeId.ifBlank { "EMP-${targetStaff.userId.take(5).uppercase(Locale.US)}" }.take(40)
            val safeName = targetStaff.name.ifBlank { "Staff Member" }.take(100)
            val safeNote = note.trim().ifBlank { "Marked $statusLabel on salary calendar by Admin (${adminProfile.name.ifBlank { "Admin" }})" }.take(240)

            ref.set(
                mapOf(
                    "userId" to targetStaff.userId,
                    "employeeId" to safeEmpId,
                    "employeeName" to safeName,
                    "dateKey" to cleanDate,
                    "checkInTimeMs" to checkInCal.timeInMillis,
                    "checkOutTimeMs" to if (mappedStatus == "CHECKED_OUT") checkOutCal.timeInMillis else 0L,
                    "checkInLat" to 0.0,
                    "checkInLng" to 0.0,
                    "checkInAddress" to "Admin Salary Calendar",
                    "checkOutLat" to 0.0,
                    "checkOutLng" to 0.0,
                    "checkOutAddress" to if (mappedStatus == "CHECKED_OUT") "Admin Salary Calendar" else "",
                    "selfieNote" to "Calendar override: $statusLabel".take(160),
                    "status" to mappedStatus,
                    "locationType" to "OFFICE_1",
                    "targetSiteId" to "office_1",
                    "distanceMeters" to 0.0,
                    "geofenceStatus" to "ADMIN_MARKED",
                    "mockLocationFlagged" to false,
                    "adminCorrectionNote" to safeNote,
                    "startOdometerKm" to 0L,
                    "gpsDistanceKm" to 0.0,
                    "liveLatitude" to 0.0,
                    "liveLongitude" to 0.0,
                    "lastSpeedKmh" to 0.0,
                    "maxSpeedKmh" to 0.0,
                    "overspeedCount" to 0,
                    "lastTelemetryAtMs" to nowMs,
                    "approvalStatus" to "APPROVED",
                    "approvedBy" to adminUid,
                    "approvedAtMs" to nowMs,
                    "markedByUid" to adminUid,
                    "createdAt" to createdAtValue,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            writeAuditLog(
                actorRole = "ADMIN",
                action = "ADMIN_CALENDAR_ATTENDANCE",
                targetCollection = "attendance",
                recordId = docId,
                summary = "Marked ${targetStaff.name} as $statusLabel on $cleanDate"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun recordStaffAdvancePayment(
        adminProfile: UserProfile,
        targetStaff: UserProfile,
        monthKey: String,
        amountInr: Double,
        paymentReference: String,
        notes: String,
        status: String = "PAID"
    ): Result<Unit> {
        val cleanMonth = monthKey.trim()
        val nowMs = System.currentTimeMillis()
        val requestId = "${StaffSalaryDefaults.ADVANCE_DOC_PREFIX}${targetStaff.userId}_${cleanMonth}_$nowMs"
        val docPath = "payment_requests/$requestId"
        return try {
            val adminUid = requireUid()
            require(adminProfile.userRole == UserRole.ADMIN) { "Only Admin can record staff advance payments." }
            require(targetStaff.userId.isNotBlank()) { "Select a registered staff member." }
            require(cleanMonth.matches(Regex("^\\d{4}-\\d{2}$"))) { "Month must use YYYY-MM format." }
            require(amountInr in 1.0..5_000_000.0) { "Advance amount must be between ₹1 and ₹50,00,000." }
            val cleanStatus = status.trim().uppercase(Locale.US).takeIf { it in listOf("PENDING", "APPROVED", "PAID") } ?: "PAID"
            val dailyWage = StaffSalaryDefaults.resolveDailyWage(targetStaff.name, null).takeIf { it > 0.0 } ?: 1.0
            val taggedNotes = "${StaffSalaryDefaults.ADVANCE_NOTE_TAG} ${notes.trim().ifBlank { "Cash / UPI staff advance" }}".take(300)

            db.collection("payment_requests").document(requestId).set(
                mapOf(
                    "staffUid" to targetStaff.userId,
                    "staffName" to targetStaff.name.ifBlank { "Staff Member" }.take(100),
                    "employeeId" to targetStaff.employeeId.take(40),
                    "monthKey" to cleanMonth,
                    "approvedWorkingDays" to 0.0,
                    "dailyWageInr" to dailyWage,
                    "requestedAmountInr" to StaffSalaryDefaults.round2(amountInr),
                    "notes" to taggedNotes,
                    "status" to cleanStatus,
                    "paymentReference" to paymentReference.trim().take(100),
                    "reviewedBy" to adminUid,
                    "reviewedAtMs" to nowMs,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            writeAuditLog(
                actorRole = "ADMIN",
                action = "RECORD_STAFF_ADVANCE",
                targetCollection = "payment_requests",
                recordId = requestId,
                summary = "Recorded ₹${amountInr.toInt()} advance ($cleanStatus) for ${targetStaff.name} ($cleanMonth)"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun writeAuditLog(
        actorRole: String,
        action: String,
        targetCollection: String,
        recordId: String,
        summary: String
    ) {
        val uid = auth.currentUser?.uid ?: return
        try {
            db.collection("audit_logs").document().set(
                mapOf(
                    "actorUid" to uid,
                    "actorRole" to actorRole.take(20),
                    "action" to action.take(60),
                    "targetCollection" to targetCollection.take(60),
                    "recordId" to recordId.take(128),
                    "summary" to summary.take(300),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (_: Exception) {
            // Non-fatal if audit rule temporarily denies non-privileged action
        }
    }
}
