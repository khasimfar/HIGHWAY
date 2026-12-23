package com.example

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.UserProfile
import com.example.reminders.ReminderAlarmReceiver
import com.example.reminders.ReminderScheduler
import com.example.reminders.ReminderSoundPlayer
import com.example.ui.modules.EmployeeRemindersScreen
import com.example.ui.theme.HighwayEyeTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TicketPushNotificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        context.getSharedPreferences("highway_eye_reminders", Context.MODE_PRIVATE).edit().clear().commit()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancelAll()
    }

    @After
    fun tearDown() {
        ReminderSoundPlayer.stopAll()
    }

    @Test
    fun `ticket push notifications default ON and persist toggle state`() {
        assertTrue(ReminderAlarmReceiver.isTicketPushEnabled(context))

        ReminderAlarmReceiver.setTicketPushEnabled(context, false)
        assertFalse(ReminderAlarmReceiver.isTicketPushEnabled(context))

        ReminderAlarmReceiver.setTicketPushEnabled(context, true)
        assertTrue(ReminderAlarmReceiver.isTicketPushEnabled(context))
    }

    @Test
    fun `customer ticket push posts unsilenced notification on ticket channel and respects OFF toggle`() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = shadowOf(manager)

        ReminderAlarmReceiver.showPushAlertNotification(
            context = context,
            notifId = 6501,
            title = "New Customer Ticket: HEN-901",
            message = "Rahul • Main Road",
            route = "SERVICE_DESK",
            isTicketAlert = true
        )

        val posted = shadowManager.getNotification(6501)
        assertNotNull(posted)
        assertEquals(ReminderScheduler.CHANNEL_TICKET_ALERTS, posted.channelId)
        assertTrue((posted.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
        assertEquals(Notification.CATEGORY_MESSAGE, posted.category)
        val channel = manager.getNotificationChannel(ReminderScheduler.CHANNEL_TICKET_ALERTS)
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertNotNull(channel.sound)

        // When toggled OFF, new ticket push should not post
        ReminderAlarmReceiver.setTicketPushEnabled(context, false)
        ReminderAlarmReceiver.showPushAlertNotification(
            context = context,
            notifId = 6502,
            title = "New Customer Ticket: HEN-902",
            message = "Rahul • Second Road",
            route = "SERVICE_DESK",
            isTicketAlert = true
        )
        assertNull(shadowManager.getNotification(6502))
    }

    @Test
    fun `EmployeeRemindersScreen shows ticket push toggle ON and test button`() {
        val admin = UserProfile(
            id = "adm1",
            userId = "adm1",
            name = "Admin Owner",
            role = "ADMIN",
            employeeId = "ADM-01",
            active = true
        )

        composeRule.setContent {
            HighwayEyeTheme {
                EmployeeRemindersScreen(
                    profile = admin,
                    reminders = emptyList(),
                    dailyStatuses = emptyList(),
                    isBusy = false,
                    onToggleReminder = { _, _ -> },
                    onTriggerPreview = {},
                    onSnoozeWakeUp = {},
                    onDismissWakeUp = {},
                    onSubmitOfficeCall = { _, _ -> },
                    onStartLunch = {},
                    onEndLunch = {},
                    onMarkHomeArrival = {},
                    onOpenAttendance = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Customer Ticket Push Notifications").assertIsDisplayed()
        composeRule.onNodeWithTag("ticket_push_toggle_switch").assertIsDisplayed().assertIsOn()
        composeRule.onNodeWithTag("test_ticket_push_button").assertIsDisplayed()

        // Turn OFF via switch and verify preference persisted
        composeRule.onNodeWithTag("ticket_push_toggle_switch").performClick()
        composeRule.waitForIdle()
        assertFalse(ReminderAlarmReceiver.isTicketPushEnabled(context))

        // Tap Test Alert button -> re-enables push alerts automatically
        composeRule.onNodeWithTag("test_ticket_push_button").performClick()
        composeRule.waitForIdle()
        assertTrue(ReminderAlarmReceiver.isTicketPushEnabled(context))
    }
}
