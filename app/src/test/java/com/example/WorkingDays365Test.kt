package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.example.data.AttendanceRecord
import com.example.data.LeaveRequest
import com.example.data.UserProfile
import com.example.ui.modules.CalendarDayStatus
import com.example.ui.modules.EmployeeAttendanceCalendarCard
import com.example.ui.modules.SalaryPayrollScreen
import com.example.ui.modules.buildMonthlyCalendarDayStatusMap
import com.example.ui.modules.workingDaysForMonthKey
import com.example.ui.modules.workingDaysInMonth
import com.example.ui.modules.workingDaysInYear
import com.example.ui.theme.HighwayEyeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkingDays365Test {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `all 365 days in 2026 and 366 days in leap year 2024 are working days`() {
        assertEquals(365, workingDaysInYear(2026))
        assertEquals(366, workingDaysInYear(2024))

        val sum2026 = (0..11).sumOf { month -> workingDaysInMonth(2026, month) }
        val sum2024 = (0..11).sumOf { month -> workingDaysInMonth(2024, month) }
        assertEquals(365, sum2026)
        assertEquals(366, sum2024)

        assertEquals(31 to 365, workingDaysForMonthKey("2026-12"))
        assertEquals(28 to 365, workingDaysForMonthKey("2026-02"))
        assertEquals(29 to 366, workingDaysForMonthKey("2024-02"))
    }

    @Test
    fun `unmarked past Sunday is treated as working day ABSENT while checked-in Sunday is PRESENT`() {
        // 2026-12-06 is a Sunday, 2026-12-13 is a Sunday
        val dec6Cal = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 6) }
        assertEquals(Calendar.SUNDAY, dec6Cal.get(Calendar.DAY_OF_WEEK))

        val map = buildMonthlyCalendarDayStatusMap(
            monthRecords = listOf(
                AttendanceRecord(
                    id = "att_sun_13",
                    userId = "u1",
                    dateKey = "2026-12-13",
                    status = "CHECKED_OUT"
                )
            ),
            approvedLeaves = listOf(
                LeaveRequest(
                    id = "lv_sun_20",
                    userId = "u1",
                    startDate = "2026-12-20",
                    endDate = "2026-12-20",
                    status = "APPROVED"
                )
            ),
            year = 2026,
            monthZeroBased = Calendar.DECEMBER,
            daysInMonth = 31,
            todayKey = "2026-12-21"
        )

        // Past unmarked Sunday 2026-12-06 is an active working day -> ABSENT (not off)
        assertEquals(CalendarDayStatus.ABSENT, map["2026-12-06"]?.first)
        // Checked-in Sunday 2026-12-13 -> PRESENT
        assertEquals(CalendarDayStatus.PRESENT, map["2026-12-13"]?.first)
        // Approved leave Sunday 2026-12-20 -> LEAVE
        assertEquals(CalendarDayStatus.LEAVE, map["2026-12-20"]?.first)
    }

    @Test
    fun `attendance calendar card shows 365 working days badge and payroll shows 365 days subtitle`() {
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)
        val expectedDays = workingDaysInYear(currentYear)
        val staff = UserProfile(
            id = "u1",
            userId = "u1",
            name = "Ravi Kumar",
            role = "STAFF",
            employeeId = "EMP-01"
        )

        composeRule.setContent {
            HighwayEyeTheme {
                EmployeeAttendanceCalendarCard(
                    isAdmin = false,
                    currentUser = staff,
                    staffUsers = emptyList(),
                    records = emptyList(),
                    leaves = emptyList(),
                    selectedDateKey = null,
                    onSelectDateKey = {},
                    selectedEmployeeUid = null,
                    onSelectEmployeeUid = {}
                )
            }
        }
        composeRule.onNodeWithTag("calendar_365_working_badge").assertIsDisplayed()
        composeRule.onNodeWithText("$expectedDays WORKING DAYS/YR").assertIsDisplayed()
    }

    @Test
    fun `salary payroll screen displays 365 working days policy`() {
        val staff = UserProfile(
            id = "u1",
            userId = "u1",
            name = "Ravi Kumar",
            role = "STAFF",
            employeeId = "EMP-01"
        )
        composeRule.setContent {
            HighwayEyeTheme {
                SalaryPayrollScreen(
                    profile = staff,
                    staffMembers = listOf(staff),
                    attendance = emptyList(),
                    salarySettings = emptyList(),
                    salaryRecords = emptyList(),
                    paymentRequests = emptyList(),
                    currencySymbol = "₹",
                    isBusy = false,
                    onSaveSalarySetting = { _, _, _, _, _ -> },
                    onCalculateMonthlySalary = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onSubmitSalaryRequest = { _, _, _, _, _ -> },
                    onReviewSalaryRequest = { _, _, _ -> },
                    onFeedback = {}
                )
            }
        }
        composeRule.onNodeWithTag("payroll_365_policy_subtitle").assertIsDisplayed()
    }
}
