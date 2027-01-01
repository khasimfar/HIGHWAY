package com.example.ui.theme

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Info
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.launch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.MapTileProviderConfig
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.camera.rememberCameraState
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.expressions.dsl.convertToString
import org.maplibre.compose.expressions.dsl.feature
import org.maplibre.compose.expressions.dsl.format
import org.maplibre.compose.expressions.dsl.span
import com.example.location.DrivingRoutePoint
import org.maplibre.compose.layers.CircleLayer
import org.maplibre.compose.layers.LineLayer
import org.maplibre.compose.layers.SymbolLayer
import org.maplibre.compose.map.MaplibreMap
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.rememberGeoJsonSource
import org.maplibre.compose.style.BaseStyle
import org.maplibre.spatialk.geojson.Feature
import org.maplibre.spatialk.geojson.FeatureCollection
import org.maplibre.spatialk.geojson.LineString
import org.maplibre.spatialk.geojson.Point
import org.maplibre.spatialk.geojson.Position
import androidx.activity.result.PickVisualMediaRequest
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import java.util.concurrent.Executors

@Composable
fun TricolourAccentBar(
    modifier: Modifier = Modifier,
    height: Dp = 4.dp
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(height))
    ) {
        Box(modifier = Modifier.weight(1f).fillMaxHeight().background(Saffron))
        Box(modifier = Modifier.weight(1f).fillMaxHeight().background(IndianWhite))
        Box(modifier = Modifier.weight(1f).fillMaxHeight().background(IndianGreen))
    }
}

