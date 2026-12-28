package com.safad.joinalarm

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private class PermRow(val status: TextView, val button: Button)

class MainActivity : Activity() {

    // ---- palette (Telegram-ish) ----
    private val colorBg = 0xFFF5F7FA.toInt()
    private val colorCard = 0xFFFFFFFF.toInt()
    private val colorPrimary = 0xFF229ED9.toInt()
    private val colorText = 0xFF17212B.toInt()
    private val colorMuted = 0xFF708499.toInt()
    private val colorBorder = 0xFFDCE3EA.toInt()
    private val colorGreen = 0xFF2E9E53.toInt()
    private val colorGreenBg = 0xFFE4F4E9.toInt()
    private val colorAmber = 0xFF9A6A00.toInt()
    private val colorAmberBg = 0xFFFEF0D8.toInt()
    private val colorRed = 0xFFD32F2F.toInt()
    private val colorRedBg = 0xFFFDECEA.toInt()
    private val colorGreyBg = 0xFFE9EEF3.toInt()
    private val colorInfoBg = 0xFFE8F4FC.toInt()
    private val colorLogBg = 0xFFEFF3F7.toInt()
    private val colorHeroSub = 0xFFCFEFFF.toInt()

    private val stepLabels = listOf("Login", "Channel", "Permissions", "Monitor")
    private val stepPills = mutableListOf<TextView>()
    private val logLines = mutableListOf<String>()
    private var currentScreen = 0

    private lateinit var screens: List<LinearLayout>
    private lateinit var headerPill: TextView
    private lateinit var bannerBox: LinearLayout
    private lateinit var bannerText: TextView
    private lateinit var backButton: Button
    private lateinit var nextButton: Button

    // Step 1: login
    private lateinit var apiIdField: EditText
    private lateinit var apiHashField: EditText
    private lateinit var phoneField: EditText
    private lateinit var codeField: EditText
    private lateinit var passwordField: EditText
    private lateinit var credCard: LinearLayout
    private lateinit var codeCard: LinearLayout
    private lateinit var passwordCard: LinearLayout
    private lateinit var loggedInCard: LinearLayout
    private lateinit var loggedInText: TextView

    // Step 2: channel
    private lateinit var channelField: EditText
    private lateinit var targetField: EditText
    private lateinit var intervalField: EditText
    private lateinit var resolvedInfo: TextView
    private lateinit var channelCountText: TextView
    private lateinit var channelProgress: ProgressBar

    // Step 3: permissions
    private lateinit var permSummary: TextView
    private lateinit var permNotifRow: PermRow
    private lateinit var permBatteryRow: PermRow
    private lateinit var permFsiRow: PermRow
    private lateinit var permDndRow: PermRow

    // Step 4: monitor
    private lateinit var heroCount: TextView
    private lateinit var heroTarget: TextView
    private lateinit var heroChannel: TextView
    private lateinit var heroMeta: TextView
    private lateinit var heroProgress: ProgressBar
    private lateinit var monitorStateText: TextView
    private lateinit var monitorToggleButton: Button
    private lateinit var checkLoginRow: TextView
    private lateinit var checkChannelRow: TextView
    private lateinit var checkPermRow: TextView
    private lateinit var logText: TextView

