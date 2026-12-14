package com.example.data

import android.content.Context
import android.net.Uri
import java.util.Locale

object AttendanceAndPayrollExporter {

    fun writeAttendanceSalaryCsv(
        context: Context,
        outputUri: Uri,
        attendance: List<AttendanceRecord>,
        salaryRecords: List<SalaryRecord>
    ): Result<Unit> {
        return try {
            val sb = StringBuilder()
            sb.appendLine("RECORD_TYPE,EMPLOYEE_ID,NAME,DATE_OR_MONTH,STATUS_OR_DAYS,AMOUNT_INR,LOCATION_OR_NOTES")
            attendance.forEach { a ->
                val cleanAddr = a.checkInAddress.replace(",", " ").replace("\n", " ")
                sb.appendLine("ATTENDANCE,${a.employeeId},${a.employeeName},${a.dateKey},${a.status},0,$cleanAddr")
            }
            salaryRecords.forEach { s ->
                sb.appendLine("SALARY,${s.employeeId},${s.staffName},${s.monthKey},${s.approvedWorkingDays}d,${"%.2f".format(Locale.US, s.netSalaryInr)},${s.status}")
            }
            context.contentResolver.openOutputStream(outputUri)?.use { stream ->
                stream.write(sb.toString().toByteArray(Charsets.UTF_8))
            } ?: return Result.failure(IllegalStateException("Unable to open CSV destination."))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
