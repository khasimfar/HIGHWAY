package com.example.ui.modules

import android.Manifest
import android.app.DatePickerDialog
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.data.AttendanceRecord
import com.example.data.LeaveRequest
import com.example.data.StaffSalaryDefaults
import com.example.data.UserProfile
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object StaffPhotoStore {
    private const val PREFS = "highway_eye_staff_photos"
    private const val KEY_BIOMETRIC_PREFIX = "bio_enabled_"
    private const val KEY_STAFF_PHOTO_PREFIX = "staff_photo_"
    private const val KEY_LAST_ATT_PHOTO_PREFIX = "last_att_photo_"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isBiometricEnabled(context: Context, userId: String): Boolean {
        if (userId.isBlank()) return true
        return prefs(context).getBoolean("$KEY_BIOMETRIC_PREFIX$userId", true)
    }

    fun setBiometricEnabled(context: Context, userId: String, enabled: Boolean) {
        if (userId.isBlank()) return
        prefs(context).edit().putBoolean("$KEY_BIOMETRIC_PREFIX$userId", enabled).apply()
    }

    fun getStaffPhotoPath(context: Context, userId: String): String? {
        if (userId.isBlank()) return null
        val path = prefs(context).getString("$KEY_STAFF_PHOTO_PREFIX$userId", null) ?: return null
        return path.takeIf { File(it).exists() }
    }

    fun saveStaffPhotoFromUri(context: Context, userId: String, uri: Uri): String? {
        if (userId.isBlank()) return null
        return runCatching {
            val dir = File(context.filesDir, "staff_photos").apply { mkdirs() }
            val dest = File(dir, "ref_${userId}_${System.currentTimeMillis()}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            deleteOldStaffPhoto(context, userId)
            prefs(context).edit().putString("$KEY_STAFF_PHOTO_PREFIX$userId", dest.absolutePath).apply()
            dest.absolutePath
        }.getOrNull()
    }

    fun saveStaffPhotoFromPath(context: Context, userId: String, sourcePath: String): String? {
        if (userId.isBlank() || sourcePath.isBlank()) return null
        return runCatching {
            val src = File(sourcePath)
            if (!src.exists()) return null
            val dir = File(context.filesDir, "staff_photos").apply { mkdirs() }
            val dest = File(dir, "ref_${userId}_${System.currentTimeMillis()}.jpg")
            src.copyTo(dest, overwrite = true)
            deleteOldStaffPhoto(context, userId)
            prefs(context).edit().putString("$KEY_STAFF_PHOTO_PREFIX$userId", dest.absolutePath).apply()
            dest.absolutePath
        }.getOrNull()
    }

    fun clearStaffPhoto(context: Context, userId: String) {
        if (userId.isBlank()) return
        deleteOldStaffPhoto(context, userId)
        prefs(context).edit().remove("$KEY_STAFF_PHOTO_PREFIX$userId").apply()
    }

    private fun deleteOldStaffPhoto(context: Context, userId: String) {
        val oldPath = prefs(context).getString("$KEY_STAFF_PHOTO_PREFIX$userId", null)
        if (!oldPath.isNullOrBlank()) {
            runCatching { File(oldPath).delete() }
        }
    }

    fun getLastAttendancePhotoPath(context: Context, userId: String): String? {
        if (userId.isBlank()) return null
        val path = prefs(context).getString("$KEY_LAST_ATT_PHOTO_PREFIX$userId", null) ?: return null
        return path.takeIf { File(it).exists() }
    }

    fun saveLastAttendancePhotoPath(context: Context, userId: String, path: String) {
        if (userId.isBlank() || path.isBlank()) return
        prefs(context).edit().putString("$KEY_LAST_ATT_PHOTO_PREFIX$userId", path).apply()
    }
}

enum class BiometricAvailability {
    AVAILABLE,
    NONE_ENROLLED,
    UNAVAILABLE
}

object BiometricAttendanceHelper {
    fun findFragmentActivity(context: Context): FragmentActivity? {
        var ctx: Context? = context
        while (ctx is ContextWrapper) {
            if (ctx is FragmentActivity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    private fun allowedAuthenticators(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }

    fun checkAvailability(context: Context): BiometricAvailability {
        val bm = BiometricManager.from(context)
        return when (bm.canAuthenticate(allowedAuthenticators())) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricAvailability.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricAvailability.NONE_ENROLLED
            else -> BiometricAvailability.UNAVAILABLE
        }
    }

    fun authenticateForAttendance(
        context: Context,
        title: String = "Biometric Attendance Verification",
        subtitle: String = "Verify fingerprint, face, or device lock to mark attendance",
        onSuccess: (verificationNote: String) -> Unit,
        onError: (message: String) -> Unit
    ) {
        val activity = findFragmentActivity(context)
        if (activity == null) {
            onError("Biometric prompt requires an active screen context.")
            return
        }
        val availability = checkAvailability(context)
        if (availability != BiometricAvailability.AVAILABLE) {
            val msg = when (availability) {
                BiometricAvailability.NONE_ENROLLED -> "No fingerprint/face or screen lock enrolled in device Settings."
                else -> "Biometric hardware is unavailable on this device."
            }
            onError(msg)
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
                val method = when (result.authenticationType) {
                    BiometricPrompt.AUTHENTICATION_RESULT_TYPE_BIOMETRIC -> "Biometric"
                    BiometricPrompt.AUTHENTICATION_RESULT_TYPE_DEVICE_CREDENTIAL -> "Device Lock"
                    else -> "Biometric"
                }
                onSuccess("$method verified at $stamp")
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onError(errString.toString().ifBlank { "Biometric authentication cancelled." })
            }

            override fun onAuthenticationFailed() {
                // Keep dialog open so user can retry fingerprint/face
            }
        }

        val promptInfoBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setConfirmationRequired(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            promptInfoBuilder.setAllowedAuthenticators(allowedAuthenticators())
        } else {
            promptInfoBuilder
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                .setNegativeButtonText("Cancel")
        }

        runCatching {
            BiometricPrompt(activity, executor, callback).authenticate(promptInfoBuilder.build())
        }.onFailure { err ->
            onError(err.message ?: "Unable to launch biometric verification.")
        }
    }
}

data class StaffDailyAttendanceSummary(
    val staff: UserProfile,
    val effectiveStatus: String, // PRESENT, HALF_DAY, ABSENT, LEAVE, PENDING_BEFORE_CUTOFF
    val displayLabel: String,
    val record: AttendanceRecord?,
    val hasCheckInRecord: Boolean,
    val isLateAfterCutoff: Boolean
)

fun resolveAllStaffAttendanceForDate(
    staffUsers: List<UserProfile>,
    dateKey: String,
    records: List<AttendanceRecord>,
    leaves: List<LeaveRequest>,
    todayKey: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
    currentHourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
): List<StaffDailyAttendanceSummary> {
    return staffUsers.map { staff ->
        val dayRecords = records.filter {
            it.userId == staff.userId && it.dateKey == dateKey && !it.mockLocationFlagged
        }
        val adminOverride = dayRecords
            .filter { it.geofenceStatus == "ADMIN_MARKED" }
            .maxByOrNull { maxOf(it.approvedAtMs, (it.updatedAt?.seconds ?: 0L) * 1000L, it.checkInTimeMs) }
        val latestRecord = adminOverride ?: dayRecords.maxByOrNull {
            maxOf(it.lastTelemetryAtMs, it.checkOutTimeMs, it.checkInTimeMs)
        }
        val hasOnTimePresent = dayRecords.any {
            (it.status == "CHECKED_IN" || it.status == "CHECKED_OUT") && !StaffSalaryDefaults.isLateAfterCutoff(it)
        }
        val hasLateCheckIn = dayRecords.any {
            (it.status == "CHECKED_IN" || it.status == "CHECKED_OUT") && StaffSalaryDefaults.isLateAfterCutoff(it)
        }
        val hasHalf = dayRecords.any { it.status == "HALF_DAY" }
        val hasMarkedAbsent = dayRecords.any { it.status == "ABSENT" }
        val hasApprovedLeave = leaves.any {
            it.userId == staff.userId && it.status == "APPROVED" && dateKey >= it.startDate && dateKey <= it.endDate
        }

        val (effective, label) = when {
            adminOverride != null -> when (adminOverride.status) {
                "CHECKED_IN", "CHECKED_OUT" -> "PRESENT" to "PRESENT (Admin)"
                "HALF_DAY" -> "HALF_DAY" to "HALF DAY (Admin)"
                else -> "ABSENT" to "ABSENT (Admin)"
            }
            hasOnTimePresent -> "PRESENT" to "PRESENT"
            hasHalf -> "HALF_DAY" to "HALF DAY"
            hasApprovedLeave -> "LEAVE" to "LEAVE"
            hasMarkedAbsent -> "ABSENT" to "ABSENT"
            hasLateCheckIn -> "ABSENT" to "ABSENT (Late ≥13:00)"
            dateKey < todayKey -> "ABSENT" to "ABSENT (No Check-In)"
            dateKey == todayKey && currentHourOfDay >= StaffSalaryDefaults.CHECK_IN_CUTOFF_HOUR ->
                "ABSENT" to "ABSENT (Missed 13:00)"
            dateKey == todayKey -> "PENDING_BEFORE_CUTOFF" to "NOT CHECKED IN"
            else -> "PENDING_BEFORE_CUTOFF" to "UPCOMING"
        }

        StaffDailyAttendanceSummary(
            staff = staff,
            effectiveStatus = effective,
            displayLabel = label,
            record = latestRecord,
            hasCheckInRecord = dayRecords.isNotEmpty(),
            isLateAfterCutoff = hasLateCheckIn
        )
    }
}

@Composable
fun AutoCaptureAttendanceDialog(
    title: String,
    referencePhotoPath: String?,
    staffName: String,
    onDismiss: () -> Unit,
    onCapturedAndMark: (photoPath: String?, verificationNote: String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var activeCameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var cameraReady by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var isCapturing by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(2) }
    var autoCaptureTriggered by remember { mutableStateOf(false) }
    val latestOnCapturedAndMark by rememberUpdatedState(onCapturedAndMark)

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeCameraProvider?.unbindAll() }
        }
    }

    fun triggerCapture() {
        if (isCapturing || autoCaptureTriggered) return
        val capture = imageCapture
        if (!hasCameraPermission || capture == null) {
            autoCaptureTriggered = true
            val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            latestOnCapturedAndMark(null, "Auto-attendance verified (no camera) at $stamp")
            return
        }
        autoCaptureTriggered = true
        isCapturing = true
        val dir = File(context.filesDir, "attendance_photos").apply { mkdirs() }
        val file = File(dir, "auto_att_${System.currentTimeMillis()}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(file).build()
        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    isCapturing = false
                    val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
                    latestOnCapturedAndMark(file.absolutePath, "Auto-captured photo at $stamp")
                }

                override fun onError(exception: ImageCaptureException) {
                    isCapturing = false
                    autoCaptureTriggered = false
                    cameraError = exception.message ?: "Auto-capture failed. Tap Capture Now."
                }
            }
        )
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Automatically capture photo and mark attendance 2 seconds after camera preview becomes ready
    LaunchedEffect(cameraReady, hasCameraPermission) {
        if (cameraReady && hasCameraPermission && !autoCaptureTriggered) {
            countdown = 2
            delay(1_000L)
            countdown = 1
            delay(1_000L)
            countdown = 0
            triggerCapture()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!referencePhotoPath.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AsyncImage(
                            model = File(referencePhotoPath),
                            contentDescription = "Registered staff photo for $staffName",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .border(2.dp, IndianGreen, CircleShape)
                        )
                        Column {
                            Text(
                                text = "Registered Staff Photo: $staffName",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = NavyBlue
                            )
                            Text(
                                text = "Camera will auto-capture and mark attendance",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (hasCameraPermission) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(NavyBlue),
                        contentAlignment = Alignment.Center
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                val previewView = PreviewView(ctx)
                                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                                cameraProviderFuture.addListener({
                                    try {
                                        val cameraProvider = cameraProviderFuture.get()
                                        activeCameraProvider = cameraProvider
                                        val preview = Preview.Builder().build().also {
                                            it.surfaceProvider = previewView.surfaceProvider
                                        }
                                        val capture = ImageCapture.Builder()
                                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                            .build()
                                        val selector = if (cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                                            CameraSelector.DEFAULT_FRONT_CAMERA
                                        } else {
                                            CameraSelector.DEFAULT_BACK_CAMERA
                                        }
                                        cameraProvider.unbindAll()
                                        cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                                        imageCapture = capture
                                        cameraReady = true
                                        cameraError = null
                                    } catch (_: Exception) {
                                        cameraError = "Camera preview unavailable on this device. Tap below to mark attendance."
                                    }
                                }, ContextCompat.getMainExecutor(ctx))
                                previewView
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        Surface(
                            color = IndianWhite.copy(alpha = 0.9f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = when {
                                    isCapturing -> "Capturing photo & marking attendance..."
                                    cameraReady && countdown > 0 -> "Auto-capturing in ${countdown}s — look at camera"
                                    cameraReady -> "Taking photo..."
                                    else -> "Preparing front camera..."
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = NavyBlue,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                    cameraError?.let { err ->
                        Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Text(
                        "Camera permission is required for auto-capture attendance photo. Grant permission or mark attendance directly below.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Grant Camera Permission")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { triggerCapture() },
                enabled = !isCapturing,
                colors = ButtonDefaults.buttonColors(containerColor = IndianGreen),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("auto_capture_now_button")
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (hasCameraPermission && cameraReady) "Capture & Mark Now" else "Mark Attendance")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun AdminAllStaffAttendanceEditorCard(
    staffUsers: List<UserProfile>,
    records: List<AttendanceRecord>,
    leaves: List<LeaveRequest>,
    selectedDateKey: String,
    onChangeDateKey: (String) -> Unit,
    isSubmitting: Boolean,
    onAdminMarkAttendanceForDate: (UserProfile, String, String, String) -> Unit,
    onPhotoUpdated: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val todayKey = remember { dateFmt.format(Date()) }
    var photoVersion by remember { mutableIntStateOf(0) }
    var photoTargetStaff by remember { mutableStateOf<UserProfile?>(null) }
    var cameraCaptureStaff by remember { mutableStateOf<UserProfile?>(null) }
    var confirmMarkAbsentAll by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val target = photoTargetStaff
        if (uri != null && target != null) {
            val saved = StaffPhotoStore.saveStaffPhotoFromUri(context, target.userId, uri)
            if (saved != null) {
                photoVersion += 1
                onPhotoUpdated("Staff photo saved for ${target.name}.")
            } else {
                onPhotoUpdated("Unable to save photo for ${target.name}.")
            }
        }
        photoTargetStaff = null
    }

    val summaries = remember(staffUsers, selectedDateKey, records, leaves, todayKey) {
        resolveAllStaffAttendanceForDate(
            staffUsers = staffUsers,
            dateKey = selectedDateKey,
            records = records,
            leaves = leaves,
            todayKey = todayKey
        )
    }

    val presentCount = summaries.count { it.effectiveStatus == "PRESENT" }
    val halfDayCount = summaries.count { it.effectiveStatus == "HALF_DAY" }
    val absentOrUnchecked = summaries.count {
        it.effectiveStatus == "ABSENT" || it.effectiveStatus == "PENDING_BEFORE_CUTOFF"
    }
    val uncheckedStaff = summaries.filter {
        !it.hasCheckInRecord && it.effectiveStatus != "LEAVE" && it.effectiveStatus != "PRESENT" && it.effectiveStatus != "HALF_DAY"
    }

    fun shiftDate(deltaDays: Int) {
        val cal = Calendar.getInstance()
        val parsed = runCatching { dateFmt.parse(selectedDateKey) }.getOrNull()
        if (parsed != null) cal.time = parsed
        cal.add(Calendar.DAY_OF_MONTH, deltaDays)
        onChangeDateKey(dateFmt.format(cal.time))
    }

    fun openDatePicker() {
        val cal = Calendar.getInstance()
        val parsed = runCatching { dateFmt.parse(selectedDateKey) }.getOrNull()
        if (parsed != null) cal.time = parsed
        DatePickerDialog(
            context,
            { _, year, month, day ->
                val picked = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day)
                onChangeDateKey(picked)
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    cameraCaptureStaff?.let { target ->
        CameraXPhotoCaptureDialog(
            title = "Add Staff Photo (${target.name})",
            subtitle = "Capture a clear face photo for ${target.name} attendance verification.",
            filePrefix = "staff_${target.employeeId.ifBlank { target.userId.take(6) }}",
            onDismiss = { cameraCaptureStaff = null },
            onCaptured = { path ->
                val saved = StaffPhotoStore.saveStaffPhotoFromPath(context, target.userId, path)
                photoVersion += 1
                onPhotoUpdated(
                    if (saved != null) "Staff photo captured for ${target.name}."
                    else "Could not save captured photo."
                )
                cameraCaptureStaff = null
            }
        )
    }

    photoTargetStaff?.let { target ->
        val hasPhoto = remember(target.userId, photoVersion) {
            StaffPhotoStore.getStaffPhotoPath(context, target.userId) != null
        }
        AlertDialog(
            onDismissRequest = { photoTargetStaff = null },
            title = { Text("Manage Staff Photo (${target.name})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Add a reference photo using the Camera or Photo Picker (no storage permission needed).",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = {
                            val chosen = target
                            photoTargetStaff = null
                            cameraCaptureStaff = chosen
                        },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                            .testTag("staff_photo_camera_option")
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Take Photo with Camera")
                    }
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                            .testTag("staff_photo_gallery_option")
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Choose Photo (Photo Picker)")
                    }
                    if (hasPhoto) {
                        TextButton(
                            onClick = {
                                StaffPhotoStore.clearStaffPhoto(context, target.userId)
                                photoVersion += 1
                                onPhotoUpdated("Removed reference photo for ${target.name}.")
                                photoTargetStaff = null
                            },
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Remove Saved Photo", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { photoTargetStaff = null },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text("Close") }
            }
        )
    }

    if (confirmMarkAbsentAll) {
        AlertDialog(
            onDismissRequest = { confirmMarkAbsentAll = false },
            title = { Text("Mark Unchecked Staff Absent?") },
            text = {
                Text(
                    "Mark ${uncheckedStaff.size} staff member(s) who did not check in on $selectedDateKey as ABSENT?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        uncheckedStaff.forEach { entry ->
                            onAdminMarkAttendanceForDate(
                                entry.staff,
                                selectedDateKey,
                                "ABSENT",
                                "Did not check in — marked Absent by Admin"
                            )
                        }
                        confirmMarkAbsentAll = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        .testTag("confirm_mark_all_absent_button")
                ) { Text("Mark Absent") }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmMarkAbsentAll = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text("Cancel") }
            }
        )
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .testTag("admin_all_staff_attendance_editor_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "All Staff Attendance & Photo Roster",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue
                    )
                    Text(
                        text = "Edit previous/today attendance, mark non-check-ins absent & manage staff photos",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Date selector row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = { shiftDate(-1) },
                    modifier = Modifier.testTag("editor_prev_date_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous day")
                }
                OutlinedButton(
                    onClick = { openDatePicker() },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("editor_date_picker_button")
                ) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (selectedDateKey == todayKey) "$selectedDateKey (Today)" else selectedDateKey,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = { shiftDate(1) },
                    modifier = Modifier.testTag("editor_next_date_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next day")
                }
            }

            // Summary KPI chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AssistChip(
                    onClick = {},
                    label = { Text("Total: ${summaries.size}") },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                )
                AssistChip(
                    onClick = {},
                    label = { Text("Present: $presentCount", color = IndianGreen) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                )
                AssistChip(
                    onClick = {},
                    label = { Text("Half: $halfDayCount", color = Saffron) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                )
                AssistChip(
                    onClick = {},
                    label = { Text("Absent/Unchecked: $absentOrUnchecked", color = MaterialTheme.colorScheme.error) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                )
            }

            if (uncheckedStaff.isNotEmpty()) {
                Button(
                    onClick = { confirmMarkAbsentAll = true },
                    enabled = !isSubmitting,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("mark_all_unchecked_absent_button")
                ) {
                    Icon(Icons.Default.PersonOff, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Mark All Unchecked Absent (${uncheckedStaff.size})")
                }
            }

            if (summaries.isEmpty()) {
                Text(
                    text = "No staff members registered yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                summaries.forEach { entry ->
                    val staff = entry.staff
                    val photoPath = remember(staff.userId, photoVersion) {
                        StaffPhotoStore.getStaffPhotoPath(context, staff.userId)
                    }
                    val statusBg = when (entry.effectiveStatus) {
                        "PRESENT" -> IndianGreenContainer
                        "HALF_DAY" -> SaffronContainer
                        "LEAVE" -> NavyContainer
                        "ABSENT" -> StatusRedContainer
                        else -> SurfaceVariantLight
                    }
                    val statusFg = when (entry.effectiveStatus) {
                        "PRESENT" -> OnIndianGreenContainer
                        "HALF_DAY" -> OnSaffronContainer
                        "LEAVE" -> OnNavyContainer
                        "ABSENT" -> StatusRed
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("staff_attendance_row_${staff.userId}")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(NavyContainer)
                                        .border(1.5.dp, if (photoPath != null) IndianGreen else NavyBlue.copy(alpha = 0.3f), CircleShape)
                                        .clickable { photoTargetStaff = staff }
                                        .testTag("staff_photo_button_${staff.userId}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (photoPath != null) {
                                        AsyncImage(
                                            model = File(photoPath),
                                            contentDescription = "Photo of ${staff.name}",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Text(
                                            text = staff.name.take(2).uppercase(Locale.US),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = NavyBlue
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${staff.name} (${staff.employeeId.ifBlank { "EMP" }})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (photoPath != null) "Photo saved • Tap photo to edit" else "No photo • Tap circle to add",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = statusBg
                                ) {
                                    Text(
                                        text = entry.displayLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = statusFg,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        onAdminMarkAttendanceForDate(
                                            staff,
                                            selectedDateKey,
                                            "CHECKED_OUT",
                                            "Edited Present by Admin on $selectedDateKey"
                                        )
                                    },
                                    enabled = !isSubmitting,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("staff_att_present_${staff.userId}")
                                ) {
                                    Text("Present", color = IndianGreen, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        onAdminMarkAttendanceForDate(
                                            staff,
                                            selectedDateKey,
                                            "HALF_DAY",
                                            "Edited Half Day by Admin on $selectedDateKey"
                                        )
                                    },
                                    enabled = !isSubmitting,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("staff_att_half_${staff.userId}")
                                ) {
                                    Text("Half", color = Saffron, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        onAdminMarkAttendanceForDate(
                                            staff,
                                            selectedDateKey,
                                            "ABSENT",
                                            "Marked Absent by Admin on $selectedDateKey"
                                        )
                                    },
                                    enabled = !isSubmitting,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("staff_att_absent_${staff.userId}")
                                ) {
                                    Text("Absent", color = MaterialTheme.colorScheme.error, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
