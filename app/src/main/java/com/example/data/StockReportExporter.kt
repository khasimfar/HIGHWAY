package com.example.data

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Generates PDF, Excel-compatible CSV, and Print outputs for the Daily Stock Report
 * using zero external bloat (native Android PdfDocument + FileProvider + PrintManager).
 */
object StockReportExporter {

    private fun sharedDir(context: Context): File =
        File(context.cacheDir, "shared_docs").apply { mkdirs() }

    private fun shareFile(context: Context, file: File, mimeType: String, title: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    fun exportDailyReportCsv(
        context: Context,
        dateKey: String,
        officeLabel: String,
        rows: List<StockDailyReportRow>
    ): Result<File> = runCatching {
        val file = File(sharedDir(context), "daily_stock_report_${dateKey}.csv")
        val sb = StringBuilder()
        // UTF-8 BOM so Microsoft Excel opens Rupee symbol cleanly
        sb.append('\uFEFF')
        sb.append("Date,Location,Item Name,SKU,Category,Supplier,Unit,Opening,Purchased,Sold,Sales Return,Supplier Return,Damaged,Adj Net,Closing,Purchase Value (INR),Selling Value (INR),Status\n")
        for (r in rows) {
            val status = when {
                r.isOutOfStock -> "OUT OF STOCK"
                r.isLowStock -> "LOW STOCK"
                else -> "OK"
            }
            sb.append(
                listOf(
                    r.dateKey,
                    officeLabel,
                    r.productName,
                    r.sku,
                    r.category,
                    r.supplierName,
                    r.unit,
                    StockCalculator.formatQty(r.openingStock),
                    StockCalculator.formatQty(r.purchasedQty),
                    StockCalculator.formatQty(r.soldQty),
                    StockCalculator.formatQty(r.salesReturnQty),
                    StockCalculator.formatQty(r.supplierReturnQty),
                    StockCalculator.formatQty(r.damagedQty),
                    StockCalculator.formatQty(r.adjustmentNetQty),
                    StockCalculator.formatQty(r.closingStock),
                    String.format(Locale.US, "%.2f", r.totalPurchaseValue),
                    String.format(Locale.US, "%.2f", r.totalSellingValue),
                    status
                ).joinToString(",") { cell -> "\"${cell.replace("\"", "\"\"")}\"" }
            ).append('\n')
        }
        file.writeText(sb.toString(), Charsets.UTF_8)
        shareFile(context, file, "text/csv", "Daily Stock Report ($dateKey) - Excel/CSV")
        file
    }

    fun exportDailyReportPdf(
        context: Context,
        dateKey: String,
        officeLabel: String,
        rows: List<StockDailyReportRow>
    ): Result<File> = runCatching {
        val doc = PdfDocument()
        val pageWidth = 842 // A4 landscape in pt
        val pageHeight = 595
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 16f
            isFakeBoldText = true
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 10f
        }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 8.5f
            isFakeBoldText = true
        }
        val headerBg = Paint().apply { color = Color.parseColor("#1E3A8A") }
        val rowText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 8.2f
        }
        val alertText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#B91C1C")
            textSize = 8.2f
            isFakeBoldText = true
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#E2E8F0")
            strokeWidth = 0.75f
        }

        val cols = listOf(
            "Item / SKU" to 28f,
            "Category" to 198f,
            "Supplier" to 278f,
            "Open" to 362f,
            "In" to 404f,
            "Sold" to 442f,
            "S.Ret" to 480f,
            "Sup.R" to 522f,
            "Dmg" to 562f,
            "Close" to 600f,
            "Buy Val" to 650f,
            "Sell Val" to 720f,
            "Status" to 785f
        )

        val rowsPerPage = 22
        val chunks = rows.ifEmpty { emptyList() }.chunked(rowsPerPage).ifEmpty { listOf(emptyList()) }

        chunks.forEachIndexed { pageIndex, pageRows ->
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIndex + 1).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas

            canvas.drawText("HIGHWAY EYE NETWORK — DAILY STOCK REPORT", 28f, 34f, titlePaint)
            val totalBuy = rows.sumOf { it.totalPurchaseValue }
            val totalSell = rows.sumOf { it.totalSellingValue }
            canvas.drawText(
                "Date: $dateKey  |  Shop: $officeLabel  |  Items: ${rows.size}  |  Purchase Val: ₹${String.format(Locale.US, "%.2f", totalBuy)}  |  Selling Val: ₹${String.format(Locale.US, "%.2f", totalSell)}  |  Page ${pageIndex + 1}/${chunks.size}",
                28f, 52f, subPaint
            )

            var y = 66f
            canvas.drawRect(24f, y, pageWidth - 24f, y + 22f, headerBg)
            cols.forEach { (label, x) -> canvas.drawText(label, x, y + 14.5f, headerPaint) }
            y += 22f

            pageRows.forEach { r ->
                val p = if (r.isOutOfStock || r.isLowStock) alertText else rowText
                val status = when {
                    r.isOutOfStock -> "OUT"
                    r.isLowStock -> "LOW"
                    else -> "OK"
                }
                canvas.drawText("${r.productName.take(26)} (${r.sku.take(10)})", 28f, y + 14f, rowText)
                canvas.drawText(r.category.take(14), 198f, y + 14f, rowText)
                canvas.drawText(r.supplierName.take(14), 278f, y + 14f, rowText)
                canvas.drawText(StockCalculator.formatQty(r.openingStock), 362f, y + 14f, rowText)
                canvas.drawText(StockCalculator.formatQty(r.purchasedQty), 404f, y + 14f, rowText)
                canvas.drawText(StockCalculator.formatQty(r.soldQty), 442f, y + 14f, rowText)
                canvas.drawText(StockCalculator.formatQty(r.salesReturnQty), 480f, y + 14f, rowText)
                canvas.drawText(StockCalculator.formatQty(r.supplierReturnQty), 522f, y + 14f, rowText)
                canvas.drawText(StockCalculator.formatQty(r.damagedQty), 562f, y + 14f, rowText)
                canvas.drawText(StockCalculator.formatQty(r.closingStock), 600f, y + 14f, p)
                canvas.drawText("₹${String.format(Locale.US, "%.0f", r.totalPurchaseValue)}", 650f, y + 14f, rowText)
                canvas.drawText("₹${String.format(Locale.US, "%.0f", r.totalSellingValue)}", 720f, y + 14f, rowText)
                canvas.drawText(status, 785f, y + 14f, p)
                y += 20f
                canvas.drawLine(24f, y, pageWidth - 24f, y, linePaint)
            }

            doc.finishPage(page)
        }

        val file = File(sharedDir(context), "daily_stock_report_${dateKey}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        shareFile(context, file, "application/pdf", "Daily Stock Report ($dateKey) - PDF")
        file
    }

    fun printDailyReport(
        context: Context,
        dateKey: String,
        officeLabel: String,
        rows: List<StockDailyReportRow>
    ) {
        val totalBuy = rows.sumOf { it.totalPurchaseValue }
        val totalSell = rows.sumOf { it.totalSellingValue }
        val bodyRows = rows.joinToString("") { r ->
            val st = when {
                r.isOutOfStock -> "<span style='color:#B91C1C;font-weight:bold'>OUT</span>"
                r.isLowStock -> "<span style='color:#B45309;font-weight:bold'>LOW</span>"
                else -> "<span style='color:#047857'>OK</span>"
            }
            "<tr><td>${esc(r.productName)}<br><small>${esc(r.sku)}</small></td><td>${esc(r.category)}</td><td>${esc(r.supplierName)}</td>" +
                "<td>${StockCalculator.formatQty(r.openingStock)}</td><td>${StockCalculator.formatQty(r.purchasedQty)}</td>" +
                "<td>${StockCalculator.formatQty(r.soldQty)}</td><td>${StockCalculator.formatQty(r.salesReturnQty)}</td>" +
                "<td>${StockCalculator.formatQty(r.supplierReturnQty)}</td><td>${StockCalculator.formatQty(r.damagedQty)}</td>" +
                "<td><b>${StockCalculator.formatQty(r.closingStock)}</b> ${esc(r.unit)}</td>" +
                "<td>₹${String.format(Locale.US, "%.0f", r.totalPurchaseValue)}</td><td>₹${String.format(Locale.US, "%.0f", r.totalSellingValue)}</td><td>$st</td></tr>"
        }
        val html = """
            <html><head><meta charset="utf-8"><style>
            body{font-family:sans-serif;font-size:11px;color:#0F172A;margin:12px;}
            h2{margin:0 0 4px 0;color:#1E3A8A;}
            .meta{color:#475569;margin-bottom:10px;}
            table{width:100%;border-collapse:collapse;}
            th{background:#1E3A8A;color:#fff;padding:5px;text-align:left;font-size:10px;}
            td{border-bottom:1px solid #E2E8F0;padding:4px;font-size:10px;}
            </style></head><body>
            <h2>HIGHWAY EYE NETWORK — Daily Stock Report</h2>
            <div class="meta">Date: <b>$dateKey</b> | Location: <b>${esc(officeLabel)}</b> | Items: <b>${rows.size}</b> | Purchase Value: <b>₹${String.format(Locale.US, "%.2f", totalBuy)}</b> | Selling Value: <b>₹${String.format(Locale.US, "%.2f", totalSell)}</b></div>
            <table><tr><th>Item</th><th>Category</th><th>Supplier</th><th>Open</th><th>In</th><th>Sold</th><th>S.Ret</th><th>Sup.R</th><th>Dmg</th><th>Close</th><th>Buy Val</th><th>Sell Val</th><th>Status</th></tr>
            $bodyRows</table></body></html>
        """.trimIndent()

        val webView = WebView(context)
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                val pm = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
                val adapter = view.createPrintDocumentAdapter("StockReport_$dateKey")
                pm.print("Daily Stock Report $dateKey", adapter, PrintAttributes.Builder().build())
            }
        }
        webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }

    private fun esc(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
