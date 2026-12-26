package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.reminders.ReminderScheduler
import com.example.ui.theme.generateQrCodeBitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale

object DomainAppLinkRouter {

    const val PRIMARY_DOMAIN = "tickets.anamnetworks.com"
    const val TICKETS_DOMAIN = "tickets.anamnetworks.com"
    const val ADMIN_DOMAIN = "anamnetwork.online"
    const val PRIMARY_HTTPS_URL = "https://tickets.anamnetworks.com"
    const val PUBLIC_TICKETS_URL = "https://tickets.anamnetworks.com"
    const val CUSTOMER_PORTAL_URL = "https://tickets.anamnetworks.com/customer.html"
    const val CUSTOMER_WEB_TICKET_URL = "https://tickets.anamnetworks.com/customer.html?view=raise"
    const val CUSTOMER_TICKET_STATUS_QR_URL = "https://tickets.anamnetworks.com/customer.html?view=status"
    const val AMC_PORTAL_URL = "https://tickets.anamnetworks.com/amc-portal.html"
    const val APK_PORTAL_URL = "https://tickets.anamnetworks.com/apk"
    const val APK_DOWNLOAD_URL = "https://tickets.anamnetworks.com/apk/highway-eye.apk"
    const val ASSET_LINKS_URL = "https://tickets.anamnetworks.com/.well-known/assetlinks.json"
    const val CUSTOM_SCHEME_URL = "highwayeye://app"

    fun buildCustomerStatusCheckQrUrl(
        ticketNumber: String = "",
        customerQrUrl: String = ""
    ): String {
        val cleanTid = ticketNumber.trim()
        val cleanQr = customerQrUrl.trim()
        val builder = Uri.parse(cleanQr.ifBlank { CUSTOMER_PORTAL_URL }).buildUpon()
        if (!cleanQr.contains("view=", ignoreCase = true)) {
            builder.appendQueryParameter("view", "status")
        }
        if (cleanTid.isNotBlank()) {
            builder.appendQueryParameter("tid", cleanTid)
        }
        return builder.build().toString()
    }

    fun resolveRouteFromIntent(intent: Intent?): String? {
        if (intent == null) return null
        val explicitExtra = intent.getStringExtra(ReminderScheduler.EXTRA_REMINDER_ROUTE)
        if (!explicitExtra.isNullOrBlank()) return explicitExtra
        return resolveRouteFromUri(intent.data)
    }

    fun resolveRouteFromRawQr(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val lower = trimmed.lowercase(Locale.US)
        val normalized = when {
            lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("highwayeye://") -> trimmed
            lower.startsWith(PRIMARY_DOMAIN) ||
                lower.startsWith(TICKETS_DOMAIN) ||
                lower.startsWith(ADMIN_DOMAIN) ||
                lower.startsWith("www.$ADMIN_DOMAIN") -> "https://$trimmed"
            else -> return null
        }
        return runCatching { resolveRouteFromUri(Uri.parse(normalized)) }.getOrNull()
    }

    fun resolveRouteFromUri(uri: Uri?): String? {
        if (uri == null) return null
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        val host = uri.host?.lowercase(Locale.US).orEmpty()

        val isSupportedDomain = host in setOf(
            PRIMARY_DOMAIN,
            TICKETS_DOMAIN,
            ADMIN_DOMAIN,
            "www.$ADMIN_DOMAIN"
        )
        val isCustomScheme = scheme == "highwayeye"
        if (!isSupportedDomain && !isCustomScheme) return null

        val segment = if (isCustomScheme) {
            uri.host?.lowercase(Locale.US).orEmpty().ifBlank {
                uri.pathSegments.firstOrNull()?.lowercase(Locale.US).orEmpty()
            }
        } else {
            uri.pathSegments.firstOrNull()?.lowercase(Locale.US).orEmpty()
        }

        val moduleParam = uri.getQueryParameter("module")?.uppercase(Locale.US).orEmpty()
        if (moduleParam.isNotBlank()) return moduleParam

        return when {
            segment.isBlank() && host == TICKETS_DOMAIN -> "SERVICE_DESK"
            segment.isBlank() || segment == "app" || segment == "apk" || segment == "download" || segment == "portal" ->
                "DOMAIN_APK_ACCESS"
            segment.contains("barcode") || segment.contains("material") -> "BARCODE_MATERIALS"
            segment.contains("bill") || segment.contains("invoice") -> "BARCODE_BILLING"
            segment.startsWith("customer") -> "CUSTOMER_QR_PORTAL"
            segment.contains("amc") -> "AMC_SUPPORT_PORTAL"
            segment.contains("ticket") || segment.contains("service") || segment.contains("support") -> "SERVICE_DESK"
            segment.contains("whatsapp") -> "WHATSAPP_BUSINESS_TICKET"
            segment.contains("attendance") || segment.contains("duty") -> "ATTENDANCE"
            segment.contains("reminder") -> "REMINDERS"
            segment.contains("map") -> "MAP"
            segment.contains("network") || segment.contains("noc") -> "LOCAL_NETWORK"
            else -> "DOMAIN_APK_ACCESS"
        }
    }