    private val tdListener = object : TdManager.Listener {
        override fun onStatus(text: String) {
            runOnUiThread { appendLog(text) }
        }

        override fun onCount(count: Int) {
            runOnUiThread { updateCountUi(count) }
        }

        override fun onChats(chats: List<Pair<Long, String>>) {
            runOnUiThread { showChatPicker(chats) }
        }

        override fun onAuthState(stateName: String, ready: Boolean) {
            runOnUiThread {
                refreshAuthUi()
                if (ready) refreshChannelUi()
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
            setBackgroundColor(colorBg)
        }

        // Header: app name + login state at a glance
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(dp(20), dp(16), dp(20), dp(16))
            elevation = dp(2).toFloat()
        }
        val headerTitles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerTitles.addView(TextView(this).apply {
            text = "Join Alarm"
            textSize = 22f
            setTextColor(colorText)
            paint.isFakeBoldText = true
        })
        headerTitles.addView(TextView(this).apply {
            text = "Alarm when pending join requests hit your target"
            textSize = 13f
            setTextColor(colorMuted)
        })
        header.addView(headerTitles)
        headerPill = makePill("● Not logged in")
        header.addView(headerPill)
        root.addView(header)

        // Step bar
        val tabsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(12), dp(12), dp(4))
        }
        stepLabels.forEachIndexed { idx, label ->
            val pill = makeStepPill(idx, label)
            stepPills.add(pill)
            tabsRow.addView(pill)
        }
        root.addView(tabsRow)

        // Latest message banner (always visible, errors in red)
        bannerBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg(colorInfoBg, 12)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = dp(16)
                rightMargin = dp(16)
                topMargin = dp(8)
                bottomMargin = dp(4)
            }
        }
        bannerText = TextView(this).apply {
            text = "Welcome — follow the steps below."
            textSize = 13f
            setTextColor(colorText)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        bannerBox.addView(bannerText)
        root.addView(bannerBox)

        // Scrollable step screens (only one visible at a time)
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        val screensBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        screens = listOf(
            buildLoginScreen(),
            buildChannelScreen(),
            buildPermissionsScreen(),
            buildMonitorScreen()
        )
        screens.forEach { screensBox.addView(it) }
        scroll.addView(screensBox)
        root.addView(scroll)

        // Bottom navigation
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.WHITE)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            elevation = dp(4).toFloat()
        }
        backButton = makeSecondaryButton("← Back") {
            if (currentScreen > 0) showScreen(currentScreen - 1)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { rightMargin = dp(8) }
        }
        nextButton = makePrimaryButton("Continue") { onNextClicked() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f
            )
        }
        bottomBar.addView(backButton)
        bottomBar.addView(nextButton)
        root.addView(bottomBar)

        setContentView(root)

        TdManager.listener = tdListener
        val hasCreds = Prefs.apiId(this) != 0 && Prefs.apiHash(this).isNotBlank()
        if (hasCreds) TdManager.start(this)

        refreshAuthUi()
        refreshChannelUi()
        refreshPermissionsUi()
        refreshMonitorUi()
        appendLog(
            if (hasCreds) "Restored your saved settings"
            else "Welcome — start with Step 1: log in to Telegram"
        )
        showScreen(if (PollService.isRunning) 3 else 0)
    }

    override fun onResume() {
        super.onResume()
        if (::screens.isInitialized) {
            refreshAuthUi()
            refreshChannelUi()
            refreshPermissionsUi()
            refreshMonitorUi()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1) refreshPermissionsUi()
    }

    override fun onDestroy() {
        if (TdManager.listener === tdListener) {
            TdManager.listener = null
        }
        super.onDestroy()
    }

    // ------------------------------------------------------------------
    // Screen builders
    // ------------------------------------------------------------------

    private fun buildLoginScreen(): LinearLayout {
        val s = makeScreen()
        s.addView(
            makeHeading(
                "1 · Log in to Telegram",
                "You sign in as yourself — no bot. Telegram sends a code to your Telegram app or SMS."
            )
        )

        credCard = makeCard()
        addCardTitle(
            credCard,
            "Telegram API credentials",
            "Get these once from my.telegram.org → API development tools."
        )
        credCard.addView(makeSecondaryButton("Open my.telegram.org ↗") { openTelegramApiPage() })

        credCard.addView(makeLabel("API ID"))
        apiIdField = makeInput(
            "e.g. 12345678",
            if (Prefs.apiId(this) == 0) "" else Prefs.apiId(this).toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        credCard.addView(apiIdField)
        credCard.addView(makeHelper("Numbers only."))

        credCard.addView(makeLabel("API hash"))
        apiHashField = makeInput(
            "Long string from my.telegram.org",
            Prefs.apiHash(this),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        )
        credCard.addView(apiHashField)

        val showHash = CheckBox(this).apply {
            text = "Show API hash"
            textSize = 14f
            setTextColor(colorMuted)
            setOnCheckedChangeListener { _, checked ->
                apiHashField.inputType = if (checked) {
                    InputType.TYPE_CLASS_TEXT
                } else {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                apiHashField.setSelection(apiHashField.text.length)
            }
        }
        credCard.addView(showHash)

        credCard.addView(makeLabel("Phone number"))
        phoneField = makeInput(
            "+91 98765 43210",
            Prefs.phone(this),
            InputType.TYPE_CLASS_PHONE
        )
        credCard.addView(phoneField)
        credCard.addView(makeHelper("Include your country code."))

        credCard.addView(makePrimaryButton("Save & send login code") { attemptLogin() })
        credCard.addView(
            makeHelper("Note: changing API ID/hash after login needs Clear storage in App settings first.")
        )
        s.addView(credCard)

        codeCard = makeCard().apply { visibility = View.GONE }
        addCardTitle(
            codeCard,
            "Enter the login code",
            "Telegram sent a code — look in your Telegram app messages."
        )
        codeField = makeInput("12345", "", InputType.TYPE_CLASS_NUMBER)
        codeCard.addView(codeField)
        codeCard.addView(makePrimaryButton("Verify code") { submitCodeFromUi() })
        s.addView(codeCard)

        passwordCard = makeCard().apply { visibility = View.GONE }
        addCardTitle(
            passwordCard,
            "Enter your 2FA password",
            "Only needed if you turned on two-step verification."
        )
        passwordField = makeInput(
            "Password",
            "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        )
        passwordCard.addView(passwordField)
        passwordCard.addView(makePrimaryButton("Submit password") { submitPasswordFromUi() })
        s.addView(passwordCard)

        loggedInCard = makeCard().apply { visibility = View.GONE }
        addCardTitle(loggedInCard, "You're logged in ✓")
        loggedInText = TextView(this).apply {
            textSize = 16f
            setTextColor(colorGreen)
            paint.isFakeBoldText = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        loggedInCard.addView(loggedInText)
        loggedInCard.addView(
            makePrimaryButton("Continue to channel setup →") { showScreen(1) }
        )
        loggedInCard.addView(makeDangerButton("Log out of Telegram") { confirmLogout() })
        s.addView(loggedInCard)

        return s
    }

    private fun buildChannelScreen(): LinearLayout {
        val s = makeScreen()
        s.addView(
            makeHeading(
                "2 · Choose your channel",
                "The channel/group where you're an admin. The alarm watches its pending join requests."
            )
        )

        val channelCard = makeCard()
        addCardTitle(
            channelCard,
            "Your channel or group",
            "Public: @username. Private: pick it from your chat list below."
        )
        channelCard.addView(makeLabel("Channel"))
        channelField = makeInput("@yourchannel or -1001234567890", Prefs.channel(this))
        channelCard.addView(channelField)

        resolvedInfo = TextView(this).apply {
            textSize = 14f
            paint.isFakeBoldText = true
            setPadding(0, dp(12), 0, 0)
        }
        channelCard.addView(resolvedInfo)

        channelCard.addView(
            makePrimaryButton("Save channel & check pending now") { saveAndCheckChannel() }
        )
        channelCard.addView(
            makeSecondaryButton("Choose from my private channels…") { chooseFromMyChats() }
        )
        s.addView(channelCard)

        val targetCard = makeCard()
        addCardTitle(targetCard, "When should it ring?")
        targetCard.addView(makeLabel("Target pending requests"))
        targetField = makeInput(
            "1000",
            Prefs.target(this).toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        targetCard.addView(targetField)
        targetCard.addView(
            makeHelper("Rings once when pending reaches this number. It rearms automatically when pending drops below it.")
        )

        targetCard.addView(makeLabel("Check every"))
        intervalField = makeInput(
            "60",
            Prefs.intervalSec(this).toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        targetCard.addView(intervalField)

        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        listOf(30, 60, 120, 300).forEach { secs ->
            val label = if (secs < 60) "$secs sec" else "${secs / 60} min"
            val chip = makeSecondaryButton(label) {
                intervalField.setText(secs.toString())
            }.apply {
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                ).apply {
                    leftMargin = dp(4)
                    rightMargin = dp(4)
                }
            }
            chips.addView(chip)
        }
        targetCard.addView(chips)
        targetCard.addView(
            makeHelper("How often to poll. Applies when you save. TDLib also pushes live updates between checks.")
        )

        channelCountText = TextView(this).apply {
            textSize = 24f
            setTextColor(colorText)
            paint.isFakeBoldText = true
            setPadding(0, dp(16), 0, 0)
        }
        targetCard.addView(channelCountText)

        channelProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(colorPrimary)
            backgroundTintList = ColorStateList.valueOf(colorGreyBg)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10)
            ).apply { topMargin = dp(8) }
        }
        targetCard.addView(channelProgress)
        s.addView(targetCard)

        s.addView(
            makeNoteCard(
                "⚠ Admin needed",
                "Your account must be an admin here with Invite Users / Add Subscribers permission. The owner account is safest."
            )
        )

        return s
    }

    private fun buildPermissionsScreen(): LinearLayout {
        val s = makeScreen()
        s.addView(
            makeHeading(
                "3 · Phone permissions",
                "Android blocks alarms that can't wake the phone. Grant all four so the alarm rings even on the lock screen."
            )
        )

        permSummary = TextView(this).apply {
            textSize = 15f
            paint.isFakeBoldText = true
            setPadding(0, 0, 0, dp(12))
        }
        s.addView(permSummary)

        val (notifCard, notifRow) = makePermissionCard(
            "Notifications",
            "Shows the monitoring notification and lets the alarm appear.",
            "Allow notifications"
        ) {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            } else {
                openAppSettings()
            }
        }
        permNotifRow = notifRow
        s.addView(notifCard)

        val (batteryCard, batteryRow) = makePermissionCard(
            "Battery unrestricted",
            "Stops Android killing monitoring in the background to save battery.",
            "Open battery settings"
        ) {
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
        }
        permBatteryRow = batteryRow
        s.addView(batteryCard)

        val (fsiCard, fsiRow) = makePermissionCard(
            "Full-screen notifications",
            "Lets the alarm take over the full screen when the phone is locked.",
            "Allow full-screen alerts"
        ) {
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
            }
        }
        permFsiRow = fsiRow
        s.addView(fsiCard)

        val (dndCard, dndRow) = makePermissionCard(
            "Do Not Disturb access",
            "Lets the alarm sound through Do Not Disturb / silent mode.",
            "Allow Do Not Disturb access"
        ) {
            try {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            } catch (_: Exception) {
                openAppSettings()
            }
        }
        permDndRow = dndRow
        s.addView(dndCard)

        s.addView(makeSecondaryButton("Re-check permissions") {
            refreshPermissionsUi()
            toast("Permissions refreshed")
        })

        s.addView(
            makeNoteCard(
                "On Samsung phones",
                "Also set this app's battery to Unrestricted and lock it in Recents, or One UI may stop monitoring."
            )
        )

        return s
    }

    private fun buildMonitorScreen(): LinearLayout {
        val s = makeScreen()
        s.addView(
            makeHeading(
                "4 · Monitor",
                "This is your dashboard. Start monitoring, then leave the app running."
            )
        )

        // Hero count card
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorPrimary, 20)
            elevation = dp(3).toFloat()
            setPadding(dp(20), dp(20), dp(20), dp(20))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        hero.addView(TextView(this).apply {
            text = "PENDING JOIN REQUESTS"
            textSize = 12f
            setTextColor(colorHeroSub)
            paint.isFakeBoldText = true
        })
        val countRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        heroCount = TextView(this).apply {
            textSize = 48f
            setTextColor(Color.WHITE)
            paint.isFakeBoldText = true
        }
        heroTarget = TextView(this).apply {
            textSize = 16f
            setTextColor(colorHeroSub)
            setPadding(dp(10), 0, 0, dp(10))
        }
        countRow.addView(heroCount)
        countRow.addView(heroTarget)
        hero.addView(countRow)

        heroProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(0x4DFFFFFF.toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10)
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(14)
            }
        }
        hero.addView(heroProgress)

        heroChannel = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            paint.isFakeBoldText = true
        }
        hero.addView(heroChannel)
        heroMeta = TextView(this).apply {
            textSize = 13f
            setTextColor(colorHeroSub)
            setPadding(0, dp(4), 0, 0)
        }
        hero.addView(heroMeta)
        s.addView(hero)

        // Monitoring on/off + setup checklist
        val monitorCard = makeCard()
        addCardTitle(monitorCard, "Monitoring")
        monitorStateText = TextView(this).apply {
            textSize = 17f
            paint.isFakeBoldText = true
            setPadding(0, dp(8), 0, 0)
        }
        monitorCard.addView(monitorStateText)
        monitorToggleButton = makePrimaryButton("Start monitoring") { toggleMonitoring() }
        monitorCard.addView(monitorToggleButton)
        monitorCard.addView(
            makeHelper("While ON, keep the monitoring notification alive and don't force-stop the app.")
        )
        monitorCard.addView(makeLabel("Setup checklist — tap to fix"))
        checkLoginRow = makeCheckRow { showScreen(0) }
        checkChannelRow = makeCheckRow { showScreen(1) }
        checkPermRow = makeCheckRow { showScreen(2) }
        monitorCard.addView(checkLoginRow)
        monitorCard.addView(checkChannelRow)
        monitorCard.addView(checkPermRow)
        s.addView(monitorCard)

        // Test & troubleshooting
        val testCard = makeCard()
        addCardTitle(testCard, "Test & troubleshooting", "Make sure the alarm is loud before relying on it.")
        val testRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        val testBtn = makeSecondaryButton("Test alarm") {
            AlarmTrigger.fire(this, Prefs.lastCount(this))
            appendLog("Test alarm fired")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { rightMargin = dp(6) }
        }
        val resetBtn = makeSecondaryButton("Reset alarm flag") {
            Prefs.setAlarmed(this, false)
            appendLog("Alarm flag reset — it can ring again on the next check")
            toast("Alarm flag reset")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { leftMargin = dp(6) }
        }
        testRow.addView(testBtn)
        testRow.addView(resetBtn)
        testCard.addView(testRow)
        testCard.addView(
            makeHelper("Reset lets the alarm ring again on the next check that hits the target.")
        )
        s.addView(testCard)

        // Activity log
        val logCard = makeCard()
        addCardTitle(logCard, "Activity log", "Latest events first. Copy this if something's wrong.")
        logText = TextView(this).apply {
            textSize = 12f
            setTextColor(colorText)
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
            background = roundedBg(colorLogBg, 12)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        logCard.addView(logText)
        val logRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        val copyBtn = makeSecondaryButton("Copy log") { copyLog() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { rightMargin = dp(6) }
        }
        val clearBtn = makeSecondaryButton("Clear log") {
            logLines.clear()
            renderLog()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { leftMargin = dp(6) }
        }
        logRow.addView(copyBtn)
        logRow.addView(clearBtn)
        logCard.addView(logRow)
        s.addView(logCard)

        return s
    }

    // ------------------------------------------------------------------
    // Actions
    // ------------------------------------------------------------------

    private fun attemptLogin() {
        var ok = true
        if (apiIdField.text.toString().trim().toIntOrNull() == null) {
            apiIdField.error = "API ID is numbers only"
            ok = false
        }
        if (apiHashField.text.isBlank()) {
            apiHashField.error = "API hash can't be empty"
            ok = false
        }
        val phone = phoneField.text.toString().trim()
        if (phone.isBlank()) {
            phoneField.error = "Enter your phone with country code"
            ok = false
        }
        if (!ok) {
            toast("Fill in API ID, API hash and phone")
            return
        }
        if (!saveSettingsFromFields(requireChannel = false)) return
        TdManager.start(this)
        TdManager.submitPhone(this, phone)
        appendLog("Requesting a login code for $phone…")
    }

    private fun submitCodeFromUi() {
        val code = codeField.text.toString().trim()
        if (code.isBlank()) {
            codeField.error = "Enter the code Telegram sent you"
            return
        }
        TdManager.submitCode(code)
        appendLog("Submitting login code…")
    }

    private fun submitPasswordFromUi() {
        val password = passwordField.text.toString()
        if (password.isBlank()) {
            passwordField.error = "Enter your 2FA password"
            return
        }
        TdManager.submitPassword(password)
        appendLog("Submitting 2FA password…")
    }

    private fun confirmLogout() {
        AlertDialog.Builder(this)
            .setTitle("Log out of Telegram?")
            .setMessage("You'll need to log in again with a code. Your channel and alarm settings stay saved.")
            .setPositiveButton("Log out") { _, _ ->
                TdManager.logout()
                appendLog("Logging out…")
                refreshAuthUi()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun saveAndCheckChannel() {
        if (!saveSettingsFromFields(requireChannel = true)) return
        refreshChannelUi()
        if (!TdManager.ready) {
            appendLog("Channel saved. Log in first (Step 1) to check it.")
            toast("Channel saved — log in first (Step 1)")
            showScreen(0)
            return
        }
        TdManager.resolveChannel(this)
    }

    private fun chooseFromMyChats() {
        if (!TdManager.ready) {
            toast("Log in first (Step 1)")
            showScreen(0)
            return
        }
        if (!saveSettingsFromFields(requireChannel = false)) return
        appendLog("Loading your chats…")
        TdManager.listChats(this)
    }

    private fun showChatPicker(chats: List<Pair<Long, String>>) {
        if (chats.isEmpty()) {
            toast("No chats found yet — make sure you're logged in")
            return
        }
        val labels = chats.map { "${it.second}\nID: ${it.first}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Choose your channel")
            .setItems(labels) { _, which ->
                val (id, title) = chats[which]
                channelField.setText(id.toString())
                if (saveSettingsFromFields(requireChannel = false)) {
                    Prefs.setChatTitle(this, title)
                    TdManager.resolveChannel(this)
                    appendLog("Selected channel: $title ($id)")
                    refreshChannelUi()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun toggleMonitoring() {
        if (PollService.isRunning) {
            stopService(Intent(this, PollService::class.java))
            appendLog("Monitoring stopped")
            refreshMonitorUi()
            return
        }
        if (!saveSettingsFromFields(requireChannel = false)) {
            showScreen(1)
            return
        }
        if (!TdManager.ready) {
            toast("Log in first (Step 1)")
            showScreen(0)
            return
        }
        if (Prefs.channel(this).isBlank()) {
            channelField.error = "Choose your channel first"
            toast("Choose your channel first (Step 2)")
            showScreen(1)
            return
        }
        ContextCompat.startForegroundService(this, Intent(this, PollService::class.java))
        appendLog("Monitoring started — keep the notification alive")
        refreshMonitorUi()
    }

    private fun onNextClicked() {
        when (currentScreen) {
            0 -> {
                if (TdManager.ready) {
                    showScreen(1)
                } else {
                    toast("Log in first to continue")
                    refreshAuthUi()
                }
            }
            1 -> {
                if (saveSettingsFromFields(requireChannel = true)) {
                    refreshChannelUi()
                    showScreen(2)
                }
            }
            2 -> showScreen(3)
        }
    }

    private fun openTelegramApiPage() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://my.telegram.org")))
        } catch (_: Exception) {
            toast("No browser found on this phone")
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

    private fun copyLog() {
        val cm = getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("JoinAlarm log", logLines.joinToString("\n")))
        toast("Log copied")
    }

    // ------------------------------------------------------------------
    // Refresh / state -> UI
    // ------------------------------------------------------------------

    private fun showScreen(index: Int) {
        currentScreen = index
        screens.forEachIndexed { idx, s ->
            s.visibility = if (idx == index) View.VISIBLE else View.GONE
        }
        when (index) {
            0 -> refreshAuthUi()
            1 -> refreshChannelUi()
            2 -> refreshPermissionsUi()
            3 -> refreshMonitorUi()
        }
        refreshStepTabs()
        backButton.visibility = if (index == 0) View.GONE else View.VISIBLE
        nextButton.visibility = if (index == 3) View.GONE else View.VISIBLE
        nextButton.text = when (index) {
            0 -> "Continue to channel →"
            1 -> "Continue to permissions →"
            2 -> "Continue to monitoring →"
            else -> "Done"
        }
    }

    private fun refreshAuthUi() {
        val ready = TdManager.ready
        val state = TdManager.authStateName
        setPill(
            headerPill,
            if (ready) "● Logged in" else "● Not logged in",
            if (ready) colorGreenBg else colorGreyBg,
            if (ready) colorGreen else colorMuted
        )
        credCard.visibility = if (ready) View.GONE else View.VISIBLE
        loggedInCard.visibility = if (ready) View.VISIBLE else View.GONE
        codeCard.visibility =
            if (!ready && state == "AuthorizationStateWaitCode") View.VISIBLE else View.GONE
        passwordCard.visibility =
            if (!ready && state == "AuthorizationStateWaitPassword") View.VISIBLE else View.GONE
        if (ready) {
            val phone = Prefs.phone(this)
            loggedInText.text = if (phone.isNotBlank()) "✓ Logged in as $phone" else "✓ Logged in"
        }
        refreshStepTabs()
    }

    private fun refreshChannelUi() {
        val chatId = Prefs.chatId(this)
        val title = Prefs.chatTitle(this)
        val raw = Prefs.channel(this)
        resolvedInfo.text = when {
            chatId != 0L -> "✓ ${title.ifBlank { raw.ifBlank { "Channel" } }}  ·  ID $chatId"
            raw.isNotBlank() -> "Saved: $raw — not checked yet"
            else -> "No channel chosen yet"
        }
        resolvedInfo.setTextColor(if (chatId != 0L) colorGreen else colorMuted)
        updateCountUi(Prefs.lastCount(this))
        refreshStepTabs()
    }

    private fun refreshPermissionsUi() {
        setPermUi(
            permNotifRow,
            granted = notifGranted(),
            notNeeded = Build.VERSION.SDK_INT < 33,
            actionLabel = "Allow notifications"
        )
        setPermUi(
            permBatteryRow,
            granted = batteryGranted(),
            notNeeded = false,
            actionLabel = "Open battery settings"
        )
        setPermUi(
            permFsiRow,
            granted = fsiGranted(),
            notNeeded = Build.VERSION.SDK_INT < 34,
            actionLabel = "Allow full-screen alerts"
        )
        setPermUi(
            permDndRow,
            granted = dndGranted(),
            notNeeded = false,
            actionLabel = "Allow Do Not Disturb access"
        )
        val c = grantedCount()
        permSummary.text = if (c == 4) {
            "✓ All 4 ready — the alarm can ring over other apps."
        } else {
            "⚠ $c of 4 ready — finish the rest so the alarm isn't blocked."
        }
        permSummary.setTextColor(if (c == 4) colorGreen else colorAmber)
        refreshStepTabs()
    }

    private fun refreshMonitorUi() {
        val running = PollService.isRunning
        monitorStateText.text = if (running) "● Monitoring ON" else "● Monitoring OFF"
        monitorStateText.setTextColor(if (running) colorGreen else colorMuted)
        monitorToggleButton.text = if (running) "Stop monitoring" else "Start monitoring"
        monitorToggleButton.background = roundedBg(if (running) colorRed else colorGreen, 14)
        monitorToggleButton.setTextColor(Color.WHITE)

        val ready = TdManager.ready
        checkLoginRow.text = if (ready) "✓ Logged in" else "✗ Not logged in — tap to fix  ›"
        checkLoginRow.setTextColor(if (ready) colorGreen else colorRed)
        checkLoginRow.background = roundedBg(if (ready) colorGreenBg else colorRedBg, 12)

        val rawChannel = Prefs.channel(this)
        val hasChannel = Prefs.chatId(this) != 0L || rawChannel.isNotBlank()
        val channelName = Prefs.chatTitle(this).ifBlank { rawChannel }
        checkChannelRow.text = if (hasChannel) {
            "✓ Channel: $channelName"
        } else {
            "✗ No channel yet — tap to choose  ›"
        }
        checkChannelRow.setTextColor(if (hasChannel) colorGreen else colorRed)
        checkChannelRow.background = roundedBg(if (hasChannel) colorGreenBg else colorRedBg, 12)

        val c = grantedCount()
        checkPermRow.text = if (c == 4) {
            "✓ All permissions ready"
        } else {
            "⚠ Permissions: $c of 4 ready — tap to fix  ›"
        }
        checkPermRow.setTextColor(if (c == 4) colorGreen else colorAmber)
        checkPermRow.background = roundedBg(if (c == 4) colorGreenBg else colorAmberBg, 12)

        updateCountUi(Prefs.lastCount(this))
        refreshStepTabs()
    }

    private fun refreshStepTabs() {
        if (stepPills.isEmpty()) return
        val done = listOf(
            TdManager.ready,
            Prefs.chatId(this) != 0L,
            allPermissionsGranted(),
            PollService.isRunning
        )
        stepPills.forEachIndexed { idx, pill ->
            pill.text = if (done[idx]) "✓ ${stepLabels[idx]}" else "${idx + 1} ${stepLabels[idx]}"
            when {
                idx == currentScreen -> {
                    pill.background = roundedBg(colorPrimary, 20)
                    pill.setTextColor(Color.WHITE)
                }
                done[idx] -> {
                    pill.background = roundedBg(colorGreenBg, 20)
                    pill.setTextColor(colorGreen)
                }
                else -> {
                    pill.background = roundedBg(Color.WHITE, 20, colorBorder)
                    pill.setTextColor(colorMuted)
                }
            }
        }
    }

    private fun updateCountUi(count: Int) {
        val typedTarget = targetField.text.toString().trim().toIntOrNull()
        val target = if (typedTarget != null && typedTarget > 0) typedTarget else Prefs.target(this)
        val pct = if (target > 0) {
            ((count.toLong() * 100L) / target.toLong()).toInt().coerceIn(0, 100)
        } else {
            0
        }
        heroCount.text = fmt(count)
        heroTarget.text = "/ ${fmt(target)}"
        heroProgress.progress = pct
        channelCountText.text = "Pending: ${fmt(count)} / ${fmt(target)}"
        channelProgress.progress = pct
        heroChannel.text = channelDisplay()
        val last = Prefs.lastCheckedAt(this)
        val lastText = if (last == 0L) {
            "Not checked yet"
        } else {
            "Last checked " + SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(last))
        }
        heroMeta.text = "$lastText · every ${Prefs.intervalSec(this)}s"
    }

    private fun channelDisplay(): String {
        val title = Prefs.chatTitle(this)
        if (title.isNotBlank()) return "Channel: $title"
        val raw = Prefs.channel(this)
        return if (raw.isNotBlank()) "Channel: $raw" else "No channel set yet"
    }

    private fun appendLog(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        logLines.add(0, "[$time] $message")
        while (logLines.size > 60) logLines.removeAt(logLines.size - 1)
        renderLog()
        bannerText.text = message
        val lower = message.lowercase(Locale.getDefault())
        val isError = lower.contains("failed") || lower.contains("error")
        bannerBox.background = roundedBg(if (isError) colorRedBg else colorInfoBg, 12)
        bannerText.setTextColor(if (isError) colorRed else colorText)
    }

    private fun renderLog() {
        if (!::logText.isInitialized) return
        logText.text = if (logLines.isEmpty()) {
            "No activity yet."
        } else {
            logLines.joinToString("\n")
        }
    }

    // ------------------------------------------------------------------
    // Permissions state
    // ------------------------------------------------------------------

    private fun notifGranted(): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun batteryGranted(): Boolean {
        val pm = getSystemService(PowerManager::class.java)
        return pm?.isIgnoringBatteryOptimizations(packageName) ?: false
    }

    private fun fsiGranted(): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        val nm = getSystemService(NotificationManager::class.java)
        return nm?.canUseFullScreenIntent() ?: false
    }

    private fun dndGranted(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        return nm?.isNotificationPolicyAccessGranted ?: false
    }

    private fun grantedCount(): Int =
        listOf(notifGranted(), batteryGranted(), fsiGranted(), dndGranted()).count { it }

    private fun allPermissionsGranted(): Boolean = grantedCount() == 4

    private fun setPermUi(row: PermRow, granted: Boolean, notNeeded: Boolean, actionLabel: String) {
        when {
            notNeeded -> {
                setPill(row.status, "Not needed", colorGreyBg, colorMuted)
                row.button.visibility = View.GONE
            }
            granted -> {
                setPill(row.status, "✓ Ready", colorGreenBg, colorGreen)
                row.button.visibility = View.VISIBLE
                row.button.text = "Granted ✓"
                row.button.isEnabled = false
            }
            else -> {
                setPill(row.status, "⚠ Needed", colorAmberBg, colorAmber)
                row.button.visibility = View.VISIBLE
                row.button.isEnabled = true
                row.button.text = actionLabel
            }
        }
    }

    // ------------------------------------------------------------------
    // Saving
    // ------------------------------------------------------------------

    private fun saveSettingsFromFields(requireChannel: Boolean): Boolean {
        val apiId = apiIdField.text.toString().trim().toIntOrNull()
        if (apiId == null) {
            apiIdField.error = "API ID is numbers only"
            apiIdField.requestFocus()
            toast("Enter your API ID")
            return false
        }
        if (apiHashField.text.isBlank()) {
            apiHashField.error = "API hash can't be empty"
            apiHashField.requestFocus()
            toast("Enter your API hash")
            return false
        }
        val target = targetField.text.toString().trim().toIntOrNull()
        if (target == null || target <= 0) {
            targetField.error = "Target must be above 0"
            targetField.requestFocus()
            toast("Target must be above 0")
            return false
        }
        if (requireChannel && channelField.text.isBlank()) {
            channelField.error = "Enter @username or chat ID"
            channelField.requestFocus()
            toast("Choose your channel first")
            return false
        }
        val intervalRaw = intervalField.text.toString().trim().toIntOrNull() ?: 60
        val interval = intervalRaw.coerceAtLeast(30)
        if (interval != intervalRaw) intervalField.setText(interval.toString())

        Prefs.saveSettings(
            this,
            apiId,
            apiHashField.text.toString(),
            phoneField.text.toString(),
            channelField.text.toString(),
            target,
            interval
        )
        updateCountUi(Prefs.lastCount(this))
        return true
    }

    // ------------------------------------------------------------------
    // Small view helpers
    // ------------------------------------------------------------------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun fmt(n: Int): String = NumberFormat.getNumberInstance().format(n.toLong())

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun roundedBg(color: Int, radiusDp: Int, strokeColor: Int? = null): android.graphics.drawable.GradientDrawable {
        return android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
            if (strokeColor != null) setStroke(dp(1), strokeColor)
        }
    }

    private fun makeScreen(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(28))
        visibility = View.GONE
    }

    private fun makeCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(18), dp(18), dp(18))
        background = roundedBg(colorCard, 16, colorBorder)
        elevation = dp(2).toFloat()
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(14) }
    }

    private fun makeNoteCard(title: String, body: String): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorAmberBg, 16)
            setPadding(dp(18), dp(16), dp(18), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        card.addView(TextView(this).apply {
            text = title
            textSize = 15f
            setTextColor(colorAmber)
            paint.isFakeBoldText = true
        })
        card.addView(TextView(this).apply {
            text = body
            textSize = 13f
            setTextColor(colorText)
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(6), 0, 0)
        })
        return card
    }

    private fun addCardTitle(card: LinearLayout, title: String, subtitle: String = "") {
        card.addView(TextView(this).apply {
            text = title
            textSize = 17f
            setTextColor(colorText)
            paint.isFakeBoldText = true
        })
        if (subtitle.isNotBlank()) card.addView(makeHelper(subtitle))
    }

    private fun makeHeading(title: String, sub: String): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(14))
        }
        box.addView(TextView(this).apply {
            text = title
            textSize = 20f
            setTextColor(colorText)
            paint.isFakeBoldText = true
        })
        box.addView(TextView(this).apply {
            text = sub
            textSize = 13f
            setTextColor(colorMuted)
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(4), 0, 0)
        })
        return box
    }

    private fun makeLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 15f
        setTextColor(colorText)
        paint.isFakeBoldText = true
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16) }
    }

    private fun makeHelper(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTextColor(colorMuted)
        setLineSpacing(0f, 1.2f)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4) }
    }

    private fun makeInput(hint: String, value: String, inputType: Int = InputType.TYPE_CLASS_TEXT): EditText =
        EditText(this).apply {
            this.hint = hint
            setText(value)
            this.inputType = inputType
            textSize = 16f
            setTextColor(colorText)
            setHintTextColor(colorMuted)
            background = roundedBg(Color.WHITE, 12, colorBorder)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }

    private fun baseButton(text: String, action: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 16f
        isAllCaps = false
        setOnClickListener { action() }
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) }
    }

    private fun makePrimaryButton(text: String, action: () -> Unit): Button =
        baseButton(text, action).apply {
            setTextColor(Color.WHITE)
            background = roundedBg(colorPrimary, 14)
            elevation = dp(2).toFloat()
        }

    private fun makeSecondaryButton(text: String, action: () -> Unit): Button =
        baseButton(text, action).apply {
            setTextColor(colorPrimary)
            background = roundedBg(Color.WHITE, 14, colorBorder)
        }

    private fun makeDangerButton(text: String, action: () -> Unit): Button =
        baseButton(text, action).apply {
            setTextColor(colorRed)
            background = roundedBg(Color.WHITE, 14, colorRedBg)
        }

    private fun makePill(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 12f
        paint.isFakeBoldText = true
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(5), dp(10), dp(5))
        background = roundedBg(colorGreyBg, 20)
        setTextColor(colorMuted)
    }

    private fun setPill(tv: TextView, text: String, bg: Int, fg: Int) {
        tv.text = text
        tv.background = roundedBg(bg, 20)
        tv.setTextColor(fg)
    }

    private fun makeStepPill(index: Int, label: String): TextView = TextView(this).apply {
        text = "${index + 1} $label"
        textSize = 11f
        paint.isFakeBoldText = true
        gravity = Gravity.CENTER
        setPadding(dp(6), dp(9), dp(6), dp(9))
        setOnClickListener { showScreen(index) }
        layoutParams = LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ).apply {
            leftMargin = dp(3)
            rightMargin = dp(3)
        }
    }

    private fun makeCheckRow(action: () -> Unit): TextView = TextView(this).apply {
        textSize = 14f
        paint.isFakeBoldText = true
        setPadding(dp(12), dp(11), dp(12), dp(11))
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) }
    }

    private fun makePermissionCard(
        title: String,
        desc: String,
        actionLabel: String,
        action: () -> Unit
    ): Pair<LinearLayout, PermRow> {
        val card = makeCard()
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(this).apply {
            text = title
            textSize = 16f
            setTextColor(colorText)
            paint.isFakeBoldText = true
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            )
        }
        val status = makePill("")
        topRow.addView(titleView)
        topRow.addView(status)
        card.addView(topRow)
        card.addView(makeHelper(desc))
        val btn = makeSecondaryButton(actionLabel, action)
        card.addView(btn)
        return card to PermRow(status, btn)
    }
}
