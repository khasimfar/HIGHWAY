package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.AttendanceRecord
import com.example.data.DailySalaryDayStatus
import com.example.data.LeaveRequest
import com.example.data.SalaryPaymentRequest
import com.example.data.SalarySetting
import com.example.data.StaffSalaryDefaults
import com.example.data.UserProfile
import com.example.reminders.ReminderAlarmReceiver
import com.example.ui.modules.CalendarDayStatus
import com.example.ui.modules.EmployeeAttendanceCalendarCard
import com.example.ui.modules.SalaryPayrollScreen
import com.example.ui.modules.buildMonthlyCalendarDayStatusMap
import com.example.ui.modules.workingDaysForMonthKey
import com.example.ui.modules.workingDaysInMonth
import com.example.ui.modules.workingDaysInYear
import com.example.ui.theme.HighwayEyeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun `fixed staff monthly salary plans auto calculate 365 day rates and filter strictly by month`() {
        assertEquals(493.15, StaffSalaryDefaults.dailyRateFromMonthly365(15_000.0), 0.001)
        assertEquals(345.21, StaffSalaryDefaults.dailyRateFromMonthly365(10_500.0), 0.001)

        val anil = UserProfile(id = "u_anil", userId = "u_anil", name = "Anil", role = "STAFF", employeeId = "EMP-A1")
        val adil = UserProfile(id = "u_adil", userId = "u_adil", name = "Adil", role = "STAFF", employeeId = "EMP-A2")
        val rows = StaffSalaryDefaults.computeMonthlyRows(
            monthKey = "2026-12",
            daysInMonth = 31,
            staffMembers = listOf(anil, adil),
            attendance = listOf(
                AttendanceRecord(id = "a1", userId = "u_anil", dateKey = "2026-12-01", status = "CHECKED_OUT"),
                AttendanceRecord(id = "a2", userId = "u_anil", dateKey = "2026-12-02", status = "HALF_DAY"),
                AttendanceRecord(id = "a3", userId = "u_anil", dateKey = "2026-11-30", status = "CHECKED_OUT")
            ),
            salarySettings = emptyList()
        )
        assertEquals(listOf("Anil", "Adil", "Venkat", "Srikanth"), rows.map { it.name })
        assertEquals(15_000.0, rows[0].monthlyBaseSalaryInr, 0.001)
        assertEquals(1.5, rows[0].workedDays, 0.001)
        assertEquals(739.73, rows[0].earnedMonthlySalaryInr, 0.01)
        assertEquals(10_500.0, rows[1].monthlyBaseSalaryInr, 0.001)
        assertEquals(10_500.0, rows[2].monthlyBaseSalaryInr, 0.001)
        assertEquals(10_500.0, rows[3].monthlyBaseSalaryInr, 0.001)
    }

    @Test
    fun `8am wake alarm guard fires only once per day`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("highway_eye_reminders", Context.MODE_PRIVATE).edit().clear().commit()
        assertFalse(ReminderAlarmReceiver.hasWakeAlarmFiredToday(context))
        ReminderAlarmReceiver.markWakeAlarmFiredToday(context)
        assertTrue(ReminderAlarmReceiver.hasWakeAlarmFiredToday(context))
    }

    @Test
    fun `daily salary marks absent after 13 oclock honors admin override and deducts staff advances`() {
        fun timeAt(year: Int, monthZero: Int, day: Int, hour: Int, minute: Int): Long =
            Calendar.getInstance().apply {
                set(year, monthZero, day, hour, minute, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

        val anil = UserProfile(id = "u_anil", userId = "u_anil", name = "Anil", role = "STAFF", employeeId = "EMP-A1")
        val ravi = UserProfile(id = "u_ravi", userId = "u_ravi", name = "Ravi", role = "STAFF", employeeId = "EMP-R1")

        val attendance = listOf(
            // Day 1: checked in before 13:00 -> PRESENT
            AttendanceRecord(
                id = "d1", userId = "u_anil", dateKey = "2026-12-01",
                status = "CHECKED_OUT", checkInTimeMs = timeAt(2026, Calendar.DECEMBER, 1, 9, 30)
            ),
            // Day 2: checked in at 13:15 -> AUTO ABSENT
            AttendanceRecord(
                id = "d2", userId = "u_anil", dateKey = "2026-12-02",
                status = "CHECKED_OUT", checkInTimeMs = timeAt(2026, Calendar.DECEMBER, 2, 13, 15)
            ),
            // Day 3: late check-in, but Admin marked HALF_DAY override -> HALF_DAY wins!
            AttendanceRecord(
                id = "d3_late", userId = "u_anil", dateKey = "2026-12-03",
                status = "CHECKED_OUT", checkInTimeMs = timeAt(2026, Calendar.DECEMBER, 3, 14, 0)
            ),
            AttendanceRecord(
                id = "admin_u_anil_2026-12-03", userId = "u_anil", dateKey = "2026-12-03",
                status = "HALF_DAY", geofenceStatus = "ADMIN_MARKED",
                checkInTimeMs = timeAt(2026, Calendar.DECEMBER, 3, 10, 0)
            ),
            // Extra member Ravi present on Day 1
            AttendanceRecord(
                id = "r1", userId = "u_ravi", dateKey = "2026-12-01",
                status = "CHECKED_OUT", checkInTimeMs = timeAt(2026, Calendar.DECEMBER, 1, 8, 45)
            )
        )

        val requests = listOf(
            SalaryPaymentRequest(
                id = "adv_u_anil_2026-12_1",
                staffUid = "u_anil",
                staffName = "Anil",
                monthKey = "2026-12",
                requestedAmountInr = 300.0,
                notes = "[ADVANCE] Petrol cash advance",
                status = "PAID"
            ),
            SalaryPaymentRequest(
                id = "u_anil_2026-12",
                staffUid = "u_anil",
                staffName = "Anil",
                monthKey = "2026-12",
                requestedAmountInr = 9000.0,
                notes = "Monthly settlement",
                status = "PENDING"
            )
        )

        val rows = StaffSalaryDefaults.computeMonthlyRows(
            monthKey = "2026-12",
            daysInMonth = 31,
            staffMembers = listOf(anil, ravi),
            attendance = attendance,
            salarySettings = listOf(SalarySetting(staffUid = "u_ravi", staffName = "Ravi", dailyWageInr = 600.0)),
            paymentRequests = requests,
            todayKey = "2026-12-04",
            currentHourOfDay = 13 // 13:00 with no check-in -> Day 4 is auto ABSENT
        )

        assertTrue(rows.any { it.name == "Ravi" })
        val anilRow = rows.first { it.name == "Anil" }
        assertEquals(DailySalaryDayStatus.PRESENT, anilRow.dayEntries[0].status)
        assertEquals(DailySalaryDayStatus.ABSENT, anilRow.dayEntries[1].status)
        assertEquals(DailySalaryDayStatus.HALF_DAY, anilRow.dayEntries[2].status)
        assertEquals(DailySalaryDayStatus.ABSENT, anilRow.dayEntries[3].status)
        assertTrue(anilRow.todayAutoAbsentAfter1Pm)
        // 1 full (493.15) + 1 half (246.58) = 739.73; minus 300.00 advance = 439.73
        assertEquals(739.73, anilRow.earnedMonthlySalaryInr, 0.01)
        assertEquals(300.0, anilRow.advancePaidInr, 0.01)
        assertEquals(439.73, anilRow.netPayableInr, 0.01)

        val raviRow = rows.first { it.name == "Ravi" }
        assertEquals(600.0, raviRow.earnedMonthlySalaryInr, 0.01)
    }

    @Test
    fun `admin salary screen renders 365 day editable calendar and staff advance card`() {
        val admin = UserProfile(id = "adm_1", userId = "adm_1", name = "Admin", role = "ADMIN", employeeId = "ADM-1")
        val anil = UserProfile(id = "u_anil", userId = "u_anil", name = "Anil", role = "STAFF", employeeId = "EMP-A1")
        val currentMonth = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.US).format(java.util.Date())
        var markedStatus = ""

        composeRule.setContent {
            HighwayEyeTheme {
                SalaryPayrollScreen(
                    profile = admin,
                    staffMembers = listOf(anil),
                    attendance = emptyList(),
                    salarySettings = emptyList(),
                    salaryRecords = emptyList(),
                    paymentRequests = listOf(
                        SalaryPaymentRequest(
                            id = "adv_u_anil_${currentMonth}_1",
                            staffUid = "u_anil",
                            staffName = "Anil",
                            monthKey = currentMonth,
                            requestedAmountInr = 1500.0,
                            notes = "[ADVANCE] Mid-month cash advance",
                            status = "PAID"
                        )
                    ),
                    currencySymbol = "₹",
                    isBusy = false,
                    onSaveSalarySetting = { _, _, _, _, _ -> },
                    onCalculateMonthlySalary = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onSubmitSalaryRequest = { _, _, _, _, _ -> },
                    onReviewSalaryRequest = { _, _, _ -> },
                    onAdminMarkAttendanceForDate = { _, _, status, _ -> markedStatus = status },
                    onFeedback = {}
                )
            }
        }

        composeRule.onNodeWithTag("salary_365_calendar_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("salary_cutoff_13_badge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("salary_cal_day_${currentMonth}-01").performScrollTo().performClick()
        composeRule.onNodeWithTag("mark_day_present_button").performClick()
        assertEquals("PRESENT", markedStatus)

        composeRule.onNodeWithTag("salary_payroll_lazy_list")
            .performScrollToNode(hasTestTag("staff_advance_payments_card"))
        composeRule.onNodeWithTag("staff_advance_payments_card").assertIsDisplayed()
        composeRule.onNodeWithTag("open_record_advance_button").performScrollTo().assertIsDisplayed()
    }
}
