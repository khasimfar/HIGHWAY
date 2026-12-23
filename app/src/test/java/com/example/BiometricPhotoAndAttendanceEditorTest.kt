package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.data.AttendanceRecord
import com.example.data.UserProfile
import com.example.ui.modules.AdminAllStaffAttendanceEditorCard
import com.example.ui.modules.AttendanceScreen
import com.example.ui.modules.resolveAllStaffAttendanceForDate
import com.example.ui.theme.HighwayEyeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BiometricPhotoAndAttendanceEditorTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val adminProfile = UserProfile(
        userId = "admin_1",
        name = "Admin Owner",
        email = "admin@anamnetworks.com",
        role = "ADMIN",
        active = true,
        employeeId = "ADM-001"
    )

    private val anil = UserProfile(
        userId = "staff_anil",
        name = "Anil",
        email = "anil@gmail.com",
        role = "STAFF",
        active = true,
        employeeId = "EMP-001"
    )

    private val adil = UserProfile(
        userId = "staff_adil",
        name = "Adil",
        email = "adil@gmail.com",
        role = "STAFF",
        active = true,
        employeeId = "EMP-002"
    )

    private fun msFor(year: Int, monthZero: Int, day: Int, hour: Int, min: Int): Long =
        Calendar.getInstance().apply {
            set(year, monthZero, day, hour, min, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun `resolveAllStaffAttendanceForDate marks unchecked and post-13 cutoff as absent`() {
        val records = listOf(
            // Anil checked in on time at 09:30 on 2026-12-19
            AttendanceRecord(
                id = "r1",
                userId = anil.userId,
                employeeId = anil.employeeId,
                employeeName = anil.name,
                dateKey = "2026-12-19",
                checkInTimeMs = msFor(2026, Calendar.DECEMBER, 19, 9, 30),
                status = "CHECKED_OUT"
            ),
            // Adil checked in late at 13:30 on 2026-12-19 -> ABSENT
            AttendanceRecord(
                id = "r2",
                userId = adil.userId,
                employeeId = adil.employeeId,
                employeeName = adil.name,
                dateKey = "2026-12-19",
                checkInTimeMs = msFor(2026, Calendar.DECEMBER, 19, 13, 30),
                status = "CHECKED_IN"
            )
        )

        val resultPrev = resolveAllStaffAttendanceForDate(
            staffUsers = listOf(anil, adil),
            dateKey = "2026-12-19",
            records = records,
            leaves = emptyList(),
            todayKey = "2026-12-20",
            currentHourOfDay = 10
        )

        assertEquals("PRESENT", resultPrev.first { it.staff.userId == anil.userId }.effectiveStatus)
        assertEquals("ABSENT", resultPrev.first { it.staff.userId == adil.userId }.effectiveStatus)
        assertTrue(resultPrev.first { it.staff.userId == adil.userId }.isLateAfterCutoff)

        // Unchecked staff today after 13:00 -> ABSENT
        val resultAfterCutoff = resolveAllStaffAttendanceForDate(
            staffUsers = listOf(anil),
            dateKey = "2026-12-20",
            records = emptyList(),
            leaves = emptyList(),
            todayKey = "2026-12-20",
            currentHourOfDay = 14
        )
        assertEquals("ABSENT", resultAfterCutoff.first().effectiveStatus)
    }

    @Test
    fun `admin editor edits previous date attendance marks unchecked absent and opens photo options`() {
        val markedCalls = mutableListOf<Triple<String, String, String>>()
        var dateChangedTo: String? = null

        composeRule.setContent {
            HighwayEyeTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    AdminAllStaffAttendanceEditorCard(
                        staffUsers = listOf(anil, adil),
                        records = emptyList(),
                        leaves = emptyList(),
                        selectedDateKey = "2026-12-19",
                        onChangeDateKey = { dateChangedTo = it },
                        isSubmitting = false,
                        onAdminMarkAttendanceForDate = { staff, date, status, _ ->
                            markedCalls.add(Triple(staff.userId, date, status))
                        },
                        onPhotoUpdated = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("editor_prev_date_button").performScrollTo().performClick()
        assertEquals("2026-12-18", dateChangedTo)

        composeRule.onNodeWithTag("staff_att_present_${anil.userId}").performScrollTo().performClick()
        assertTrue(markedCalls.contains(Triple(anil.userId, "2026-12-19", "CHECKED_OUT")))

        composeRule.onNodeWithTag("staff_att_half_${adil.userId}").performScrollTo().performClick()
        assertTrue(markedCalls.contains(Triple(adil.userId, "2026-12-19", "HALF_DAY")))

        composeRule.onNodeWithTag("mark_all_unchecked_absent_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("confirm_mark_all_absent_button").performClick()
        assertEquals(2, markedCalls.count { it.third == "ABSENT" })

        composeRule.onNodeWithTag("staff_photo_button_${anil.userId}").performScrollTo().performClick()
        composeRule.onNodeWithTag("staff_photo_camera_option").assertIsDisplayed()
        composeRule.onNodeWithTag("staff_photo_gallery_option").assertIsDisplayed()
    }

    @Test
    fun `attendance screen exposes biometric option and auto capture photo check-in`() {
        var checkInNote: String? = null

        composeRule.setContent {
            HighwayEyeTheme {
                AttendanceScreen(
                    profile = anil,
                    records = emptyList(),
                    isSubmitting = false,
                    onCheckIn = { _, _, _, note, _, _, _, _, _, _, _ -> checkInNote = note },
                    onCheckOut = { _, _, _, _, _, _ -> },
                    onFeedback = {}
                )
            }
        }

        composeRule.onNodeWithTag("attendance_lazy_list")
            .performScrollToNode(hasTestTag("attendance_biometric_photo_panel"))
        composeRule.onNodeWithTag("attendance_biometric_photo_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("attendance_biometric_checkin_button").assertIsDisplayed()
        composeRule.onNodeWithTag("attendance_auto_photo_checkin_button").performClick()

        // Fallback mark attendance button in Robolectric (no camera hardware)
        composeRule.onNodeWithTag("auto_capture_now_button").performClick()
        assertTrue(checkInNote?.contains("Auto-attendance") == true)
    }
}