    fun generateLabeledQrCardBitmap(
        url: String,
        title: String = "HIGHWAY EYE NETWORK",
        subtitle: String = "Scan QR to open app or visit tickets.anamnetworks.com"
    ): Bitmap? {
        val qrBmp = generateQrCodeBitmap(content = url, sizePx = 512) ?: return null
        val cardWidth = 640
        val cardHeight = 760
        val out = Bitmap.createBitmap(cardWidth, cardHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        val navyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(20, 44, 80)
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            textSize = 30f
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(75, 85, 99)
            textAlign = Paint.Align.CENTER
            textSize = 20f
        }
        val urlPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(19, 136, 8)
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
            textSize = 22f
        }
        val saffronPaint = Paint().apply { color = Color.rgb(255, 153, 51) }
        val greenPaint = Paint().apply { color = Color.rgb(19, 136, 8) }

        canvas.drawRect(0f, 0f, cardWidth / 3f, 10f, saffronPaint)
        canvas.drawRect(cardWidth * 2f / 3f, 0f, cardWidth.toFloat(), 10f, greenPaint)

        canvas.drawText(title, cardWidth / 2f, 58f, navyPaint)
        canvas.drawText(subtitle, cardWidth / 2f, 92f, subPaint)

        val qrLeft = (cardWidth - qrBmp.width) / 2f
        canvas.drawBitmap(qrBmp, qrLeft, 120f, null)