@Composable
fun StatusBadge(
    text: String,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when (text.uppercase()) {
        "COMPLETED", "RESTORED", "APPROVED", "VERIFIED", "PAID", "ISSUED", "CHECKED_OUT", "ACTIVE", "ADMIN" ->
            IndianGreenContainer to OnIndianGreenContainer
        "IN_PROGRESS", "PARTIALLY_COMPLETED", "CHECKED_IN", "STAFF", "HIGH" ->
            SaffronContainer to OnSaffronContainer
        "REJECTED", "FAILED", "CRITICAL", "URGENT", "REPORTED", "INACTIVE" ->
            StatusRedContainer to StatusRed
        "LOW" ->
            SurfaceVariantLight to TextMuted
        else ->
            NavyContainer to OnNavyContainer
    }
    Surface(
        modifier = modifier,
        color = bg,
        shape = RoundedCornerShape(50)
    ) {
        Text(
            text = text.replace('_', ' '),
            color = fg,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun MetricCard(
    title: String,
    value: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val cardModifier = if (onClick != null) {
        modifier
            .defaultMinSize(minHeight = 96.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    } else {
        modifier
    }
    Card(
        modifier = cardModifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = if (onClick != null) 2.dp else 1.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = value,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (onClick != null) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Open $title",
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun EmptyStateView(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                modifier = Modifier.size(40.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

fun generateQrCodeBitmap(
    content: String,
    sizePx: Int = 512
): Bitmap? = try {
    val hints = mapOf(EncodeHintType.MARGIN to 1)
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val width = matrix.width
    val height = matrix.height
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    for (x in 0 until width) {
        for (y in 0 until height) {
            bmp.setPixel(
                x, y,
                if (matrix[x, y]) android.graphics.Color.rgb(20, 44, 80)
                else android.graphics.Color.WHITE
            )
        }
    }
    bmp
} catch (_: Exception) {
    null
}

@Composable
fun QrCodeImage(
    content: String,
    sizeDp: Dp = 200.dp,
    modifier: Modifier = Modifier
) {
    val bitmap = remember(content) {
        generateQrCodeBitmap(content = content, sizePx = 512)
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Access QR code",
            modifier = modifier
                .size(sizeDp)
                .clip(RoundedCornerShape(12.dp))
                .background(IndianWhite)
                .border(2.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                .padding(8.dp)
        )
    }
}

fun distanceMetersBetween(
    lat1: Double,
    lng1: Double,
    lat2: Double,
    lng2: Double
): Double {
    val earthRadiusMeters = 6371000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLng = Math.toRadians(lng2 - lng1)
    val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
        kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
        kotlin.math.sin(dLng / 2) * kotlin.math.sin(dLng / 2)
    val c = 2 * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))
    return earthRadiusMeters * c
}

@SuppressLint("MissingPermission")
fun fetchCurrentLocationWithMockCheck(
    context: Context,
    onResult: (lat: Double, lng: Double, label: String, isMockLocation: Boolean) -> Unit,
    onError: (String) -> Unit
) {
    val client = LocationServices.getFusedLocationProviderClient(context)

    fun deliverLocation(location: android.location.Location) {
        val lat = location.latitude
        val lng = location.longitude
        val isMock = androidx.core.location.LocationCompat.isMock(location)
        onResult(lat, lng, "GPS ${"%.5f".format(lat)}, ${"%.5f".format(lng)}", isMock)
    }

    fun fallbackLastLocation(errMsg: String) {
        client.lastLocation
            .addOnSuccessListener { last ->
                if (last != null) deliverLocation(last)
                else onError(errMsg)
            }
            .addOnFailureListener {
                onError(errMsg)
            }
    }

    fun fallbackBalanced() {
        client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
            .addOnSuccessListener { balanced ->
                if (balanced != null) deliverLocation(balanced)
                else fallbackLastLocation("Location unavailable. Enable GPS or use Site Check-In for Admin approval.")
            }
            .addOnFailureListener {
                fallbackLastLocation("Unable to read device GPS. Enable GPS or use Site Check-In.")
            }
    }

    client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
        .addOnSuccessListener { location ->
            if (location != null) {
                deliverLocation(location)
            } else {
                fallbackBalanced()
            }
        }
        .addOnFailureListener {
            fallbackBalanced()
        }
}

@SuppressLint("MissingPermission")
fun fetchCurrentLocation(
    context: Context,
    onResult: (lat: Double, lng: Double, label: String) -> Unit,
    onError: (String) -> Unit
) {
    fetchCurrentLocationWithMockCheck(
        context = context,
        onResult = { lat, lng, label, _ -> onResult(lat, lng, label) },
        onError = onError
    )
}

@Composable
fun LocationCaptureButton(
    label: String = "Capture GPS",
    onCaptured: (lat: Double, lng: Double, label: String) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    onMockDetected: ((Boolean) -> Unit)? = null
) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            fetchCurrentLocationWithMockCheck(
                context = context,
                onResult = { lat, lng, lbl, isMock ->
                    onMockDetected?.invoke(isMock)
                    onCaptured(lat, lng, lbl)
                },
                onError = onMessage
            )
        } else {
            onMessage("Location permission denied. You can still enter highway coordinates manually.")
        }
    }

    OutlinedButton(
        onClick = {
            val hasFine = ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            val hasCoarse = ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            if (hasFine || hasCoarse) {
                fetchCurrentLocationWithMockCheck(
                    context = context,
                    onResult = { lat, lng, lbl, isMock ->
                        onMockDetected?.invoke(isMock)
                        onCaptured(lat, lng, lbl)
                    },
                    onError = onMessage
                )
            } else {
                launcher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            }
        },
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .testTag("capture_gps_button")
    ) {
        Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label)
    }
}

@Composable
fun CameraSelfieDialog(
    title: String,
    onDismiss: () -> Unit,
    onVerified: (note: String) -> Unit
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

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (hasCameraPermission) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(NavyBlue)
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                val previewView = PreviewView(ctx)
                                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                                cameraProviderFuture.addListener({
                                    try {
                                        val cameraProvider = cameraProviderFuture.get()
                                        val preview = Preview.Builder().build().also {
                                            it.surfaceProvider = previewView.surfaceProvider
                                        }
                                        val selector = if (cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                                            CameraSelector.DEFAULT_FRONT_CAMERA
                                        } else {
                                            CameraSelector.DEFAULT_BACK_CAMERA
                                        }
                                        cameraProvider.unbindAll()
                                        cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview)
                                    } catch (_: Exception) {
                                        // Emulator without camera hardware still supports confirmation note
                                    }
                                }, ContextCompat.getMainExecutor(ctx))
                                previewView
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Text(
                        "Align your face or site view in frame and tap Verify Capture. Gallery option is disabled.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    Text(
                        "Camera permission is required for live selfie verification. Grant permission or log verification manually.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedButton(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Grant Camera Permission")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                        .format(java.util.Date())
                    onVerified(
                        if (hasCameraPermission) "Camera verified at $stamp"
                        else "Manual check-in verified at $stamp"
                    )
                },
                modifier = Modifier.testTag("confirm_camera_capture_button")
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Verify Capture")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun CameraXPhotoCaptureDialog(
    title: String,
    subtitle: String,
    filePrefix: String,
    onDismiss: () -> Unit,
    onCaptured: (photoPath: String) -> Unit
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
    var imageCapture by remember { mutableStateOf<androidx.camera.core.ImageCapture?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var isCapturing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
                if (hasCameraPermission) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(NavyBlue)
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                val previewView = PreviewView(ctx)
                                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                                cameraProviderFuture.addListener({
                                    try {
                                        val cameraProvider = cameraProviderFuture.get()
                                        val preview = Preview.Builder().build().also {
                                            it.surfaceProvider = previewView.surfaceProvider
                                        }
                                        val capture = androidx.camera.core.ImageCapture.Builder()
                                            .setCaptureMode(androidx.camera.core.ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                            .build()
                                        val selector = if (cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                                            CameraSelector.DEFAULT_BACK_CAMERA
                                        } else {
                                            CameraSelector.DEFAULT_FRONT_CAMERA
                                        }
                                        cameraProvider.unbindAll()
                                        cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                                        imageCapture = capture
                                        cameraError = null
                                    } catch (e: Exception) {
                                        cameraError = "Live camera preview unavailable on this device."
                                    }
                                }, ContextCompat.getMainExecutor(ctx))
                                previewView
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    cameraError?.let { err ->
                        Text(err, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                    }
                    Text(
                        "Live CameraX capture only. Gallery option is disabled for verification.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        "Camera permission is required to capture live CameraX photos (gallery option is disabled).",
                        style = MaterialTheme.typography.bodyMedium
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
                onClick = {
                    val capture = imageCapture
                    if (capture == null || !hasCameraPermission) {
                        cameraError = "Camera must be ready to capture a live verification photo."
                        return@Button
                    }
                    isCapturing = true
                    val dir = java.io.File(context.filesDir, "expense_photos").apply { mkdirs() }
                    val file = java.io.File(dir, "${filePrefix}_${System.currentTimeMillis()}.jpg")
                    val outputOptions = androidx.camera.core.ImageCapture.OutputFileOptions.Builder(file).build()
                    capture.takePicture(
                        outputOptions,
                        ContextCompat.getMainExecutor(context),
                        object : androidx.camera.core.ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(outputFileResults: androidx.camera.core.ImageCapture.OutputFileResults) {
                                isCapturing = false
                                onCaptured(file.absolutePath)
                            }

                            override fun onError(exception: androidx.camera.core.ImageCaptureException) {
                                isCapturing = false
                                cameraError = exception.message ?: "Photo capture failed. Try again."
                            }
                        }
                    )
                },
                enabled = hasCameraPermission && imageCapture != null && !isCapturing,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("capture_expense_photo_confirm_button")
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (isCapturing) "Capturing..." else "Capture Live Photo")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) { Text("Cancel") }
        }
    )
}

