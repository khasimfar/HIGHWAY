package com.example.data

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class EmployeeExpenseSummary(
    val employeeId: String,
    val employeeName: String,
    val totalAmount: Double,
    val approvedAmount: Double,
    val pendingAmount: Double,
    val rejectedAmount: Double,
    val count: Int
)

object ExpenseReportExporter {

    fun summarizeByEmployee(expenses: List<ExpenseRecord>): List<EmployeeExpenseSummary> {
        return expenses
            .groupBy { it.employeeId.ifBlank { it.userId } to it.employeeName.ifBlank { "Staff" } }
            .map { (key, list) ->
                EmployeeExpenseSummary(
                    employeeId = key.first,
                    employeeName = key.second,
                    totalAmount = list.sumOf { it.amount },
                    approvedAmount = list.filter { it.approvalStatus == "APPROVED" }.sumOf { it.amount },
                    pendingAmount = list.filter { it.approvalStatus == "PENDING" }.sumOf { it.amount },
                    rejectedAmount = list.filter { it.approvalStatus == "REJECTED" }.sumOf { it.amount },
                    count = list.size
                )
            }
            .sortedByDescending { it.totalAmount }
    }

    fun writeExpensePdfToUri(
        context: Context,
        uri: Uri,
        expenses: List<ExpenseRecord>
    ): Result<Unit> {
        val pdfDocument = PdfDocument()
        return try {
            val summaries = summarizeByEmployee(expenses)
            val pageWidth = 595
            val pageHeight = 842
            val margin = 36f
            var pageNumber = 1
            var page = pdfDocument.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            var canvas = page.canvas
            var y = 48f

            val titlePaint = Paint().apply {
                color = Color.rgb(20, 44, 80)
                textSize = 16f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val subPaint = Paint().apply {
                color = Color.rgb(80, 90, 110)
                textSize = 10f
            }
            val headerPaint = Paint().apply {
                color = Color.rgb(20, 44, 80)
                textSize = 11f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val bodyPaint = Paint().apply {
                color = Color.rgb(23, 27, 35)
                textSize = 9.5f
            }
            val accentPaint = Paint().apply {
                color = Color.rgb(255, 153, 51)
                strokeWidth = 3f
            }

            fun startNextPageIfNeeded(requiredSpace: Float) {
                if (y + requiredSpace > pageHeight - margin) {
                    pdfDocument.finishPage(page)
                    pageNumber += 1
                    page = pdfDocument.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                    canvas = page.canvas
                    y = 46f
                }
            }

            canvas.drawText("HIGHWAY EYE NETWORK — Staff Expense & UPI Report", margin, y, titlePaint)
            y += 16f
            val generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
            canvas.drawText("Generated: $generatedAt | Records: ${expenses.size}", margin, y, subPaint)
            y += 10f
            canvas.drawLine(margin, y, pageWidth - margin, y, accentPaint)
            y += 20f

            canvas.drawText("Employee-Wise Summary", margin, y, headerPaint)
            y += 14f
            summaries.forEach { sum ->
                startNextPageIfNeeded(18f)
                val line = "${sum.employeeName} (${sum.employeeId}) | Claims: ${sum.count} | Total: INR ${"%.2f".format(sum.totalAmount)} | Approved: INR ${"%.2f".format(sum.approvedAmount)} | Pending: INR ${"%.2f".format(sum.pendingAmount)}"
                canvas.drawText(line.take(96), margin, y, bodyPaint)
                y += 14f
            }

            y += 12f
            startNextPageIfNeeded(28f)
            canvas.drawText("Detailed Expense Ledger", margin, y, headerPaint)
            y += 14f

            expenses.forEach { exp ->
                startNextPageIfNeeded(32f)
                val line1 = "${exp.expenseDate} | ${exp.employeeName} | ${ExpenseCategory.fromRaw(exp.category).label} | INR ${"%.2f".format(exp.amount)} | ${exp.approvalStatus}"
                val line2 = "Method: ${exp.paymentMethod} | Ref: ${exp.transactionReference.ifBlank { "N/A" }} | UPI: ${exp.upiStatus} | ${exp.description.take(45)}"
                canvas.drawText(line1.take(98), margin, y, bodyPaint)
                y += 12f
                canvas.drawText(line2.take(98), margin + 8f, y, subPaint)
                y += 15f
            }

            pdfDocument.finishPage(page)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                pdfDocument.writeTo(out)
            } ?: return Result.failure(IllegalStateException("Unable to open destination PDF stream."))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            pdfDocument.close()
        }
    }

    fun writeExpenseCsvToUri(
        context: Context,
        uri: Uri,
        expenses: List<ExpenseRecord>
    ): Result<Unit> {
        return try {
            val summaries = summarizeByEmployee(expenses)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
                    writer.appendLine("Employee ID,Employee Name,Claim Count,Total INR,Approved INR,Pending INR,Rejected INR")
                    summaries.forEach { sum ->
                        writer.appendLine(
                            listOf(
                                csvCell(sum.employeeId),
                                csvCell(sum.employeeName),
                                sum.count.toString(),
                                "%.2f".format(Locale.US, sum.totalAmount),
                                "%.2f".format(Locale.US, sum.approvedAmount),
                                "%.2f".format(Locale.US, sum.pendingAmount),
                                "%.2f".format(Locale.US, sum.rejectedAmount)
                            ).joinToString(",")
                        )
                    }
                    writer.appendLine()
                    writer.appendLine("Expense ID,Date,Employee ID,Employee Name,Category,Amount INR,Payment Method,UPI Payee ID,Transaction Reference,UPI Status,Approval Status,Approved By,Rejection Reason,Odometer KM,Description")
                    expenses.forEach { exp ->
                        writer.appendLine(
                            listOf(
                                csvCell(exp.id),
                                csvCell(exp.expenseDate),
                                csvCell(exp.employeeId),
                                csvCell(exp.employeeName),
                                csvCell(ExpenseCategory.fromRaw(exp.category).label),
                                "%.2f".format(Locale.US, exp.amount),
                                csvCell(exp.paymentMethod),
                                csvCell(exp.upiPayeeId),
                                csvCell(exp.transactionReference),
                                csvCell(exp.upiStatus),
                                csvCell(exp.approvalStatus),
                                csvCell(exp.approvedBy),
                                csvCell(exp.rejectionReason),
                                exp.odometerKm.toString(),
                                csvCell(exp.description)
                            ).joinToString(",")
                        )
                    }
                }
            } ?: return Result.failure(IllegalStateException("Unable to open destination CSV stream."))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun csvCell(raw: String): String {
        val escaped = raw.replace("\"", "\"\"")
        return "\"$escaped\""
    }
}
