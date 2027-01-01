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
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

const val SHIFT_DURATION_MS = 36_000_000L
const val AUTO_CHECKOUT_HOUR_IST = 21 // 9:00 PM IST daily auto check-out
const val AUTO_ABSENT_HOUR_IST = 13 // 1:00 PM (13:00 IST) daily auto absent cutoff

private val IST_TIME_ZONE: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

fun todayIstDateKey(nowMs: Long = System.currentTimeMillis()): String {
    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = IST_TIME_ZONE
    }
    return fmt.format(Date(nowMs))
}

fun currentIstHour(nowMs: Long = System.currentTimeMillis()): Int =
    Calendar.getInstance(IST_TIME_ZONE).apply { timeInMillis = nowMs }.get(Calendar.HOUR_OF_DAY)

fun istTimeMillisForHour(dateKey: String, hourOfDay: Int, minute: Int = 0): Long {
    val parts = dateKey.split("-")
    if (parts.size != 3) return System.currentTimeMillis()
    val y = parts[0].toIntOrNull() ?: return System.currentTimeMillis()
    val m = (parts[1].toIntOrNull() ?: return System.currentTimeMillis()) - 1
    val d = parts[2].toIntOrNull() ?: return System.currentTimeMillis()
    return Calendar.getInstance(IST_TIME_ZONE).apply {
        set(y, m, d, hourOfDay, minute, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

/**
 * Returns the next 9:00 PM IST daily auto check-out timestamp for a shift checked in at [checkInTimeMs].
 * If checked in before 21:00 IST that day, auto check-out triggers at 21:00 IST the same day.
 * If checked in at or after 21:00 IST, auto check-out triggers at 21:00 IST the following day.
 */
fun nextDailyAutoCheckoutTimeMs(checkInTimeMs: Long): Long {
    val cal = Calendar.getInstance(IST_TIME_ZONE).apply {
        timeInMillis = checkInTimeMs
        set(Calendar.HOUR_OF_DAY, AUTO_CHECKOUT_HOUR_IST)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    if (checkInTimeMs >= cal.timeInMillis) {
        cal.add(Calendar.DAY_OF_YEAR, 1)
    }
    return cal.timeInMillis
}

fun isShiftAutoCheckoutDue(
    checkInTimeMs: Long,
    nowMs: Long = System.currentTimeMillis(),
    shiftDurationMs: Long = SHIFT_DURATION_MS
): Boolean = checkInTimeMs > 0L && nowMs >= nextDailyAutoCheckoutTimeMs(checkInTimeMs)

fun isAutoAbsentDueToday(nowMs: Long = System.currentTimeMillis()): Boolean =
    currentIstHour(nowMs) >= AUTO_ABSENT_HOUR_IST

fun isStaleOpenShift(
    record: AttendanceRecord,
    todayKey: String = todayIstDateKey(),
    nowMs: Long = System.currentTimeMillis()
): Boolean {
    if (record.status != "CHECKED_IN") return true
    if (record.checkOutTimeMs > 0L) return true
    if (record.checkInTimeMs <= 0L) return true
    if (record.dateKey.isNotBlank() && record.dateKey != todayKey) return true
    return isShiftAutoCheckoutDue(record.checkInTimeMs, nowMs)
}

fun formatShiftDuration(durationMs: Long): String {
    val safeMs = durationMs.coerceAtLeast(0L)
    val totalMins = safeMs / 60_000L
    val hours = totalMins / 60L
    val mins = totalMins % 60L
    return "${hours}h ${mins}m"
}

sealed interface ProfileActivationResult {
    data class Activated(val profile: UserProfile) : ProfileActivationResult
    data class StaffAuthorizationRequired(val email: String) : ProfileActivationResult
    data class Deactivated(val role: String) : ProfileActivationResult
}

class HighwayEyeRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    companion object {
        const val PRIMARY_ADMIN_EMAIL = "admin@anamnetworks.com"
    }

    private fun requireUserId(): String =
        auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun todayDateKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun <T> Flow<T>.logAndRethrowErrors(
        uid: String,
        opType: OperationType,
        path: String
    ): Flow<T> = catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, opType, path)
        }
        throw error
    }

    private fun isGmailAddress(email: String): Boolean =
        email.matches(Regex("^[a-z0-9_.+\\-]+@gmail\\.com$"))

    suspend fun resolveOrActivateProfile(preferredRole: UserRole): Result<ProfileActivationResult> {
        val currentUser = auth.currentUser
            ?: return Result.failure(IllegalStateException("Not signed in."))
        val uid = currentUser.uid
        val email = (currentUser.email ?: "").trim()
        val emailLower = email.lowercase(Locale.US)
        val displayName = currentUser.displayName?.takeIf { it.isNotBlank() }
            ?: email.substringBefore("@").ifBlank { "Highway Eye User" }

        return try {
            val userDocRef = db.collection("users").document(uid)
            val existingSnap = userDocRef.get().await()
            if (existingSnap.exists()) {
                val profile = existingSnap.toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: UserProfile(userId = uid, name = displayName, email = email)
                if (!profile.active) {
                    return Result.success(ProfileActivationResult.Deactivated(profile.role))
                }
                if (profile.role == "STAFF" || profile.role == "ACCOUNTS") {
                    if (!currentUser.isEmailVerified || !isGmailAddress(emailLower)) {
                        return Result.success(ProfileActivationResult.StaffAuthorizationRequired(emailLower.ifBlank { displayName }))
                    }
                    val staffRegSnap = try {
                        db.collection("staff_registry").document(emailLower).get().await()
                    } catch (_: Exception) {
                        null
                    }
                    val reg = staffRegSnap?.takeIf { it.exists() }?.toObject(
                        StaffRegistryEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    if (reg == null) {
                        return Result.success(ProfileActivationResult.StaffAuthorizationRequired(emailLower))
                    }
                    if (!reg.active) {
                        return Result.success(ProfileActivationResult.Deactivated(profile.role))
                    }
                    val nowMs = System.currentTimeMillis()
                    if ((profile.isTemporary || reg.isTemporary) &&
                        (!profile.isTempAccessCurrentlyValid(nowMs) || !reg.isTempAccessCurrentlyValid(nowMs))
                    ) {
                        return Result.success(
                            ProfileActivationResult.Deactivated("Temporary Staff (Logged out by Admin or expired)")
                        )
                    }
                    if (profile.isTemporary || reg.isTemporary) {
                        runCatching {
                            userDocRef.update(
                                mapOf(
                                    "isTemporary" to true,
                                    "tempAccessEnabled" to reg.tempAccessEnabled,
                                    "tempSessionActive" to true,
                                    "tempExpiresAtMs" to reg.tempExpiresAtMs,
                                    "tempSessionLabel" to reg.tempSessionLabel,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                        }
                        return Result.success(
                            ProfileActivationResult.Activated(
                                profile.copy(
                                    isTemporary = true,
                                    tempAccessEnabled = reg.tempAccessEnabled,
                                    tempSessionActive = true,
                                    tempExpiresAtMs = reg.tempExpiresAtMs,
                                    tempSessionLabel = reg.tempSessionLabel
                                )
                            )
                        )
                    }
                }
                return Result.success(ProfileActivationResult.Activated(profile))
            }

            // Primary Admin bootstrap
            if (emailLower == PRIMARY_ADMIN_EMAIL && currentUser.isEmailVerified) {
                val payload = mapOf(
                    "userId" to uid,
                    "name" to displayName.take(100),
                    "email" to emailLower.take(150),
                    "phone" to (currentUser.phoneNumber ?: "").take(30),
                    "role" to "ADMIN",
                    "active" to true,
                    "employeeId" to "ADM-001",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                userDocRef.set(payload).await()
                val created = userDocRef.get().await().toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: UserProfile(
                    id = uid,
                    userId = uid,
                    name = displayName,
                    email = emailLower,
                    role = "ADMIN",
                    active = true,
                    employeeId = "ADM-001"
                )
                return Result.success(ProfileActivationResult.Activated(created))
            }

            // Staff login is strictly restricted to Admin-authorized @gmail.com IDs in staff_registry
            if (preferredRole != UserRole.CUSTOMER) {
                if (!currentUser.isEmailVerified || !isGmailAddress(emailLower)) {
                    return Result.success(ProfileActivationResult.StaffAuthorizationRequired(emailLower.ifBlank { displayName }))
                }

                val staffRegRef = db.collection("staff_registry").document(emailLower)
                val staffRegSnap = try {
                    staffRegRef.get().await()
                } catch (_: Exception) {
                    null
                }

                if (staffRegSnap == null || !staffRegSnap.exists()) {
                    return Result.success(ProfileActivationResult.StaffAuthorizationRequired(emailLower))
                }

                val reg = staffRegSnap.toObject(
                    StaffRegistryEntry::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                if (reg == null) {
                    return Result.success(ProfileActivationResult.StaffAuthorizationRequired(emailLower))
                }
                if (!reg.active) {
                    return Result.success(ProfileActivationResult.Deactivated("STAFF"))
                }
                if (reg.isTemporary && !reg.isTempAccessCurrentlyValid(System.currentTimeMillis())) {
                    return Result.success(
                        ProfileActivationResult.Deactivated("Temporary Staff (Logged out by Admin or expired)")
                    )
                }

                val resolvedRole = if (preferredRole == UserRole.ACCOUNTS || reg.department.contains("account", ignoreCase = true)) {
                    "ACCOUNTS"
                } else {
                    "STAFF"
                }
                val staffPayload = mapOf(
                    "userId" to uid,
                    "name" to reg.name.ifBlank { displayName }.take(100),
                    "email" to emailLower.take(150),
                    "phone" to reg.phone.take(30),
                    "role" to resolvedRole,
                    "active" to true,
                    "employeeId" to reg.employeeId.ifBlank {
                        if (resolvedRole == "ACCOUNTS") "ACC-${uid.take(5).uppercase()}" else "EMP-${uid.take(5).uppercase()}"
                    }.take(40),
                    "isTemporary" to reg.isTemporary,
                    "tempAccessEnabled" to reg.tempAccessEnabled,
                    "tempSessionActive" to reg.isTemporary,
                    "tempExpiresAtMs" to reg.tempExpiresAtMs,
                    "tempSessionLabel" to reg.tempSessionLabel.take(60),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                userDocRef.set(staffPayload).await()
                staffRegRef.update(
                    mapOf(
                        "claimedUid" to uid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                val activated = userDocRef.get().await().toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: UserProfile(
                    id = uid,
                    userId = uid,
                    name = reg.name.ifBlank { displayName },
                    email = emailLower,
                    phone = reg.phone,
                    role = resolvedRole,
                    active = true,
                    employeeId = reg.employeeId
                )
                return Result.success(ProfileActivationResult.Activated(activated))
            }

            // Customer self-registration
            val customerCode = "CUS-${uid.take(6).uppercase(Locale.US)}"
            val customerPayload = mapOf(
                "userId" to uid,
                "name" to displayName.take(100),
                "email" to emailLower.take(150),
                "phone" to (currentUser.phoneNumber ?: "").take(30),
                "role" to "CUSTOMER",
                "active" to true,
                "employeeId" to customerCode,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            userDocRef.set(customerPayload).await()
            val customerProfile = userDocRef.get().await().toObject(
                UserProfile::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: UserProfile(
                id = uid,
                userId = uid,
                name = displayName,
                email = emailLower,
                role = "CUSTOMER",
                active = true,
                employeeId = customerCode
            )
            Result.success(ProfileActivationResult.Activated(customerProfile))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "users/$uid")
            Result.failure(e)
        }
    }

    fun observeUserProfile(uid: String): Flow<UserProfile?> = flow {
        val currentUid = requireUserId()
        require(uid == currentUid)
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .logAndRethrowErrors(currentUid, OperationType.GET, path)
        )
    }

    fun observeAllUsers(): Flow<List<UserProfile>> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("users")
                .snapshots()
                .map { snap ->
                    snap.toObjects(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.name.lowercase(Locale.US) }
                }
                .logAndRethrowErrors(uid, OperationType.LIST, "users")
        )
    }

    fun observeStaffRegistry(): Flow<List<StaffRegistryEntry>> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("staff_registry")
                .snapshots()
                .map { snap ->
                    snap.toObjects(StaffRegistryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.name.lowercase(Locale.US) }
                }
                .logAndRethrowErrors(uid, OperationType.LIST, "staff_registry")
        )
    }

    fun observeAttendance(isAdmin: Boolean): Flow<List<AttendanceRecord>> = flow {
        val uid = requireUserId()
        val query = if (isAdmin) {
            db.collection("attendance")
        } else {
            db.collection("attendance").whereEqualTo("userId", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(AttendanceRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.checkInTimeMs }
                }
                .logAndRethrowErrors(uid, OperationType.LIST, "attendance")
        )
    }

    fun observeSpeedAlertPolicy(): Flow<SpeedAlertPolicy> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("app_settings").document("speed_alert_policy")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(SpeedAlertPolicy::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?: SpeedAlertPolicy()
                    } else {
                        SpeedAlertPolicy()
                    }
                }
                .catch { emit(SpeedAlertPolicy()) }
        )
    }

    fun observeStaffLocations(isAdmin: Boolean): Flow<List<StaffLocationRecord>> = flow {
        val uid = requireUserId()
        val query = if (isAdmin) {
            db.collection("staff_locations")
        } else {
            db.collection("staff_locations").whereEqualTo("userId", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(StaffLocationRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.timestampMs }
                }
                .logAndRethrowErrors(uid, OperationType.LIST, "staff_locations")
        )
    }

    fun observeMapConfig(): Flow<MapTileProviderConfig> = flow {
        requireUserId()
        emitAll(
            db.collection("app_settings").document("map_config")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(MapTileProviderConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?: MapTileProviderConfig()
                    } else {
                        MapTileProviderConfig()
                    }
                }
                .catch { emit(MapTileProviderConfig()) }
        )
    }

    private suspend fun syncStaffLocationDoc(
        targetUid: String,
        employeeId: String,
        employeeName: String,
        shiftId: String,
        latitude: Double,
        longitude: Double,
        speedKmh: Double,
        gpsDistanceKm: Double,
        timestampMs: Long,
        trackingActive: Boolean,
        checkInLat: Double? = null,
        checkInLng: Double? = null,
        checkOutLat: Double? = null,
        checkOutLng: Double? = null
    ) {
        if (targetUid.isBlank()) return
        val ref = db.collection("staff_locations").document(targetUid)
        val snap = runCatching { ref.get().await() }.getOrNull()
        if (snap != null && snap.exists()) {
            val updates = mutableMapOf<String, Any>(
                "employeeId" to employeeId.ifBlank { snap.getString("employeeId") ?: "EMP" }.take(40),
                "employeeName" to employeeName.ifBlank { snap.getString("employeeName") ?: "Staff Member" }.take(100),
                "shiftId" to shiftId.ifBlank { snap.getString("shiftId") ?: "" }.take(128),
                "latitude" to latitude,
                "longitude" to longitude,
                "speedKmh" to speedKmh.coerceIn(0.0, 400.0),
                "gpsDistanceKm" to gpsDistanceKm.coerceIn(0.0, 5000.0),
                "timestampMs" to timestampMs,
                "trackingActive" to trackingActive,
                "mockLocationFlagged" to false,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (checkInLat != null && checkInLng != null) {
                updates["checkInLat"] = checkInLat
                updates["checkInLng"] = checkInLng
            }
            if (checkOutLat != null && checkOutLng != null) {
                updates["checkOutLat"] = checkOutLat
                updates["checkOutLng"] = checkOutLng
            }
            ref.update(updates).await()
        } else {
            val payload = mapOf(
                "userId" to targetUid,
                "employeeId" to employeeId.ifBlank { "EMP-${targetUid.take(5).uppercase()}" }.take(40),
                "employeeName" to employeeName.ifBlank { "Staff Member" }.take(100),
                "shiftId" to shiftId.take(128),
                "latitude" to latitude,
                "longitude" to longitude,
                "speedKmh" to speedKmh.coerceIn(0.0, 400.0),
                "gpsDistanceKm" to gpsDistanceKm.coerceIn(0.0, 5000.0),
                "timestampMs" to timestampMs,
                "trackingActive" to trackingActive,
                "mockLocationFlagged" to false,
                "checkInLat" to (checkInLat ?: latitude),
                "checkInLng" to (checkInLng ?: longitude),
                "checkOutLat" to (checkOutLat ?: 0.0),
                "checkOutLng" to (checkOutLng ?: 0.0),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            ref.set(payload).await()
        }
    }

    suspend fun saveMapConfig(config: MapTileProviderConfig): Result<Unit> {
        val docPath = "app_settings/map_config"
        return try {
            val uid = requireUserId()
            val cleanUrl = config.styleUrl.trim()
            require(cleanUrl.startsWith("https://") && cleanUrl.length in 10..300) {
                "Tile style URL must be a valid https:// URL."
            }
            require(!cleanUrl.contains("tile.openstreetmap.org", ignoreCase = true)) {
                "Public tile.openstreetmap.org bulk downloading is prohibited. Use an offline-permitted vector provider like OpenFreeMap."
            }
            db.collection("app_settings").document("map_config").set(
                mapOf(
                    "providerName" to config.providerName.trim().ifBlank { "OSM Vector Provider" }.take(80),
                    "styleUrl" to cleanUrl,
                    "attributionText" to "© OpenStreetMap contributors",
                    "maxOfflineZoom" to config.maxOfflineZoom.coerceIn(8, 16),
                    "maxOfflineTiles" to config.maxOfflineTiles.coerceIn(250, 3000),
                    "updatedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    fun observeTickets(role: UserRole): Flow<List<ServiceTicket>> = flow {
        val uid = requireUserId()
        when (role) {
            UserRole.ADMIN, UserRole.ACCOUNTS -> {
                emitAll(
                    db.collection("tickets").snapshots()
                        .map { snap ->
                            snap.toObjects(ServiceTicket::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                                .sortedByDescending { it.createdAt?.seconds ?: 0L }
                        }
                        .logAndRethrowErrors(uid, OperationType.LIST, "tickets")
                )
            }
            UserRole.STAFF -> {
                val mineFlow = db.collection("tickets")
                    .whereEqualTo("employeeId", uid)
                    .snapshots()
                    .map { it.toObjects(ServiceTicket::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                    .logAndRethrowErrors(uid, OperationType.LIST, "tickets")
                val poolFlow = db.collection("tickets")
                    .whereEqualTo("employeeId", "")
                    .whereEqualTo("status", "PENDING")
                    .snapshots()
                    .map { it.toObjects(ServiceTicket::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                    .logAndRethrowErrors(uid, OperationType.LIST, "tickets")
                emitAll(
                    combine(mineFlow, poolFlow) { mine, pool ->
                        (mine + pool)
                            .distinctBy { it.id }
                            .sortedByDescending { it.createdAt?.seconds ?: 0L }
                    }
                )
            }
            UserRole.CUSTOMER -> {
                emitAll(
                    db.collection("tickets").whereEqualTo("customerId", uid).snapshots()
                        .map { snap ->
                            snap.toObjects(ServiceTicket::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                                .sortedByDescending { it.createdAt?.seconds ?: 0L }
                        }
                        .logAndRethrowErrors(uid, OperationType.LIST, "tickets")
                )
            }
        }
    }

    fun observeFiberCuts(isAdmin: Boolean): Flow<List<FiberCutReport>> = flow {
        val uid = requireUserId()
        val query = if (isAdmin) {
            db.collection("fiber_cuts")
        } else {
            db.collection("fiber_cuts").whereEqualTo("technicianId", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(FiberCutReport::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .logAndRethrowErrors(uid, OperationType.LIST, "fiber_cuts")
        )
    }

    fun observeInventory(): Flow<List<InventoryItem>> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("inventory")
                .snapshots()
                .map { snap ->
                    snap.toObjects(InventoryItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.name.lowercase(Locale.US) }
                }
                .logAndRethrowErrors(uid, OperationType.LIST, "inventory")
        )
    }

    fun observeMaterialRequests(isAdmin: Boolean): Flow<List<MaterialRequest>> = flow {
        val uid = requireUserId()
        val query = if (isAdmin) {
            db.collection("material_requests")
        } else {
            db.collection("material_requests").whereEqualTo("userId", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(MaterialRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .logAndRethrowErrors(uid, OperationType.LIST, "material_requests")
        )
    }

    fun observeUpiConfig(): Flow<UpiConfig?> = flow {
        val uid = requireUserId()
        val path = "app_settings/upi_config"
        emitAll(
            db.collection("app_settings").document("upi_config")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(UpiConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .logAndRethrowErrors(uid, OperationType.GET, path)
        )
    }

    fun observeExpenses(isAdmin: Boolean): Flow<List<ExpenseRecord>> = flow {
        val uid = requireUserId()
        val query = if (isAdmin) {
            db.collection("expense_records")
        } else {
            db.collection("expense_records").whereEqualTo("userId", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(ExpenseRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.submittedAt?.seconds ?: it.createdAt?.seconds ?: 0L }
                }
                .logAndRethrowErrors(uid, OperationType.LIST, "expense_records")
        )
    }

    fun observePayments(role: UserRole): Flow<List<PaymentRecord>> = flow {
        val uid = requireUserId()
        val query = when (role) {
            UserRole.ADMIN, UserRole.ACCOUNTS -> db.collection("payment_records")
            UserRole.STAFF -> db.collection("payment_records").whereEqualTo("collectedByUid", uid)
            UserRole.CUSTOMER -> db.collection("payment_records").whereEqualTo("customerId", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(PaymentRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .logAndRethrowErrors(uid, OperationType.LIST, "payment_records")
        )
    }

    fun observeLeaves(isAdmin: Boolean): Flow<List<LeaveRequest>> = flow {
        val uid = requireUserId()
        val query = if (isAdmin) {
            db.collection("leave_requests")
        } else {
            db.collection("leave_requests").whereEqualTo("userId", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(LeaveRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .logAndRethrowErrors(uid, OperationType.LIST, "leave_requests")
        )
    }

    suspend fun registerStaffInvite(
        email: String,
        name: String,
        phone: String,
        employeeId: String,
        department: String,
        isTemporary: Boolean = false,
        tempDurationHours: Int = 8,
        tempSessionLabel: String = ""
    ): Result<Unit> {
        val cleanEmail = email.trim().lowercase(Locale.US)
        val docPath = "staff_registry/$cleanEmail"
        return try {
            val uid = requireUserId()
            require(isGmailAddress(cleanEmail) && cleanEmail.length in 11..150) {
                "Only Admin-authorized @gmail.com IDs are allowed for Staff login."
            }
            require(name.trim().length in 1..100) { "Staff name is required." }
            require(employeeId.trim().length in 2..40) { "Employee ID must be at least 2 characters." }
            val expiresAtMs = if (isTemporary) {
                System.currentTimeMillis() + tempDurationHours.coerceIn(1, 72) * 3_600_000L
            } else 0L
            val label = if (isTemporary) {
                tempSessionLabel.trim().ifBlank { "${tempDurationHours.coerceIn(1, 72)}h Temp Shift" }.take(60)
            } else ""
            val payload = mapOf(
                "email" to cleanEmail,
                "name" to name.trim().take(100),
                "phone" to phone.trim().take(30),
                "employeeId" to employeeId.trim().uppercase(Locale.US).take(40),
                "department" to department.trim().ifBlank { "Field Operations" }.take(60),
                "active" to true,
                "claimedUid" to "",
                "createdBy" to uid,
                "isTemporary" to isTemporary,
                "tempAccessEnabled" to isTemporary,
                "tempSessionActive" to false,
                "tempExpiresAtMs" to expiresAtMs,
                "tempSessionLabel" to label,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("staff_registry").document(cleanEmail).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleStaffRegistryActive(email: String, active: Boolean): Result<Unit> {
        val cleanEmail = email.trim().lowercase(Locale.US)
        val docPath = "staff_registry/$cleanEmail"
        return try {
            requireUserId()
            db.collection("staff_registry").document(cleanEmail).update(
                mapOf(
                    "active" to active,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleUserActive(targetUid: String, active: Boolean): Result<Unit> {
        val docPath = "users/$targetUid"
        return try {
            requireUserId()
            require(targetUid.isNotBlank())
            db.collection("users").document(targetUid).update(
                mapOf(
                    "active" to active,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun assignEmployeeRole(
        targetUid: String,
        targetEmail: String,
        targetRoleKey: String, // STAFF | TEMP_STAFF | ACCOUNTS
        tempDurationHours: Int = 8
    ): Result<Unit> {
        val cleanEmail = targetEmail.trim().lowercase(Locale.US)
        val docPath = "users/$targetUid"
        return try {
            requireUserId()
            require(targetUid.isNotBlank()) { "Employee UID is required." }
            val normalizedKey = targetRoleKey.trim().uppercase(Locale.US)
            val newRole = if (normalizedKey == "ACCOUNTS") "ACCOUNTS" else "STAFF"
            val isTemp = normalizedKey == "TEMP_STAFF"
            val safeHours = tempDurationHours.coerceIn(1, 72)
            val expiresAtMs = if (isTemp) System.currentTimeMillis() + safeHours * 3_600_000L else 0L
            val sessionLabel = if (isTemp) "${safeHours}h Temp Login" else ""

            db.collection("users").document(targetUid).update(
                mapOf(
                    "role" to newRole,
                    "active" to true,
                    "isTemporary" to isTemp,
                    "tempAccessEnabled" to isTemp,
                    "tempSessionActive" to isTemp,
                    "tempExpiresAtMs" to expiresAtMs,
                    "tempSessionLabel" to sessionLabel,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            if (cleanEmail.isNotBlank()) {
                val regRef = db.collection("staff_registry").document(cleanEmail)
                val regSnap = runCatching { regRef.get().await() }.getOrNull()
                if (regSnap != null && regSnap.exists()) {
                    val currentDept = regSnap.getString("department").orEmpty()
                    val newDept = when {
                        newRole == "ACCOUNTS" -> "Accounts"
                        currentDept.equals("Accounts", ignoreCase = true) -> "Field Staff"
                        currentDept.isBlank() -> "Field Staff"
                        else -> currentDept
                    }
                    runCatching {
                        regRef.update(
                            mapOf(
                                "department" to newDept.take(60),
                                "active" to true,
                                "isTemporary" to isTemp,
                                "tempAccessEnabled" to isTemp,
                                "tempSessionActive" to isTemp,
                                "tempExpiresAtMs" to expiresAtMs,
                                "tempSessionLabel" to sessionLabel,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateAttendanceTravelMode(attendanceId: String, travelMode: String): Result<Unit> {
        val docPath = "attendance/$attendanceId"
        return try {
            requireUserId()
            require(attendanceId.isNotBlank()) { "Attendance shift ID is required." }
            val mode = TravelMode.fromRaw(travelMode)
            db.collection("attendance").document(attendanceId).update(
                mapOf(
                    "travelMode" to mode.value,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun setTemporaryStaffLoginState(
        email: String,
        claimedUid: String,
        enableLogin: Boolean,
        durationHours: Int = 8,
        sessionLabel: String = ""
    ): Result<Unit> {
        val cleanEmail = email.trim().lowercase(Locale.US)
        val docPath = "staff_registry/$cleanEmail"
        return try {
            requireUserId()
            require(cleanEmail.isNotBlank() || claimedUid.isNotBlank()) { "Temporary staff ID is required." }
            val safeHours = durationHours.coerceIn(1, 72)
            val expiresAtMs = if (enableLogin) System.currentTimeMillis() + safeHours * 3_600_000L else 0L
            val label = if (enableLogin) {
                sessionLabel.trim().ifBlank { "${safeHours}h Temp Login" }.take(60)
            } else {
                "Logged out by Admin"
            }
            if (cleanEmail.isNotBlank()) {
                val regRef = db.collection("staff_registry").document(cleanEmail)
                val regSnap = regRef.get().await()
                if (regSnap.exists()) {
                    regRef.update(
                        mapOf(
                            "active" to enableLogin,
                            "isTemporary" to true,
                            "tempAccessEnabled" to enableLogin,
                            "tempSessionActive" to enableLogin,
                            "tempExpiresAtMs" to expiresAtMs,
                            "tempSessionLabel" to label,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            if (claimedUid.isNotBlank()) {
                val userRef = db.collection("users").document(claimedUid)
                val userSnap = userRef.get().await()
                if (userSnap.exists() && userSnap.getString("role") != "ADMIN") {
                    userRef.update(
                        mapOf(
                            "active" to enableLogin,
                            "isTemporary" to true,
                            "tempAccessEnabled" to enableLogin,
                            "tempSessionActive" to enableLogin,
                            "tempExpiresAtMs" to expiresAtMs,
                            "tempSessionLabel" to label,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun logoutAllTemporaryStaff(
        registry: List<StaffRegistryEntry>,
        users: List<UserProfile>
    ): Result<Int> {
        return try {
            requireUserId()
            val tempEmails = (
                registry.filter { it.isTemporary }.map { it.email.trim().lowercase(Locale.US) } +
                    users.filter { it.isTemporary && it.role != "ADMIN" }.map { it.email.trim().lowercase(Locale.US) }
                ).filter { it.isNotBlank() }.toSet()
            val tempUids = (
                registry.filter { it.isTemporary && it.claimedUid.isNotBlank() }.map { it.claimedUid } +
                    users.filter { it.isTemporary && it.role != "ADMIN" }.map { it.userId }
                ).filter { it.isNotBlank() }.toSet()

            var affected = 0
            for (email in tempEmails) {
                runCatching {
                    db.collection("staff_registry").document(email).update(
                        mapOf(
                            "active" to false,
                            "tempAccessEnabled" to false,
                            "tempSessionActive" to false,
                            "tempExpiresAtMs" to 0L,
                            "tempSessionLabel" to "Logged out by Admin",
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    affected++
                }
            }
            for (uid in tempUids) {
                runCatching {
                    db.collection("users").document(uid).update(
                        mapOf(
                            "active" to false,
                            "tempAccessEnabled" to false,
                            "tempSessionActive" to false,
                            "tempExpiresAtMs" to 0L,
                            "tempSessionLabel" to "Logged out by Admin",
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Result.success(affected)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "staff_registry")
            Result.failure(e)
        }
    }

    suspend fun removeStaffInvite(email: String, claimedUid: String = ""): Result<Unit> {
        val cleanEmail = email.trim().lowercase(Locale.US)
        val docPath = "staff_registry/$cleanEmail"
        return try {
            val uid = requireUserId()
            require(cleanEmail.isNotBlank()) { "Staff email is required." }
            db.collection("staff_registry").document(cleanEmail).delete().await()
            if (claimedUid.isNotBlank() && claimedUid != uid) {
                val userSnap = db.collection("users").document(claimedUid).get().await()
                if (userSnap.exists() && userSnap.getString("role") != "ADMIN") {
                    db.collection("users").document(claimedUid).delete().await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun removeEmployeeUser(targetUid: String, targetEmail: String = ""): Result<Unit> {
        val docPath = "users/$targetUid"
        return try {
            val uid = requireUserId()
            require(targetUid.isNotBlank() && targetUid != uid) {
                "Cannot remove the currently signed-in administrator account."
            }
            val userSnap = db.collection("users").document(targetUid).get().await()
            require(!userSnap.exists() || userSnap.getString("role") != "ADMIN") {
                "Administrator accounts cannot be removed."
            }
            db.collection("users").document(targetUid).delete().await()
            val cleanEmail = targetEmail.trim().ifBlank {
                (userSnap.getString("email") ?: "").trim()
            }.lowercase(Locale.US)
            if (cleanEmail.isNotBlank()) {
                val regDoc = db.collection("staff_registry").document(cleanEmail).get().await()
                if (regDoc.exists()) {
                    db.collection("staff_registry").document(cleanEmail).delete().await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private fun calculateDistanceMeters(
        lat1: Double,
        lng1: Double,
        lat2: Double,
        lng2: Double
    ): Double {
        val earthRadiusMeters = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = kotlin.math.sin(dLat / 2.0) * kotlin.math.sin(dLat / 2.0) +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLng / 2.0) * kotlin.math.sin(dLng / 2.0)
        val c = 2.0 * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1.0 - a))
        return earthRadiusMeters * c
    }

    suspend fun checkInAttendance(
        profile: UserProfile,
        lat: Double,
        lng: Double,
        address: String,
        selfieNote: String,
        locationType: String = "OFFICE_1",
        targetSiteId: String = "office_1",
        distanceMeters: Double = 0.0,
        geofenceStatus: String = "VERIFIED",
        mockLocationFlagged: Boolean = false,
        startOdometerKm: Long = 0L,
        gpsVerified: Boolean = false,
        travelMode: String = "BIKE"
    ): Result<Unit> {
        var docPath = "attendance"
        return try {
            val uid = requireUserId()
            require(!mockLocationFlagged) {
                "Mock/fake GPS location detected. Disable mock location apps before checking in."
            }
            val nowMs = System.currentTimeMillis()
            val todayKey = todayDateKey()
            val safeLat = if (lat.isFinite()) lat else 0.0
            val safeLng = if (lng.isFinite()) lng else 0.0
            val existingDocs = runCatching {
                db.collection("attendance")
                    .whereEqualTo("userId", uid)
                    .get()
                    .await()
                    .toObjects(AttendanceRecord::class.java)
            }.getOrDefault(emptyList())
            val activeShifts = existingDocs.filter { it.status == "CHECKED_IN" }
            val stillRunningShifts = mutableListOf<AttendanceRecord>()
            for (activeShift in activeShifts) {
                if (isStaleOpenShift(activeShift, todayKey = todayKey, nowMs = nowMs)) {
                    if (activeShift.id.isNotBlank() && activeShift.checkOutTimeMs == 0L) {
                        val outLat = activeShift.liveLatitude.takeIf { it.isFinite() && it != 0.0 }
                            ?: activeShift.checkInLat.takeIf { it.isFinite() } ?: 0.0
                        val outLng = activeShift.liveLongitude.takeIf { it.isFinite() && it != 0.0 }
                            ?: activeShift.checkInLng.takeIf { it.isFinite() } ?: 0.0
                        runCatching {
                            checkOutAttendance(
                                attendanceId = activeShift.id,
                                lat = outLat,
                                lng = outLng,
                                address = if (activeShift.dateKey != todayKey && activeShift.dateKey.isNotBlank()) {
                                    "Auto Check-Out (Previous Day)"
                                } else {
                                    "Auto Check-Out (9:00 PM IST)"
                                },
                                gpsDistanceKm = activeShift.gpsDistanceKm,
                                maxSpeedKmh = activeShift.maxSpeedKmh
                            )
                        }
                    }
                } else {
                    stillRunningShifts += activeShift
                }
            }
            if (stillRunningShifts.isNotEmpty()) {
                throw IllegalStateException("You already have an active shift checked in today. Check out first to start a new shift.")
            }

            val isOfficeType = locationType == "OFFICE_1" || locationType == "OFFICE_2"
            val hasCoords = safeLat != 0.0 || safeLng != 0.0
            var actualDistanceMeters = if (distanceMeters.isFinite()) distanceMeters.coerceAtLeast(0.0) else 0.0
            var verifiedAtOffice = false
            if (isOfficeType && gpsVerified && hasCoords) {
                val officeKey = if (locationType == "OFFICE_2") "office_2" else "office_1"
                val defaultLat = if (officeKey == "office_2") ServiceChargePolicy.CHEGUNTA_HUB_LAT else ServiceChargePolicy.MEDAK_HUB_LAT
                val defaultLng = if (officeKey == "office_2") ServiceChargePolicy.CHEGUNTA_HUB_LNG else ServiceChargePolicy.MEDAK_HUB_LNG
                val officeSnap = runCatching {
                    db.collection("offices").document(officeKey).get().await()
                }.getOrNull()
                if (officeSnap != null) {
                    val officeActive = officeSnap.takeIf { it.exists() }?.getBoolean("active") ?: true
                    val officeLat = officeSnap.takeIf { it.exists() }?.getDouble("latitude") ?: defaultLat
                    val officeLng = officeSnap.takeIf { it.exists() }?.getDouble("longitude") ?: defaultLng
                    val officeRadius = officeSnap.takeIf { it.exists() }?.getDouble("radiusMeters") ?: 100.0
                    val computed = calculateDistanceMeters(safeLat, safeLng, officeLat, officeLng)
                    actualDistanceMeters = if (computed.isFinite()) computed.coerceAtLeast(0.0) else 0.0
                    verifiedAtOffice = officeActive && actualDistanceMeters <= officeRadius
                }
            }

            var finalApprovalStatus: String
            var finalApprovedBy: String
            var finalApprovedAtMs: Long
            var finalGeofenceStatus: String
            if (profile.userRole == UserRole.ADMIN) {
                finalApprovalStatus = "APPROVED"
                finalApprovedBy = uid
                finalApprovedAtMs = nowMs
                finalGeofenceStatus = if (verifiedAtOffice) "WITHIN_OFFICE_GEOFENCE" else geofenceStatus.take(40)
            } else if (verifiedAtOffice) {
                finalApprovalStatus = "APPROVED"
                finalApprovedBy = "AUTO_OFFICE_GEOFENCE"
                finalApprovedAtMs = nowMs
                finalGeofenceStatus = "WITHIN_OFFICE_GEOFENCE"
            } else {
                finalApprovalStatus = "PENDING"
                finalApprovedBy = ""
                finalApprovedAtMs = 0L
                finalGeofenceStatus = when {
                    locationType == "CUSTOMER_SITE" -> "SITE_APPROVAL_REQUIRED"
                    !gpsVerified || !hasCoords -> "GPS_UNVERIFIED_PENDING"
                    else -> "OUTSIDE_EXCEPTION"
                }
            }

            val empId = profile.employeeId.ifBlank { "EMP-${uid.take(5).uppercase()}" }.take(40)
            val empName = profile.name.ifBlank { "Staff Member" }.take(100)
            val cleanAddress = address.ifBlank { "Field Location" }.take(200)

            val docRef = db.collection("attendance").document()
            docPath = docRef.path
            val basePayload = mutableMapOf<String, Any>(
                "userId" to uid,
                "employeeId" to empId,
                "employeeName" to empName,
                "dateKey" to todayKey,
                "checkInTimeMs" to nowMs,
                "checkOutTimeMs" to 0L,
                "checkInLat" to safeLat,
                "checkInLng" to safeLng,
                "checkInAddress" to cleanAddress,
                "checkOutLat" to 0.0,
                "checkOutLng" to 0.0,
                "checkOutAddress" to "",
                "selfieNote" to selfieNote.ifBlank { "Camera verified" }.take(160),
                "status" to "CHECKED_IN",
                "locationType" to locationType.take(30),
                "targetSiteId" to targetSiteId.take(128),
                "distanceMeters" to actualDistanceMeters,
                "geofenceStatus" to finalGeofenceStatus,
                "mockLocationFlagged" to mockLocationFlagged,
                "adminCorrectionNote" to "",
                "startOdometerKm" to startOdometerKm.coerceIn(0L, 9_999_999L),
                "gpsDistanceKm" to 0.0,
                "liveLatitude" to safeLat,
                "liveLongitude" to safeLng,
                "lastSpeedKmh" to 0.0,
                "maxSpeedKmh" to 0.0,
                "overspeedCount" to 0,
                "lastTelemetryAtMs" to nowMs,
                "approvalStatus" to finalApprovalStatus,
                "approvedBy" to finalApprovedBy,
                "approvedAtMs" to finalApprovedAtMs,
                "markedByUid" to uid,
                "travelMode" to TravelMode.fromRaw(travelMode).value,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            try {
                docRef.set(basePayload).await()
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED &&
                    finalApprovalStatus == "APPROVED" &&
                    profile.userRole != UserRole.ADMIN
                ) {
                    // Fallback: if server office bounds reject auto-approval, save immediately as PENDING for Admin approval.
                    finalApprovalStatus = "PENDING"
                    finalApprovedBy = ""
                    finalApprovedAtMs = 0L
                    finalGeofenceStatus = "OUTSIDE_EXCEPTION"
                    basePayload["approvalStatus"] = finalApprovalStatus
                    basePayload["approvedBy"] = finalApprovedBy
                    basePayload["approvedAtMs"] = finalApprovedAtMs
                    basePayload["geofenceStatus"] = finalGeofenceStatus
                    docRef.set(basePayload).await()
                } else {
                    throw e
                }
            }

            runCatching {
                syncStaffLocationDoc(
                    targetUid = uid,
                    employeeId = empId,
                    employeeName = empName,
                    shiftId = docRef.id,
                    latitude = lat,
                    longitude = lng,
                    speedKmh = 0.0,
                    gpsDistanceKm = 0.0,
                    timestampMs = nowMs,
                    trackingActive = true,
                    checkInLat = lat,
                    checkInLng = lng,
                    checkOutLat = 0.0,
                    checkOutLng = 0.0
                )
            }

            if (finalApprovalStatus == "PENDING") {
                runCatching {
                    db.collection("customer_notifications").document().set(
                        mapOf(
                            "targetUid" to "ADMIN_BROADCAST",
                            "targetRole" to "ADMIN",
                            "ticketId" to docRef.id.take(128),
                            "ticketNumber" to "SITE CHECK-IN",
                            "title" to "Site Check-In Approval Needed: $empName".take(120),
                            "message" to "$empName ($empId) checked in at Site: $cleanAddress (${finalGeofenceStatus.replace('_', ' ')}). Open Attendance to Approve or Reject.".take(500),
                            "type" to "ATTENDANCE_SITE_APPROVAL",
                            "read" to false,
                            "createdBy" to uid,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            if (!gpsVerified && profile.userRole != UserRole.ADMIN) {
                runCatching {
                    db.collection("customer_notifications").document().set(
                        mapOf(
                            "targetUid" to "ADMIN_BROADCAST",
                            "targetRole" to "ADMIN",
                            "ticketId" to docRef.id.take(128),
                            "ticketNumber" to "GPS OFF ALERT",
                            "title" to "GPS Disabled at Check-In: $empName".take(120),
                            "message" to "$empName ($empId) checked in with GPS OFF or unavailable at $cleanAddress. Tap employee name to track last location.".take(500),
                            "type" to "GPS_DISABLED_ALERT",
                            "read" to false,
                            "createdBy" to uid,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun reportGpsDisabledToAdmin(
        profile: UserProfile,
        attendanceId: String,
        reason: String,
        lat: Double,
        lng: Double
    ): Result<Unit> {
        val docPath = "customer_notifications"
        return try {
            val uid = requireUserId()
            if (profile.userRole == UserRole.ADMIN) return Result.success(Unit)
            val empId = profile.employeeId.ifBlank { "EMP-${uid.take(5).uppercase()}" }.take(40)
            val empName = profile.name.ifBlank { "Staff Member" }.take(100)
            val coordsText = if (lat != 0.0 || lng != 0.0) {
                " Last GPS: ${"%.4f".format(Locale.US, lat)}, ${"%.4f".format(Locale.US, lng)}."
            } else {
                ""
            }
            val cleanReason = reason.trim().ifBlank { "Device GPS turned OFF during active shift" }.take(180)
            db.collection("customer_notifications").document().set(
                mapOf(
                    "targetUid" to "ADMIN_BROADCAST",
                    "targetRole" to "ADMIN",
                    "ticketId" to attendanceId.take(128),
                    "ticketNumber" to "GPS DISABLED",
                    "title" to "GPS Disabled Alert: $empName".take(120),
                    "message" to "$empName ($empId): $cleanReason.$coordsText Tap employee name to view location.".take(500),
                    "type" to "GPS_DISABLED_ALERT",
                    "read" to false,
                    "createdBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun approveOrRejectAttendance(
        attendanceId: String,
        approvalStatus: String,
        note: String = ""
    ): Result<Unit> {
        val docPath = "attendance/$attendanceId"
        return try {
            val adminUid = requireUserId()
            require(attendanceId.isNotBlank())
            require(approvalStatus in listOf("APPROVED", "REJECTED", "PENDING")) {
                "Invalid approval status."
            }
            val nowMs = System.currentTimeMillis()
            val updates = mutableMapOf<String, Any>(
                "approvalStatus" to approvalStatus,
                "approvedBy" to adminUid,
                "approvedAtMs" to nowMs,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (note.isNotBlank()) {
                updates["adminCorrectionNote"] = note.trim().take(240)
            }
            db.collection("attendance").document(attendanceId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun adminTakeStaffAttendance(
        targetUser: UserProfile,
        adminProfile: UserProfile,
        actionStatus: String,
        locationType: String = "OFFICE_1",
        targetSiteId: String = "office_1",
        lat: Double = 0.0,
        lng: Double = 0.0,
        address: String = "Admin Desk Attendance",
        startOdometerKm: Long = 0L,
        note: String = ""
    ): Result<Unit> {
        var docPath = "attendance"
        return try {
            val adminUid = requireUserId()
            require(adminProfile.userRole == UserRole.ADMIN) { "Only Admin can take staff attendance." }
            require(targetUser.userId.isNotBlank()) { "Select an employee first." }
            require(actionStatus in listOf("CHECKED_IN", "CHECKED_OUT", "HALF_DAY", "ABSENT"))
            val nowMs = System.currentTimeMillis()
            val existingDocs = db.collection("attendance")
                .whereEqualTo("userId", targetUser.userId)
                .get()
                .await()
                .toObjects(AttendanceRecord::class.java)
            val todayKey = todayDateKey()
            val openShift = existingDocs
                .filter { it.status == "CHECKED_IN" }
                .maxByOrNull { it.checkInTimeMs }

            if (actionStatus == "CHECKED_OUT" && openShift != null) {
                docPath = "attendance/${openShift.id}"
                db.collection("attendance").document(openShift.id).update(
                    mapOf(
                        "checkOutTimeMs" to nowMs,
                        "checkOutLat" to lat,
                        "checkOutLng" to lng,
                        "checkOutAddress" to address.ifBlank { "Admin Check-Out" }.take(200),
                        "lastSpeedKmh" to 0.0,
                        "lastTelemetryAtMs" to nowMs,
                        "status" to "CHECKED_OUT",
                        "approvalStatus" to "APPROVED",
                        "approvedBy" to adminUid,
                        "approvedAtMs" to nowMs,
                        "adminCorrectionNote" to note.trim().ifBlank { "Checked out by Admin (${adminProfile.name})" }.take(240),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                runCatching {
                    syncStaffLocationDoc(
                        targetUid = targetUser.userId,
                        employeeId = openShift.employeeId.ifBlank { targetUser.employeeId },
                        employeeName = openShift.employeeName.ifBlank { targetUser.name },
                        shiftId = openShift.id,
                        latitude = lat,
                        longitude = lng,
                        speedKmh = 0.0,
                        gpsDistanceKm = openShift.gpsDistanceKm,
                        timestampMs = nowMs,
                        trackingActive = false,
                        checkOutLat = lat,
                        checkOutLng = lng
                    )
                }
                return Result.success(Unit)
            }

            if (actionStatus == "CHECKED_IN" && openShift != null) {
                if (isStaleOpenShift(openShift, todayKey = todayKey, nowMs = nowMs)) {
                    runCatching {
                        db.collection("attendance").document(openShift.id).update(
                            mapOf(
                                "checkOutTimeMs" to nowMs,
                                "checkOutAddress" to "Auto Check-Out (Previous Day)",
                                "status" to "CHECKED_OUT",
                                "lastSpeedKmh" to 0.0,
                                "lastTelemetryAtMs" to nowMs,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                } else {
                    throw IllegalStateException("${targetUser.name} already has an active checked-in shift today. Check out first or select Check Out.")
                }
            }

            val docRef = db.collection("attendance").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to targetUser.userId,
                "employeeId" to targetUser.employeeId.ifBlank { "EMP-${targetUser.userId.take(5).uppercase()}" }.take(40),
                "employeeName" to targetUser.name.ifBlank { "Staff Member" }.take(100),
                "dateKey" to todayDateKey(),
                "checkInTimeMs" to nowMs,
                "checkOutTimeMs" to if (actionStatus == "CHECKED_OUT") nowMs else 0L,
                "checkInLat" to lat,
                "checkInLng" to lng,
                "checkInAddress" to address.ifBlank { "Admin Attendance Desk" }.take(200),
                "checkOutLat" to if (actionStatus == "CHECKED_OUT") lat else 0.0,
                "checkOutLng" to if (actionStatus == "CHECKED_OUT") lng else 0.0,
                "checkOutAddress" to if (actionStatus == "CHECKED_OUT") address.ifBlank { "Admin Desk" }.take(200) else "",
                "selfieNote" to "Marked by Admin (${adminProfile.name.ifBlank { "Admin" }})".take(160),
                "status" to actionStatus,
                "locationType" to locationType.take(30),
                "targetSiteId" to targetSiteId.take(128),
                "distanceMeters" to 0.0,
                "geofenceStatus" to "ADMIN_MARKED",
                "mockLocationFlagged" to false,
                "adminCorrectionNote" to note.trim().ifBlank { "Attendance taken by Admin" }.take(240),
                "startOdometerKm" to startOdometerKm.coerceIn(0L, 9_999_999L),
                "gpsDistanceKm" to 0.0,
                "liveLatitude" to lat,
                "liveLongitude" to lng,
                "lastSpeedKmh" to 0.0,
                "maxSpeedKmh" to 0.0,
                "overspeedCount" to 0,
                "lastTelemetryAtMs" to nowMs,
                "approvalStatus" to "APPROVED",
                "approvedBy" to adminUid,
                "approvedAtMs" to nowMs,
                "markedByUid" to adminUid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            if (actionStatus == "CHECKED_IN" || actionStatus == "CHECKED_OUT") {
                runCatching {
                    syncStaffLocationDoc(
                        targetUid = targetUser.userId,
                        employeeId = targetUser.employeeId.ifBlank { "EMP-${targetUser.userId.take(5).uppercase()}" },
                        employeeName = targetUser.name.ifBlank { "Staff Member" },
                        shiftId = docRef.id,
                        latitude = lat,
                        longitude = lng,
                        speedKmh = 0.0,
                        gpsDistanceKm = 0.0,
                        timestampMs = nowMs,
                        trackingActive = actionStatus == "CHECKED_IN",
                        checkInLat = lat,
                        checkInLng = lng,
                        checkOutLat = if (actionStatus == "CHECKED_OUT") lat else null,
                        checkOutLng = if (actionStatus == "CHECKED_OUT") lng else null
                    )
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveSpeedAlertPolicy(policy: SpeedAlertPolicy): Result<Unit> {
        val docPath = "app_settings/speed_alert_policy"
        return try {
            val uid = requireUserId()
            val s1 = policy.step1WarningKmh.coerceIn(20, 120)
            val s2 = policy.step2AlertKmh.coerceIn(s1, 160)
            val s3 = policy.step3CriticalKmh.coerceIn(s2, 220)
            db.collection("app_settings").document("speed_alert_policy").set(
                mapOf(
                    "odometerTrackingEnabled" to policy.odometerTrackingEnabled,
                    "speedAlertsEnabled" to policy.speedAlertsEnabled,
                    "steppedAlertsEnabled" to policy.steppedAlertsEnabled,
                    "step1WarningKmh" to s1,
                    "step2AlertKmh" to s2,
                    "step3CriticalKmh" to s3,
                    "disabledStaffUids" to policy.disabledStaffUids.distinct().take(200),
                    "updatedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun adminCorrectAttendance(
        attendanceId: String,
        newStatus: String,
        newGeofenceStatus: String,
        correctionNote: String,
        approvalStatus: String? = null
    ): Result<Unit> {
        val docPath = "attendance/$attendanceId"
        return try {
            val adminUid = requireUserId()
            require(attendanceId.isNotBlank())
            require(newStatus in listOf("CHECKED_IN", "CHECKED_OUT", "HALF_DAY", "ABSENT"))
            val updates = mutableMapOf<String, Any>(
                "status" to newStatus,
                "geofenceStatus" to newGeofenceStatus.take(40),
                "adminCorrectionNote" to correctionNote.trim().take(240),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!approvalStatus.isNullOrBlank() && approvalStatus in listOf("PENDING", "APPROVED", "REJECTED")) {
                updates["approvalStatus"] = approvalStatus
                updates["approvedBy"] = adminUid
                updates["approvedAtMs"] = System.currentTimeMillis()
            }
            db.collection("attendance").document(attendanceId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun checkOutAttendance(
        attendanceId: String,
        lat: Double,
        lng: Double,
        address: String,
        gpsDistanceKm: Double = 0.0,
        maxSpeedKmh: Double = 0.0
    ): Result<Unit> {
        val docPath = "attendance/$attendanceId"
        return try {
            val uid = requireUserId()
            require(attendanceId.isNotBlank())
            val targetSnap = db.collection("attendance").document(attendanceId).get().await()
            require(targetSnap.exists()) { "Attendance shift record not found." }
            require(targetSnap.getString("status") == "CHECKED_IN" && (targetSnap.getLong("checkOutTimeMs") ?: 0L) == 0L) {
                "This attendance shift has already been checked out."
            }
            val nowMs = System.currentTimeMillis()
            val existingDist = targetSnap.getDouble("gpsDistanceKm") ?: 0.0
            val existingMax = targetSnap.getDouble("maxSpeedKmh") ?: 0.0
            val finalDist = maxOf(existingDist, gpsDistanceKm).coerceIn(0.0, 5000.0)
            val finalMax = maxOf(existingMax, maxSpeedKmh).coerceIn(0.0, 400.0)
            db.collection("attendance").document(attendanceId).update(
                mapOf(
                    "checkOutTimeMs" to nowMs,
                    "checkOutLat" to lat,
                    "checkOutLng" to lng,
                    "checkOutAddress" to address.ifBlank { "Field Checkout" }.take(200),
                    "gpsDistanceKm" to finalDist,
                    "liveLatitude" to lat,
                    "liveLongitude" to lng,
                    "lastSpeedKmh" to 0.0,
                    "maxSpeedKmh" to finalMax,
                    "lastTelemetryAtMs" to nowMs,
                    "status" to "CHECKED_OUT",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            runCatching {
                val targetUserId = targetSnap.getString("userId")?.takeIf { it.isNotBlank() } ?: uid
                syncStaffLocationDoc(
                    targetUid = targetUserId,
                    employeeId = targetSnap.getString("employeeId") ?: "EMP",
                    employeeName = targetSnap.getString("employeeName") ?: "Staff Member",
                    shiftId = attendanceId,
                    latitude = lat,
                    longitude = lng,
                    speedKmh = 0.0,
                    gpsDistanceKm = finalDist,
                    timestampMs = nowMs,
                    trackingActive = false,
                    checkOutLat = lat,
                    checkOutLng = lng
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    /**
     * Auto check-out all open staff shifts that are past 9:00 PM IST (or from a prior day).
     * Intended to run on Admin dashboard load and idempotently skips already closed shifts.
     */
    suspend fun autoCheckOutOpenShiftsAt9PmIst(
        records: List<AttendanceRecord>,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        val todayKey = todayIstDateKey(nowMs)
        var closedCount = 0
        val dueShifts = records.filter {
            it.id.isNotBlank() &&
                it.status == "CHECKED_IN" &&
                it.checkOutTimeMs == 0L &&
                isStaleOpenShift(it, todayKey = todayKey, nowMs = nowMs)
        }
        for (shift in dueShifts) {
            val outLat = shift.liveLatitude.takeIf { it.isFinite() && it != 0.0 }
                ?: shift.checkInLat.takeIf { it.isFinite() } ?: 0.0
            val outLng = shift.liveLongitude.takeIf { it.isFinite() && it != 0.0 }
                ?: shift.checkInLng.takeIf { it.isFinite() } ?: 0.0
            val label = if (shift.dateKey.isNotBlank() && shift.dateKey != todayKey) {
                "Auto Check-Out (Previous Day)"
            } else {
                "Auto Check-Out (9:00 PM IST)"
            }
            val res = runCatching {
                checkOutAttendance(
                    attendanceId = shift.id,
                    lat = outLat,
                    lng = outLng,
                    address = label,
                    gpsDistanceKm = shift.gpsDistanceKm,
                    maxSpeedKmh = shift.maxSpeedKmh
                )
            }.getOrNull()
            if (res?.isSuccess == true) {
                closedCount++
            }
        }
        return closedCount
    }

    /**
     * Auto-marks active STAFF members ABSENT if current IST time is >= 13:00 (1:00 PM)
     * and they have no attendance record for today in Firestore.
     */
    suspend fun autoMarkAbsentForUncheckedStaff(
        adminProfile: UserProfile,
        staffUsers: List<UserProfile>,
        existingAttendance: List<AttendanceRecord>,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (adminProfile.userRole != UserRole.ADMIN || !isAutoAbsentDueToday(nowMs)) return 0
        val todayKey = todayIstDateKey(nowMs)
        val cutoffMs = istTimeMillisForHour(todayKey, AUTO_ABSENT_HOUR_IST, 0)
        val localUidsWithRecordToday = existingAttendance
            .filter { it.dateKey == todayKey }
            .map { it.userId }
            .toSet()

        var markedCount = 0
        val candidates = staffUsers.filter {
            it.active && it.userRole == UserRole.STAFF && it.userId.isNotBlank() && it.userId !in localUidsWithRecordToday
        }
        for (staff in candidates) {
            runCatching {
                val existingTodaySnap = db.collection("attendance")
                    .whereEqualTo("userId", staff.userId)
                    .whereEqualTo("dateKey", todayKey)
                    .limit(1)
                    .get()
                    .await()
                if (!existingTodaySnap.isEmpty) return@runCatching

                val docId = "auto_absent_${staff.userId}_$todayKey"
                val ref = db.collection("attendance").document(docId)
                if (ref.get().await().exists()) return@runCatching

                val safeEmpId = staff.employeeId.ifBlank { "EMP-${staff.userId.take(5).uppercase(Locale.US)}" }.take(40)
                val safeName = staff.name.ifBlank { "Staff Member" }.take(100)
                ref.set(
                    mapOf(
                        "userId" to staff.userId,
                        "employeeId" to safeEmpId,
                        "employeeName" to safeName,
                        "dateKey" to todayKey,
                        "checkInTimeMs" to cutoffMs,
                        "checkOutTimeMs" to 0L,
                        "checkInLat" to 0.0,
                        "checkInLng" to 0.0,
                        "checkInAddress" to "Auto Absent (No check-in by 1:00 PM IST)",
                        "checkOutLat" to 0.0,
                        "checkOutLng" to 0.0,
                        "checkOutAddress" to "",
                        "selfieNote" to "Auto Absent (13:00 IST)",
                        "status" to "ABSENT",
                        "locationType" to "OFFICE_1",
                        "targetSiteId" to "office_1",
                        "distanceMeters" to 0.0,
                        "geofenceStatus" to "AUTO_ABSENT",
                        "mockLocationFlagged" to false,
                        "adminCorrectionNote" to "Auto-marked Absent (no check-in by 13:00 / 1:00 PM IST)",
                        "startOdometerKm" to 0L,
                        "gpsDistanceKm" to 0.0,
                        "liveLatitude" to 0.0,
                        "liveLongitude" to 0.0,
                        "lastSpeedKmh" to 0.0,
                        "maxSpeedKmh" to 0.0,
                        "overspeedCount" to 0,
                        "lastTelemetryAtMs" to nowMs,
                        "approvalStatus" to "APPROVED",
                        "approvedBy" to adminProfile.userId,
                        "approvedAtMs" to nowMs,
                        "markedByUid" to adminProfile.userId,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                markedCount++
            }
        }
        return markedCount
    }

    suspend fun updateAttendanceTelemetry(
        attendanceId: String,
        gpsDistanceKm: Double,
        lat: Double,
        lng: Double,
        speedKmh: Double,
        maxSpeedKmh: Double
    ): Result<Unit> {
        if (attendanceId.isBlank()) return Result.success(Unit)
        return try {
            requireUserId()
            val ref = db.collection("attendance").document(attendanceId)
            val snap = ref.get().await()
            if (!snap.exists() || snap.getString("status") != "CHECKED_IN") {
                return Result.success(Unit)
            }
            val prevDist = snap.getDouble("gpsDistanceKm") ?: 0.0
            val prevMax = snap.getDouble("maxSpeedKmh") ?: 0.0
            val nowMs = System.currentTimeMillis()
            val boundedDist = maxOf(prevDist, gpsDistanceKm).coerceIn(0.0, 5000.0)
            val boundedSpeed = speedKmh.coerceIn(0.0, 400.0)
            ref.update(
                mapOf(
                    "gpsDistanceKm" to boundedDist,
                    "liveLatitude" to lat,
                    "liveLongitude" to lng,
                    "lastSpeedKmh" to boundedSpeed,
                    "maxSpeedKmh" to maxOf(prevMax, maxSpeedKmh).coerceIn(0.0, 400.0),
                    "lastTelemetryAtMs" to nowMs,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            runCatching {
                syncStaffLocationDoc(
                    targetUid = snap.getString("userId") ?: requireUserId(),
                    employeeId = snap.getString("employeeId") ?: "EMP",
                    employeeName = snap.getString("employeeName") ?: "Staff Member",
                    shiftId = attendanceId,
                    latitude = lat,
                    longitude = lng,
                    speedKmh = boundedSpeed,
                    gpsDistanceKm = boundedDist,
                    timestampMs = nowMs,
                    trackingActive = true
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun adminClearOverspeedShiftLogs(records: List<AttendanceRecord>): Result<Int> {
        val targets = records.filter { it.id.isNotBlank() && (it.overspeedCount > 0 || it.maxSpeedKmh > 0.0 || it.lastSpeedKmh > 0.0) }
            .distinctBy { it.id }
        if (targets.isEmpty()) return Result.success(0)
        return try {
            requireUserId()
            targets.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { rec ->
                    batch.update(
                        db.collection("attendance").document(rec.id),
                        mapOf(
                            "overspeedCount" to 0,
                            "maxSpeedKmh" to 0.0,
                            "lastSpeedKmh" to 0.0,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                batch.commit().await()
            }
            Result.success(targets.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "attendance")
            Result.failure(e)
        }
    }

    suspend fun updateStandaloneSpeedLocationTelemetry(
        userId: String,
        employeeId: String,
        employeeName: String,
        gpsDistanceKm: Double,
        lat: Double,
        lng: Double,
        speedKmh: Double
    ): Result<Unit> {
        return try {
            val uid = requireUserId()
            val targetUid = userId.ifBlank { uid }
            val nowMs = System.currentTimeMillis()
            syncStaffLocationDoc(
                targetUid = targetUid,
                employeeId = employeeId.ifBlank { "EMP" },
                employeeName = employeeName.ifBlank { "Staff Member" },
                shiftId = "BG_SPEED_GUARD",
                latitude = lat,
                longitude = lng,
                speedKmh = speedKmh.coerceIn(0.0, 400.0),
                gpsDistanceKm = gpsDistanceKm.coerceIn(0.0, 5000.0),
                timestampMs = nowMs,
                trackingActive = true
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun reportSpeedAlertToAdmin(
        profile: UserProfile,
        attendanceId: String,
        speedKmh: Double,
        lat: Double,
        lng: Double,
        gpsDistanceKm: Double,
        stepLabel: String = "OVERSPEED",
        thresholdKmh: Int = 60
    ): Result<Unit> {
        return try {
            val uid = requireUserId()
            val boundedSpeed = speedKmh.coerceIn(0.0, 400.0)
            val nowMs = System.currentTimeMillis()
            val isRealAttendanceShift = attendanceId.isNotBlank() && !attendanceId.startsWith("BG_SPEED_GUARD")
            if (isRealAttendanceShift) {
                val ref = db.collection("attendance").document(attendanceId)
                val snap = ref.get().await()
                if (snap.exists() && snap.getString("status") == "CHECKED_IN") {
                    val prevCount = (snap.getLong("overspeedCount") ?: 0L).toInt()
                    val prevMax = snap.getDouble("maxSpeedKmh") ?: 0.0
                    val prevDist = snap.getDouble("gpsDistanceKm") ?: 0.0
                    ref.update(
                        mapOf(
                            "gpsDistanceKm" to maxOf(prevDist, gpsDistanceKm).coerceIn(0.0, 5000.0),
                            "liveLatitude" to lat,
                            "liveLongitude" to lng,
                            "lastSpeedKmh" to boundedSpeed,
                            "maxSpeedKmh" to maxOf(prevMax, boundedSpeed).coerceIn(0.0, 400.0),
                            "overspeedCount" to (prevCount + 1).coerceAtMost(500),
                            "lastTelemetryAtMs" to nowMs,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            } else {
                runCatching {
                    syncStaffLocationDoc(
                        targetUid = profile.userId.ifBlank { uid },
                        employeeId = profile.employeeId.ifBlank { "EMP" },
                        employeeName = profile.name.ifBlank { "Staff Member" },
                        shiftId = "BG_SPEED_GUARD",
                        latitude = lat,
                        longitude = lng,
                        speedKmh = boundedSpeed,
                        gpsDistanceKm = gpsDistanceKm.coerceIn(0.0, 5000.0),
                        timestampMs = nowMs,
                        trackingActive = true
                    )
                }
            }

            val empName = profile.name.ifBlank { "Employee" }
            val empId = profile.employeeId.ifBlank { "EMP" }
            val cleanTier = stepLabel.trim().ifBlank { "OVERSPEED" }
            db.collection("customer_notifications").document().set(
                mapOf(
                    "targetUid" to "ADMIN_BROADCAST",
                    "targetRole" to "ADMIN",
                    "ticketId" to attendanceId.take(128),
                    "ticketNumber" to "${boundedSpeed.toInt()} KM/H • $cleanTier".take(30),
                    "title" to "$cleanTier Speed Alert: $empName (${boundedSpeed.toInt()} km/h)".take(120),
                    "message" to "$empName ($empId) crossed $thresholdKmh km/h ($cleanTier) at ${"%.1f".format(Locale.US, boundedSpeed)} km/h. GPS: ${"%.5f".format(Locale.US, lat)}, ${"%.5f".format(Locale.US, lng)} • Trip Odometer: ${"%.2f".format(Locale.US, gpsDistanceKm)} km.".take(500),
                    "type" to "SPEED_ALERT",
                    "read" to false,
                    "createdBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createTicket(
        customerId: String,
        customerName: String,
        employeeId: String,
        assigneeName: String,
        category: String,
        title: String,
        description: String,
        locationLabel: String,
        latitude: Double,
        longitude: Double,
        priority: String,
        photoUri1: String = "",
        photoUri2: String = ""
    ): Result<Unit> {
        var docPath = "tickets"
        return try {
            val uid = requireUserId()
            require(title.trim().length in 2..120) { "Ticket title must be 2–120 characters." }
            require(description.trim().length in 2..1000) { "Description must be 2–1000 characters." }
            require(photoUri1.isNotBlank() && photoUri2.isNotBlank()) {
                "Capture 2 live CameraX photos before raising a service ticket (gallery disabled)."
            }
            val resolvedCustomerId = customerId.ifBlank { uid }.take(128)
            val closedTicketStatuses = setOf("COMPLETED", "CLOSED", "RESOLVED")
            val existingOpenTickets = runCatching {
                val snap = if (resolvedCustomerId == uid) {
                    db.collection("tickets")
                        .whereEqualTo("customerId", uid)
                        .get()
                        .await()
                } else {
                    db.collection("tickets")
                        .whereEqualTo("customerId", resolvedCustomerId)
                        .get()
                        .await()
                }
                snap.documents
            }.getOrElse { ex ->
                if (ex is CancellationException) throw ex
                // Fall back to creator-scoped query for Staff users restricted by list rules
                db.collection("tickets")
                    .whereEqualTo("createdBy", uid)
                    .get()
                    .await()
                    .documents
                    .filter { it.getString("customerId").orEmpty() == resolvedCustomerId }
            }
            val openMatch = existingOpenTickets.firstOrNull { d ->
                d.getString("status").orEmpty().trim().uppercase(Locale.US) !in closedTicketStatuses
            }
            if (openMatch != null) {
                val openTitle = openMatch.getString("title").orEmpty().ifBlank { openMatch.id }
                val openStatus = openMatch.getString("status").orEmpty().ifBlank { "PENDING" }
                return Result.failure(
                    IllegalStateException(
                        "One ID can have only one open ticket at a time. Ticket \"$openTitle\" ($openStatus) is still open. Please close the old ticket first."
                    )
                )
            }
            val docRef = db.collection("tickets").document()
            docPath = docRef.path
            val payload = mapOf(
                "customerId" to resolvedCustomerId,
                "customerName" to customerName.trim().ifBlank { "Customer" }.take(100),
                "employeeId" to employeeId.trim().take(128),
                "assigneeName" to assigneeName.trim().take(100),
                "category" to category,
                "title" to title.trim().take(120),
                "description" to description.trim().take(1000),
                "locationLabel" to locationLabel.trim().take(200),
                "latitude" to latitude,
                "longitude" to longitude,
                "priority" to priority,
                "status" to "PENDING",
                "photoUri1" to photoUri1.trim().take(500),
                "photoUri2" to photoUri2.trim().take(500),
                "completionPhotoUris" to emptyList<String>(),
                "createdBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            runCatching {
                val alertBase = mapOf(
                    "ticketId" to docRef.id,
                    "ticketNumber" to title.trim().take(30),
                    "read" to false,
                    "createdBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                db.collection("customer_notifications").document().set(
                    alertBase + mapOf(
                        "targetUid" to "STAFF_BROADCAST",
                        "targetRole" to "STAFF",
                        "title" to "New Ticket Raised: ${title.trim().take(70)}",
                        "message" to "${category.replace('_', ' ')} • ${customerName.trim().ifBlank { "Customer" }} at $locationLabel — Tap Self Assign.",
                        "type" to "TICKET_AVAILABLE"
                    )
                ).await()
                db.collection("customer_notifications").document().set(
                    alertBase + mapOf(
                        "targetUid" to "ADMIN_BROADCAST",
                        "targetRole" to "ADMIN",
                        "title" to "New Ticket Raised: ${title.trim().take(70)}",
                        "message" to "${customerName.trim().ifBlank { "Customer" }} raised ${category.replace('_', ' ')} at $locationLabel.",
                        "type" to "TICKET_NEW"
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateTicketStatus(
        ticketId: String,
        status: String,
        completionPhotoUris: List<String> = emptyList()
    ): Result<Unit> {
        val docPath = "tickets/$ticketId"
        return try {
            requireUserId()
            require(ticketId.isNotBlank())
            val updates = mutableMapOf<String, Any>(
                "status" to status,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (status == "COMPLETED") {
                val validPhotos = completionPhotoUris
                    .map { it.trim().take(500) }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(10)
                require(validPhotos.size in 2..10) {
                    "Capture 2 to 10 live CameraX photos before closing a service ticket (gallery disabled)."
                }
                updates["completionPhotoUris"] = validPhotos
            }
            db.collection("tickets").document(ticketId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun uploadDailyLegacyTicketWork(
        ticketId: String,
        staffProfile: UserProfile,
        workStatus: String,
        dailyNote: String,
        newPhotoUris: List<String>
    ): Result<Unit> {
        val docPath = "tickets/$ticketId"
        return try {
            requireUserId()
            require(ticketId.isNotBlank())
            val cleanStatus = if (workStatus == "PARTIALLY_COMPLETED") "PARTIALLY_COMPLETED" else "IN_PROGRESS"
            val freshPhotos = newPhotoUris
                .map { it.trim().take(500) }
                .filter { it.isNotBlank() }
                .distinct()
                .take(6)
            require(freshPhotos.isNotEmpty()) {
                "Capture at least 1 live CameraX daily work photo to upload progress."
            }
            val ref = db.collection("tickets").document(ticketId)
            val existingSnap = ref.get().await()
            val existingPhotos = (existingSnap.get("dailyWorkPhotoUris") as? List<*>)
                ?.mapNotNull { it as? String }
                .orEmpty()
            val existingLogs = (existingSnap.get("dailyWorkLogs") as? List<*>)
                ?.mapNotNull { it as? String }
                .orEmpty()
            val mergedPhotos = (existingPhotos + freshPhotos).distinct().take(30)
            val cleanNote = dailyNote.trim()
                .ifBlank {
                    if (cleanStatus == "PARTIALLY_COMPLETED") "Work partially completed" else "Daily work progress photo upload"
                }
                .take(180)
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
            val statusLabel = if (cleanStatus == "PARTIALLY_COMPLETED") "PARTIALLY COMPLETED" else "IN PROGRESS"
            val logEntry = "$stamp • $statusLabel • ${staffProfile.name.ifBlank { "Staff" }}: $cleanNote (${freshPhotos.size} photo(s))"
            val mergedLogs = (existingLogs + logEntry).takeLast(30)

            ref.update(
                mapOf(
                    "status" to cleanStatus,
                    "dailyWorkPhotoUris" to mergedPhotos,
                    "dailyWorkLogs" to mergedLogs,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun assignTicket(
        ticketId: String,
        employeeId: String,
        assigneeName: String,
        status: String
    ): Result<Unit> {
        val docPath = "tickets/$ticketId"
        return try {
            requireUserId()
            require(ticketId.isNotBlank())
            db.collection("tickets").document(ticketId).update(
                mapOf(
                    "employeeId" to employeeId,
                    "assigneeName" to assigneeName,
                    "status" to status,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun claimTicket(ticketId: String, staffProfile: UserProfile): Result<Unit> {
        val docPath = "tickets/$ticketId"
        return try {
            val uid = requireUserId()
            require(ticketId.isNotBlank())
            val docRef = db.collection("tickets").document(ticketId)
            val ticketTitle = db.runTransaction { tx ->
                val snap = tx.get(docRef)
                if (!snap.exists()) throw IllegalStateException("Ticket no longer exists.")
                val currentStaff = snap.getString("employeeId").orEmpty()
                val currentStatus = snap.getString("status").orEmpty()
                if (currentStaff.isNotBlank() || currentStatus != "PENDING") {
                    throw IllegalStateException("This ticket has already been assigned to another technician.")
                }
                tx.update(
                    docRef,
                    mapOf(
                        "employeeId" to uid,
                        "assigneeName" to staffProfile.name.ifBlank { "Staff Technician" }.take(100),
                        "status" to "IN_PROGRESS",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                snap.getString("title").orEmpty()
            }.await()
            runCatching {
                db.collection("customer_notifications").document().set(
                    mapOf(
                        "targetUid" to "ADMIN_BROADCAST",
                        "targetRole" to "ADMIN",
                        "ticketId" to ticketId,
                        "ticketNumber" to ticketTitle.take(30),
                        "title" to "Ticket Self-Assigned",
                        "message" to "${staffProfile.name} self-assigned ticket: $ticketTitle",
                        "type" to "TICKET_CLAIMED",
                        "read" to false,
                        "createdBy" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun createFiberCut(
        profile: UserProfile,
        customerName: String,
        routeSection: String,
        cableType: String,
        coreColour: String,
        numberOfCores: Long,
        numberOfJoints: Long,
        latitude: Double,
        longitude: Double,
        beforePhotoNote: String
    ): Result<Unit> {
        var docPath = "fiber_cuts"
        return try {
            val uid = requireUserId()
            require(customerName.trim().isNotEmpty()) { "Customer/Link name is required." }
            require(routeSection.trim().length >= 2) { "Route section is required." }
            val docRef = db.collection("fiber_cuts").document()
            docPath = docRef.path
            val payload = mapOf(
                "technicianId" to uid,
                "technicianName" to profile.name.ifBlank { "Technician" }.take(100),
                "customerName" to customerName.trim().take(100),
                "routeSection" to routeSection.trim().take(120),
                "cableType" to cableType.trim().ifBlank { "24-Core Armored" }.take(60),
                "coreColour" to coreColour.trim().ifBlank { "Blue" }.take(40),
                "numberOfCores" to numberOfCores.coerceIn(1L, 288L),
                "numberOfJoints" to numberOfJoints.coerceIn(0L, 50L),
                "latitude" to latitude,
                "longitude" to longitude,
                "beforePhotoNote" to beforePhotoNote.trim().take(200),
                "afterPhotoNote" to "",
                "status" to "REPORTED",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun markFiberCutRestored(
        reportId: String,
        numberOfJoints: Long,
        afterPhotoNote: String
    ): Result<Unit> {
        val docPath = "fiber_cuts/$reportId"
        return try {
            requireUserId()
            require(reportId.isNotBlank())
            db.collection("fiber_cuts").document(reportId).update(
                mapOf(
                    "numberOfJoints" to numberOfJoints.coerceIn(0L, 50L),
                    "afterPhotoNote" to afterPhotoNote.trim().ifBlank { "Splice verified" }.take(200),
                    "status" to "RESTORED",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addInventoryItem(
        name: String,
        sku: String,
        category: String,
        quantity: Long,
        unit: String,
        minThreshold: Long
    ): Result<Unit> {
        var docPath = "inventory"
        return try {
            val uid = requireUserId()
            require(name.trim().length >= 2) { "Item name must be at least 2 characters." }
            require(sku.trim().length >= 2) { "SKU must be at least 2 characters." }
            val docRef = db.collection("inventory").document()
            docPath = docRef.path
            val payload = mapOf(
                "name" to name.trim().take(100),
                "sku" to sku.trim().uppercase(Locale.US).take(40),
                "category" to category,
                "quantity" to quantity.coerceAtLeast(0L),
                "unit" to unit.trim().ifBlank { "pcs" }.take(20),
                "minThreshold" to minThreshold.coerceAtLeast(0L),
                "updatedBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun adjustInventoryQuantity(itemId: String, newQuantity: Long): Result<Unit> {
        val docPath = "inventory/$itemId"
        return try {
            val uid = requireUserId()
            db.collection("inventory").document(itemId).update(
                mapOf(
                    "quantity" to newQuantity.coerceAtLeast(0L),
                    "updatedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun createMaterialRequest(
        profile: UserProfile,
        itemName: String,
        quantity: Long,
        unit: String,
        notes: String
    ): Result<Unit> {
        var docPath = "material_requests"
        return try {
            val uid = requireUserId()
            require(itemName.trim().length >= 2) { "Material name is required." }
            val docRef = db.collection("material_requests").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "staffName" to profile.name.ifBlank { "Staff" }.take(100),
                "itemName" to itemName.trim().take(100),
                "quantity" to quantity.coerceIn(1L, 10000L),
                "unit" to unit.trim().ifBlank { "pcs" }.take(20),
                "notes" to notes.trim().take(300),
                "status" to "PENDING",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateMaterialRequestStatus(requestId: String, status: String): Result<Unit> {
        val docPath = "material_requests/$requestId"
        return try {
            requireUserId()
            db.collection("material_requests").document(requestId).update(
                mapOf("status" to status, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveUpiConfig(
        companyUpiId: String,
        payeeName: String,
        defaultNote: String
    ): Result<Unit> {
        val docPath = "app_settings/upi_config"
        return try {
            val uid = requireUserId()
            val cleanUpi = companyUpiId.trim()
            val cleanPayee = payeeName.trim()
            val cleanNote = defaultNote.trim()
            require(cleanUpi.length in 3..100 && cleanUpi.contains("@")) {
                "Enter a valid UPI ID (example@bank)."
            }
            require(cleanPayee.length in 2..100) { "Payee name must be 2–100 characters." }
            require(cleanNote.length in 2..120) { "Default payment note must be 2–120 characters." }
            val payload = mapOf(
                "companyUpiId" to cleanUpi,
                "payeeName" to cleanPayee,
                "defaultNote" to cleanNote,
                "updatedBy" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("app_settings").document("upi_config").set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun createExpense(
        profile: UserProfile,
        category: String,
        amount: Double,
        odometerKm: Long,
        description: String,
        paymentMethod: String,
        upiPayeeId: String,
        transactionReference: String,
        upiStatus: String,
        billPhotoPath: String,
        receiptUrl: String,
        expenseDate: String
    ): Result<String> {
        var docPath = "expense_records"
        return try {
            val uid = requireUserId()
            require(amount > 0.0 && amount <= 500000.0) { "Amount must be between ₹1 and ₹5,00,000." }
            require(description.trim().length in 2..400) { "Expense description must be 2–400 characters." }
            val validDate = expenseDate.trim().takeIf { it.length == 10 } ?: todayDateKey()
            val empId = profile.employeeId.ifBlank { "EMP-${uid.take(5).uppercase(Locale.US)}" }.take(40)
            val docRef = db.collection("expense_records").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "employeeId" to empId,
                "employeeName" to profile.name.ifBlank { "Staff Member" }.take(100),
                "category" to category,
                "amount" to amount,
                "odometerKm" to odometerKm.coerceIn(0L, 999999L),
                "description" to description.trim().take(400),
                "paymentMethod" to paymentMethod,
                "upiPayeeId" to upiPayeeId.trim().take(100),
                "transactionReference" to transactionReference.trim().take(100),
                "upiStatus" to upiStatus,
                "billPhotoPath" to billPhotoPath.trim().take(300),
                "receiptUrl" to receiptUrl.trim().take(300),
                "expenseDate" to validDate,
                "submittedAt" to FieldValue.serverTimestamp(),
                "approvalStatus" to "PENDING",
                "approvedBy" to "",
                "rejectionReason" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun attachExpenseEvidence(
        expenseId: String,
        transactionReference: String,
        upiStatus: String,
        billPhotoPath: String,
        receiptUrl: String
    ): Result<Unit> {
        val docPath = "expense_records/$expenseId"
        return try {
            requireUserId()
            require(expenseId.isNotBlank()) { "Expense ID is required." }
            db.collection("expense_records").document(expenseId).update(
                mapOf(
                    "transactionReference" to transactionReference.trim().take(100),
                    "upiStatus" to upiStatus,
                    "billPhotoPath" to billPhotoPath.trim().take(300),
                    "receiptUrl" to receiptUrl.trim().take(300),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateExpenseStatus(
        expenseId: String,
        approvalStatus: String,
        rejectionReason: String = ""
    ): Result<Unit> {
        val docPath = "expense_records/$expenseId"
        return try {
            val uid = requireUserId()
            require(expenseId.isNotBlank()) { "Expense ID is required." }
            require(approvalStatus in listOf("APPROVED", "REJECTED")) { "Invalid approval status." }
            val cleanReason = if (approvalStatus == "REJECTED") rejectionReason.trim().take(300) else ""
            if (approvalStatus == "REJECTED") {
                require(cleanReason.length >= 2) { "Please provide a rejection reason (2+ characters)." }
            }
            db.collection("expense_records").document(expenseId).update(
                mapOf(
                    "approvalStatus" to approvalStatus,
                    "approvedBy" to uid,
                    "approvedAt" to FieldValue.serverTimestamp(),
                    "rejectionReason" to cleanReason,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun createPayment(
        profile: UserProfile,
        customerId: String,
        customerName: String,
        amountInr: Double,
        mode: String,
        referenceNo: String
    ): Result<Unit> {
        var docPath = "payment_records"
        return try {
            val uid = requireUserId()
            require(amountInr > 0.0) { "Amount must be greater than 0." }
            require(customerName.trim().isNotEmpty()) { "Customer name is required." }
            require(referenceNo.trim().isNotEmpty()) { "Reference / Receipt number is required." }
            val docRef = db.collection("payment_records").document()
            docPath = docRef.path
            val payload = mapOf(
                "customerId" to customerId.trim().take(128),
                "customerName" to customerName.trim().take(100),
                "collectedByUid" to uid,
                "collectedByName" to profile.name.ifBlank { "Collector" }.take(100),
                "amountInr" to amountInr,
                "mode" to mode,
                "referenceNo" to referenceNo.trim().take(80),
                "status" to "PENDING",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updatePaymentStatus(paymentId: String, status: String): Result<Unit> {
        val docPath = "payment_records/$paymentId"
        return try {
            requireUserId()
            db.collection("payment_records").document(paymentId).update(
                mapOf("status" to status, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun createLeaveRequest(
        profile: UserProfile,
        leaveType: String,
        startDate: String,
        endDate: String,
        reason: String
    ): Result<Unit> {
        var docPath = "leave_requests"
        return try {
            val uid = requireUserId()
            require(startDate.length == 10 && endDate.length == 10) { "Dates must use YYYY-MM-DD format." }
            require(reason.trim().length >= 3) { "Reason must be at least 3 characters." }
            val docRef = db.collection("leave_requests").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "staffName" to profile.name.ifBlank { "Staff" }.take(100),
                "leaveType" to leaveType,
                "startDate" to startDate,
                "endDate" to endDate,
                "reason" to reason.trim().take(300),
                "status" to "PENDING",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateLeaveStatus(leaveId: String, status: String): Result<Unit> {
        val docPath = "leave_requests/$leaveId"
        return try {
            requireUserId()
            db.collection("leave_requests").document(leaveId).update(
                mapOf("status" to status, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun lookupCustomerByQr(qrPayload: String): Result<UserProfile?> {
        val parts = qrPayload.trim().split("|")
        val targetUid = when {
            parts.size >= 3 && parts[0] == "HIGHWAY_EYE" && parts[1] == "CUSTOMER" -> parts[2]
            qrPayload.isNotBlank() && !qrPayload.contains("/") -> qrPayload.trim()
            else -> ""
        }
        if (targetUid.isBlank()) return Result.failure(IllegalArgumentException("Invalid Customer QR code."))
        val docPath = "users/$targetUid"
        return try {
            requireUserId()
            val snap = db.collection("users").document(targetUid).get().await()
            val profile = if (snap.exists()) {
                snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else null
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateOwnWhatsAppPhone(phone: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in."))
        val docPath = "users/$uid"
        return try {
            val cleaned = phone.filter { it.isDigit() || it == '+' }.take(30)
            require(cleaned.count { it.isDigit() } >= 8) { "Enter a valid WhatsApp phone number with country code (e.g. 919876543210)." }
            db.collection("users").document(uid).update(
                mapOf(
                    "phone" to cleaned,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }
}
