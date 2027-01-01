package com.example.data

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.util.Locale
import java.util.UUID

/** Heartbeat interval while the APK is open in foreground. */
const val ONLINE_DEVICE_HEARTBEAT_MS = 60_000L

/** A device is counted as online when marked online and seen within the last 3 minutes. */
const val ONLINE_DEVICE_TIMEOUT_MS = 3 * 60_000L

@Keep
@IgnoreExtraProperties
data class OnlineDevice(
    @DocumentId val id: String = "",
    val userId: String = "",
    val userName: String = "",
    val userRole: String = "STAFF",
    val employeeId: String = "",
    val deviceModel: String = "",
    val androidVersion: String = "",
    val appVersion: String = "",
    val online: Boolean = false,
    val lastSeenMs: Long = 0L,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun isWebLogin(): Boolean {
        return appVersion.equals("WEB", ignoreCase = true) ||
            deviceModel.startsWith("Web", ignoreCase = true)
    }

    fun isCurrentlyOnline(nowMs: Long = System.currentTimeMillis()): Boolean {
        return online && lastSeenMs > 0L && (nowMs - lastSeenMs) <= ONLINE_DEVICE_TIMEOUT_MS
    }

    fun relativeLastSeenLabel(nowMs: Long = System.currentTimeMillis()): String {
        if (lastSeenMs <= 0L) return "Unknown"
        val diffSec = ((nowMs - lastSeenMs) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 15L -> "Active now"
            diffSec < 60L -> "${diffSec}s ago"
            diffSec < 3600L -> "${diffSec / 60L}m ago"
            diffSec < 86_400L -> "${diffSec / 3600L}h ago"
            else -> "${diffSec / 86_400L}d ago"
        }
    }
}

object OnlineDevicePresenceTracker {
    private const val PREFS_NAME = "highway_eye_presence"
    private const val KEY_DEVICE_ID = "install_device_id"
    private const val COLLECTION = "online_devices"
    private const val TAG = "OnlineDevicePresence"

    fun getOrCreateInstallDeviceId(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_DEVICE_ID, null).orEmpty()
        if (existing.matches(Regex("^[a-zA-Z0-9_\\-]{8,64}$"))) {
            return existing
        }
        val raw = UUID.randomUUID().toString().replace("-", "")
        val generated = "mob_${raw.take(20)}"
        prefs.edit().putString(KEY_DEVICE_ID, generated).apply()
        return generated
    }

    fun deviceDisplayName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
        val model = Build.MODEL.orEmpty().trim()
        val combined = when {
            model.isBlank() && manufacturer.isBlank() -> "Android Mobile"
            model.startsWith(manufacturer, ignoreCase = true) -> model
            manufacturer.isBlank() -> model
            else -> "$manufacturer $model"
        }
        return combined.take(80)
    }

    @Suppress("DEPRECATION")
    fun resolveAppVersion(context: Context): String {
        return runCatching {
            val info = context.applicationContext.packageManager.getPackageInfo(
                context.applicationContext.packageName,
                0
            )
            info.versionName.orEmpty().ifBlank { "1.0" }.take(30)
        }.getOrDefault("1.0")
    }

    suspend fun sendHeartbeat(
        db: FirebaseFirestore,
        context: Context,
        profile: UserProfile,
        online: Boolean
    ) {
        val uid = profile.userId.trim()
        if (uid.isBlank()) return
        val installId = getOrCreateInstallDeviceId(context)
        val safeUidPrefix = uid.replace(Regex("[^a-zA-Z0-9]"), "").take(24).ifBlank { "usr" }
        val deviceId = "${safeUidPrefix}_$installId".take(120)
        val role = profile.role.trim().uppercase(Locale.US).let {
            if (it in setOf("ADMIN", "STAFF", "ACCOUNTS", "CUSTOMER")) it else "STAFF"
        }
        val nowMs = System.currentTimeMillis()
        val basePayload = hashMapOf<String, Any>(
            "userId" to uid.take(128),
            "userName" to profile.name.ifBlank { profile.email }.ifBlank { "User" }.take(100),
            "userRole" to role,
            "employeeId" to profile.employeeId.trim().take(40),
            "deviceModel" to deviceDisplayName(),
            "androidVersion" to ("Android ${Build.VERSION.RELEASE.orEmpty().ifBlank { Build.VERSION.SDK_INT.toString() }}").take(30),
            "appVersion" to resolveAppVersion(context),
            "online" to online,
            "lastSeenMs" to nowMs,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        try {
            val docRef = db.collection(COLLECTION).document(deviceId)
            val docExists = try {
                docRef.get().await().exists()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Presence pre-check failed for $deviceId, trying create: ${e.message}")
                false
            }
            if (!docExists) {
                val createPayload = HashMap(basePayload)
                createPayload["createdAt"] = FieldValue.serverTimestamp()
                try {
                    docRef.set(createPayload).await()
                } catch (e: CancellationException) {
                    throw e
                } catch (createErr: Exception) {
                    // If the document already existed (e.g., pre-check failed), update instead
                    docRef.update(basePayload).await()
                }
            } else {
                docRef.update(basePayload).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Presence heartbeat failed for $deviceId: ${e.message}", e)
        }
    }

    fun fromDocument(doc: DocumentSnapshot): OnlineDevice? {
        runCatching {
            doc.toObject(OnlineDevice::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?.copy(id = doc.id)
        }.getOrNull()?.let { return it }

        return runCatching {
            val data = doc.data ?: return null
            val lastSeenRaw = data["lastSeenMs"]
            val lastSeenMs = when (lastSeenRaw) {
                is Number -> lastSeenRaw.toLong()
                is String -> lastSeenRaw.trim().toLongOrNull() ?: 0L
                else -> 0L
            }
            OnlineDevice(
                id = doc.id,
                userId = (data["userId"] as? String).orEmpty(),
                userName = (data["userName"] as? String).orEmpty(),
                userRole = (data["userRole"] as? String).orEmpty().ifBlank { "STAFF" },
                employeeId = (data["employeeId"] as? String).orEmpty(),
                deviceModel = (data["deviceModel"] as? String).orEmpty(),
                androidVersion = (data["androidVersion"] as? String).orEmpty(),
                appVersion = (data["appVersion"] as? String).orEmpty(),
                online = (data["online"] as? Boolean) ?: false,
                lastSeenMs = lastSeenMs,
                createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            )
        }.onFailure { err ->
            Log.w(TAG, "Failed to parse online_devices doc ${doc.id}: ${err.message}")
        }.getOrNull()
    }
}
