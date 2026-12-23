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
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Locale
import kotlin.math.round

class IspNetworkRepository(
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

    private fun round2(value: Double): Double = round(value * 100.0) / 100.0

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

    fun observeRailwireSubscribers(role: UserRole): Flow<List<RailwireSubscriber>> = flow {
        val uid = requireUid()
        val query = when (role) {
            UserRole.ADMIN, UserRole.ACCOUNTS -> db.collection("railwire_subscribers")
            UserRole.STAFF -> db.collection("railwire_subscribers").whereEqualTo("assignedStaffUid", uid)
            UserRole.CUSTOMER -> db.collection("railwire_subscribers").whereEqualTo("internalCustomerId", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(RailwireSubscriber::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedBy { it.customerName.lowercase(Locale.US) }
            }.guardErrors(uid, OperationType.LIST, "railwire_subscribers")
        )
    }

    fun observeRailwirePlans(): Flow<List<RailwirePlan>> = flow {
        val uid = requireUid()
        emitAll(
            db.collection("railwire_plans").snapshots().map { snap ->
                snap.toObjects(RailwirePlan::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedBy { it.monthlyRental }
            }.guardErrors(uid, OperationType.LIST, "railwire_plans")
        )
    }

    fun observeRailwireTransactions(isAdmin: Boolean): Flow<List<RailwireTransaction>> = flow {
        val uid = requireUid()
        val query = if (isAdmin) {
            db.collection("railwire_transactions")
        } else {
            db.collection("railwire_transactions").whereEqualTo("createdBy", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(RailwireTransaction::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }.guardErrors(uid, OperationType.LIST, "railwire_transactions")
        )
    }

    fun observeRailwireSyncStatus(): Flow<RailwireSyncStatus> = flow {
        val uid = requireUid()
        emitAll(
            db.collection("app_settings").document("railwire_sync_status")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(RailwireSyncStatus::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?: RailwireSyncStatus()
                    } else {
                        RailwireSyncStatus()
                    }
                }
                .guardErrors(uid, OperationType.GET, "app_settings/railwire_sync_status")
        )
    }

    fun observeNetworkDevices(): Flow<List<NetworkDevice>> = flow {
        val uid = requireUid()
        emitAll(
            db.collection("network_devices").snapshots().map { snap ->
                snap.toObjects(NetworkDevice::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedWith(compareBy({ it.deviceType }, { it.name.lowercase(Locale.US) }))
            }.guardErrors(uid, OperationType.LIST, "network_devices")
        )
    }

    fun observeNetworkFaults(): Flow<List<NetworkFault>> = flow {
        val uid = requireUid()
        emitAll(
            db.collection("network_faults").snapshots().map { snap ->
                snap.toObjects(NetworkFault::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }.guardErrors(uid, OperationType.LIST, "network_faults")
        )
    }

    suspend fun saveRailwirePlan(
        planId: String?,
        planCode: String,
        name: String,
        speedLabel: String,
        validityDays: Int,
        monthlyRental: Double,
        gstRatePercent: Double,
        installationCharge: Double,
        isRailwirePlan: Boolean
    ): Result<Unit> {
        return try {
            val uid = requireUid()
            require(name.trim().length >= 2) { "Plan name is required." }
            require(monthlyRental >= 0) { "Rental cannot be negative." }
            val col = db.collection("railwire_plans")
            val ref = if (planId.isNullOrBlank()) col.document() else col.document(planId)
            val data = mutableMapOf<String, Any>(
                "planCode" to planCode.trim().uppercase(Locale.US).ifBlank { "RW-${System.currentTimeMillis() % 10000}" }.take(30),
                "name" to name.trim().take(100),
                "speedLabel" to speedLabel.trim().ifBlank { "100 Mbps" }.take(40),
                "validityDays" to validityDays.coerceIn(1, 3650),
                "monthlyRental" to round2(monthlyRental),
                "gstRatePercent" to gstRatePercent.coerceIn(0.0, 50.0),
                "installationCharge" to round2(installationCharge.coerceAtLeast(0.0)),
                "isRailwirePlan" to isRailwirePlan,
                "active" to true,
                "updatedBy" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (planId.isNullOrBlank()) {
                data["createdAt"] = FieldValue.serverTimestamp()
                ref.set(data).await()
            } else {
                ref.update(data).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "railwire_plans")
            Result.failure(e)
        }
    }

    suspend fun saveRailwireSubscriber(
        subscriberDocId: String?,
        internalCustomerId: String,
        externalSubscriberId: String,
        connectionId: String,
        anpId: String,
        customerName: String,
        mobile: String,
        address: String,
        latitude: Double,
        longitude: Double,
        planName: String,
        monthlyRental: Double,
        gstRatePercent: Double,
        activationDate: String,
        renewalDate: String,
        connectionStatus: String,
        paymentStatus: String,
        assignedStaffUid: String,
        officeId: String,
        syncedSource: String = "MANUAL"
    ): Result<Unit> {
        return try {
            val uid = requireUid()
            require(customerName.trim().length >= 2) { "Subscriber name is required." }
            val col = db.collection("railwire_subscribers")
            val ref = if (subscriberDocId.isNullOrBlank()) col.document() else col.document(subscriberDocId)
            val data = mutableMapOf<String, Any>(
                "internalCustomerId" to internalCustomerId.trim().take(128),
                "externalSubscriberId" to externalSubscriberId.trim().take(60),
                "connectionId" to connectionId.trim().take(60),
                "anpId" to anpId.trim().take(60),
                "customerName" to customerName.trim().take(100),
                "mobile" to mobile.trim().take(24),
                "address" to address.trim().take(240),
                "latitude" to latitude,
                "longitude" to longitude,
                "planName" to planName.trim().take(100),
                "monthlyRental" to round2(monthlyRental.coerceAtLeast(0.0)),
                "gstRatePercent" to gstRatePercent.coerceIn(0.0, 50.0),
                "activationDate" to activationDate.trim().take(20),
                "renewalDate" to renewalDate.trim().take(20),
                "connectionStatus" to connectionStatus.ifBlank { "ACTIVE" },
                "paymentStatus" to paymentStatus.ifBlank { "PAID" },
                "assignedStaffUid" to assignedStaffUid.trim().take(128),
                "officeId" to officeId.ifBlank { "office_1" },
                "syncedSource" to syncedSource.ifBlank { "MANUAL" },
                "createdBy" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (subscriberDocId.isNullOrBlank()) {
                data["createdAt"] = FieldValue.serverTimestamp()
                ref.set(data).await()
            } else {
                data.remove("createdBy")
                ref.update(data).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "railwire_subscribers")
            Result.failure(e)
        }
    }

    suspend fun importSubscribersCsv(csvText: String, anpId: String): Result<Int> {
        return try {
            val uid = requireUid()
            val lines = csvText.lines().map { it.trim() }.filter { it.isNotBlank() }
            require(lines.isNotEmpty()) { "Paste at least one CSV line: name,mobile,externalId,plan,rental,status" }
            var count = 0
            val batch = db.batch()
            lines.forEachIndexed { idx, line ->
                if (idx == 0 && line.lowercase(Locale.US).contains("name") && line.contains(",")) {
                    return@forEachIndexed // skip header row
                }
                val cols = line.split(",").map { it.trim().trim('"') }
                if (cols.isNotEmpty() && cols[0].length >= 2) {
                    val docRef = db.collection("railwire_subscribers").document()
                    batch.set(
                        docRef,
                        mapOf(
                            "internalCustomerId" to "",
                            "externalSubscriberId" to cols.getOrElse(2) { "RW-${System.currentTimeMillis() % 10000}-$idx" },
                            "connectionId" to cols.getOrElse(2) { "" },
                            "anpId" to anpId.trim().take(60),
                            "customerName" to cols[0].take(100),
                            "mobile" to cols.getOrElse(1) { "" }.take(24),
                            "address" to cols.getOrElse(6) { "Service Area" }.take(240),
                            "latitude" to 0.0,
                            "longitude" to 0.0,
                            "planName" to cols.getOrElse(3) { "Broadband Plan" }.take(100),
                            "monthlyRental" to (cols.getOrElse(4) { "0" }.toDoubleOrNull() ?: 0.0),
                            "gstRatePercent" to 18.0,
                            "activationDate" to "",
                            "renewalDate" to "",
                            "connectionStatus" to cols.getOrElse(5) { "ACTIVE" }.uppercase(Locale.US),
                            "paymentStatus" to "PAID",
                            "assignedStaffUid" to uid,
                            "officeId" to "office_1",
                            "syncedSource" to "CSV",
                            "createdBy" to uid,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    count++
                }
            }
            require(count > 0) { "No valid subscriber rows found in CSV." }
            batch.commit().await()
            db.collection("app_settings").document("railwire_sync_status").set(
                mapOf(
                    "connectorState" to "MANUAL_AND_CSV_ONLY",
                    "lastCheckpointMs" to System.currentTimeMillis(),
                    "lastMessage" to "Imported $count RailWire subscriber rows via CSV.",
                    "schedulerIntervalMin" to 5,
                    "updatedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "railwire_subscribers")
            Result.failure(e)
        }
    }

    suspend fun recordRailwireTransaction(
        subscriberId: String,
        subscriberName: String,
        externalTxnId: String,
        txnType: String,
        amountInr: Double,
        commissionInr: Double,
        paymentMode: String,
        notes: String
    ): Result<Unit> {
        return try {
            val uid = requireUid()
            require(amountInr > 0) { "Amount must be greater than zero." }
            require(subscriberName.trim().length >= 2) { "Subscriber or wallet label is required." }
            db.collection("railwire_transactions").add(
                mapOf(
                    "subscriberId" to subscriberId.trim().take(128),
                    "subscriberName" to subscriberName.trim().take(100),
                    "externalTxnId" to externalTxnId.trim().take(80),
                    "txnType" to txnType.ifBlank { "CUSTOMER_RECHARGE" },
                    "amountInr" to round2(amountInr),
                    "commissionInr" to round2(commissionInr.coerceAtLeast(0.0)),
                    "status" to "RECORDED",
                    "paymentMode" to paymentMode.ifBlank { "UPI" },
                    "notes" to notes.trim().take(240),
                    "createdBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "railwire_transactions")
            Result.failure(e)
        }
    }

    suspend fun saveNetworkDevice(
        deviceId: String?,
        deviceType: String,
        name: String,
        vendor: String,
        model: String,
        serialNumber: String,
        macAddress: String,
        managementIp: String,
        ponPortCount: Int,
        parentDeviceId: String,
        subscriberId: String,
        officeId: String,
        latitude: Double,
        longitude: Double,
        monitoringMode: String,
        status: String,
        notes: String
    ): Result<Unit> {
        return try {
            val uid = requireUid()
            require(name.trim().length >= 2) { "Device name / node ID is required." }
            val col = db.collection("network_devices")
            val ref = if (deviceId.isNullOrBlank()) col.document() else col.document(deviceId)
            val data = mutableMapOf<String, Any>(
                "deviceType" to deviceType.ifBlank { "OLT" },
                "name" to name.trim().take(100),
                "vendor" to vendor.ifBlank { "Syrotech" }.take(40),
                "model" to model.trim().take(60),
                "serialNumber" to serialNumber.trim().take(60),
                "macAddress" to macAddress.trim().take(40),
                "managementIp" to managementIp.trim().take(45),
                "ponPortCount" to ponPortCount.coerceIn(1, 128),
                "parentDeviceId" to parentDeviceId.trim().take(128),
                "subscriberId" to subscriberId.trim().take(128),
                "officeId" to officeId.ifBlank { "office_1" },
                "latitude" to latitude,
                "longitude" to longitude,
                "monitoringMode" to if (monitoringMode == "SNMP") "SNMP" else "MANUAL",
                "status" to status.ifBlank { "REGISTERED" },
                "notes" to notes.trim().take(240),
                "updatedBy" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (deviceId.isNullOrBlank()) {
                data["createdAt"] = FieldValue.serverTimestamp()
                ref.set(data).await()
            } else {
                ref.update(data).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "network_devices")
            Result.failure(e)
        }
    }

    suspend fun reportNetworkFault(
        device: NetworkDevice?,
        deviceNameFallback: String,
        faultType: String,
        severity: String,
        affectedCustomerCount: Int,
        description: String,
        latitude: Double,
        longitude: Double,
        beforePhotoPath: String
    ): Result<Unit> {
        return try {
            val uid = requireUid()
            require(description.trim().length >= 3) { "Fault description is required." }
            db.collection("network_faults").add(
                mapOf(
                    "deviceId" to (device?.id ?: ""),
                    "deviceName" to (device?.name ?: deviceNameFallback.trim()).ifBlank { "Distribution Line" }.take(100),
                    "faultType" to faultType.ifBlank { "FIBER_CUT" },
                    "severity" to severity.ifBlank { "HIGH" },
                    "affectedCustomerCount" to affectedCustomerCount.coerceAtLeast(1),
                    "description" to description.trim().take(400),
                    "assignedStaffUid" to uid,
                    "assignedStaffName" to "",
                    "latitude" to latitude,
                    "longitude" to longitude,
                    "beforePhotoPath" to beforePhotoPath.trim().take(300),
                    "afterPhotoPath" to "",
                    "resolutionNotes" to "",
                    "status" to "OPEN",
                    "createdBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "network_faults")
            Result.failure(e)
        }
    }

    suspend fun updateNetworkFaultStatus(
        faultId: String,
        newStatus: String,
        afterPhotoPath: String,
        resolutionNotes: String
    ): Result<Unit> {
        return try {
            requireUid()
            db.collection("network_faults").document(faultId).update(
                mapOf(
                    "status" to newStatus,
                    "afterPhotoPath" to afterPhotoPath.trim().take(300),
                    "resolutionNotes" to resolutionNotes.trim().take(300),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "network_faults/$faultId")
            Result.failure(e)
        }
    }

    suspend fun updateRailwirePortalSession(
        connected: Boolean,
        anpId: String,
        portalUrl: String
    ): Result<Unit> {
        val path = "app_settings/railwire_sync_status"
        return try {
            val uid = requireUid()
            val anpLabel = anpId.trim().ifBlank { "ANP" }
            val state = if (connected) "API_SYNC_ACTIVE" else "MANUAL_AND_CSV_ONLY"
            val msg = if (connected) {
                "RailWire ANP portal logged in ($anpLabel) via ${portalUrl.ifBlank { "https://ts.railwire.co.in/" }.take(120)}."
            } else {
                "RailWire ANP portal session cleared ($anpLabel)."
            }
            db.collection("app_settings").document("railwire_sync_status").set(
                mapOf(
                    "connectorState" to state,
                    "lastCheckpointMs" to if (connected) System.currentTimeMillis() else 0L,
                    "lastMessage" to msg.take(300),
                    "schedulerIntervalMin" to 5,
                    "updatedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }
}
