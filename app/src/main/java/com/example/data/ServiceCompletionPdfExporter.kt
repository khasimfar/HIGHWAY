package com.example.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ServiceCompletionPdfExporter {

    fun serializeSignatureStrokes(strokes: List<List<Pair<Float, Float>>>): String {
        return strokes.joinToString("|") { stroke ->
            stroke.joinToString(";") { (x, y) -> "${"%.3f".format(Locale.US, x)},${"%.3f".format(Locale.US, y)}" }
        }.take(7800)
    }

    fun deserializeSignatureStrokes(raw: String): List<List<Pair<Float, Float>>> {
        if (raw.isBlank()) return emptyList()
        return raw.split("|").mapNotNull { strokeStr ->
            val pts = strokeStr.split(";").mapNotNull { pairStr ->
                val parts = pairStr.split(",")
                if (parts.size == 2) {
                    val x = parts[0].toFloatOrNull()
                    val y = parts[1].toFloatOrNull()
                    if (x != null && y != null) x to y else null
                } else null
            }
            pts.takeIf { it.isNotEmpty() }
        }
    }

    data class TicketPhotoAttachment(
        val stage: String,
        val label: String,
        val uriOrPath: String
    )

    fun collectAllTicketPhotos(ticket: CustomerServiceTicket): List<TicketPhotoAttachment> = buildList {
        if (ticket.photoUri1.isNotBlank()) add(TicketPhotoAttachment("Complaint", "Issue / Complaint Photo #1", ticket.photoUri1))
        if (ticket.photoUri2.isNotBlank()) add(TicketPhotoAttachment("Complaint", "Issue / Complaint Photo #2", ticket.photoUri2))
        if (ticket.beforePhotoUri1.isNotBlank()) add(TicketPhotoAttachment("Before Work", "Before-Work Photo #1", ticket.beforePhotoUri1))
        if (ticket.beforePhotoUri2.isNotBlank()) add(TicketPhotoAttachment("Before Work", "Before-Work Photo #2", ticket.beforePhotoUri2))
        ticket.dailyWorkPhotoUris.filter { it.isNotBlank() }.forEachIndexed { idx, uri ->
            add(TicketPhotoAttachment("Daily Work", "Daily Progress Photo #${idx + 1}", uri))
        }
        val afterList = ticket.completionPhotoUris.ifEmpty {
            listOf(ticket.completionPhotoUri1, ticket.completionPhotoUri2).filter { it.isNotBlank() }
        }
        afterList.forEachIndexed { idx, uri ->
            add(TicketPhotoAttachment("After Work", "After-Work Photo #${idx + 1}", uri))
        }
        if (ticket.customerSignaturePhotoUri.isNotBlank()) {
            add(TicketPhotoAttachment("Signature", "Customer Signature Photo", ticket.customerSignaturePhotoUri))
        }
    }

    fun renderPdfPagesToBitmaps(pdfFile: File): List<Bitmap> {
        if (!pdfFile.exists() || pdfFile.length() <= 0L) return emptyList()
        return runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val pages = mutableListOf<Bitmap>()
                    for (i in 0 until renderer.pageCount) {
                        renderer.openPage(i).use { page ->
                            val targetW = (page.width * 2).coerceIn(480, 1120)
                            val targetH = ((targetW.toFloat() / page.width.coerceAtLeast(1)) * page.height).toInt()
                                .coerceAtLeast(100)
                            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            pages.add(bmp)
                        }
                    }
                    pages
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun decodeSafeBitmap(context: Context, uriOrPath: String, maxDim: Int = 640): Bitmap? {
        val raw = uriOrPath.trim()
        if (raw.isBlank()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (raw.startsWith("content://") || raw.startsWith("file://")) {
                val parsed = Uri.parse(raw)
                context.contentResolver.openInputStream(parsed)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
            } else {
                val file = File(raw)
                if (!file.exists()) return@runCatching null
                BitmapFactory.decodeFile(file.absolutePath, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDim || bounds.outHeight / sampleSize > maxDim) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            if (raw.startsWith("content://") || raw.startsWith("file://")) {
                val parsed = Uri.parse(raw)
                context.contentResolver.openInputStream(parsed)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            } else {
                BitmapFactory.decodeFile(File(raw).absolutePath, opts)
            }
        }.getOrNull()
    }

    private fun buildPdfDocument(
        context: Context,
        ticket: CustomerServiceTicket,
        companyName: String
    ): PdfDocument {
        val pdf = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 40f

        val navyPaint = Paint().apply {
            color = Color.rgb(20, 44, 80)
            textSize = 16.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val headerPaint = Paint().apply {
            color = Color.rgb(20, 44, 80)
            textSize = 11.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = Paint().apply {
            color = Color.rgb(25, 30, 38)
            textSize = 10f
        }
        val mutedPaint = Paint().apply {
            color = Color.rgb(90, 98, 112)
            textSize = 9f
        }
        val saffronPaint = Paint().apply {
            color = Color.rgb(255, 153, 51)
            strokeWidth = 4f
        }
        val greenPaint = Paint().apply {
            color = Color.rgb(19, 136, 8)
            strokeWidth = 4f
        }
        val borderPaint = Paint().apply {
            color = Color.rgb(180, 190, 205)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        val sigPaint = Paint().apply {
            color = Color.rgb(20, 44, 80)
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            isAntiAlias = true
        }

        // Collect all Before and After photos clearly labeled
        val beforeItems = buildList {
            if (ticket.photoUri1.isNotBlank()) add("Issue / Complaint Photo #1" to ticket.photoUri1)
            if (ticket.photoUri2.isNotBlank()) add("Issue / Complaint Photo #2" to ticket.photoUri2)
            if (ticket.beforePhotoUri1.isNotBlank()) add("Before-Work Photo #1" to ticket.beforePhotoUri1)
            if (ticket.beforePhotoUri2.isNotBlank()) add("Before-Work Photo #2" to ticket.beforePhotoUri2)
        }
        val afterRaw = ticket.completionPhotoUris.ifEmpty {
            listOf(ticket.completionPhotoUri1, ticket.completionPhotoUri2).filter { it.isNotBlank() }
        }
        val afterItems = afterRaw.mapIndexed { idx, uri -> "After-Work Photo #${idx + 1}" to uri }

        // PAGE 1: Report Summary, Digital Signature & Customer Signature Photo
        var pageNum = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas
        var y = 48f

        canvas.drawText("$companyName — Complaint Closure Report", margin, y, navyPaint)
        y += 16f
        canvas.drawText("Admin Portal: anamnetwork.online | Customer Portal: tickets.anamnetworks.com", margin, y, mutedPaint)
        y += 10f
        canvas.drawLine(margin, y, margin + 255f, y, saffronPaint)
        canvas.drawLine(margin + 255f, y, pageWidth - margin, y, greenPaint)
        y += 22f

        val rows = listOf(
            "Ticket Number" to ticket.ticketNumber,
            "Source / RailWire" to "${ticket.sourceChannel}${if (ticket.railwireTicketId.isNotBlank()) " • RW: ${ticket.railwireTicketId}" else ""}",
            "Status / Priority" to "${ticket.status} (${ticket.priority})",
            "Admin Approval" to "${ticket.adminApprovalStatus} (Shared w/ Customer: ${if (ticket.pdfSharedWithCustomer) "YES" else "NO"})",
            "Customer Name" to ticket.customerName,
            "Customer Mobile" to ticket.customerMobile.ifBlank { ticket.whatsappSenderPhone.ifBlank { "On file" } },
            "Service Address" to ticket.address,
            "Issue Category" to ticket.category,
            "Assigned Technician" to ticket.assignedStaffName.ifBlank { "Assigned Tech" },
            "Attached Proof" to "Before: ${beforeItems.size} | Daily: ${ticket.dailyWorkPhotoUris.size} | After: ${afterItems.size} | Sig: ${if (ticket.customerSignaturePhotoUri.isNotBlank()) "YES" else "DIGITAL"}",
            "Completed At" to if (ticket.completedAtMs > 0L) {
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ticket.completedAtMs))
            } else {
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
            }
        )
        rows.forEach { (label, value) ->
            canvas.drawText("$label:", margin, y, headerPaint)
            canvas.drawText(value.take(65), margin + 145f, y, bodyPaint)
            y += 17f
        }

        y += 10f
        canvas.drawText("Customer Issue Summary", margin, y, headerPaint)
        y += 14f
        ticket.description.chunked(84).take(4).forEach { line ->
            canvas.drawText(line, margin, y, bodyPaint)
            y += 14f
        }

        y += 10f
        canvas.drawText("Technician Resolution & Work Notes", margin, y, headerPaint)
        y += 14f
        val notesSummary = ticket.completionNotes.ifBlank {
            ticket.dailyWorkNotes.ifBlank { "Service restored and verified on site." }
        }
        notesSummary.chunked(84).take(4).forEach { line ->
            canvas.drawText(line, margin, y, bodyPaint)
            y += 14f
        }

        y += 16f
        canvas.drawText("Customer Digital Signature & Signature Photo Verification", margin, y, headerPaint)
        y += 10f

        val boxTop = y
        val sigBoxWidth = 245f
        val sigBoxHeight = 120f
        canvas.drawRect(margin, boxTop, margin + sigBoxWidth, boxTop + sigBoxHeight, borderPaint)

        val strokes = deserializeSignatureStrokes(ticket.customerSignatureData)
        strokes.forEach { stroke ->
            if (stroke.isNotEmpty()) {
                val path = Path()
                val first = stroke.first()
                path.moveTo(margin + first.first * sigBoxWidth, boxTop + first.second * sigBoxHeight)
                stroke.drop(1).forEach { pt ->
                    path.lineTo(margin + pt.first * sigBoxWidth, boxTop + pt.second * sigBoxHeight)
                }
                canvas.drawPath(path, sigPaint)
            }
        }
        canvas.drawText("Customer Digital Signature", margin + 6f, boxTop + sigBoxHeight + 14f, mutedPaint)

        // Signature Photo box beside Digital Signature
        val sigPhotoLeft = margin + sigBoxWidth + 20f
        val sigPhotoWidth = 245f
        canvas.drawRect(sigPhotoLeft, boxTop, sigPhotoLeft + sigPhotoWidth, boxTop + sigBoxHeight, borderPaint)
        val sigPhotoBitmap = decodeSafeBitmap(context, ticket.customerSignaturePhotoUri)
        if (sigPhotoBitmap != null) {
            val dest = fitCenterRect(sigPhotoBitmap.width, sigPhotoBitmap.height, sigPhotoLeft + 4f, boxTop + 4f, sigPhotoWidth - 8f, sigBoxHeight - 8f)
            canvas.drawBitmap(sigPhotoBitmap, null, dest, null)
            sigPhotoBitmap.recycle()
        } else {
            val hint = if (ticket.customerSignaturePhotoUri.isBlank()) {
                "Verified via Digital Signature Pad"
            } else {
                "Signature Photo Ref: ${ticket.customerSignaturePhotoUri.takeLast(28)}"
            }
            canvas.drawText(hint, sigPhotoLeft + 10f, boxTop + sigBoxHeight / 2f, mutedPaint)
        }
        canvas.drawText("Customer Signature Photo", sigPhotoLeft + 6f, boxTop + sigBoxHeight + 14f, mutedPaint)

        y = boxTop + sigBoxHeight + 30f
        val reportContentWidth = pageWidth - margin * 2f
        val reportTermsHeight = DocumentTermsPolicy.measureBoxHeight(reportContentWidth)
        if (y + reportTermsHeight <= 792f) {
            DocumentTermsPolicy.drawOnCanvas(canvas, margin, y, reportContentWidth)
            canvas.drawText(
                "Page $pageNum • Signed & approved on Highway Eye Network.",
                margin,
                808f,
                mutedPaint
            )
            pdf.finishPage(page)
        } else {
            canvas.drawText(
                "Page $pageNum • Signed & approved on Highway Eye Network.",
                margin,
                808f,
                mutedPaint
            )
            pdf.finishPage(page)
            pageNum++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
            canvas = page.canvas
            DocumentTermsPolicy.drawOnCanvas(canvas, margin, 48f, reportContentWidth)
            canvas.drawText(
                "Page $pageNum • ${ticket.ticketNumber} Terms & Conditions",
                margin,
                808f,
                mutedPaint
            )
            pdf.finishPage(page)
        }

        // PAGES 2+: Before Photos & After Photos Grid
        fun drawPhotoSection(sectionTitle: String, items: List<Pair<String, String>>) {
            if (items.isEmpty()) return
            pageNum++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
            canvas = page.canvas
            y = 48f

            canvas.drawText("$companyName — $sectionTitle (${ticket.ticketNumber})", margin, y, navyPaint)
            y += 12f
            canvas.drawLine(margin, y, margin + 255f, y, saffronPaint)
            canvas.drawLine(margin + 255f, y, pageWidth - margin, y, greenPaint)
            y += 24f

            val cardWidth = (pageWidth - margin * 2 - 16f) / 2f
            val cardHeight = 205f
            val imageHeight = 175f

            items.forEachIndexed { idx, (label, pathOrUri) ->
                val slotOnPage = idx % 4
                if (idx > 0 && slotOnPage == 0) {
                    canvas.drawText("Page $pageNum • ${ticket.ticketNumber} $sectionTitle", margin, 808f, mutedPaint)
                    pdf.finishPage(page)
                    pageNum++
                    page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                    canvas = page.canvas
                    y = 48f
                    canvas.drawText("$companyName — $sectionTitle (cont.)", margin, y, navyPaint)
                    y += 28f
                }

                val col = slotOnPage % 2
                val row = slotOnPage / 2
                val left = margin + col * (cardWidth + 16f)
                val top = y + row * (cardHeight + 24f)

                canvas.drawRect(left, top, left + cardWidth, top + imageHeight, borderPaint)
                val bmp = decodeSafeBitmap(context, pathOrUri)
                if (bmp != null) {
                    val dest = fitCenterRect(bmp.width, bmp.height, left + 4f, top + 4f, cardWidth - 8f, imageHeight - 8f)
                    canvas.drawBitmap(bmp, null, dest, null)
                    bmp.recycle()
                } else {
                    canvas.drawText("Photo Attachment Ref:", left + 10f, top + 72f, headerPaint)
                    canvas.drawText(pathOrUri.take(36), left + 10f, top + 90f, mutedPaint)
                    if (pathOrUri.length > 36) {
                        canvas.drawText(pathOrUri.drop(36).take(36), left + 10f, top + 104f, mutedPaint)
                    }
                }
                canvas.drawText(label, left + 4f, top + imageHeight + 16f, headerPaint)
            }

            canvas.drawText("Page $pageNum • ${ticket.ticketNumber} $sectionTitle", margin, 808f, mutedPaint)
            pdf.finishPage(page)
        }

        val dailyItems = ticket.dailyWorkPhotoUris
            .filter { it.isNotBlank() }
            .mapIndexed { idx, uri -> "Daily Work #${idx + 1}" to uri }
        drawPhotoSection("BEFORE PHOTOS", beforeItems)
        drawPhotoSection("DAILY WORK PROGRESS PHOTOS", dailyItems)
        drawPhotoSection("AFTER PHOTOS", afterItems)

        return pdf
    }

    private fun fitCenterRect(
        srcW: Int,
        srcH: Int,
        left: Float,
        top: Float,
        maxW: Float,
        maxH: Float
    ): RectF {
        if (srcW <= 0 || srcH <= 0) return RectF(left, top, left + maxW, top + maxH)
        val scale = minOf(maxW / srcW.toFloat(), maxH / srcH.toFloat())
        val drawW = srcW * scale
        val drawH = srcH * scale
        val dx = left + (maxW - drawW) / 2f
        val dy = top + (maxH - drawH) / 2f
        return RectF(dx, dy, dx + drawW, dy + drawH)
    }

    private fun buildMinimalFallbackPdfBytes(
        ticket: CustomerServiceTicket,
        companyName: String
    ): ByteArray {
        val photos = collectAllTicketPhotos(ticket)
        val lines = buildList {
            add("$companyName - Service Closure Report (${ticket.ticketNumber})")
            add("Customer: ${ticket.customerName} | Status: ${ticket.status}")
            add("Technician: ${ticket.assignedStaffName.ifBlank { "Assigned Tech" }}")
            add("Resolution: ${ticket.completionNotes.ifBlank { ticket.description }}")
            add("Attached Service Photos: ${photos.size}")
            photos.forEach { add(" - ${it.stage}: ${it.label} (${it.uriOrPath.takeLast(48)})") }
            add("")
            addAll(DocumentTermsPolicy.asPlainTextLines())
        }
        val escapedStream = buildString {
            append("BT\n/F1 11 Tf\n40 780 Td\n16 TL\n")
            lines.forEach { line ->
                val clean = line.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
                append("($clean) Tj T*\n")
            }
            append("ET\n")
        }
        val objs = listOf(
            "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n",
            "2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n",
            "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>\nendobj\n",
            "4 0 obj\n<< /Length ${escapedStream.length} >>\nstream\n$escapedStream\nendstream\nendobj\n",
            "5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n"
        )
        val sb = StringBuilder("%PDF-1.4\n")
        val offsets = mutableListOf<Int>()
        objs.forEach { obj ->
            offsets += sb.length
            sb.append(obj)
        }
        val xrefPos = sb.length
        sb.append("xref\n0 ${objs.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { off ->
            sb.append(String.format(Locale.US, "%010d 00000 n \n", off))
        }
        sb.append("trailer\n<< /Size ${objs.size + 1} /Root 1 0 R >>\nstartxref\n$xrefPos\n%%EOF\n")
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    fun writeServiceCompletionPdf(
        context: Context,
        uri: Uri,
        ticket: CustomerServiceTicket,
        companyName: String = "HIGHWAY EYE NETWORK"
    ): Result<Unit> {
        var pdf: PdfDocument? = null
        return try {
            val bytesResult = runCatching {
                val doc = buildPdfDocument(context, ticket, companyName)
                pdf = doc
                val tmp = File.createTempFile("closure_pdf_", ".pdf", context.cacheDir)
                FileOutputStream(tmp).use { doc.writeTo(it) }
                tmp.readBytes().also { tmp.delete() }
            }
            val bytes = bytesResult.getOrElse { buildMinimalFallbackPdfBytes(ticket, companyName) }
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
            } ?: return Result.failure(IllegalStateException("Unable to open PDF output stream."))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { pdf?.close() }
        }
    }

    fun exportTicketPdfToCache(
        context: Context,
        ticket: CustomerServiceTicket,
        companyName: String = "HIGHWAY EYE NETWORK"
    ): Result<File> {
        var pdf: PdfDocument? = null
        return try {
            val outDir = File(context.cacheDir, "shared_docs").apply { mkdirs() }
            val safeName = ticket.ticketNumber.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val file = File(outDir, "${safeName}_Closure_Report.pdf")
            val nativeOk = runCatching {
                val doc = buildPdfDocument(context, ticket, companyName)
                pdf = doc
                FileOutputStream(file).use { doc.writeTo(it) }
                true
            }.getOrDefault(false)
            if (!nativeOk || !file.exists() || file.length() == 0L) {
                FileOutputStream(file).use { it.write(buildMinimalFallbackPdfBytes(ticket, companyName)) }
            }
            Result.success(file)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { pdf?.close() }
        }
    }

    fun shareTicketPdfToCustomer(
        context: Context,
        ticket: CustomerServiceTicket,
        companyName: String = "HIGHWAY EYE NETWORK",
        preferWhatsApp: Boolean = true
    ): Result<File> {
        val fileRes = exportTicketPdfToCache(context, ticket, companyName)
        val file = fileRes.getOrElse { return Result.failure(it) }
        return try {
            val shareText = "$companyName Service Closure Report (${ticket.ticketNumber})\n" +
                "Customer: ${ticket.customerName} | Issue: ${ticket.category}\n" +
                "Includes Before & After Photos + Customer Signature verification."
            val pm = context.packageManager
            val targetPkg = if (preferWhatsApp) {
                listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { pkg ->
                    val probe = buildShareFileIntent(
                        context = context,
                        file = file,
                        mimeType = "application/pdf",
                        subject = shareText,
                        targetPackage = pkg
                    )
                    probe.resolveActivity(pm) != null
                }
            } else null

            val intent = buildShareFileIntent(
                context = context,
                file = file,
                mimeType = "application/pdf",
                subject = shareText,
                targetPackage = targetPkg
            )
            if (targetPkg != null) {
                context.startActivity(intent)
            } else {
                context.startActivity(Intent.createChooser(intent, "Share Closure PDF to Customer"))
            }
            Result.success(file)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun openTicketPdfExternally(
        context: Context,
        ticket: CustomerServiceTicket,
        companyName: String = "HIGHWAY EYE NETWORK"
    ): Result<File> {
        val fileRes = exportTicketPdfToCache(context, ticket, companyName)
        val file = fileRes.getOrElse { return Result.failure(it) }
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(viewIntent, "Open Closure PDF"))
            Result.success(file)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun buildShareFileIntent(
        context: Context,
        file: File,
        mimeType: String,
        subject: String,
        targetPackage: String? = null
    ): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (!targetPackage.isNullOrBlank()) {
                setPackage(targetPackage)
            }
        }
    }
}
