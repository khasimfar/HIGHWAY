package com.example.reminders

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.ReminderType

class ReminderAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        ReminderScheduler.ensureNotificationChannels(context)
        val rawType = intent.getStringExtra(ReminderScheduler.EXTRA_REMINDER_TYPE)
        val type = ReminderType.fromRaw(rawType)
        val notifId = 4100 + type.ordinal

        when (intent.action) {
            ACTION_SNOOZE_10M -> {
                ReminderSoundPlayer.stopAll()
                ReminderScheduler.scheduleSnooze(context, type, 10)
                dismissNotification(context, notifId)
                recordLocalReminderAction(context, type, "SNOOZED")
            }
            ACTION_DISMISS -> {
                ReminderSoundPlayer.stopAll()
                dismissNotification(context, notifId)
                recordLocalReminderAction(context, type, "DISMISSED")
            }
            ACTION_HOME_SAFE -> {
                ReminderSoundPlayer.stopAll()
                dismissNotification(context, notifId)
                recordLocalReminderAction(context, type, "YES_REACHED_HOME")
            }
            ACTION_HOME_NOT_YET -> {
                ReminderSoundPlayer.stopAll()
                dismissNotification(context, notifId)
                recordLocalReminderAction(context, type, "NOT_REACHED_YET")
            }
            else -> {
                if (type == ReminderType.WAKE_UP_8AM) {
                    if (!hasWakeAlarmFiredToday(context)) {
                        markWakeAlarmFiredToday(context)
                        ReminderSoundPlayer.playAlarmSound(
                            context = context,
                            loop = true,
                            maxDurationMs = ReminderSoundPlayer.ALARM_MAX_DURATION_MS
                        )
                        showReminderNotification(
                            context = context,
                            type = type,
                            notifId = notifId,
                            playPreviewSound = false,
                            silentNotification = true
                        )
                    }
                } else {
                    ReminderSoundPlayer.playNotificationSound(context)
                    showReminderNotification(
                        context = context,
                        type = type,
                        notifId = notifId,
                        playPreviewSound = false,
                        silentNotification = true
                    )
                }
                // Re-schedule next day recurring trigger if enabled (never repeats today)
                if (ReminderScheduler.isReminderEnabled(context, type)) {
                    ReminderScheduler.scheduleDailyReminder(context, type)
                }
            }
        }
    }

    private fun dismissNotification(context: Context, notifId: Int) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(notifId)
    }

    private fun recordLocalReminderAction(context: Context, type: ReminderType, action: String) {
        val prefs = context.getSharedPreferences("highway_eye_reminder_events", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("last_action_${type.name}", action)
            .putLong("last_time_${type.name}", System.currentTimeMillis())
            .apply()
    }

    companion object {
        const val ACTION_TRIGGER_REMINDER = "com.example.action.TRIGGER_REMINDER"
        const val ACTION_SNOOZE_10M = "com.example.action.SNOOZE_10M"
        const val ACTION_DISMISS = "com.example.action.DISMISS"
        const val ACTION_HOME_SAFE = "com.example.action.HOME_SAFE"
        const val ACTION_HOME_NOT_YET = "com.example.action.HOME_NOT_YET"

        fun hasNotificationPermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }

        fun isCustomerTicketPushType(
            type: String,
            ticketId: String = "",
            ticketNumber: String = ""
        ): Boolean {
            val normalized = type.trim().uppercase()
            if (normalized == "SPEED_ALERT" ||
                normalized == "GPS_DISABLED_ALERT" ||
                normalized == "ATTENDANCE_SITE_APPROVAL"
            ) {
                return false
            }
            return normalized.contains("TICKET") ||
                ticketId.isNotBlank() ||
                ticketNumber.isNotBlank()
        }

        private const val PREF_TICKET_PUSH_ENABLED = "customer_ticket_push_enabled"

        fun isTicketPushEnabled(context: Context): Boolean {
            val prefs = context.getSharedPreferences("highway_eye_reminders", Context.MODE_PRIVATE)
            return prefs.getBoolean(PREF_TICKET_PUSH_ENABLED, true)
        }

        fun setTicketPushEnabled(context: Context, enabled: Boolean) {
            val prefs = context.getSharedPreferences("highway_eye_reminders", Context.MODE_PRIVATE)
            prefs.edit().putBoolean(PREF_TICKET_PUSH_ENABLED, enabled).apply()
        }

        internal fun todayKey(): String {
            val cal = java.util.Calendar.getInstance()
            return String.format(
                java.util.Locale.US,
                "%04d-%02d-%02d",
                cal.get(java.util.Calendar.YEAR),
                cal.get(java.util.Calendar.MONTH) + 1,
                cal.get(java.util.Calendar.DAY_OF_MONTH)
            )
        }

        internal fun hasWakeAlarmFiredToday(context: Context): Boolean {
            val prefs = context.getSharedPreferences("highway_eye_reminders", Context.MODE_PRIVATE)
            return prefs.getString("last_wake_alarm_date", "") == todayKey()
        }

        internal fun markWakeAlarmFiredToday(context: Context) {
            val prefs = context.getSharedPreferences("highway_eye_reminders", Context.MODE_PRIVATE)
            prefs.edit().putString("last_wake_alarm_date", todayKey()).apply()
        }

        internal fun hasPushedAlertKey(context: Context, key: String): Boolean {
            if (key.isBlank()) return false
            val prefs = context.getSharedPreferences("highway_eye_pushed_alerts", Context.MODE_PRIVATE)
            val saved = prefs.getString("keys_csv", "").orEmpty()
            if (saved.isBlank()) return false
            return saved.split('|').contains(key)
        }

        internal fun markPushedAlertKeys(context: Context, keys: Collection<String>) {
            val clean = keys.filter { it.isNotBlank() }
            if (clean.isEmpty()) return
            val prefs = context.getSharedPreferences("highway_eye_pushed_alerts", Context.MODE_PRIVATE)
            val existing = prefs.getString("keys_csv", "").orEmpty()
                .split('|')
                .filter { it.isNotBlank() }
            val merged = (existing + clean).distinct().takeLast(1000)
            prefs.edit().putString("keys_csv", merged.joinToString("|")).apply()
        }

        fun showReminderNotification(
            context: Context,
            type: ReminderType,
            notifId: Int = 4100 + type.ordinal,
            playPreviewSound: Boolean = false,
            silentNotification: Boolean = false
        ) {
            ReminderScheduler.ensureNotificationChannels(context)
            if (playPreviewSound) {
                if (type == ReminderType.WAKE_UP_8AM) {
                    ReminderSoundPlayer.playAlarmSound(
                        context = context,
                        loop = true,
                        maxDurationMs = ReminderSoundPlayer.ALARM_MAX_DURATION_MS
                    )
                } else {
                    ReminderSoundPlayer.playNotificationSound(context)
                }
            }

            if (!hasNotificationPermission(context)) return

            val isWakeAlarm = type == ReminderType.WAKE_UP_8AM
            val channelId = if (isWakeAlarm) {
                ReminderScheduler.CHANNEL_ALARM_WAKEUP
            } else {
                ReminderScheduler.CHANNEL_DUTY_REMINDERS
            }
            val customSoundUri = if (isWakeAlarm) {
                ReminderSoundPlayer.alarmSoundUri(context)
            } else {
                ReminderSoundPlayer.notificationSoundUri(context)
            }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(ReminderScheduler.EXTRA_REMINDER_TYPE, type.name)
                putExtra(ReminderScheduler.EXTRA_REMINDER_ROUTE, type.deepLinkRoute)
            }
            val openPending = PendingIntent.getActivity(
                context,
                notifId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("${type.timeLabel} — ${type.title}")
                .setContentText(type.message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(type.message))
                .setSound(customSoundUri)
                .setDefaults(NotificationCompat.DEFAULT_LIGHTS)
                .setVibrate(
                    if (isWakeAlarm) longArrayOf(0, 500, 250, 500, 250, 700)
                    else longArrayOf(0, 300, 150, 300)
                )
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(if (isWakeAlarm) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
                .setCategory(if (isWakeAlarm) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
                .setContentIntent(openPending)
                .setOnlyAlertOnce(true)
                .setSilent(silentNotification || playPreviewSound)
                .setOngoing(isWakeAlarm)
                .setAutoCancel(!isWakeAlarm)
                .apply {
                    if (isWakeAlarm) {
                        setTimeoutAfter(ReminderSoundPlayer.ALARM_MAX_DURATION_MS)
                    }
                }

            when (type) {
                ReminderType.WAKE_UP_8AM -> {
                    builder.addAction(
                        0,
                        "Dismiss",
                        actionBroadcast(context, type, ACTION_DISMISS, notifId + 200)
                    )
                }
                ReminderType.CHECK_IN_9AM -> {
                    builder.addAction(0, "Open Check-In", openPending)
                }
                ReminderType.OFFICE_CALL_9AM -> {
                    builder.addAction(0, "Respond / Meet", openPending)
                }
                ReminderType.LUNCH_1PM -> {
                    builder.addAction(0, "Start / End Lunch", openPending)
                }
                ReminderType.CHECK_OUT_7PM -> {
                    builder.addAction(0, "Open Check-Out", openPending)
                }
                ReminderType.HOME_ARRIVAL_9PM -> {
                    builder.addAction(
                        0,
                        "YES, REACHED HOME",
                        actionBroadcast(context, type, ACTION_HOME_SAFE, notifId + 300)
                    )
                    builder.addAction(
                        0,
                        "NOT REACHED YET",
                        actionBroadcast(context, type, ACTION_HOME_NOT_YET, notifId + 400)
                    )
                }
            }

            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(notifId, builder.build())
        }

        fun showPushAlertNotification(
            context: Context,
            notifId: Int,
            title: String,
            message: String,
            route: String = "REMINDERS",
            isAlarm: Boolean = false,
            isTicketAlert: Boolean = false,
            isSpeedAlert: Boolean = false,
            navLat: Double? = null,
            navLng: Double? = null
        ) {
            if (isTicketAlert && !isTicketPushEnabled(context)) return

            ReminderScheduler.ensureNotificationChannels(context)
            val hasPerm = hasNotificationPermission(context)
            val useOsTicketChannel = isTicketAlert && hasPerm
            when {
                isSpeedAlert || isAlarm -> ReminderSoundPlayer.playAlarmSound(
                    context = context,
                    loop = false,
                    maxDurationMs = ReminderSoundPlayer.ALARM_MAX_DURATION_MS
                )
                isTicketAlert && !useOsTicketChannel -> ReminderSoundPlayer.playTicketAlertSound(context)
                !isTicketAlert -> ReminderSoundPlayer.playNotificationSound(context)
            }

            if (!hasPerm) return

            val channelId = when {
                isSpeedAlert -> ReminderScheduler.CHANNEL_SPEED_ALERTS
                isAlarm -> ReminderScheduler.CHANNEL_ALARM_WAKEUP
                isTicketAlert -> ReminderScheduler.CHANNEL_TICKET_ALERTS
                else -> ReminderScheduler.CHANNEL_PUSH_ALERTS
            }
            val soundUri = when {
                isSpeedAlert || isAlarm -> ReminderSoundPlayer.alarmSoundUri(context)
                isTicketAlert -> ReminderSoundPlayer.ticketAlertSoundUri(context)
                else -> ReminderSoundPlayer.notificationSoundUri(context)
            }
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(ReminderScheduler.EXTRA_REMINDER_ROUTE, route)
            }
            val openPending = PendingIntent.getActivity(
                context,
                notifId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val vibratePattern = when {
                isSpeedAlert || isAlarm -> longArrayOf(0, 500, 250, 500)
                isTicketAlert -> longArrayOf(0, 350, 150, 350)
                else -> longArrayOf(0, 250, 150, 250)
            }

            val defaults = if (isTicketAlert) {
                NotificationCompat.DEFAULT_LIGHTS or NotificationCompat.DEFAULT_VIBRATE
            } else {
                NotificationCompat.DEFAULT_LIGHTS
            }

            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setSound(soundUri)
                .setVibrate(vibratePattern)
                .setDefaults(defaults)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(if (isSpeedAlert || isAlarm || isTicketAlert) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
                .setCategory(
                    when {
                        isSpeedAlert || isAlarm -> NotificationCompat.CATEGORY_ALARM
                        isTicketAlert -> NotificationCompat.CATEGORY_MESSAGE
                        else -> NotificationCompat.CATEGORY_REMINDER
                    }
                )
                .setOnlyAlertOnce(true)
                .setSilent(!isTicketAlert)
                .setContentIntent(openPending)
                .setAutoCancel(true)

            if (navLat != null && navLng != null && (navLat != 0.0 || navLng != 0.0)) {
                val navIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("geo:$navLat,$navLng?q=$navLat,$navLng")
                ).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                val navPending = PendingIntent.getActivity(
                    context,
                    notifId + 900,
                    navIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(0, "Navigate Customer", navPending)
            }

            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(notifId, builder.build())
        }

        private fun actionBroadcast(
            context: Context,
            type: ReminderType,
            action: String,
            requestCode: Int
        ): PendingIntent {
            val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
                this.action = action
                putExtra(ReminderScheduler.EXTRA_REMINDER_TYPE, type.name)
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
