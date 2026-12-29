package com.safad.joinalarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PollService : Service() {
    companion object {
        @Volatile var isRunning: Boolean = false

        private const val MONITOR_NOTIF_ID = 1001

        /**
         * Start the foreground polling service. Returns false if the system
         * refuses (background-start restrictions); callers should then fall
         * back to the watchdog, which checks directly. Starting an already
         * running service is harmless (onStartCommand is guarded).
         */
        fun start(ctx: Context): Boolean = try {
            ContextCompat.startForegroundService(
                ctx.applicationContext,
                Intent(ctx.applicationContext, PollService::class.java)
            )
            true
        } catch (_: Exception) {
            false
        }

        /** Explicit user stop / logout: clear the persisted flag first (so
         *  nothing resurrects us), cancel the watchdog, then stop. */
        fun stop(ctx: Context) {
            Prefs.setMonitoringEnabled(ctx, false)
            Watchdog.cancel(ctx)
            try {
                ctx.applicationContext.stopService(
                    Intent(ctx.applicationContext, PollService::class.java)
                )
            } catch (_: Exception) {
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile private var lastNotifText: String? = null

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                // Keep CPU awake briefly so the async TDLib reply can be
                // processed (and the alarm fired) while the screen is off,
                // instead of waiting for the next Doze maintenance window.
                // Auto-releases after the timeout; non-reference-counted so a
                // re-acquire just extends it.
                wakeLock?.acquire(30_000L)
                TdManager.start(this@PollService)
                TdManager.checkNow()
                updateNotification()
            } catch (_: Exception) {
                // Never let the loop die: always reschedule in finally below.
            } finally {
                if (running) {
                    handler.postDelayed(
                        this,
                        Prefs.intervalSec(this@PollService) * 1000L
                    )
                }
            }
        }
    }

    // Reflects live state (ready/reconnecting, pending total, last check) in
    // the foreground notification, so a dead TDLib session is visible instead
    // of a permanently "healthy-looking" static notification.
    private val tdListener = object : TdManager.Listener {
        override fun onStatus(text: String) {
            updateNotification()
        }

        override fun onCount(chatId: Long, count: Int) {
            updateNotification()
        }

        override fun onAuthState(stateName: String, ready: Boolean) {
            updateNotification()
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createChannel()
        wakeLock = getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JoinAlarm:poll")
            ?.apply { setReferenceCounted(false) }
        TdManager.addListener(tdListener)

        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                MONITOR_NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(MONITOR_NOTIF_ID, notif)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) {
            running = true
            handler.post(loop)
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // User swiped the task away (or OEM is about to kill us): make sure
        // the watchdog chain is armed so monitoring is checked/restarted
        // within minutes even if this service does not survive. The persisted
        // monitoring flag is deliberately NOT cleared here — only an explicit
        // user Stop (PollService.stop) clears it.
        if (Prefs.monitoringEnabled(this)) {
            Watchdog.schedule(this, delayMinutes = 0)
        }
    }

    override fun onDestroy() {
        running = false
        isRunning = false
        handler.removeCallbacks(loop)
        TdManager.removeListener(tdListener)
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notificationText(): String {
        val channels = Prefs.channels(this)
        if (channels.isEmpty()) return "Monitoring on — add a channel in the app"
        val pending = channels.sumOf { it.lastCount }
        val last = channels.maxOfOrNull { it.lastCheckedAt } ?: 0L
        val lastText = if (last > 0L) {
            SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(last))
        } else {
            "not checked yet"
        }
        val state = if (TdManager.ready) {
            if (channels.size == 1) "Watching" else "Watching ${channels.size} channels"
        } else {
            "Reconnecting to Telegram…"
        }
        return "$state • $pending pending • checked $lastText"
    }

    private fun buildNotification(text: String = notificationText()): android.app.Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            1001,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        lastNotifText = text
        return NotificationCompat.Builder(this, "monitor")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Join Alarm monitoring")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateNotification() {
        try {
            val text = notificationText()
            if (text == lastNotifText) return
            getSystemService(NotificationManager::class.java)
                .notify(MONITOR_NOTIF_ID, buildNotification(text))
        } catch (_: Exception) {
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val channel = NotificationChannel(
            "monitor",
            "Monitoring",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }
}
