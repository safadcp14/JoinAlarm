package com.safad.joinalarm

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

class MainActivity : Activity() {
    private lateinit var apiIdField: EditText
    private lateinit var apiHashField: EditText
    private lateinit var phoneField: EditText
    private lateinit var codeField: EditText
    private lateinit var passwordField: EditText
    private lateinit var channelField: EditText
    private lateinit var targetField: EditText
    private lateinit var intervalField: EditText
    private lateinit var statusText: TextView
    private lateinit var countText: TextView

    private val tdListener = object : TdManager.Listener {
        override fun onStatus(text: String) {
            runOnUiThread { statusText.text = text }
        }
        override fun onCount(count: Int) {
            runOnUiThread {
                countText.text = "Pending: $count / ${Prefs.target(this@MainActivity)}"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 40, 40, 40)
        }
        val scroll = ScrollView(this).apply { addView(root) }

        fun label(text: String): TextView = TextView(this).apply {
            this.text = text
            textSize = 16f
            setPadding(0, 28, 0, 6)
        }

        fun field(
            hint: String,
            value: String,
            inputType: Int = InputType.TYPE_CLASS_TEXT
        ): EditText = EditText(this).apply {
            this.hint = hint
            setText(value)
            this.inputType = inputType
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        fun button(text: String, action: () -> Unit): Button = Button(this).apply {
            this.text = text
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 14 }
        }

        countText = TextView(this).apply {
            text = "Pending: ${Prefs.lastCount(this@MainActivity)} / ${Prefs.target(this@MainActivity)}"
            textSize = 30f
        }
        root.addView(countText)

        root.addView(label("API ID from my.telegram.org"))
        apiIdField = field(
            "12345678",
            if (Prefs.apiId(this) == 0) "" else Prefs.apiId(this).toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        root.addView(apiIdField)

        root.addView(label("API hash"))
        apiHashField = field("api hash", Prefs.apiHash(this))
        root.addView(apiHashField)

        root.addView(label("Phone with country code"))
        phoneField = field("+919876543210", Prefs.phone(this), InputType.TYPE_CLASS_PHONE)
        root.addView(phoneField)

        root.addView(button("Save + Login") {
            if (saveSettings()) {
                TdManager.start(this)
                TdManager.submitPhone(this, phoneField.text.toString())
            }
        })

        root.addView(label("Login code"))
        codeField = field("code", "", InputType.TYPE_CLASS_NUMBER)
        root.addView(codeField)
        root.addView(button("Send Code") {
            TdManager.submitCode(codeField.text.toString())
        })

        root.addView(label("2FA password, if you have one"))
        passwordField = field(
            "password",
            "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        )
        root.addView(passwordField)
        root.addView(button("Send Password") {
            TdManager.submitPassword(passwordField.text.toString())
        })

        root.addView(label("Channel @username or chat ID"))
        channelField = field("@yourchannel or -1001234567890", Prefs.channel(this))
        root.addView(channelField)

        root.addView(label("Target pending requests"))
        targetField = field(
            "1000",
            Prefs.target(this).toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        root.addView(targetField)

        root.addView(label("Check every seconds, minimum 30"))
        intervalField = field(
            "60",
            Prefs.intervalSec(this).toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        root.addView(intervalField)

        root.addView(button("Resolve Channel + Check Now") {
            if (saveSettings()) TdManager.resolveChannel(this)
        })
        root.addView(button("List My Chats, for private channel ID") {
            if (saveSettings()) TdManager.listChats(this)
        })
        root.addView(button("Start Monitoring") {
            if (saveSettings()) {
                ContextCompat.startForegroundService(
                    this,
                    Intent(this, PollService::class.java)
                )
                statusText.text = "Monitoring started. Keep this notification alive."
            }
        })
        root.addView(button("Stop Monitoring") {
            stopService(Intent(this, PollService::class.java))
            statusText.text = "Monitoring stopped"
        })
        root.addView(button("Test Alarm") {
            AlarmTrigger.fire(this, Prefs.lastCount(this))
        })
        root.addView(button("Reset Alarm Flag") {
            Prefs.setAlarmed(this, false)
            Toast.makeText(this, "Alarm flag reset", Toast.LENGTH_SHORT).show()
        })

        root.addView(label("Phone permissions, do all 3"))
        root.addView(button("1. Battery Unrestricted") {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (_: Exception) {
                openAppSettings()
            }
        })
        root.addView(button("2. Full Screen Notifications") {
            if (Build.VERSION.SDK_INT >= 34) {
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (_: Exception) {
                    openAppSettings()
                }
            } else {
                Toast.makeText(this, "Not needed on this Android", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(button("3. Do Not Disturb Access") {
            try {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            } catch (_: Exception) {
                openAppSettings()
            }
        })

        root.addView(button("Logout Telegram") {
            TdManager.logout()
        })

        root.addView(label("Status"))
        statusText = TextView(this).apply {
            text = "Not started"
            textSize = 16f
            setTextIsSelectable(true)
            setPadding(0, 8, 0, 80)
        }
        root.addView(statusText)

        setContentView(scroll)

        TdManager.listener = tdListener
        if (Prefs.apiId(this) != 0 && Prefs.apiHash(this).isNotBlank()) {
            TdManager.start(this)
        }
    }

    private fun openAppSettings() {
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            )
        )
    }

    private fun saveSettings(): Boolean {
        val apiId = apiIdField.text.toString().trim().toIntOrNull()
        val target = targetField.text.toString().trim().toIntOrNull()
        val interval = intervalField.text.toString().trim().toIntOrNull() ?: 60
        if (apiId == null || apiHashField.text.isBlank()) {
            Toast.makeText(this, "API ID and hash needed", Toast.LENGTH_LONG).show()
            return false
        }
        if (target == null || target <= 0) {
            Toast.makeText(this, "Target must be above 0", Toast.LENGTH_LONG).show()
            return false
        }
        Prefs.saveSettings(
            this,
            apiId,
            apiHashField.text.toString(),
            phoneField.text.toString(),
            channelField.text.toString(),
            target,
            interval
        )
        countText.text = "Pending: ${Prefs.lastCount(this)} / $target"
        return true
    }

    override fun onDestroy() {
        if (TdManager.listener === tdListener) {
            TdManager.listener = null
        }
        super.onDestroy()
    }
}