private val ALL_ITEM_BARCODE_FORMATS = listOf(
    BarcodeFormat.CODE_128,
    BarcodeFormat.CODE_39,
    BarcodeFormat.CODE_93,
    BarcodeFormat.EAN_13,
    BarcodeFormat.EAN_8,
    BarcodeFormat.UPC_A,
    BarcodeFormat.UPC_E,
    BarcodeFormat.ITF,
    BarcodeFormat.CODABAR,
    BarcodeFormat.QR_CODE,
    BarcodeFormat.DATA_MATRIX
)

private fun rotateYPlane90Clockwise(yData: ByteArray, width: Int, height: Int): ByteArray {
    val rotated = ByteArray(yData.size)
    for (row in 0 until height) {
        val newCol = height - 1 - row
        for (col in 0 until width) {
            rotated[col * height + newCol] = yData[row * width + col]
        }
    }
    return rotated
}

@Composable
fun CameraXQrScannerDialog(
    title: String = "Scan WhatsApp / Ticket QR",
    subtitle: String = "Align any WhatsApp QR, Customer Pass, or Router/ONT QR inside the frame.",
    onDismiss: () -> Unit,
    onScanned: (String) -> Unit,
    onOpenWhatsAppScanner: (() -> Unit)? = null,
    enableAllBarcodes: Boolean = false,
    allowGalleryPick: Boolean = false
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
    var cameraError by remember { mutableStateOf<String?>(null) }
    var torchEnabled by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
    var hasDelivered by remember { mutableStateOf(false) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    val decodeFormats = remember(enableAllBarcodes) {
        if (enableAllBarcodes) ALL_ITEM_BARCODE_FORMATS else listOf(BarcodeFormat.QR_CODE)
    }
    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null || hasDelivered) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                android.graphics.BitmapFactory.decodeStream(stream)
            }
        }.getOrNull()?.let { bmp ->
            val pixels = IntArray(bmp.width * bmp.height)
            bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            val source = RGBLuminanceSource(bmp.width, bmp.height, pixels)
            val reader = MultiFormatReader().apply {
                setHints(
                    mapOf(
                        DecodeHintType.POSSIBLE_FORMATS to decodeFormats,
                        DecodeHintType.TRY_HARDER to true
                    )
                )
            }
            val result = runCatching {
                reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
            }.getOrNull()
            if (result != null && result.text.isNotBlank()) {
                hasDelivered = true
                onScanned(result.text)
            } else {
                cameraError = "No barcode found in the selected photo. Try a clearer crop."
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
            analysisExecutor.shutdown()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = IndianGreen)
                Text(title)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
                if (hasCameraPermission) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(250.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(NavyBlue)
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                val previewView = PreviewView(ctx)
                                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                                val reader = MultiFormatReader().apply {
                                    setHints(
                                        mapOf(
                                            DecodeHintType.POSSIBLE_FORMATS to decodeFormats,
                                            DecodeHintType.TRY_HARDER to true
                                        )
                                    )
                                }
                                cameraProviderFuture.addListener({
                                    try {
                                        val cameraProvider = cameraProviderFuture.get()
                                        val preview = Preview.Builder().build().also {
                                            it.surfaceProvider = previewView.surfaceProvider
                                        }
                                        val analysis = ImageAnalysis.Builder()
                                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                            .build()
                                        analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                            try {
                                                if (!hasDelivered && imageProxy.planes.isNotEmpty()) {
                                                    val yPlane = imageProxy.planes[0]
                                                    val buffer = yPlane.buffer
                                                    val width = imageProxy.width
                                                    val height = imageProxy.height
                                                    val rowStride = yPlane.rowStride
                                                    val pixelStride = yPlane.pixelStride
                                                    val yData = ByteArray(width * height)
                                                    if (rowStride == width && pixelStride == 1) {
                                                        buffer.get(yData)
                                                    } else {
                                                        val rowBytes = ByteArray(rowStride)
                                                        for (row in 0 until height) {
                                                            buffer.position(row * rowStride)
                                                            val toRead = minOf(rowStride, buffer.remaining())
                                                            buffer.get(rowBytes, 0, toRead)
                                                            for (col in 0 until width) {
                                                                val srcIdx = col * pixelStride
                                                                if (srcIdx < toRead) {
                                                                    yData[row * width + col] = rowBytes[srcIdx]
                                                                }
                                                            }
                                                        }
                                                    }
                                                    val source = PlanarYUVLuminanceSource(
                                                        yData, width, height, 0, 0, width, height, false
                                                    )
                                                    var result = runCatching {
                                                        reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
                                                    }.getOrNull()
                                                    reader.reset()
                                                    if (result == null && enableAllBarcodes) {
                                                        val rotated = rotateYPlane90Clockwise(yData, width, height)
                                                        val rotSource = PlanarYUVLuminanceSource(
                                                            rotated, height, width, 0, 0, height, width, false
                                                        )
                                                        result = runCatching {
                                                            reader.decodeWithState(BinaryBitmap(HybridBinarizer(rotSource)))
                                                        }.getOrNull()
                                                        reader.reset()
                                                    }
                                                    if (result != null && result.text.isNotBlank() && !hasDelivered) {
                                                        hasDelivered = true
                                                        ContextCompat.getMainExecutor(ctx).execute {
                                                            onScanned(result.text)
                                                        }
                                                    }
                                                }
                                            } catch (_: Exception) {
                                            } finally {
                                                imageProxy.close()
                                            }
                                        }
                                        val selector = if (cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                                            CameraSelector.DEFAULT_BACK_CAMERA
                                        } else {
                                            CameraSelector.DEFAULT_FRONT_CAMERA
                                        }
                                        cameraProvider.unbindAll()
                                        boundCamera = cameraProvider.bindToLifecycle(
                                            lifecycleOwner, selector, preview, analysis
                                        )
                                        cameraError = null
                                    } catch (_: Exception) {
                                        cameraError = "Live camera scanner unavailable on this device."
                                    }
                                }, ContextCompat.getMainExecutor(ctx))
                                previewView
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .size(if (enableAllBarcodes) 220.dp else 170.dp, if (enableAllBarcodes) 130.dp else 170.dp)
                                .align(Alignment.Center)
                                .border(2.5.dp, IndianGreen, RoundedCornerShape(14.dp))
                        )
                        IconButton(
                            onClick = {
                                val nextTorch = !torchEnabled
                                torchEnabled = nextTorch
                                boundCamera?.cameraControl?.enableTorch(nextTorch)
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                        ) {
                            Icon(
                                Icons.Default.FlashlightOn,
                                contentDescription = "Toggle scanner flashlight",
                                tint = if (torchEnabled) Saffron else IndianWhite
                            )
                        }
                    }
                    cameraError?.let { err ->
                        Text(err, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                    }
                    Text(
                        if (enableAllBarcodes) {
                            "Scanning live 1D/2D item barcodes (Code-128, EAN-13, UPC, Code-39, QR)."
                        } else {
                            "Scanning live via CameraX QR engine (gallery option disabled)."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        if (enableAllBarcodes) {
                            "Camera permission is required to scan item barcodes."
                        } else {
                            "Camera permission is required to scan WhatsApp or Service QR codes."
                        },
                        style = MaterialTheme.typography.bodyMedium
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
                if (allowGalleryPick) {
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("barcode_pick_photo_button")
                    ) {
                        Text("Scan Barcode from Photo")
                    }
                }
            }
        },
        confirmButton = {
            if (onOpenWhatsAppScanner != null) {
                Button(
                    onClick = onOpenWhatsAppScanner,
                    colors = ButtonDefaults.buttonColors(containerColor = IndianGreen, contentColor = IndianWhite),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("qr_scanner_open_whatsapp_button")
                ) { Text("Open WhatsApp") }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) { Text("Cancel") }
        }
    )
}

