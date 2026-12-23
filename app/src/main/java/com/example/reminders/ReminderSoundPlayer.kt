package com.example.reminders

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object ReminderSoundPlayer {
    private const val TAG = "ReminderSoundPlayer"
    const val ALARM_MAX_DURATION_MS = 30_000L

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var activePlayer: MediaPlayer? = null

    @Volatile
    private var autoStopRunnable: Runnable? = null

    @Volatile
    var lastAutoStopDurationMs: Long = 0L
        private set

    private val _isAlarmPlaying = MutableStateFlow(false)
    val isAlarmPlaying: StateFlow<Boolean> = _isAlarmPlaying.asStateFlow()

    fun alarmSoundUri(context: Context): Uri =
        Uri.parse("android.resource://${context.packageName}/${R.raw.alarm_sound}")

    fun notificationSoundUri(context: Context): Uri =
        Uri.parse("android.resource://${context.packageName}/${R.raw.notification_sound}")

    fun ticketAlertSoundUri(context: Context): Uri =
        Uri.parse("android.resource://${context.packageName}/${R.raw.ticket_alert_sound}")

    fun playAlarmSound(
        context: Context,
        loop: Boolean = true,
        maxDurationMs: Long = ALARM_MAX_DURATION_MS
    ) {
        val safeMaxDurationMs = if (maxDurationMs <= 0L) ALARM_MAX_DURATION_MS else maxDurationMs.coerceAtMost(ALARM_MAX_DURATION_MS)
        val played = playRawResource(
            context = context.applicationContext,
            resId = R.raw.alarm_sound,
            usage = AudioAttributes.USAGE_ALARM,
            loop = loop
        )
        _isAlarmPlaying.value = true
        lastAutoStopDurationMs = safeMaxDurationMs
        val runnable = Runnable {
            stopAll()
        }
        synchronized(this) {
            autoStopRunnable?.let { mainHandler.removeCallbacks(it) }
            autoStopRunnable = runnable
        }
        mainHandler.postDelayed(runnable, safeMaxDurationMs)
        if (!played) {
            Log.w(TAG, "Alarm MediaPlayer did not start; auto-stop armed for ${safeMaxDurationMs}ms")
        }
    }

    fun playNotificationSound(context: Context) {
        playRawResource(
            context = context.applicationContext,
            resId = R.raw.notification_sound,
            usage = AudioAttributes.USAGE_NOTIFICATION,
            loop = false
        )
    }

    fun playTicketAlertSound(context: Context) {
        playRawResource(
            context = context.applicationContext,
            resId = R.raw.ticket_alert_sound,
            usage = AudioAttributes.USAGE_NOTIFICATION,
            loop = false
        )
    }

    @Synchronized
    fun stopAll() {
        autoStopRunnable?.let { mainHandler.removeCallbacks(it) }
        autoStopRunnable = null
        _isAlarmPlaying.value = false
        val player = activePlayer
        activePlayer = null
        if (player != null) {
            try {
                if (player.isPlaying) {
                    player.stop()
                }
            } catch (_: IllegalStateException) {
            }
            try {
                player.release()
            } catch (_: Exception) {
            }
        }
    }

    @Synchronized
    private fun playRawResource(
        context: Context,
        resId: Int,
        usage: Int,
        loop: Boolean
    ): Boolean {
        stopAll()
        return try {
            val attrs = AudioAttributes.Builder()
                .setUsage(usage)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val player = MediaPlayer().apply {
                setAudioAttributes(attrs)
                val uri = Uri.parse("android.resource://${context.packageName}/$resId")
                setDataSource(context, uri)
                isLooping = loop
                setOnCompletionListener { mp ->
                    if (!mp.isLooping) {
                        synchronized(ReminderSoundPlayer) {
                            if (activePlayer === mp) activePlayer = null
                            _isAlarmPlaying.value = false
                        }
                        try {
                            mp.release()
                        } catch (_: Exception) {
                        }
                    }
                }
                setOnErrorListener { mp, what, extra ->
                    Log.w(TAG, "MediaPlayer error ($what/$extra)")
                    synchronized(ReminderSoundPlayer) {
                        if (activePlayer === mp) activePlayer = null
                        _isAlarmPlaying.value = false
                    }
                    try {
                        mp.release()
                    } catch (_: Exception) {
                    }
                    true
                }
                prepare()
                start()
            }
            activePlayer = player
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to play sound resource", e)
            false
        }
    }
}
