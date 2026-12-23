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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class EmployeeOperationsRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUid(): String =
        auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in.")

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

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

    fun observeReminders(isAdmin: Boolean): Flow<List<EmployeeReminderRecord>> = flow {
        val uid = requireUid()
        val query = if (isAdmin) db.collection("employee_reminders")
        else db.collection("employee_reminders").whereEqualTo("userId", uid)
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(EmployeeReminderRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedBy { it.hour * 60 + it.minute }
            }.guardErrors(uid, OperationType.LIST, "employee_reminders")
        )
    }

    fun observeDailyStatus(isAdmin: Boolean): Flow<List<EmployeeDailyStatus>> = flow {
        val uid = requireUid()
        val query = if (isAdmin) db.collection("employee_daily_status")
        else db.collection("employee_daily_status").whereEqualTo("userId", uid)
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(EmployeeDailyStatus::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.dateKey }
            }.guardErrors(uid, OperationType.LIST, "employee_daily_status")
        )
    }

    fun observeNotifications(role: UserRole): Flow<List<CustomerNotification>> = flow {
        val uid = requireUid()
        if (role == UserRole.ADMIN) {
            emitAll(
                db.collection("customer_notifications").snapshots().map { snap ->
                    snap.toObjects(CustomerNotification::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }.guardErrors(uid, OperationType.LIST, "customer_notifications")
            )
        } else if (role == UserRole.STAFF) {
            val direct = db.collection("customer_notifications").whereEqualTo("targetUid", uid).snapshots()
            val broadcast = db.collection("customer_notifications").whereEqualTo("targetUid", "STAFF_BROADCAST").snapshots()
            emitAll(
                combine(direct, broadcast) { d, b ->
                    (d.toObjects(CustomerNotification::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) +
                        b.toObjects(CustomerNotification::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE))
                        .distinctBy { it.id }
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }.guardErrors(uid, OperationType.LIST, "customer_notifications")
            )
        } else {
            emitAll(
                db.collection("customer_notifications").whereEqualTo("targetUid", uid).snapshots().map { snap ->
                    snap.toObjects(CustomerNotification::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }.guardErrors(uid, OperationType.LIST, "customer_notifications")
            )
        }
    }

    suspend fun saveReminderPreference(
        profile: UserProfile,
        type: ReminderType,
        enabled: Boolean,
        action: String,
        note: String = ""
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in."))
        val docId = "${uid}_${type.name}"
        val path = "employee_reminders/$docId"
        return try {
            val ref = db.collection("employee_reminders").document(docId)
            val existing = ref.get().await()
            val payload = hashMapOf<String, Any>(
                "userId" to uid,
                "employeeId" to profile.employeeId.ifBlank { "EMP-${uid.take(5)}" }.take(40),
                "employeeName" to profile.name.ifBlank { "Employee" }.take(100),
                "reminderType" to type.name,
                "hour" to type.hour,
                "minute" to type.minute,
                "enabled" to enabled,
                "snoozeCount" to (if (action == "SNOOZED") ((existing.getLong("snoozeCount") ?: 0L).toInt() + 1).coerceAtMost(20) else (existing.getLong("snoozeCount") ?: 0L).toInt()),
                "lastAction" to action,
                "lastActionAtMs" to System.currentTimeMillis(),
                "note" to note.take(200),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!existing.exists()) {
                payload["createdAt"] = FieldValue.serverTimestamp()
            } else {
                payload["createdAt"] = existing.getTimestamp("createdAt") ?: FieldValue.serverTimestamp()
            }
            ref.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private suspend fun ensureTodayStatusDoc(profile: UserProfile): Pair<String, DocumentSnapshot> {
        val uid = requireUid()
        val date = todayKey()
        val docId = "${uid}_$date"
        val ref = db.collection("employee_daily_status").document(docId)
        val snap = ref.get().await()
        if (!snap.exists()) {
            ref.set(
                mapOf(
                    "userId" to uid,
                    "employeeId" to profile.employeeId.ifBlank { "EMP-${uid.take(5)}" }.take(40),
                    "employeeName" to profile.name.ifBlank { "Employee" }.take(100),
                    "dateKey" to date,
                    "wakeUpStatus" to "PENDING",
                    "wakeUpTimeMs" to 0L,
                    "officeCallResponse" to "PENDING",
                    "officeCallNotes" to "",
                    "lunchStartMs" to 0L,
                    "lunchEndMs" to 0L,
                    "lunchDurationMinutes" to 0,
                    "checkOutTimeMs" to 0L,
                    "liveTrackingActive" to false,
                    "homeArrivalStatus" to "PENDING",
                    "homeArrivalTimeMs" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            return docId to ref.get().await()
        }
        return docId to snap
    }

    suspend fun recordWakeUpResponse(profile: UserProfile, status: String): Result<Unit> {
        return updateTodayStatus(profile) {
            mapOf(
                "wakeUpStatus" to status,
                "wakeUpTimeMs" to System.currentTimeMillis(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }
    }

    suspend fun recordOfficeCallResponse(profile: UserProfile, response: String, notes: String): Result<Unit> {
        return updateTodayStatus(profile) {
            mapOf(
                "officeCallResponse" to response,
                "officeCallNotes" to notes.trim().take(200),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }
    }

    suspend fun recordLunchStart(profile: UserProfile): Result<Unit> {
        return updateTodayStatus(profile) {
            mapOf(
                "lunchStartMs" to System.currentTimeMillis(),
                "lunchEndMs" to 0L,
                "lunchDurationMinutes" to 0,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }
    }

    suspend fun recordLunchEnd(profile: UserProfile): Result<Unit> {
        return try {
            val (docId, snap) = ensureTodayStatusDoc(profile)
            val start = snap.getLong("lunchStartMs") ?: 0L
            val now = System.currentTimeMillis()
            val minutes = if (start in 1 until now) {
                (((now - start) / 60_000L).toInt()).coerceIn(1, 480)
            } else 30
            db.collection("employee_daily_status").document(docId).update(
                mapOf(
                    "lunchEndMs" to now,
                    "lunchDurationMinutes" to minutes,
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

    suspend fun recordLiveTrackingCheckIn(profile: UserProfile): Result<Unit> {
        return updateTodayStatus(profile) {
            mapOf(
                "liveTrackingActive" to true,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }
    }

    suspend fun recordCheckoutAndStopTracking(profile: UserProfile): Result<Unit> {
        return try {
            val result = updateTodayStatus(profile) {
                mapOf(
                    "checkOutTimeMs" to System.currentTimeMillis(),
                    "liveTrackingActive" to false,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            }
            if (result.isSuccess) {
                postNotification(
                    targetUid = "ADMIN_BROADCAST",
                    targetRole = "ADMIN",
                    ticketId = "",
                    ticketNumber = "",
                    title = "Employee Checked Out",
                    message = "${profile.name} (${profile.employeeId}) checked out. Live GPS tracking stopped.",
                    type = "CHECKOUT_ALERT"
                )
            }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Privacy invariant: strictly NO GPS location fields are read or written here.
    suspend fun recordHomeArrival(profile: UserProfile, reachedHomeSafely: Boolean): Result<Unit> {
        val status = if (reachedHomeSafely) "YES_REACHED_HOME" else "NOT_REACHED_YET"
        return updateTodayStatus(profile) {
            mapOf(
                "homeArrivalStatus" to status,
                "homeArrivalTimeMs" to System.currentTimeMillis(),
                "liveTrackingActive" to false,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }
    }

    private suspend fun updateTodayStatus(
        profile: UserProfile,
        updatesProvider: () -> Map<String, Any>
    ): Result<Unit> {
        return try {
            val (docId, _) = ensureTodayStatusDoc(profile)
            db.collection("employee_daily_status").document(docId).update(updatesProvider()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "employee_daily_status")
            Result.failure(e)
        }
    }

    suspend fun postNotification(
        targetUid: String,
        targetRole: String,
        ticketId: String,
        ticketNumber: String,
        title: String,
        message: String,
        type: String
    ) {
        val uid = auth.currentUser?.uid ?: return
        val ref = db.collection("customer_notifications").document()
        ref.set(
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

    suspend fun markNotificationRead(notificationId: String): Result<Unit> {
        return try {
            requireUid()
            db.collection("customer_notifications").document(notificationId).update(
                mapOf(
                    "read" to true,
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

    suspend fun deleteNotificationsByIds(notificationIds: List<String>): Result<Int> {
        val cleanIds = notificationIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty()) return Result.success(0)
        return try {
            requireUid()
            cleanIds.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { id ->
                    batch.delete(db.collection("customer_notifications").document(id))
                }
                batch.commit().await()
            }
            Result.success(cleanIds.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
