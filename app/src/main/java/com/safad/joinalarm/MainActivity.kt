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

/**
 * Gated single-purpose screens — only one is ever visible:
 *  - not logged in          -> login only
 *  - logged in, no channel  -> add-channel only
 *  - channel added          -> monitor only (settings read-only until Edit is confirmed)
 *  - permissions            -> only reachable from the monitor screen
 */
class MainActivity : Activity() {

    // ---- palette (Telegram-ish) ----
    private val colorBg = 0xFFF5F7FA.toInt()
    private val colorCard = 0xFFFFFFFF.toInt()
    private val colorPrimary = 0xFF229ED9.toInt()
    private val colorPrimaryDark = 0xFF1479B5.toInt()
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

    private val scrLogin = 0
    private val scrSetup = 1
    private val scrMonitor = 2
    private val scrPermissions = 3

    private val logLines = mutableListOf<String>()
    private var lastScreen = -1
    private var showPermissions = false
    private var editing = false
    private var logExpanded = false
    private var channelTransition = false
    private var transitionToMonitor = false
    private var pickerField: EditText? = null
    private var pickedChatId = 0L
    private var pickedChatTitle = ""

    private lateinit var screens: List<LinearLayout>
    private lateinit var bannerBox: LinearLayout
    private lateinit var bannerText: TextView

    // Login
    private lateinit var apiIdField: EditText
    private lateinit var apiHashField: EditText
    private lateinit var phoneField: EditText
    private lateinit var codeField: EditText
    private lateinit var passwordField: EditText
    private lateinit var codeCard: LinearLayout
    private lateinit var passwordCard: LinearLayout

    // Add channel (setup)
    private lateinit var channelField: EditText
    private lateinit var targetField: EditText
    private lateinit var intervalField: EditText

    // Monitor
    private lateinit var heroCount: TextView
    private lateinit var heroTarget: TextView
    private lateinit var heroChannel: TextView
    private lateinit var heroMeta: TextView
    private lateinit var heroProgress: ProgressBar
    private lateinit var monitorStateText: TextView
    private lateinit var monitorToggleButton: Button
    private lateinit var permWarnRow: TextView
    private lateinit var summaryCard: LinearLayout
    private lateinit var summaryChannelValue: TextView
    private lateinit var summaryTargetValue: TextView
    private lateinit var summaryIntervalValue: TextView
    private lateinit var editCard: LinearLayout
    private lateinit var editChannelField: EditText
    private lateinit var editTargetField: EditText
    private lateinit var editIntervalField: EditText
    private lateinit var linksRow: LinearLayout
    private lateinit var logCard: LinearLayout
    private lateinit var logText: TextView

    // Permissions
    private lateinit var permSummary: TextView
    private lateinit var permNotifRow: PermRow
    private lateinit var permBatteryRow: PermRow
    private lateinit var permFsiRow: PermRow
    private lateinit var permDndRow: PermRow

