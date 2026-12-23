package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.data.AttendanceRecord
import com.example.data.SHIFT_DURATION_MS
import com.example.data.UserProfile
import com.example.data.isStaleOpenShift
import com.example.ui.modules.AttendanceScreen
import com.example.ui.theme.HighwayEyeTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AttendanceCheckInFixTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `isStaleOpenShift flags previous day, zero timestamp, and expired shifts while keeping active shift`() {
        val now = 1_700_000_000_000L
        val today = "2026-12-21"

        val activeToday = AttendanceRecord(
            id = "a1",
            dateKey = today,
            checkInTimeMs = now - 3_600_000L,
            checkOutTimeMs = 0L,
            status = "CHECKED_IN"
        )
        assertFalse(isStaleOpenShift(activeToday, todayKey = today, nowMs = now))

        val prevDayOpen = activeToday.copy(id = "a2", dateKey = "2026-12-20")
        assertTrue(isStaleOpenShift(prevDayOpen, todayKey = today, nowMs = now))

        val expiredOpen = activeToday.copy(id = "a3", checkInTimeMs = now - SHIFT_DURATION_MS - 1_000L)
        assertTrue(isStaleOpenShift(expiredOpen, todayKey = today, nowMs = now))

        val zeroTimestamp = activeToday.copy(id = "a4", checkInTimeMs = 0L)
        assertTrue(isStaleOpenShift(zeroTimestamp, todayKey = today, nowMs = now))

        val alreadyOut = activeToday.copy(id = "a5", checkOutTimeMs = now - 1_000L)
        assertTrue(isStaleOpenShift(alreadyOut, todayKey = today, nowMs = now))
    }

    @Test
    fun `stale previous-day CHECKED_IN record does not lock staff out of today's Check-In button`() {
        val staff = UserProfile(
            id = "emp_1",
            userId = "emp_1",
            name = "Anil Kumar",
            role = "STAFF",
            employeeId = "EMP-001",
            active = true
        )
        val staleShift = AttendanceRecord(
            id = "att_yesterday",
            userId = "emp_1",
            employeeId = "EMP-001",
            employeeName = "Anil Kumar",
            dateKey = "2020-01-01",
            checkInTimeMs = System.currentTimeMillis() - 1_000L,
            checkOutTimeMs = 0L,
            status = "CHECKED_IN"
        )
        var checkInClicked = false
        var capturedAddress = ""

        composeRule.setContent {
            HighwayEyeTheme {
                AttendanceScreen(
                    profile = staff,
                    records = listOf(staleShift),
                    isSubmitting = false,
                    onCheckIn = { _, _, address, _, _, _, _, _, _, _, _ ->
                        checkInClicked = true
                        capturedAddress = address
                    },
                    onCheckOut = { _, _, _, _, _, _ -> },
                    onFeedback = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("attendance_checkin_button"))
        composeRule.onNodeWithTag("attendance_checkin_button")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()

        assertTrue(checkInClicked)
        assertTrue(capturedAddress.isNotBlank())
        composeRule.onNodeWithTag("attendance_checkout_button").assertDoesNotExist()
    }
}
