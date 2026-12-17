package com.example.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

import com.example.location.OdometerForegroundService

class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            ReminderScheduler.scheduleAllEnabledReminders(context)
            OdometerForegroundService.resumeSavedSessionIfPermitted(context)
        }
    }
}