    private val tdListener = object : TdManager.Listener {
        override fun onStatus(text: String) {
            runOnUiThread {
                appendLog(text)
                refreshUi()
            }
        }

        override fun onCount(count: Int) {
            runOnUiThread { updateCountUi(count) }
        }

        override fun onChats(chats: List<Pair<Long, String>>) {
            runOnUiThread { showChatPicker(chats) }
        }

        override fun onAuthState(stateName: String, ready: Boolean) {
            runOnUiThread { refreshUi() }
        }

        override fun onChannelResolved(success: Boolean) {
            runOnUiThread {
                if (channelTransition) {
                    channelTransition = false
                    transitionToMonitor = false
                }
                refreshUi()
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

        // Slim header: name only. The visible screen says everything else.
        root.addView(TextView(this).apply {
            text = "JoinAlarm"
            textSize = 20f
            setTextColor(colorText)
            paint.isFakeBoldText = true
            setBackgroundColor(Color.WHITE)
            setPadding(dp(20), dp(14), dp(20), dp(14))
            elevation = dp(2).toFloat()
        })

        // Latest message, one line.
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
                topMargin = dp(12)
                bottomMargin = dp(4)
            }
        }
        bannerText = TextView(this).apply {
            text = "Welcome."
            textSize = 13f
            setTextColor(colorText)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        bannerBox.addView(bannerText)
        root.addView(bannerBox)

        // One scroll container; exactly one screen visible at a time.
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
            buildSetupScreen(),
            buildMonitorScreen(),
            buildPermissionsScreen()
        )
        screens.forEach { screensBox.addView(it) }
        scroll.addView(screensBox)
        root.addView(scroll)

        setContentView(root)

        TdManager.listener = tdListener
        val hasCreds = Prefs.apiId(this) != 0 && Prefs.apiHash(this).isNotBlank()
        if (hasCreds) TdManager.start(this)

        refreshUi()
        appendLog(
            if (hasCreds) "Restored your saved settings"
            else "Log in to Telegram to get started"
        )
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1) refreshUi()
    }

    override fun onDestroy() {
        if (TdManager.listener === tdListener) {
            TdManager.listener = null
        }
        super.onDestroy()
    }

    // ------------------------------------------------------------------
    // Screen selection
    // ------------------------------------------------------------------

    private fun refreshUi() {
        if (!::screens.isInitialized) return
        val idx = when {
            showPermissions -> scrPermissions
            !TdManager.ready -> scrLogin
            Prefs.chatId(this) != 0L -> scrMonitor
            channelTransition && transitionToMonitor -> scrMonitor
            else -> scrSetup
        }
        screens.forEachIndexed { i, s ->
            s.visibility = if (i == idx) View.VISIBLE else View.GONE
        }
        if (idx != lastScreen) {
            // Entering the setup screen: show the saved values (e.g. after a
            // failed channel resolve bounced the user back here).
            if (idx == scrSetup && ::channelField.isInitialized) {
                channelField.setText(Prefs.channel(this))
                targetField.setText(Prefs.target(this).toString())
                intervalField.setText(Prefs.intervalSec(this).toString())
            }
            lastScreen = idx
        }
        when (idx) {
            scrLogin -> refreshLogin()
            scrMonitor -> refreshMonitor()
            scrPermissions -> refreshPermissions()
            else -> Unit
        }
    }

    private fun refreshLogin() {
        val state = TdManager.authStateName
        codeCard.visibility =
            if (state == "AuthorizationStateWaitCode") View.VISIBLE else View.GONE
        passwordCard.visibility =
            if (state == "AuthorizationStateWaitPassword") View.VISIBLE else View.GONE
    }

    // ------------------------------------------------------------------
    // Login screen (only shown until login succeeds)
    // ------------------------------------------------------------------

    private fun buildLoginScreen(): LinearLayout {
        val s = makeScreen()
        s.addView(
            makeHeading(
                "Log in to Telegram",
                "Sign in as yourself — no bot. Telegram sends a code to your Telegram app or SMS."
            )
        )

        val card = makeCard()
        addCardTitle(card, "Telegram API credentials")

        card.addView(makeLabel("API ID"))
        apiIdField = makeInput(
            "e.g. 12345678",
            if (Prefs.apiId(this) == 0) "" else Prefs.apiId(this).toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        card.addView(apiIdField)

        card.addView(makeLabel("API hash"))
        apiHashField = makeInput(
            "Long string from my.telegram.org",
            Prefs.apiHash(this),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        )
        card.addView(apiHashField)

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
        card.addView(showHash)

        card.addView(makeLabel("Phone number"))
        phoneField = makeInput(
            "+91 98765 43210",
            Prefs.phone(this),
            InputType.TYPE_CLASS_PHONE
        )
        card.addView(phoneField)
        card.addView(makeHelper("Include your country code."))

        card.addView(makePrimaryButton("Send login code") { attemptLogin() })
        card.addView(
            makeLink("Get API ID & hash from my.telegram.org ↗", colorPrimaryDark) {
                openTelegramApiPage()
            }
        )
        s.addView(card)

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

        return s
    }

    // ------------------------------------------------------------------
    // Add-channel screen (only shown after login, before a channel is added)
    // ------------------------------------------------------------------

    private fun buildSetupScreen(): LinearLayout {
        val s = makeScreen()
        s.addView(
            makeHeading(
                "Add a channel to monitor",
                "Pick the channel/group where you're an admin. The alarm watches its pending join requests."
            )
        )

        val card = makeCard()

        card.addView(makeLabel("Channel"))
        channelField = makeInput("@yourchannel or -1001234567890", Prefs.channel(this))
        card.addView(channelField)
        card.addView(makeHelper("Public: @username. Private: use the pick list below."))
        card.addView(makeSecondaryButton("Choose from my chats…") {
            chooseFromMyChats(channelField)
        })

        card.addView(makeLabel("Ring when pending requests reach"))
        targetField = makeInput(
            "1000",
            Prefs.target(this).toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        card.addView(targetField)

        card.addView(makeLabel("Check every (seconds)"))
        intervalField = makeInput(
            "60",
            Prefs.intervalSec(this).toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        card.addView(intervalField)
        card.addView(makeIntervalChips(intervalField))

        card.addView(makePrimaryButton("Add channel & continue") { addChannel() })
        s.addView(card)

        s.addView(
            makeLink("Log out", colorRed) { confirmLogout() }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
        )

        return s
    }

    // ------------------------------------------------------------------
    // Monitor screen (only shown after a channel is added)
    // ------------------------------------------------------------------

    private fun buildMonitorScreen(): LinearLayout {
        val s = makeScreen()

        // Count hero
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorPrimary, 20)
            elevation = dp(3).toFloat()
            setPadding(dp(20), dp(20), dp(20), dp(20))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(14)
            }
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

        // Monitoring on/off
        val monitorCard = makeCard()
        monitorStateText = TextView(this).apply {
            textSize = 16f
            paint.isFakeBoldText = true
        }
        monitorCard.addView(monitorStateText)
        monitorToggleButton = makePrimaryButton("Start monitoring") { toggleMonitoring() }
        monitorCard.addView(monitorToggleButton)
        s.addView(monitorCard)

        // Only appears when a permission is missing.
        permWarnRow = TextView(this).apply {
            text = "⚠ Permissions needed for the alarm — tap to fix  ›"
            textSize = 14f
            setTextColor(colorAmber)
            paint.isFakeBoldText = true
            background = roundedBg(colorAmberBg, 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnClickListener {
                showPermissions = true
                refreshUi()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        s.addView(permWarnRow)

        // Read-only settings summary (+ Edit, which asks for confirmation first)
        summaryCard = makeCard()
        val summaryTitleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val summaryTitle = TextView(this).apply {
            text = "Channel & alarm"
            textSize = 17f
            setTextColor(colorText)
            paint.isFakeBoldText = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val editLink = makeLink("Edit", colorPrimaryDark) { confirmEnterEdit() }.apply {
            setPadding(dp(16), dp(8), dp(4), dp(8))
        }
        summaryTitleRow.addView(summaryTitle)
        summaryTitleRow.addView(editLink)
        summaryCard.addView(summaryTitleRow)

        val (channelRow, channelValue) = makeSettingRow("Channel")
        summaryChannelValue = channelValue
        summaryCard.addView(channelRow)
        val (targetRow, targetValue) = makeSettingRow("Target")
        summaryTargetValue = targetValue
        summaryCard.addView(targetRow)
        val (intervalRow, intervalValue) = makeSettingRow("Check every")
        summaryIntervalValue = intervalValue
        summaryCard.addView(intervalRow)
        s.addView(summaryCard)

        // Edit form (only after Edit is confirmed; Save asks again with a summary)
        editCard = makeCard().apply { visibility = View.GONE }
        addCardTitle(editCard, "Edit settings", "Nothing changes until you confirm Save.")

        editCard.addView(makeLabel("Channel"))
        editChannelField = makeInput("@yourchannel or -1001234567890", "")
        editCard.addView(editChannelField)
        editCard.addView(makeSecondaryButton("Choose from my chats…") {
            chooseFromMyChats(editChannelField)
        })

        editCard.addView(makeLabel("Ring when pending requests reach"))
        editTargetField = makeInput("1000", "", InputType.TYPE_CLASS_NUMBER)
        editCard.addView(editTargetField)

        editCard.addView(makeLabel("Check every (seconds)"))
        editIntervalField = makeInput("60", "", InputType.TYPE_CLASS_NUMBER)
        editCard.addView(editIntervalField)
        editCard.addView(makeIntervalChips(editIntervalField))

        editCard.addView(makePrimaryButton("Save changes…") { confirmSaveEdit() })
        editCard.addView(makeSecondaryButton("Cancel") { confirmCancelEdit() })
        s.addView(editCard)

        // Small secondary links
        linksRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
                bottomMargin = dp(10)
            }
        }
        linksRow.addView(
            makeRowLink("Test alarm", colorPrimary) {
                AlarmTrigger.fire(this@MainActivity, Prefs.lastCount(this@MainActivity))
                appendLog("Test alarm fired")
            }
        )
        linksRow.addView(
            makeRowLink("Permissions", colorPrimary) {
                showPermissions = true
                refreshUi()
            }
        )
        linksRow.addView(
            makeRowLink("Activity", colorPrimary) {
                logExpanded = !logExpanded
                refreshUi()
            }
        )
        linksRow.addView(makeRowLink("Log out", colorRed) { confirmLogout() })
        s.addView(linksRow)

        // Activity log, collapsed unless opened from the links row.
        logCard = makeCard().apply { visibility = View.GONE }
        addCardTitle(logCard, "Activity log")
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
    // Permissions screen (only reachable from the monitor screen)
    // ------------------------------------------------------------------

    private fun buildPermissionsScreen(): LinearLayout {
        val s = makeScreen()
        s.addView(
            makeLink("‹ Back to monitor", colorPrimaryDark) {
                showPermissions = false
                refreshUi()
            }.apply {
                gravity = Gravity.START
                setPadding(0, dp(8), dp(12), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
        )
        s.addView(
            makeHeading(
                "Phone permissions",
                "Android blocks alarms that can't wake the phone. Grant all four so the alarm rings on the lock screen."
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
            refreshUi()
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

    // ------------------------------------------------------------------
    // Refresh (visible screen only; never rewrites what the user is typing)
    // ------------------------------------------------------------------

    private fun refreshMonitor() {
        val running = PollService.isRunning
        monitorStateText.text = if (running) "● Monitoring ON" else "● Monitoring OFF"
        monitorStateText.setTextColor(if (running) colorGreen else colorMuted)
        monitorToggleButton.text = if (running) "Stop monitoring" else "Start monitoring"
        monitorToggleButton.background = roundedBg(if (running) colorRed else colorGreen, 14)
        monitorToggleButton.setTextColor(Color.WHITE)
        monitorToggleButton.visibility = if (editing) View.GONE else View.VISIBLE

        permWarnRow.visibility =
            if (!editing && grantedCount() < 4) View.VISIBLE else View.GONE

        summaryCard.visibility = if (editing) View.GONE else View.VISIBLE
        editCard.visibility = if (editing) View.VISIBLE else View.GONE
        linksRow.visibility = if (editing) View.GONE else View.VISIBLE
        logCard.visibility = if (logExpanded && !editing) View.VISIBLE else View.GONE

        summaryChannelValue.text = channelName()
        summaryTargetValue.text = "${fmt(Prefs.target(this))} pending"
        summaryIntervalValue.text = "${Prefs.intervalSec(this)}s"

        updateCountUi(Prefs.lastCount(this))
    }

    private fun refreshPermissions() {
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
    }

    private fun updateCountUi(count: Int) {
        if (!::heroCount.isInitialized) return
        val target = Prefs.target(this)
        val pct = if (target > 0) {
            ((count.toLong() * 100L) / target.toLong()).toInt().coerceIn(0, 100)
        } else {
            0
        }
        heroCount.text = fmt(count)
        heroTarget.text = "/ ${fmt(target)}"
        heroProgress.progress = pct
        heroChannel.text = channelDisplay()
        val last = Prefs.lastCheckedAt(this)
        val lastText = if (last == 0L) {
            "Not checked yet"
        } else {
            "Last checked " + SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(last))
        }
        heroMeta.text = "$lastText · every ${Prefs.intervalSec(this)}s"
    }

    private fun channelName(): String {
        val title = Prefs.chatTitle(this)
        if (title.isNotBlank()) return title
        return Prefs.channel(this).ifBlank { "Not set" }
    }

    private fun channelDisplay(): String = "Channel: ${channelName()}"

    // ------------------------------------------------------------------
    // Login actions
    // ------------------------------------------------------------------

    private fun attemptLogin() {
        var ok = true
        val apiId = apiIdField.text.toString().trim().toIntOrNull()
        if (apiId == null) {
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
        if (!ok || apiId == null) {
            toast("Fill in API ID, API hash and phone")
            return
        }
        // Keep any previously saved channel/target/interval untouched.
        Prefs.saveSettings(
            this,
            apiId,
            apiHashField.text.toString(),
            phone,
            Prefs.channel(this),
            Prefs.target(this),
            Prefs.intervalSec(this)
        )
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
                showPermissions = false
                editing = false
                logExpanded = false
                channelTransition = false
                transitionToMonitor = false
                TdManager.logout()
                appendLog("Logging out…")
                refreshUi()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ------------------------------------------------------------------
    // Add-channel actions
    // ------------------------------------------------------------------

    private fun addChannel() {
        val channel = channelField.text.toString().trim()
        if (channel.isBlank()) {
            channelField.error = "Enter @username or chat ID"
            channelField.requestFocus()
            toast("Enter your channel first")
            return
        }
        val target = parseTarget(targetField) ?: return
        val interval = parseInterval(intervalField)

        persistChannelSettings(channel, target, interval, channelField)
        channelTransition = true
        transitionToMonitor = false
        appendLog("Adding channel $channel…")
        TdManager.resolveChannel(this)
        refreshUi()
    }

    // ------------------------------------------------------------------
    // Monitor: start/stop + confirmed editing
    // ------------------------------------------------------------------

    private fun toggleMonitoring() {
        if (PollService.isRunning) {
            stopService(Intent(this, PollService::class.java))
            appendLog("Monitoring stopped")
        } else {
            if (!TdManager.ready) {
                toast("Log in first")
                return
            }
            if (Prefs.channel(this).isBlank()) {
                toast("Add a channel first")
                return
            }
            ContextCompat.startForegroundService(this, Intent(this, PollService::class.java))
            appendLog("Monitoring started — keep the notification alive")
        }
        refreshUi()
    }

    private fun confirmEnterEdit() {
        AlertDialog.Builder(this)
            .setTitle("Edit settings?")
            .setMessage("Channel, target and check interval will become editable. Nothing changes until you tap Save changes and confirm the summary.")
            .setPositiveButton("Edit settings") { _, _ -> openEditForm() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openEditForm() {
        editChannelField.setText(Prefs.channel(this))
        editTargetField.setText(Prefs.target(this).toString())
        editIntervalField.setText(Prefs.intervalSec(this).toString())
        pickedChatId = 0L
        pickedChatTitle = ""
        editing = true
        refreshUi()
    }

    private fun confirmSaveEdit() {
        val channel = editChannelField.text.toString().trim()
        if (channel.isBlank()) {
            editChannelField.error = "Enter @username or chat ID"
            editChannelField.requestFocus()
            toast("Enter your channel first")
            return
        }
        val target = parseTarget(editTargetField) ?: return
        val interval = parseInterval(editIntervalField)

        val oldChannel = Prefs.channel(this)
        val oldTarget = Prefs.target(this)
        val oldInterval = Prefs.intervalSec(this)
        val lines = mutableListOf<String>()
        if (channel != oldChannel) {
            lines.add("Channel: ${channelName()} → $channel")
        }
        if (target != oldTarget) {
            lines.add("Target: ${fmt(oldTarget)} → ${fmt(target)} pending")
        }
        if (interval != oldInterval) {
            lines.add("Check every: ${oldInterval}s → ${interval}s")
        }
        if (lines.isEmpty()) {
            editing = false
            toast("No changes")
            refreshUi()
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Save changes?")
            .setMessage(lines.joinToString("\n") + "\n\nApply these changes?")
            .setPositiveButton("Save changes") { _, _ ->
                applyEdit(channel, target, interval, changedChannel = channel != oldChannel)
            }
            .setNegativeButton("Keep editing", null)
            .show()
    }

    private fun applyEdit(channel: String, target: Int, interval: Int, changedChannel: Boolean) {
        persistChannelSettings(channel, target, interval, editChannelField)
        editing = false
        appendLog("Settings saved")
        if (changedChannel) {
            // Chat ID is cleared by saveSettings; stay on Monitor while the
            // new channel resolves (refreshUi honours channelTransition).
            channelTransition = true
            transitionToMonitor = true
            TdManager.resolveChannel(this)
        }
        refreshUi()
    }

    private fun confirmCancelEdit() {
        val dirty = editChannelField.text.toString().trim() != Prefs.channel(this) ||
            editTargetField.text.toString().trim().toIntOrNull() != Prefs.target(this) ||
            editIntervalField.text.toString().trim().toIntOrNull() != Prefs.intervalSec(this)
        if (!dirty) {
            editing = false
            refreshUi()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Discard changes?")
            .setMessage("Your edits haven't been saved yet.")
            .setPositiveButton("Discard") { _, _ ->
                editing = false
                refreshUi()
            }
            .setNegativeButton("Keep editing", null)
            .show()
    }

    // ------------------------------------------------------------------
    // Chat picker
    // ------------------------------------------------------------------

    private fun chooseFromMyChats(field: EditText) {
        if (!TdManager.ready) {
            toast("Log in first")
            return
        }
        pickerField = field
        appendLog("Loading your chats…")
        TdManager.listChats(this)
    }

    private fun showChatPicker(chats: List<Pair<Long, String>>) {
        val field = pickerField ?: return
        if (chats.isEmpty()) {
            toast("No chats found yet")
            return
        }
        val labels = chats.map { "${it.second}\nID: ${it.first}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Choose your channel")
            .setItems(labels) { _, which ->
                val (id, title) = chats[which]
                field.setText(id.toString())
                pickedChatId = id
                pickedChatTitle = title
                appendLog("Selected channel: $title ($id) — tap Add/Save to apply")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ------------------------------------------------------------------
    // Validation + persistence helpers
    // ------------------------------------------------------------------

    private fun parseTarget(field: EditText): Int? {
        val target = field.text.toString().trim().toIntOrNull()
        if (target == null || target <= 0) {
            field.error = "Target must be above 0"
            field.requestFocus()
            toast("Target must be above 0")
            return null
        }
        return target
    }

    private fun parseInterval(field: EditText): Int {
        val raw = field.text.toString().trim().toIntOrNull() ?: 60
        val interval = raw.coerceAtLeast(30)
        if (interval != raw) field.setText(interval.toString())
        return interval
    }

    private fun persistChannelSettings(
        channel: String,
        target: Int,
        interval: Int,
        sourceField: EditText
    ) {
        Prefs.saveSettings(
            this,
            Prefs.apiId(this),
            Prefs.apiHash(this),
            Prefs.phone(this),
            channel,
            target,
            interval
        )
        // If the channel came from the picker, keep its human-readable title.
        if (pickedChatId != 0L &&
            sourceField.text.toString().trim() == pickedChatId.toString() &&
            pickedChatTitle.isNotBlank()
        ) {
            Prefs.setChatTitle(this, pickedChatTitle)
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
    // Log / banner / misc actions
    // ------------------------------------------------------------------

    private fun appendLog(message: String) {
        if (!::bannerText.isInitialized) return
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

    private fun copyLog() {
        val cm = getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("JoinAlarm log", logLines.joinToString("\n")))
        toast("Log copied")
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

    // ------------------------------------------------------------------
    // Small view helpers
    // ------------------------------------------------------------------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun fmt(n: Int): String = NumberFormat.getNumberInstance().format(n.toLong())

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun roundedBg(
        color: Int,
        radiusDp: Int,
        strokeColor: Int? = null
    ): android.graphics.drawable.GradientDrawable {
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

    private fun makeInput(
        hint: String,
        value: String,
        inputType: Int = InputType.TYPE_CLASS_TEXT
    ): EditText = EditText(this).apply {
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

    private fun makeLink(text: String, color: Int, action: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 14f
            setTextColor(color)
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { action() }
        }

    private fun makeRowLink(text: String, color: Int, action: () -> Unit): TextView =
        makeLink(text, color, action).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            )
        }

    private fun makeSettingRow(label: String): Pair<LinearLayout, TextView> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        val labelView = TextView(this).apply {
            text = label
            textSize = 13f
            setTextColor(colorMuted)
            layoutParams = LinearLayout.LayoutParams(dp(110), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val valueView = TextView(this).apply {
            textSize = 15f
            setTextColor(colorText)
            paint.isFakeBoldText = true
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(labelView)
        row.addView(valueView)
        return row to valueView
    }

    private fun makeIntervalChips(field: EditText): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        listOf(30, 60, 120, 300).forEach { secs ->
            val label = if (secs < 60) "$secs sec" else "${secs / 60} min"
            val chip = makeSecondaryButton(label) {
                field.setText(secs.toString())
            }.apply {
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                ).apply {
                    leftMargin = dp(4)
                    rightMargin = dp(4)
                }
            }
            row.addView(chip)
        }
        return row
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
