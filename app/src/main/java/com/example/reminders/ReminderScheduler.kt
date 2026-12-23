package com.example.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import com.example.data.ReminderType
import java.util.Calendar

object ReminderScheduler {

    private const val TAG = "ReminderScheduler"
    private const val PREFS_NAME = "highway_eye_reminders"
    private const val LEGACY_CHANNEL_ALARM_WAKEUP = "hen_alarm_wakeup"
    private const val LEGACY_CHANNEL_DUTY_REMINDERS = "hen_duty_reminders"
    const val CHANNEL_ALARM_WAKEUP = "hen_alarm_wakeup_v2"
    const val CHANNEL_DUTY_REMINDERS = "hen_duty_reminders_v2"
    const val CHANNEL_PUSH_ALERTS = "hen_push_alerts_v1"
    const val CHANNEL_TICKET_ALERTS = "hen_ticket_alerts_v1"
    const val CHANNEL_SPEED_ALERTS = "hen_speed_alerts_v1"
    const val CHANNEL_LIVE_ODOMETER = "hen_live_odometer_v1"
    const val EXTRA_REMINDER_TYPE = "extra_reminder_type"
    const val EXTRA_REMINDER_ROUTE = "extra_reminder_route"

    fun ensureNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Remove legacy default-sound channels so Android registers the custom MP3 channel sounds
        manager.deleteNotificationChannel(LEGACY_CHANNEL_ALARM_WAKEUP)
        manager.deleteNotificationChannel(LEGACY_CHANNEL_DUTY_REMINDERS)

        val alarmSound = ReminderSoundPlayer.alarmSoundUri(context)
        val alarmAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val wakeChannel = NotificationChannel(
            CHANNEL_ALARM_WAKEUP,
            "8:00 AM Wake Up Alarm",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Daily wake up alarm with custom ringtone and vibration for HIGHWAY EYE NETWORK duty"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            enableLights(true)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 500, 250, 500, 250, 700)
            setSound(alarmSound, alarmAttrs)
        }

        val notifSound = ReminderSoundPlayer.notificationSoundUri(context)
        val notifAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val dutyChannel = NotificationChannel(
            CHANNEL_DUTY_REMINDERS,
            "Daily Staff Duty Reminders",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Check-in, office call, lunch, check-out, and safe home arrival push alerts"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            enableLights(true)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 300, 150, 300)
            setSound(notifSound, notifAttrs)
        }

        val pushChannel = NotificationChannel(
            CHANNEL_PUSH_ALERTS,
            "Dispatch & Ticket Push Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Real-time push notifications for tickets, reminders, and operations"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            enableLights(true)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 250, 120, 250)
            setSound(notifSound, notifAttrs)
        }

        val ticketSound = ReminderSoundPlayer.ticketAlertSoundUri(context)
        val ticketChannel = NotificationChannel(
            CHANNEL_TICKET_ALERTS,
            "Service Ticket Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Instant push alerts with custom ticket tune when new service tickets are raised"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            enableLights(true)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 350, 150, 350)
            setSound(ticketSound, notifAttrs)
        }

        val speedChannel = NotificationChannel(
            CHANNEL_SPEED_ALERTS,
            "Employee Overspeed Push Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Instant heads-up push alerts when an employee drives over the speed limit"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            enableLights(true)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 450, 150, 450, 150, 600)
            setSound(alarmSound, alarmAttrs)
        }

        val odometerChannel = NotificationChannel(
            CHANNEL_LIVE_ODOMETER,
            "Live GPS & Odometer Tracking",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps employee GPS signal and trip odometer active in background after pressing Home"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }

        manager.createNotificationChannel(wakeChannel)
        manager.createNotificationChannel(dutyChannel)
        manager.createNotificationChannel(pushChannel)
        manager.createNotificationChannel(ticketChannel)
        manager.createNotificationChannel(speedChannel)
        manager.createNotificationChannel(odometerChannel)
    }

    fun isReminderEnabled(context: Context, type: ReminderType): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean("enabled_${type.name}", true)
    }

    fun setReminderEnabled(context: Context, type: ReminderType, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean("enabled_${type.name}", enabled).apply()
        if (enabled) {
            scheduleDailyReminder(context, type)
        } else {
            cancelReminder(context, type)
        }
    }

    fun scheduleAllEnabledReminders(context: Context) {
        ensureNotificationChannels(context)
        ReminderType.entries.forEach { type ->
            if (isReminderEnabled(context, type)) {
                scheduleDailyReminder(context, type)
            }
        }
    }

    fun scheduleDailyReminder(context: Context, type: ReminderType) {
        ensureNotificationChannels(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerMs = computeNextTriggerMillis(type.hour, type.minute)
        val pendingIntent = buildReceiverPendingIntent(context, type, type.ordinal)

        scheduleExactOrFallback(
            context = context,
            alarmManager = alarmManager,
            triggerMs = triggerMs,
            pendingIntent = pendingIntent,
            useAlarmClock = (type == ReminderType.WAKE_UP_8AM)
        )
        Log.d(TAG, "Scheduled ${type.name} for $triggerMs")
    }

    fun scheduleSnooze(context: Context, type: ReminderType, delayMinutes: Int = 10) {
        ensureNotificationChannels(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerMs = System.currentTimeMillis() + delayMinutes * 60_000L
        val pendingIntent = buildReceiverPendingIntent(context, type, 2000 + type.ordinal)
        scheduleExactOrFallback(
            context = context,
            alarmManager = alarmManager,
            triggerMs = triggerMs,
            pendingIntent = pendingIntent,
            useAlarmClock = (type == ReminderType.WAKE_UP_8AM)
        )
    }

    fun cancelReminder(context: Context, type: ReminderType) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(buildReceiverPendingIntent(context, type, type.ordinal))
        alarmManager.cancel(buildReceiverPendingIntent(context, type, 2000 + type.ordinal))
    }

    private fun scheduleExactOrFallback(
        context: Context,
        alarmManager: AlarmManager,
        triggerMs: Long,
        pendingIntent: PendingIntent,
        useAlarmClock: Boolean
    ) {
        try {
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else {
                true
            }
            if (canExact) {
                if (useAlarmClock) {
                    val showIntent = PendingIntent.getActivity(
                        context,
                        9100,
                        Intent(context, com.example.MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            putExtra(EXTRA_REMINDER_ROUTE, "REMINDERS")
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    alarmManager.setAlarmClock(
                        AlarmManager.AlarmClockInfo(triggerMs, showIntent),
                        pendingIntent
                    )
                } else {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerMs,
                        pendingIntent
                    )
                }
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerMs,
                    pendingIntent
                )
            }
        } catch (se: SecurityException) {
            Log.w(TAG, "Exact alarm permission unavailable, falling back to inexact idle alarm", se)
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerMs,
                pendingIntent
            )
        }
    }

    private fun buildReceiverPendingIntent(
        context: Context,
        type: ReminderType,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ReminderAlarmReceiver.ACTION_TRIGGER_REMINDER
            putExtra(EXTRA_REMINDER_TYPE, type.name)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun computeNextTriggerMillis(hour: Int, minute: Int): Long {
        val now = Calendar.getInstance()
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (next.timeInMillis <= now.timeInMillis + 60_000L) {
            next.add(Calendar.DAY_OF_YEAR, 1)
        }
        return next.timeInMillis
    }
}
