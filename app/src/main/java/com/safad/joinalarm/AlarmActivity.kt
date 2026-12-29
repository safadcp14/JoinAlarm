package com.safad.joinalarm

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat

object AlarmTrigger {
    private const val CHANNEL_ID = "alarm"
    private const val NOTIF_ID = 2001

    fun fire(ctx: Context, count: Int, target: Int, channelName: String = "") {
        val app = ctx.applicationContext
        createChannel(app)
        val intent = Intent(app, AlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("count", count)
            putExtra("target", target)
            putExtra("channel", channelName)
        }
        val pi = PendingIntent.getActivity(
            app,
            NOTIF_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("TARGET HIT")
            .setContentText(
                if (channelName.isBlank()) "Pending join requests: $count"
                else "$channelName: $count pending (target $target)"
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .build()
        app.getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notif)
        try {
            app.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun createChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Join target alarm",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Rings when pending join requests hit target"
            setBypassDnd(true)
            enableVibration(true)
        }
        ctx.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }

    fun cancel(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
    }
}

class AlarmActivity : Activity() {
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var oldAlarmVolume: Int = -1
    private lateinit var countText: TextView
    private lateinit var targetText: TextView
    private lateinit var channelText: TextView

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun fmt(n: Int): String =
        java.text.NumberFormat.getNumberInstance().format(n.toLong())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(32), dp(32), dp(32))
            setBackgroundColor(Color.rgb(198, 40, 40))
        }
        val eyebrow = TextView(this).apply {
            text = "JOIN ALARM"
            textSize = 14f
            setTextColor(Color.rgb(255, 205, 210))
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
        }
        val title = TextView(this).apply {
            text = "TARGET HIT"
            textSize = 40f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
            setPadding(0, dp(8), 0, 0)
        }
        countText = TextView(this).apply {
            textSize = 64f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
            setPadding(0, dp(24), 0, 0)
        }
        val subtitle = TextView(this).apply {
            text = "pending join requests"
            textSize = 18f
            setTextColor(Color.rgb(255, 224, 224))
            gravity = Gravity.CENTER
        }
        targetText = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.rgb(255, 205, 210))
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(36))
        }
        channelText = TextView(this).apply {
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
            visibility = View.GONE
            setPadding(0, dp(4), 0, 0)
        }
        val stop = Button(this).apply {
            text = "STOP ALARM"
            textSize = 20f
            paint.isFakeBoldText = true
            setTextColor(Color.rgb(198, 40, 40))
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.WHITE)
            }
            setPadding(dp(48), dp(18), dp(48), dp(18))
            setOnClickListener {
                AlarmTrigger.cancel(this@AlarmActivity)
                finish()
            }
        }
        root.addView(eyebrow)
        root.addView(title)
        root.addView(countText)
        root.addView(subtitle)
        root.addView(targetText)
        root.addView(channelText)
        root.addView(stop)
        setContentView(root)

        startAlarm(intent.getIntExtra("count", 0))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        countText.text = fmt(intent.getIntExtra("count", 0))
        targetText.text = "Alarm target: ${fmt(intent.getIntExtra("target", 0))}"
        showChannel(intent.getStringExtra("channel") ?: "")
    }

    private fun showChannel(name: String) {
        channelText.text = name
        channelText.visibility = if (name.isBlank()) View.GONE else View.VISIBLE
    }

    private fun startAlarm(count: Int) {
        countText.text = fmt(count)
        targetText.text = "Alarm target: ${fmt(intent.getIntExtra("target", 0))}"
        showChannel(intent.getStringExtra("channel") ?: "")

        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "JoinAlarm:alarm"
        ).apply { acquire(10 * 60 * 1000L) }

        val audio = getSystemService(AudioManager::class.java)
        oldAlarmVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        audio.setStreamVolume(
            AudioManager.STREAM_ALARM,
            audio.getStreamMaxVolume(AudioManager.STREAM_ALARM),
            0
        )

        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        if (uri != null) {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@AlarmActivity, uri)
                isLooping = true
                prepare()
                start()
            }
        }

        vibrator = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(VIBRATOR_SERVICE) as Vibrator
        }
        vibrator?.vibrate(
            VibrationEffect.createWaveform(longArrayOf(0, 700, 300, 700, 300), 0)
        )
    }

    override fun onDestroy() {
        try { player?.stop() } catch (_: Exception) {}
        player?.release()
        player = null
        vibrator?.cancel()
        if (oldAlarmVolume >= 0) {
            getSystemService(AudioManager::class.java).setStreamVolume(
                AudioManager.STREAM_ALARM,
                oldAlarmVolume,
                0
            )
        }
        if (wakeLock?.isHeld == true) wakeLock?.release()
        super.onDestroy()
    }
}