        canvas.drawText(url, cardWidth / 2f, 680f, urlPaint)
        canvas.drawText(PRIMARY_DOMAIN, cardWidth / 2f, 718f, navyPaint.apply { textSize = 22f })
        return out
    }

    fun exportDomainQrPngToCache(
        context: Context,
        url: String,
        title: String = "HIGHWAY EYE NETWORK"
    ): Result<File> = runCatching {
        val outDir = File(context.cacheDir, "shared_docs").apply { mkdirs() }
        val slug = Uri.parse(url).pathSegments.firstOrNull()
            ?.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            ?.ifBlank { "portal" }
            ?: "portal"
        val destFile = File(outDir, "HighwayEye-QR-$slug.png")
        val bmp = generateLabeledQrCardBitmap(url = url, title = title)
            ?: throw IllegalStateException("Unable to generate QR bitmap.")
        FileOutputStream(destFile).use { fos ->
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                throw IllegalStateException("Unable to encode PNG image.")
            }
        }
        destFile
    }

    fun exportDomainQrPdfPoster(
        context: Context,
        url: String,
        title: String = "HIGHWAY EYE NETWORK"
    ): Result<File> = runCatching {
        val outDir = File(context.cacheDir, "shared_docs").apply { mkdirs() }
        val slug = Uri.parse(url).pathSegments.firstOrNull()
            ?.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            ?.ifBlank { "portal" }
            ?: "portal"
        val destFile = File(outDir, "HighwayEye-QR-Poster-$slug.pdf")
        val qrBmp = generateQrCodeBitmap(content = url, sizePx = 512)
            ?: throw IllegalStateException("Unable to generate QR bitmap for poster.")

        val bytes: ByteArray = try {
            val pdf = PdfDocument()
            val pageInfo = PdfDocument.PageInfo.Builder(420, 595, 1).create()
            val page = pdf.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            val saffronPaint = Paint().apply { color = Color.rgb(255, 153, 51) }
            val greenPaint = Paint().apply { color = Color.rgb(19, 136, 8) }
            canvas.drawRect(24f, 24f, 148f, 30f, saffronPaint)
            canvas.drawRect(272f, 24f, 396f, 30f, greenPaint)

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(20, 44, 80)
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
                textSize = 20f
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(65, 75, 90)
                textAlign = Paint.Align.CENTER
                textSize = 12f
            }
            val urlPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(19, 136, 8)
                typeface = Typeface.MONOSPACE
                textAlign = Paint.Align.CENTER
                textSize = 13f
            }

            canvas.drawText(title, 210f, 64f, titlePaint)
            canvas.drawText("Scan QR code with camera or visit tickets.anamnetworks.com", 210f, 88f, bodyPaint)

            val destRect = android.graphics.Rect(70, 114, 350, 394)
            canvas.drawBitmap(qrBmp, null, destRect, null)

            canvas.drawText(url, 210f, 434f, urlPaint)
            canvas.drawText("Download APK & launch directly in Highway Eye", 210f, 462f, bodyPaint)
            canvas.drawText("Domain: https://$PRIMARY_DOMAIN", 210f, 486f, bodyPaint)

            pdf.finishPage(page)
            val baos = ByteArrayOutputStream()
            pdf.writeTo(baos)
            pdf.close()
            baos.toByteArray()
        } catch (_: Throwable) {
            ByteArray(0)
        }

        val finalBytes = if (bytes.size >= 64) {
            bytes
        } else {
            buildFallbackPosterPdfBytes(title = title, url = url)
        }
        FileOutputStream(destFile).use { it.write(finalBytes) }
        destFile
    }

    private fun buildFallbackPosterPdfBytes(title: String, url: String): ByteArray {
        val esc: (String) -> String = { s ->
            s.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
        }
        val streamContent = buildString {
            appendLine("BT")
            appendLine("/F1 16 Tf")
            appendLine("50 530 Td")
            appendLine("(${esc(title)}) Tj")
            appendLine("0 -28 Td")
            appendLine("/F1 12 Tf")
            appendLine("(Domain: $PRIMARY_DOMAIN) Tj")
            appendLine("0 -24 Td")
            appendLine("(QR Link: ${esc(url)}) Tj")
            appendLine("0 -24 Td")
            appendLine("(Scan QR or open $PRIMARY_DOMAIN to download APK or launch app.) Tj")
            appendLine("ET")
        }
        val objs = listOf(
            "1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj",
            "2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj",
            "3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 420 595] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >> endobj",
            "4 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj",
            "5 0 obj << /Length ${streamContent.toByteArray().size} >>\nstream\n$streamContent\nendstream\nendobj"
        )
        val sb = StringBuilder("%PDF-1.4\n")
        val offsets = mutableListOf(0)
        for (obj in objs) {
            offsets += sb.length
            sb.append(obj).append('\n')
        }
        val xrefPos = sb.length
        sb.append("xref\n0 ${objs.size + 1}\n0000000000 65535 f \n")
        for (i in 1..objs.size) {
            sb.append(String.format(Locale.US, "%010d 00000 n \n", offsets[i]))
        }
        sb.append("trailer << /Size ${objs.size + 1} /Root 1 0 R >>\nstartxref\n$xrefPos\n%%EOF\n")
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    @Suppress("DEPRECATION")
    fun readAppSigningSha256Fingerprints(context: Context): List<String> {
        return runCatching {
            val pm = context.packageManager
            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
                val signingInfo = info.signingInfo
                if (signingInfo == null) emptyList()
                else if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners.toList()
                else signingInfo.signingCertificateHistory.toList()
            } else {
                val info = pm.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNATURES
                )
                info.signatures?.toList().orEmpty()
            }
            signatures.mapNotNull { sig ->
                val digest = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                digest.joinToString(":") { b -> String.format(Locale.US, "%02X", b) }
            }.distinct()
        }.getOrDefault(emptyList())
    }

    fun buildAssetLinksJson(
        packageName: String,
        sha256Fingerprints: List<String>
    ): String {
        val fingerprints = sha256Fingerprints.ifEmpty {
            listOf("REPLACE_WITH_YOUR_UPLOAD_KEY_SHA256_FINGERPRINT")
        }
        val statement = JSONObject().apply {
            put("relation", JSONArray().apply {
                put("delegate_permission/common.handle_all_urls")
            })
            put("target", JSONObject().apply {
                put("namespace", "android_app")
                put("package_name", packageName)
                put("sha256_cert_fingerprints", JSONArray().apply {
                    fingerprints.forEach { put(it) }
                })
            })
        }
        return JSONArray().apply { put(statement) }.toString(2)
    }

    fun buildDomainPortalHtml(packageName: String): String {
        return """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>Highway Eye Network — tickets.anamnetworks.com</title>
              <style>
                body { font-family: system-ui, sans-serif; background:#f4f7fb; color:#142c50; margin:0; padding:24px; }
                .card { max-width:520px; margin:24px auto; background:#fff; border-radius:16px; padding:24px; box-shadow:0 8px 24px rgba(20,44,80,.08); }
                .bar { height:5px; border-radius:99px; background:linear-gradient(90deg,#ff9933 33%,#fff 33%,#fff 66%,#138808 66%); margin:12px 0 20px; }
                .btn { display:block; text-align:center; padding:14px 18px; border-radius:12px; font-weight:700; text-decoration:none; margin-top:12px; }
                .primary { background:#142c50; color:#fff; }
                .green { background:#138808; color:#fff; }
              </style>
            </head>
            <body>
              <div class="card">
                <h1>Highway Eye Network</h1>
                <p>Official Portal &amp; Android APK Access — <strong>tickets.anamnetworks.com</strong></p>
                <div class="bar"></div>
                <a class="btn primary" href="$APK_DOWNLOAD_URL" download>Download Highway Eye APK</a>
                <a class="btn green" href="$PUBLIC_TICKETS_URL">Public Tickets Portal (tickets.anamnetworks.com)</a>
                <a class="btn green" href="intent://app#Intent;scheme=highwayeye;package=$packageName;end">Open Installed App</a>
                <p style="font-size:13px;color:#5a6270;margin-top:18px;">
                  Quick links once installed: /barcode • /bill • /ticket • /attendance • /map
                </p>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    fun exportApkBundleToCache(context: Context): Result<File> {
        return runCatching {
            val outDir = File(context.cacheDir, "shared_docs").apply { mkdirs() }
            val destApk = File(outDir, "HighwayEye-tickets.anamnetworks.com.apk")
            val sourcePath = context.applicationInfo?.sourceDir
                ?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Installed APK package path unavailable on this environment.")
            val sourceFile = File(sourcePath)
            if (!sourceFile.exists() || !sourceFile.canRead()) {
                throw IllegalStateException("APK source file cannot be read on this runtime.")
            }
            sourceFile.inputStream().use { input ->
                FileOutputStream(destApk).use { output ->
                    input.copyTo(output)
                }
            }
            destApk
        }
    }

    fun exportDomainWebBundleToCache(context: Context): Result<Pair<File, File>> {
        return runCatching {
            val outDir = File(context.cacheDir, "shared_docs").apply { mkdirs() }
            val fingerprints = readAppSigningSha256Fingerprints(context)
            val assetLinksFile = File(outDir, "assetlinks.json").apply {
                writeText(buildAssetLinksJson(context.packageName, fingerprints))
            }
            val portalHtmlFile = File(outDir, "anamnetworks-apk-portal.html").apply {
                writeText(buildDomainPortalHtml(context.packageName))
            }
            assetLinksFile to portalHtmlFile
        }
    }

    fun shareFileViaChooser(
        context: Context,
        file: File,
        mimeType: String,
        subject: String
    ): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, subject))
    }

    fun openUrlInBrowser(context: Context, url: String): Result<Unit> = runCatching {
        val normalized = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openAppLinksVerificationSettings(context: Context): Result<Unit> = runCatching {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(
                Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            )
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
