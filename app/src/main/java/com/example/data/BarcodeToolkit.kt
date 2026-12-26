package com.example.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.MultiFormatWriter
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object BarcodeToolkit {

    private val SUPPORTED_ITEM_FORMATS = listOf(
        BarcodeFormat.EAN_13,
        BarcodeFormat.EAN_8,
        BarcodeFormat.UPC_A,
        BarcodeFormat.UPC_E,
        BarcodeFormat.CODE_128,
        BarcodeFormat.CODE_39,
        BarcodeFormat.CODE_93,
        BarcodeFormat.ITF,
        BarcodeFormat.CODABAR,
        BarcodeFormat.QR_CODE,
        BarcodeFormat.DATA_MATRIX
    )

    fun computeEan13CheckDigit(twelveDigits: String): Int {
        val clean = twelveDigits.filter { it.isDigit() }.padStart(12, '0').takeLast(12)
        var sum = 0
        for (i in 0 until 12) {
            val digit = clean[i] - '0'
            sum += if (i % 2 == 0) digit else digit * 3
        }
        return (10 - (sum % 10)) % 10
    }

    fun isValidEan13(code: String): Boolean {
        val clean = code.trim()
        if (clean.length != 13 || !clean.all { it.isDigit() }) return false
        val expected = computeEan13CheckDigit(clean.take(12))
        return (clean[12] - '0') == expected
    }

    /**
     * Generates an India GS1 prefix (890) valid 13-digit EAN-13 barcode with Modulo-10 check digit.
     */
    fun generateEan13Barcode(seed: Long = System.currentTimeMillis()): String {
        val positive = abs(seed)
        val body9 = (positive % 1_000_000_000L).toString().padStart(9, '0')
        val twelve = "890$body9"
        val check = computeEan13CheckDigit(twelve)
        return "$twelve$check"
    }

    fun generateBarcodeForItem(
        sku: String,
        seed: Long = System.currentTimeMillis(),
        preferEan13: Boolean = true
    ): String {
        if (preferEan13) {
            val skuHash = abs(sku.trim().hashCode().toLong())
            val combinedSeed = (seed % 100_000_000L) * 10L + (skuHash % 997L)
            return generateEan13Barcode(combinedSeed)
        }
        val cleanSku = sku.trim().uppercase(Locale.US).replace(Regex("[^A-Z0-9-]"), "").take(12)
            .ifBlank { (abs(seed) % 999999L).toString().padStart(6, '0') }
        val suffix = (abs(seed) % 10_000L).toString().padStart(4, '0')
        return "HEN-$cleanSku-$suffix"
    }

    fun generateBarcodeBitmap(
        content: String,
        widthPx: Int = 680,
        heightPx: Int = 180
    ): Bitmap? {
        val trimmed = content.trim()
        if (trimmed.isBlank()) return null
        val format = if (isValidEan13(trimmed)) BarcodeFormat.EAN_13 else BarcodeFormat.CODE_128
        return runCatching {
            val hints = mapOf(
                EncodeHintType.MARGIN to 2
            )
            val matrix = MultiFormatWriter().encode(
                trimmed,
                format,
                widthPx.coerceAtLeast(180),
                heightPx.coerceAtLeast(80),
                hints
            )
            val w = matrix.width
            val h = matrix.height
            val pixels = IntArray(w * h)
            for (y in 0 until h) {
                val offset = y * w
                for (x in 0 until w) {
                    pixels[offset + x] = if (matrix.get(x, y)) AndroidColor.BLACK else AndroidColor.WHITE
                }
            }
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, w, 0, 0, w, h)
            }
        }.getOrNull()
    }

    fun decodeBarcodeFromBitmap(bitmap: Bitmap): String? {
        return runCatching {
            val w = bitmap.width
            val h = bitmap.height
            if (w <= 0 || h <= 0) return@runCatching null
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            val source = RGBLuminanceSource(w, h, pixels)
            val binaryBitmap = BinaryBitmap(HybridBinarizer(source))
            val hints = mapOf(
                DecodeHintType.POSSIBLE_FORMATS to SUPPORTED_ITEM_FORMATS,
                DecodeHintType.TRY_HARDER to true
            )
            MultiFormatReader().decode(binaryBitmap, hints).text?.trim()?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun lookupProductByBarcode(
        products: List<BusinessProduct>,
        query: String
    ): BusinessProduct? {
        val q = query.trim()
        if (q.isBlank()) return null
        return products.firstOrNull { it.barcode.trim() == q }
            ?: products.firstOrNull { it.barcode.trim().equals(q, ignoreCase = true) }
            ?: products.firstOrNull { it.sku.trim().equals(q, ignoreCase = true) }
    }

    fun exportBarcodeLabelPdf(
        context: Context,
        product: BusinessProduct,
        companyConfig: CompanyConfig = CompanyConfig()
    ): Result<File> {
        var pdf: PdfDocument? = null
        return try {
            val outDir = File(context.cacheDir, "shared_docs").apply { mkdirs() }
            val safeSku = product.sku.ifBlank { product.id }.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val file = File(outDir, "Barcode_${safeSku}.pdf")
            val nativeOk = runCatching {
                val doc = PdfDocument()
                pdf = doc
                val page = doc.startPage(PdfDocument.PageInfo.Builder(420, 260, 1).create())
                val canvas = page.canvas
                val headerPaint = Paint().apply {
                    color = AndroidColor.rgb(20, 44, 80)
                    textSize = 13f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val bodyPaint = Paint().apply {
                    color = AndroidColor.rgb(25, 30, 38)
                    textSize = 10.5f
                }
                val boldBodyPaint = Paint().apply {
                    color = AndroidColor.rgb(25, 30, 38)
                    textSize = 11.5f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val mutedPaint = Paint().apply {
                    color = AndroidColor.rgb(95, 102, 115)
                    textSize = 9f
                }
                val borderPaint = Paint().apply {
                    color = AndroidColor.rgb(180, 190, 205)
                    style = Paint.Style.STROKE
                    strokeWidth = 1.5f
                }

                canvas.drawRect(14f, 14f, 406f, 246f, borderPaint)
                canvas.drawText(companyConfig.companyName.take(36), 24f, 36f, headerPaint)
                canvas.drawText(product.name.take(42), 24f, 56f, boldBodyPaint)
                canvas.drawText(
                    "SKU: ${product.sku}  |  HSN: ${product.hsnCode}  |  GST: ${product.gstRatePercent.toInt()}%",
                    24f,
                    72f,
                    mutedPaint
                )
                canvas.drawText(
                    "MRP / Sell: ${companyConfig.currencySymbol}${String.format(Locale.US, "%.2f", product.sellingPrice)} / ${product.unit}",
                    24f,
                    88f,
                    bodyPaint
                )

                val code = product.barcode.ifBlank { product.sku }
                val bmp = generateBarcodeBitmap(code, widthPx = 360, heightPx = 96)
                if (bmp != null) {
                    canvas.drawBitmap(bmp, null, RectF(30f, 102f, 390f, 196f), null)
                    bmp.recycle()
                }
                val centerPaint = Paint(boldBodyPaint).apply {
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.MONOSPACE
                }
                canvas.drawText(code, 210f, 214f, centerPaint)
                canvas.drawText("Scan to Track Material & Bill", 210f, 232f, Paint(mutedPaint).apply { textAlign = Paint.Align.CENTER })
                doc.finishPage(page)
                FileOutputStream(file).use { doc.writeTo(it) }
                true
            }.getOrDefault(false)

            if (!nativeOk || !file.exists() || file.length() == 0L) {
                val fallbackBytes = buildFallbackPdfBytes(
                    title = "${companyConfig.companyName} - Item Barcode Label",
                    lines = listOf(
                        "Item: ${product.name}",
                        "SKU: ${product.sku} | Barcode: ${product.barcode.ifBlank { product.sku }}",
                        "Category: ${product.category} | HSN: ${product.hsnCode}",
                        "Selling Price: ${companyConfig.currencySymbol}${String.format(Locale.US, "%.2f", product.sellingPrice)} | GST: ${product.gstRatePercent}%"
                    )
                )
                FileOutputStream(file).use { it.write(fallbackBytes) }
            }
            Result.success(file)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { pdf?.close() }
        }
    }

    fun exportGstDocumentPdf(
        context: Context,
        doc: GstDocument,
        companyConfig: CompanyConfig = CompanyConfig()
    ): Result<File> {
        var pdf: PdfDocument? = null
        return try {
            val outDir = File(context.cacheDir, "shared_docs").apply { mkdirs() }
            val safeNum = doc.docNumber.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val file = File(outDir, "Bill_${safeNum}.pdf")
            val lineItems = GstBillingCalculator.decodeItems(doc.itemsJson)
            val docType = GstDocumentType.fromRaw(doc.docType)

            val nativeOk = runCatching {
                val pdfDoc = PdfDocument()
                pdf = pdfDoc
                val pageWidth = 595
                val pageHeight = 842
                val margin = 36f

                val navyPaint = Paint().apply {
                    color = AndroidColor.rgb(20, 44, 80)
                    textSize = 16f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val headerPaint = Paint().apply {
                    color = AndroidColor.rgb(20, 44, 80)
                    textSize = 10.5f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val bodyPaint = Paint().apply {
                    color = AndroidColor.rgb(25, 30, 38)
                    textSize = 9.5f
                }
                val mutedPaint = Paint().apply {
                    color = AndroidColor.rgb(90, 98, 112)
                    textSize = 8.5f
                }
                val saffronPaint = Paint().apply {
                    color = AndroidColor.rgb(255, 153, 51)
                    strokeWidth = 3f
                }
                val greenPaint = Paint().apply {
                    color = AndroidColor.rgb(19, 136, 8)
                    strokeWidth = 3f
                }
                val linePaint = Paint().apply {
                    color = AndroidColor.rgb(205, 212, 222)
                    strokeWidth = 1f
                }

                var pageNum = 1
                var page = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                var canvas = page.canvas
                var y = 44f

                canvas.drawText(companyConfig.companyName, margin, y, navyPaint)
                y += 14f
                canvas.drawText(
                    "${docType.label} (${doc.status})  •  Bill No: ${doc.docNumber}  •  FY ${doc.financialYear}",
                    margin,
                    y,
                    headerPaint
                )
                y += 12f
                val gstLine = buildString {
                    if (companyConfig.businessGstin.isNotBlank()) append("GSTIN: ${companyConfig.businessGstin}  •  ")
                    append("State: ${companyConfig.businessState}  •  ${companyConfig.office1Address}")
                }
                canvas.drawText(gstLine.take(92), margin, y, mutedPaint)
                y += 8f
                canvas.drawLine(margin, y, margin + 260f, y, saffronPaint)
                canvas.drawLine(margin + 260f, y, pageWidth - margin, y, greenPaint)
                y += 18f

                val dateLabel = doc.createdAt?.toDate()?.let {
                    SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(it)
                } ?: SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(Date())

                canvas.drawText("Billed To: ${doc.partyName}", margin, y, headerPaint)
                canvas.drawText("Date: $dateLabel", 360f, y, bodyPaint)
                y += 14f
                if (doc.partyPhone.isNotBlank() || doc.partyGstin.isNotBlank()) {
                    canvas.drawText(
                        "Phone: ${doc.partyPhone.ifBlank { "-" }}  |  Party GSTIN: ${doc.partyGstin.ifBlank { "Unregistered" }}",
                        margin,
                        y,
                        bodyPaint
                    )
                    y += 13f
                }
                if (doc.partyAddress.isNotBlank()) {
                    canvas.drawText("Address: ${doc.partyAddress.take(76)}", margin, y, mutedPaint)
                    y += 13f
                }
                canvas.drawText("Place of Supply: ${doc.placeOfSupply} (${if (doc.isInterState) "IGST" else "CGST + SGST"})", margin, y, mutedPaint)
                y += 16f

                // Table header
                canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
                y += 13f
                canvas.drawText("#  Item / Barcode", margin, y, headerPaint)
                canvas.drawText("HSN", 265f, y, headerPaint)
                canvas.drawText("Qty", 315f, y, headerPaint)
                canvas.drawText("Rate", 365f, y, headerPaint)
                canvas.drawText("GST", 425f, y, headerPaint)
                canvas.drawText("Total", 485f, y, headerPaint)
                y += 6f
                canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
                y += 14f

                val sym = companyConfig.currencySymbol
                lineItems.forEachIndexed { idx, item ->
                    if (y > 720f) {
                        canvas.drawText("Page $pageNum • ${doc.docNumber}", margin, 810f, mutedPaint)
                        pdfDoc.finishPage(page)
                        pageNum++
                        page = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                        canvas = page.canvas
                        y = 48f
                    }
                    canvas.drawText("${idx + 1}. ${item.name.take(30)}", margin, y, bodyPaint)
                    canvas.drawText(item.hsnSac.take(8), 265f, y, bodyPaint)
                    canvas.drawText("${trimQty(item.qty)} ${item.unit.take(4)}", 315f, y, bodyPaint)
                    canvas.drawText("$sym${fmt2(item.rate)}", 365f, y, bodyPaint)
                    canvas.drawText("${item.gstRatePercent.toInt()}%", 425f, y, bodyPaint)
                    canvas.drawText("$sym${fmt2(item.lineTotal)}", 485f, y, headerPaint)
                    y += 12f
                    val bcLabel = item.barcode.ifBlank { item.sku }
                    if (bcLabel.isNotBlank()) {
                        canvas.drawText("   Barcode: $bcLabel", margin, y, mutedPaint)
                        y += 12f
                    } else {
                        y += 3f
                    }
                }

                y += 6f
                canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
                y += 16f

                canvas.drawText("Taxable Total: $sym${fmt2(doc.taxableTotal)}", 340f, y, bodyPaint)
                y += 14f
                if (doc.cgstTotal > 0 || doc.sgstTotal > 0) {
                    canvas.drawText("CGST: $sym${fmt2(doc.cgstTotal)}   SGST: $sym${fmt2(doc.sgstTotal)}", 340f, y, bodyPaint)
                    y += 14f
                }
                if (doc.igstTotal > 0) {
                    canvas.drawText("IGST: $sym${fmt2(doc.igstTotal)}", 340f, y, bodyPaint)
                    y += 14f
                }
                if (doc.roundOff != 0.0) {
                    canvas.drawText("Round Off: $sym${fmt2(doc.roundOff)}", 340f, y, mutedPaint)
                    y += 14f
                }
                canvas.drawText("Grand Total: $sym${fmt2(doc.grandTotal)}", 340f, y, navyPaint)
                y += 16f
                canvas.drawText(
                    "Paid (${doc.paymentMode}): $sym${fmt2(doc.paidAmount)}   |   Balance Due: $sym${fmt2(doc.balanceDue)}",
                    margin,
                    y,
                    headerPaint
                )
                val contentWidth = pageWidth - margin * 2f
                val termsHeight = DocumentTermsPolicy.measureBoxHeight(contentWidth)
                val isEstimateOrQuotation = docType == GstDocumentType.ESTIMATE_QUOTATION

                if (isEstimateOrQuotation) {
                    y += 14f
                    if (y + termsHeight > 792f) {
                        canvas.drawText("Page $pageNum • ${doc.docNumber}", margin, 810f, mutedPaint)
                        pdfDoc.finishPage(page)
                        pageNum++
                        page = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                        canvas = page.canvas
                        y = 44f
                    }
                    y = DocumentTermsPolicy.drawOnCanvas(canvas, margin, y, contentWidth) + 14f
                }

                val effectiveUpiId = UpiPaymentHelper.resolveCompanyUpiId(companyConfig.upiId)
                val upiPayAmount = if (doc.balanceDue > 0.0) doc.balanceDue else doc.grandTotal
                val upiPayload = UpiPaymentHelper.buildUpiUri(
                    payeeUpiId = effectiveUpiId,
                    payeeName = UpiPaymentHelper.DEFAULT_PAYEE_NAME,
                    amount = upiPayAmount,
                    transactionReference = doc.docNumber,
                    description = "${companyConfig.companyName} ${doc.docNumber}"
                ).toString()
                val qrBmp = runCatching {
                    val matrix = MultiFormatWriter().encode(
                        upiPayload,
                        BarcodeFormat.QR_CODE,
                        180,
                        180,
                        mapOf(EncodeHintType.MARGIN to 1)
                    )
                    Bitmap.createBitmap(180, 180, Bitmap.Config.ARGB_8888).apply {
                        for (px in 0 until 180) {
                            for (py in 0 until 180) {
                                setPixel(px, py, if (matrix[px, py]) AndroidColor.BLACK else AndroidColor.WHITE)
                            }
                        }
                    }
                }.getOrNull()

                if (y > 670f) {
                    canvas.drawText("Page $pageNum • ${doc.docNumber}", margin, 810f, mutedPaint)
                    pdfDoc.finishPage(page)
                    pageNum++
                    page = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                    canvas = page.canvas
                    y = 48f
                } else {
                    y += 12f
                }

                val qrTopY = y
                canvas.drawText("Scan & Pay via UPI QR", margin, y, navyPaint)
                y += 14f
                canvas.drawText("UPI ID: $effectiveUpiId  (${UpiPaymentHelper.DEFAULT_PAYEE_NAME})", margin, y, headerPaint)
                y += 14f
                if (companyConfig.bankDetails.isNotBlank()) {
                    canvas.drawText(companyConfig.bankDetails.take(56), margin, y, mutedPaint)
                    y += 14f
                }
                if (doc.notes.isNotBlank()) {
                    canvas.drawText("Notes: ${doc.notes.take(56)}", margin, y, mutedPaint)
                    y += 14f
                }
                if (qrBmp != null) {
                    val dst = RectF(pageWidth - margin - 102f, qrTopY - 8f, pageWidth - margin, qrTopY + 94f)
                    canvas.drawBitmap(qrBmp, null, dst, null)
                }

                if (!isEstimateOrQuotation) {
                    y = maxOf(y + 10f, qrTopY + 102f)
                    if (y + termsHeight > 792f) {
                        canvas.drawText("Page $pageNum • ${doc.docNumber}", margin, 810f, mutedPaint)
                        pdfDoc.finishPage(page)
                        pageNum++
                        page = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                        canvas = page.canvas
                        y = 44f
                    }
                    DocumentTermsPolicy.drawOnCanvas(canvas, margin, y, contentWidth)
                }

                canvas.drawText(
                    "Page $pageNum • ${companyConfig.companyName} • Authorised Signatory: ${companyConfig.authorizedSignatory}",
                    margin,
                    810f,
                    mutedPaint
                )
                pdfDoc.finishPage(page)
                FileOutputStream(file).use { pdfDoc.writeTo(it) }
                true
            }.getOrDefault(false)

            if (!nativeOk || !file.exists() || file.length() == 0L) {
                val sym = companyConfig.currencySymbol
                val lines = buildList {
                    add("${companyConfig.companyName} - ${docType.label} (${doc.docNumber})")
                    add("Party: ${doc.partyName} | Status: ${doc.status}")
                    add("Taxable: $sym${fmt2(doc.taxableTotal)} | CGST: $sym${fmt2(doc.cgstTotal)} | SGST: $sym${fmt2(doc.sgstTotal)} | IGST: $sym${fmt2(doc.igstTotal)}")
                    add("Grand Total: $sym${fmt2(doc.grandTotal)} | Paid: $sym${fmt2(doc.paidAmount)} | Due: $sym${fmt2(doc.balanceDue)}")
                    lineItems.forEachIndexed { i, it ->
                        add(" ${i + 1}. ${it.name} [BC:${it.barcode.ifBlank { it.sku }}] x${trimQty(it.qty)} @ $sym${fmt2(it.rate)} = $sym${fmt2(it.lineTotal)}")
                    }
                    add("")
                    addAll(DocumentTermsPolicy.asPlainTextLines())
                }
                FileOutputStream(file).use { it.write(buildFallbackPdfBytes(doc.docNumber, lines)) }
            }
            Result.success(file)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { pdf?.close() }
        }
    }

    private fun trimQty(q: Double): String =
        if (q % 1.0 == 0.0) q.toLong().toString() else String.format(Locale.US, "%.2f", q)

    private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)

    private fun buildFallbackPdfBytes(title: String, lines: List<String>): ByteArray {
        val allLines = listOf(title) + lines
        val escapedStream = buildString {
            append("BT\n/F1 11 Tf\n40 780 Td\n16 TL\n")
            allLines.forEach { line ->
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

    fun openPdfFile(context: Context, file: File, chooserTitle: String = "Open PDF"): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }

    fun sharePdfFile(context: Context, file: File, subject: String): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share PDF"))
    }
}

@Composable
fun ItemBarcodeCardImage(
    barcode: String,
    modifier: Modifier = Modifier,
    heightDp: Dp = 68.dp
) {
    val clean = barcode.trim()
    val bitmap = remember(clean) {
        if (clean.isNotBlank()) BarcodeToolkit.generateBarcodeBitmap(clean, widthPx = 640, heightPx = 150)
        else null
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.White, RoundedCornerShape(10.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Barcode for $clean",
                contentScale = ContentScale.FillBounds,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heightDp)
            )
            Text(
                text = clean,
                style = MaterialTheme.typography.labelLarge,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = Color.Black,
                textAlign = TextAlign.Center
            )
        } else {
            Text(
                text = if (clean.isBlank()) "No barcode assigned" else clean,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = Color.DarkGray,
                textAlign = TextAlign.Center
            )
        }
    }
}