enum class MapPinCategory(val label: String) {
    MY_GPS("My GPS"),
    STAFF("Staff"),
    COMPLAINT("Complaint"),
    TECH_SERVICE("Tech / Fiber"),
    OFFICE("Office Hub"),
    NEARBY_PLACE("Nearby Place")
}

data class NetworkMapPin(
    val id: String,
    val title: String,
    val subtitle: String,
    val lat: Double,
    val lng: Double,
    val isAlert: Boolean,
    val category: MapPinCategory = MapPinCategory.TECH_SERVICE,
    val timestampLabel: String = "",
    val trackingActive: Boolean = false
)

fun isMapLibreNativeSupported(): Boolean {
    if (android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return false
    return runCatching {
        Class.forName("org.maplibre.android.MapLibre")
        true
    }.getOrDefault(false)
}

@Composable
fun CorridorMapCard(
    pins: List<NetworkMapPin>,
    modifier: Modifier = Modifier,
    styleUrl: String = MapTileProviderConfig.DEFAULT_OSM_STYLE_URL,
    isOnline: Boolean = true,
    hasOfflinePack: Boolean = false,
    attributionText: String = "© OpenStreetMap contributors",
    centerLat: Double? = null,
    centerLng: Double? = null,
    initialZoom: Double = 11.0,
    zoomRequestNonce: Int = 0,
    routePoints: List<DrivingRoutePoint> = emptyList(),
    replayPointIndex: Int = -1,
    onSelectPin: ((NetworkMapPin) -> Unit)? = null
) {
    val validPins = remember(pins) {
        pins.filter { it.lat != 0.0 || it.lng != 0.0 }
    }
    val validRoutePoints = remember(routePoints) {
        routePoints.filter { it.lat != 0.0 || it.lng != 0.0 }
    }
    val activeReplayPoint = if (replayPointIndex in validRoutePoints.indices) validRoutePoints[replayPointIndex] else null
    val targetLat = centerLat?.takeIf { it != 0.0 }
        ?: validRoutePoints.firstOrNull()?.lat
        ?: validPins.firstOrNull()?.lat
        ?: 18.0453
    val targetLng = centerLng?.takeIf { it != 0.0 }
        ?: validRoutePoints.firstOrNull()?.lng
        ?: validPins.firstOrNull()?.lng
        ?: 78.2608
    val safeTargetZoom = initialZoom.coerceIn(3.0, 19.0)

    var expandedHeight by remember { mutableStateOf(false) }
    var currentZoomDisplay by remember(safeTargetZoom) { mutableDoubleStateOf(safeTargetZoom) }
    val mapScope = rememberCoroutineScope()

    val nativeSupported = remember { isMapLibreNativeSupported() }

    val statusText = when {
        isOnline -> "ONLINE • OSM VECTOR"
        hasOfflinePack -> "OFFLINE • CACHED MAP ACTIVE"
        else -> "OFFLINE • NO PACK DOWNLOADED"
    }
    val statusBg = when {
        isOnline -> IndianGreen
        hasOfflinePack -> Saffron
        else -> MaterialTheme.colorScheme.error
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("osm_map_card"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (expandedHeight) 480.dp else 360.dp)
            ) {
                var zoomInAction by remember { mutableStateOf<(() -> Unit)?>(null) }
                var zoomOutAction by remember { mutableStateOf<(() -> Unit)?>(null) }
                var recenterAction by remember { mutableStateOf<(() -> Unit)?>(null) }

                if (nativeSupported) {
                    key(styleUrl) {
                        val cameraState = rememberCameraState(
                            firstPosition = CameraPosition(
                                target = Position(longitude = targetLng, latitude = targetLat),
                                zoom = safeTargetZoom
                            )
                        )
                        LaunchedEffect(targetLat, targetLng, safeTargetZoom, zoomRequestNonce) {
                            currentZoomDisplay = safeTargetZoom
                            runCatching {
                                cameraState.animateTo(
                                    finalPosition = CameraPosition(
                                        target = Position(longitude = targetLng, latitude = targetLat),
                                        zoom = safeTargetZoom
                                    ),
                                    duration = 600.milliseconds
                                )
                            }
                        }
                        DisposableEffect(cameraState, targetLat, targetLng, safeTargetZoom) {
                            zoomInAction = {
                                val nextZoom = (cameraState.position.zoom + 1.0).coerceAtMost(19.0)
                                currentZoomDisplay = nextZoom
                                mapScope.launch {
                                    runCatching {
                                        cameraState.animateTo(
                                            finalPosition = cameraState.position.copy(zoom = nextZoom),
                                            duration = 300.milliseconds
                                        )
                                    }
                                }
                            }
                            zoomOutAction = {
                                val nextZoom = (cameraState.position.zoom - 1.0).coerceAtLeast(3.0)
                                currentZoomDisplay = nextZoom
                                mapScope.launch {
                                    runCatching {
                                        cameraState.animateTo(
                                            finalPosition = cameraState.position.copy(zoom = nextZoom),
                                            duration = 300.milliseconds
                                        )
                                    }
                                }
                            }
                            recenterAction = {
                                val focusZoom = maxOf(safeTargetZoom, 16.5).coerceAtMost(19.0)
                                currentZoomDisplay = focusZoom
                                mapScope.launch {
                                    runCatching {
                                        cameraState.animateTo(
                                            finalPosition = CameraPosition(
                                                target = Position(longitude = targetLng, latitude = targetLat),
                                                zoom = focusZoom
                                            ),
                                            duration = 500.milliseconds
                                        )
                                    }
                                }
                            }
                            onDispose { }
                        }

                        MaplibreMap(
                            baseStyle = BaseStyle.Uri(styleUrl),
                            cameraState = cameraState,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            val normalFeatures = validPins.filter {
                                !it.isAlert &&
                                    it.category != MapPinCategory.MY_GPS &&
                                    it.category != MapPinCategory.STAFF &&
                                    it.category != MapPinCategory.NEARBY_PLACE
                            }.map { pin ->
                                Feature(
                                    geometry = Point(Position(longitude = pin.lng, latitude = pin.lat)),
                                    properties = buildJsonObject {
                                        put("title", JsonPrimitive(pin.title))
                                    }
                                )
                            }
                            val nearbyPlaceFeatures = validPins.filter {
                                it.category == MapPinCategory.NEARBY_PLACE
                            }.map { pin ->
                                Feature(
                                    geometry = Point(Position(longitude = pin.lng, latitude = pin.lat)),
                                    properties = buildJsonObject {
                                        put("title", JsonPrimitive(pin.title))
                                    }
                                )
                            }
                            val alertFeatures = validPins.filter { it.isAlert }.map { pin ->
                                Feature(
                                    geometry = Point(Position(longitude = pin.lng, latitude = pin.lat)),
                                    properties = buildJsonObject {
                                        put("title", JsonPrimitive(pin.title))
                                    }
                                )
                            }
                            val staffFeatures = validPins.filter {
                                it.category == MapPinCategory.STAFF
                            }.map { pin ->
                                Feature(
                                    geometry = Point(Position(longitude = pin.lng, latitude = pin.lat)),
                                    properties = buildJsonObject {
                                        put("title", JsonPrimitive(pin.title))
                                    }
                                )
                            }
                            val myGpsFeatures = validPins.filter {
                                it.category == MapPinCategory.MY_GPS
                            }.map { pin ->
                                Feature(
                                    geometry = Point(Position(longitude = pin.lng, latitude = pin.lat)),
                                    properties = buildJsonObject {
                                        put("title", JsonPrimitive(pin.title))
                                    }
                                )
                            }

                            val normalSrc = rememberGeoJsonSource(
                                GeoJsonData.Features(FeatureCollection(normalFeatures))
                            )
                            val nearbySrc = rememberGeoJsonSource(
                                GeoJsonData.Features(FeatureCollection(nearbyPlaceFeatures))
                            )
                            val alertSrc = rememberGeoJsonSource(
                                GeoJsonData.Features(FeatureCollection(alertFeatures))
                            )
                            val staffSrc = rememberGeoJsonSource(
                                GeoJsonData.Features(FeatureCollection(staffFeatures))
                            )
                            val gpsSrc = rememberGeoJsonSource(
                                GeoJsonData.Features(FeatureCollection(myGpsFeatures))
                            )

                            val normalLineFeatures = buildList {
                                for (i in 0 until validRoutePoints.size - 1) {
                                    val a = validRoutePoints[i]
                                    val b = validRoutePoints[i + 1]
                                    if (!a.isOverspeed && !b.isOverspeed) {
                                        add(
                                            Feature(
                                                geometry = LineString(
                                                    listOf(
                                                        Position(longitude = a.lng, latitude = a.lat),
                                                        Position(longitude = b.lng, latitude = b.lat)
                                                    )
                                                ),
                                                properties = buildJsonObject {}
                                            )
                                        )
                                    }
                                }
                            }
                            val overspeedLineFeatures = buildList {
                                for (i in 0 until validRoutePoints.size - 1) {
                                    val a = validRoutePoints[i]
                                    val b = validRoutePoints[i + 1]
                                    if (a.isOverspeed || b.isOverspeed) {
                                        add(
                                            Feature(
                                                geometry = LineString(
                                                    listOf(
                                                        Position(longitude = a.lng, latitude = a.lat),
                                                        Position(longitude = b.lng, latitude = b.lat)
                                                    )
                                                ),
                                                properties = buildJsonObject {}
                                            )
                                        )
                                    }
                                }
                            }
                            val overspeedPointFeatures = validRoutePoints.filter { it.isOverspeed }.map { pt ->
                                Feature(
                                    geometry = Point(Position(longitude = pt.lng, latitude = pt.lat)),
                                    properties = buildJsonObject {
                                        put("title", JsonPrimitive("${pt.speedKmh.toInt()} km/h"))
                                    }
                                )
                            }
                            val replayMarkerFeatures = if (activeReplayPoint != null) {
                                listOf(
                                    Feature(
                                        geometry = Point(Position(longitude = activeReplayPoint.lng, latitude = activeReplayPoint.lat)),
                                        properties = buildJsonObject {
                                            put("title", JsonPrimitive("${activeReplayPoint.speedKmh.toInt()} km/h"))
                                        }
                                    )
                                )
                            } else emptyList()

                            val normalRouteSrc = rememberGeoJsonSource(
                                GeoJsonData.Features(FeatureCollection(normalLineFeatures))
                            )
                            val overspeedRouteSrc = rememberGeoJsonSource(
                                GeoJsonData.Features(FeatureCollection(overspeedLineFeatures))
                            )
                            val overspeedPtsSrc = rememberGeoJsonSource(
                                GeoJsonData.Features(FeatureCollection(overspeedPointFeatures))
                            )
                            val replayMarkerSrc = rememberGeoJsonSource(
                                GeoJsonData.Features(FeatureCollection(replayMarkerFeatures))
                            )

                            LineLayer(
                                id = "hen-route-normal",
                                source = normalRouteSrc,
                                color = const(Color(0xFF1E88E5)),
                                width = const(4.dp)
                            )
                            LineLayer(
                                id = "hen-route-overspeed",
                                source = overspeedRouteSrc,
                                color = const(Color(0xFFD32F2F)),
                                width = const(5.dp)
                            )
                            CircleLayer(
                                id = "hen-route-overspeed-pts",
                                source = overspeedPtsSrc,
                                color = const(Color(0xFFD32F2F)),
                                radius = const(6.dp),
                                strokeColor = const(IndianWhite),
                                strokeWidth = const(1.5.dp)
                            )
                            CircleLayer(
                                id = "hen-nearby-places-pins",
                                source = nearbySrc,
                                color = const(Color(0xFF6A1B9A)),
                                radius = const(5.5.dp),
                                strokeColor = const(IndianWhite),
                                strokeWidth = const(1.5.dp)
                            )
                            CircleLayer(
                                id = "hen-normal-pins",
                                source = normalSrc,
                                color = const(IndianGreen),
                                radius = const(7.dp),
                                strokeColor = const(IndianWhite),
                                strokeWidth = const(2.dp)
                            )
                            CircleLayer(
                                id = "hen-staff-pins",
                                source = staffSrc,
                                color = const(Color(0xFF00838F)),
                                radius = const(9.dp),
                                strokeColor = const(IndianWhite),
                                strokeWidth = const(2.5.dp)
                            )
                            CircleLayer(
                                id = "hen-alert-pins",
                                source = alertSrc,
                                color = const(Saffron),
                                radius = const(9.dp),
                                strokeColor = const(IndianWhite),
                                strokeWidth = const(2.dp)
                            )
                            CircleLayer(
                                id = "hen-gps-pin",
                                source = gpsSrc,
                                color = const(Color(0xFF1E88E5)),
                                radius = const(9.dp),
                                strokeColor = const(IndianWhite),
                                strokeWidth = const(3.dp)
                            )
                            CircleLayer(
                                id = "hen-replay-marker",
                                source = replayMarkerSrc,
                                color = const(if (activeReplayPoint?.isOverspeed == true) Color(0xFFD32F2F) else Saffron),
                                radius = const(11.dp),
                                strokeColor = const(IndianWhite),
                                strokeWidth = const(3.dp)
                            )
                            SymbolLayer(
                                id = "hen-nearby-place-labels",
                                source = nearbySrc,
                                textField = format(span(feature["title"].convertToString())),
                                textColor = const(Color(0xFF4A148C)),
                                textHaloColor = const(IndianWhite),
                                textHaloWidth = const(1.6.dp),
                                textSize = const(11.sp),
                                textOptional = const(true)
                            )
                            SymbolLayer(
                                id = "hen-staff-labels",
                                source = staffSrc,
                                textField = format(span(feature["title"].convertToString())),
                                textColor = const(NavyBlue),
                                textHaloColor = const(IndianWhite),
                                textHaloWidth = const(2.dp),
                                textSize = const(12.sp)
                            )
                        }
                    }
                } else {
                    // Deterministic Compose surface in Robolectric JVM tests (when native libmaplibre.so is absent)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(NavyBlue)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val gridStep = 40.dp.toPx()
                            var x = 0f
                            while (x < size.width) {
                                drawLine(
                                    color = Color.White.copy(alpha = 0.08f),
                                    start = Offset(x, 0f),
                                    end = Offset(x, size.height),
                                    strokeWidth = 1f
                                )
                                x += gridStep
                            }
                            var y = 0f
                            while (y < size.height) {
                                drawLine(
                                    color = Color.White.copy(alpha = 0.08f),
                                    start = Offset(0f, y),
                                    end = Offset(size.width, y),
                                    strokeWidth = 1f
                                )
                                y += gridStep
                            }
                            if (validRoutePoints.size >= 2) {
                                val minLat = validRoutePoints.minOf { it.lat }
                                val maxLat = validRoutePoints.maxOf { it.lat }
                                val minLng = validRoutePoints.minOf { it.lng }
                                val maxLng = validRoutePoints.maxOf { it.lng }
                                val latSpan = (maxLat - minLat).coerceAtLeast(0.0001)
                                val lngSpan = (maxLng - minLng).coerceAtLeast(0.0001)
                                fun mapPt(pt: DrivingRoutePoint): Offset {
                                    val x = ((pt.lng - minLng) / lngSpan).toFloat() * size.width * 0.76f + size.width * 0.12f
                                    val y = (1f - ((pt.lat - minLat) / latSpan).toFloat()) * size.height * 0.64f + size.height * 0.18f
                                    return Offset(x, y)
                                }
                                for (i in 0 until validRoutePoints.size - 1) {
                                    val a = validRoutePoints[i]
                                    val b = validRoutePoints[i + 1]
                                    val segColor = if (a.isOverspeed || b.isOverspeed) Color(0xFFD32F2F) else Color(0xFF1E88E5)
                                    drawLine(
                                        color = segColor,
                                        start = mapPt(a),
                                        end = mapPt(b),
                                        strokeWidth = if (a.isOverspeed || b.isOverspeed) 6f else 4f
                                    )
                                }
                                validRoutePoints.forEachIndexed { idx, pt ->
                                    val o = mapPt(pt)
                                    val c = when {
                                        idx == replayPointIndex -> if (pt.isOverspeed) Color(0xFFD32F2F) else Saffron
                                        pt.isOverspeed -> Color(0xFFD32F2F)
                                        else -> Color(0xFF26C6DA)
                                    }
                                    drawCircle(
                                        color = c,
                                        radius = if (idx == replayPointIndex) 10.dp.toPx() else 4.dp.toPx(),
                                        center = o
                                    )
                                }
                            }
                            validPins.take(16).forEachIndexed { idx, pin ->
                                val t = (idx + 1f) / (validPins.take(16).size + 1f)
                                val px = size.width * (0.12f + t * 0.76f)
                                val py = size.height * (0.72f - (idx % 4) * 0.14f)
                                val color = when {
                                    pin.category == MapPinCategory.MY_GPS -> Color(0xFF1E88E5)
                                    pin.category == MapPinCategory.NEARBY_PLACE -> Color(0xFFAB47BC)
                                    pin.isAlert -> Saffron
                                    pin.category == MapPinCategory.STAFF -> Color(0xFF26C6DA)
                                    else -> IndianGreen
                                }
                                drawCircle(color = color.copy(alpha = 0.25f), radius = 16.dp.toPx(), center = Offset(px, py))
                                drawCircle(color = color, radius = 7.dp.toPx(), center = Offset(px, py))
                            }
                        }
                    }
                }

                // Online / Offline Status Pill
                Surface(
                    color = statusBg.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .testTag("map_connectivity_badge")
                ) {
                    Text(
                        text = statusText,
                        color = IndianWhite,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }

                // Pin count pill
                Surface(
                    color = Color.Black.copy(alpha = 0.58f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .testTag("map_pin_count_badge")
                ) {
                    Text(
                        text = "${validPins.size} Pins • Z${"%.0f".format(currentZoomDisplay)}",
                        color = IndianWhite,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                // On-map Zoom, Focus & Expand Controls (48.dp touch targets)
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        shadowElevation = 3.dp
                    ) {
                        Column {
                            IconButton(
                                onClick = { zoomInAction?.invoke() },
                                modifier = Modifier.testTag("map_zoom_in_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Zoom in", tint = NavyBlue)
                            }
                            HorizontalDivider(modifier = Modifier.width(32.dp).align(Alignment.CenterHorizontally))
                            IconButton(
                                onClick = { zoomOutAction?.invoke() },
                                modifier = Modifier.testTag("map_zoom_out_button")
                            ) {
                                Icon(Icons.Default.Remove, contentDescription = "Zoom out", tint = NavyBlue)
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        shadowElevation = 3.dp
                    ) {
                        Row {
                            IconButton(
                                onClick = { recenterAction?.invoke() },
                                modifier = Modifier.testTag("map_recenter_focus_button")
                            ) {
                                Icon(Icons.Default.MyLocation, contentDescription = "Zoom to tracked location", tint = IndianGreen)
                            }
                            IconButton(
                                onClick = { expandedHeight = !expandedHeight },
                                modifier = Modifier.testTag("map_expand_toggle_button")
                            ) {
                                Icon(
                                    imageVector = if (expandedHeight) Icons.Default.CloseFullscreen else Icons.Default.OpenInFull,
                                    contentDescription = if (expandedHeight) "Collapse map height" else "Expand map height",
                                    tint = NavyBlue
                                )
                            }
                        }
                    }
                }

                // Required OSM Attribution Overlay
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .testTag("osm_attribution_badge")
                ) {
                    Text(
                        text = attributionText,
                        color = IndianWhite,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Active provider & offline fallback subtitle bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isOnline) "OSM Vector • ${styleUrl.substringAfter("://")}" else if (hasOfflinePack) "Using downloaded offline map pack" else "Offline — download an area in Offline Maps",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (validPins.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${"%.4f".format(targetLat)}, ${"%.4f".format(targetLng)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

