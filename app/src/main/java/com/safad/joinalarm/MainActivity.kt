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
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private class PermRow(val status: TextView, val button: Button)

/**
 * Gated single-purpose screens — only one is ever visible:
 *  - not logged in          -> login only
 *  - logged in, no channel  -> add-channel only
 *  - channel added          -> monitor only (settings read-only until Edit is confirmed);
 *                              more channels can be added from the monitor screen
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
    private var selectedKey: String? = null
    private var lastChannelsSignature = ""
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
    private lateinit var channelsSection: LinearLayout
    private lateinit var channelsBox: LinearLayout
    private lateinit var addChannelField: EditText
    private lateinit var addTargetField: EditText
    private lateinit var summaryCard: LinearLayout
    private lateinit var summaryChannelValue: TextView
    private lateinit var summaryTargetValue: TextView
    private lateinit var summaryIntervalValue: TextView
    private lateinit var editCard: LinearLayout
    private lateinit var editScopeText: TextView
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

        override fun onCount(chatId: Long, count: Int) {
            runOnUiThread {
                // Rebuilds the channel list on the monitor screen; the hero
                // follows the selected channel (see refreshMonitor).
                if (::screens.isInitialized) refreshUi()
            }
        }

        override fun onChats(chats: List<Pair<Long, String>>) {
            runOnUiThread { showChatPicker(chats) }
        }

        override fun onAuthState(stateName: String, ready: Boolean) {
            runOnUiThread { refreshUi() }
        }

        override fun onChannelResolved(success: Boolean) {
            runOnUiThread { refreshUi() }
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

        TdManager.addListener(tdListener)
        val hasCreds = Prefs.apiId(this) != 0 && Prefs.apiHash(this).isNotBlank()
        if (hasCreds) TdManager.start(this)

        // Auto-resume: if monitoring was left ON before the process died
        // (reboot, OEM kill, force-stop cleared by this very launch), restart
        // it instead of silently showing OFF and waiting for a manual tap.
        // No TdManager.ready requirement here: the persisted session becomes
        // ready asynchronously and the poll loop handles "not ready yet".
        if (hasCreds && Prefs.monitoringEnabled(this) && Prefs.hasChannels(this)) {
            if (PollService.start(this)) {
                Watchdog.schedule(this)
            } else {
                Watchdog.schedule(this, delayMinutes = 0)
            }
        }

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
        // Only unregister this UI listener; PollService/watchdog keep theirs.
        TdManager.removeListener(tdListener)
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
            Prefs.hasChannels(this) -> scrMonitor
            else -> scrSetup
        }
        screens.forEachIndexed { i, s ->
            s.visibility = if (i == idx) View.VISIBLE else View.GONE
        }
        if (idx != lastScreen) {
            // Entering the setup screen (no channels yet): fresh first-channel
            // fields, keeping the saved global check interval.
            if (idx == scrSetup && ::channelField.isInitialized) {
                channelField.setText("")
                targetField.setText("1000")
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
                "Pick the channel/group where you're an admin. The alarm watches its pending join requests. You can add more channels later, each with its own target."
            )
        )

        val card = makeCard()

        card.addView(makeLabel("Channel"))
        channelField = makeInput("@yourchannel or -1001234567890", "")
        card.addView(channelField)
        card.addView(makeHelper("Public: @username. Private: use the pick list below."))
        card.addView(makeSecondaryButton("Choose from my chats…") {
            chooseFromMyChats(channelField)
        })

        card.addView(makeLabel("Ring when pending requests reach"))
        targetField = makeInput(
            "1000",
            "1000",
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

        // Monitored channels: one card per channel, each with its own
        // target/alarm state; tapping a card views it in the hero above.
        channelsSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val channelsCard = makeCard()
        addCardTitle(
            channelsCard,
            "Monitored channels",
            "Each channel rings independently at its own target."
        )
        channelsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        channelsCard.addView(channelsBox)
        channelsSection.addView(channelsCard)

        // Add another channel (same fields as the first-channel setup screen).
        val addCard = makeCard()
        addCardTitle(addCard, "Add another channel")
        addCard.addView(makeLabel("Channel"))
        addChannelField = makeInput("@yourchannel or -1001234567890", "")
        addCard.addView(addChannelField)
        addCard.addView(makeHelper("Public: @username. Private: use the pick list below."))
        addCard.addView(makeSecondaryButton("Choose from my chats…") {
            chooseFromMyChats(addChannelField)
        })
        addCard.addView(makeLabel("Ring when pending requests reach"))
        addTargetField = makeInput("1000", "1000", InputType.TYPE_CLASS_NUMBER)
        addCard.addView(addTargetField)
        addCard.addView(makePrimaryButton("Add channel") { addAnotherChannel() })
        channelsSection.addView(addCard)
        s.addView(channelsSection)

        // Read-only settings summary (+ Edit, which asks for confirmation first)
        summaryCard = makeCard()
        val summaryTitleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val summaryTitle = TextView(this).apply {
            text = "Channels & alarm"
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

        val (channelRow, channelValue) = makeSettingRow("Channels")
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
        editScopeText = makeHelper("")
        editCard.addView(editScopeText)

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
                selectedChannel()?.let { ch ->
                    AlarmTrigger.fire(this@MainActivity, ch.lastCount, ch.target, ch.displayName)
                } ?: AlarmTrigger.fire(this@MainActivity, 0, 1000, "")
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
        channelsSection.visibility = if (editing) View.GONE else View.VISIBLE

        val channels = Prefs.channels(this)
        val selected = selectedChannel()
        summaryChannelValue.text = if (channels.size == 1) {
            selected?.displayName ?: "Not set"
        } else {
            "${channels.size} channels"
        }
        summaryTargetValue.text = selected?.let { "${fmt(it.target)} pending" } ?: "—"
        summaryIntervalValue.text = "${Prefs.intervalSec(this)}s"

        rebuildChannelList()

        updateCountUi()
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

    /** The channel shown in the hero: the tapped one, defaulting to the first. */
    private fun selectedChannel(): ChannelAlert? {
        val channels = Prefs.channels(this)
        if (channels.isEmpty()) {
            selectedKey = null
            return null
        }
        val found = channels.firstOrNull { it.input.equals(selectedKey, ignoreCase = true) }
        val selected = found ?: channels.first()
        selectedKey = selected.input
        return selected
    }

    private fun selectChannel(input: String) {
        selectedKey = input
        refreshUi()
    }

    private fun updateCountUi() {
        if (!::heroCount.isInitialized) return
        val channel = selectedChannel()
        if (channel == null) {
            heroCount.text = "0"
            heroTarget.text = ""
            heroProgress.progress = 0
            heroChannel.text = "Channel: Not set"
            heroMeta.text = "Add a channel to start monitoring"
            return
        }
        val pct = if (channel.target > 0) {
            ((channel.lastCount.toLong() * 100L) / channel.target.toLong()).toInt().coerceIn(0, 100)
        } else {
            0
        }
        heroCount.text = fmt(channel.lastCount)
        heroTarget.text = "/ ${fmt(channel.target)}"
        heroProgress.progress = pct
        heroChannel.text = channelDisplay(channel)
        val lastText = if (channel.lastCheckedAt == 0L) {
            if (channel.chatId == 0L) "Not resolved yet" else "Not checked yet"
        } else {
            "Last checked " +
                SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(channel.lastCheckedAt))
        }
        heroMeta.text = "$lastText · every ${Prefs.intervalSec(this)}s"
    }

    private fun channelDisplay(channel: ChannelAlert): String {
        val name = "Channel: ${channel.displayName}"
        return if (channel.chatId == 0L) "$name (not resolved yet)" else name
    }

    // ------------------------------------------------------------------
    // Monitored-channel list (one card per channel)
    // ------------------------------------------------------------------

    private fun rebuildChannelList() {
        if (!::channelsBox.isInitialized) return
        val channels = Prefs.channels(this)
        val selected = selectedChannel()
        val signature = (selected?.input ?: "") + "|" + channels.joinToString(";") {
            "${it.input}|${it.chatId}|${it.title}|${it.target}|${it.lastCount}|${it.lastCheckedAt}|${it.alarmed}"
        }
        if (signature == lastChannelsSignature && channelsBox.childCount > 0) return
        lastChannelsSignature = signature
        channelsBox.removeAllViews()
        if (channels.isEmpty()) {
            channelsBox.addView(TextView(this).apply {
                text = "No channels yet."
                textSize = 14f
                setTextColor(colorMuted)
            })
            return
        }
        channels.forEach { channel ->
            val isSelected = selected != null && selected.input.equals(channel.input, ignoreCase = true)
            channelsBox.addView(makeChannelCard(channel, isSelected))
        }
    }

    private fun makeChannelCard(channel: ChannelAlert, isSelected: Boolean): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorBg, 12, colorBorder)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            setOnClickListener { selectChannel(channel.input) }
        }

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(this).apply {
            text = channel.displayName
            textSize = 16f
            setTextColor(colorText)
            paint.isFakeBoldText = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val status = makePill("")
        when {
            channel.chatId == 0L -> setPill(status, "Not resolved", colorAmberBg, colorAmber)
            channel.alarmed -> setPill(status, "● Alarm hit", colorRedBg, colorRed)
            else -> setPill(status, "Watching", colorGreenBg, colorGreen)
        }
        titleRow.addView(titleView)
        titleRow.addView(status)
        card.addView(titleRow)

        val subline = buildString {
            if (channel.title.isNotBlank() && channel.input != channel.title) append(channel.input)
            if (channel.chatId != 0L) {
                if (isNotEmpty()) append("  ·  ")
                append("ID $channel.chatId")
            }
        }
        if (subline.isNotBlank()) {
            card.addView(TextView(this).apply {
                text = subline
                textSize = 12f
                setTextColor(colorMuted)
                setPadding(0, dp(2), 0, 0)
            })
        }

        val pct = if (channel.target > 0) {
            ((channel.lastCount.toLong() * 100L) / channel.target.toLong()).toInt().coerceIn(0, 100)
        } else {
            0
        }
        card.addView(TextView(this).apply {
            text = "${fmt(channel.lastCount)} / ${fmt(channel.target)} pending"
            textSize = 14f
            setTextColor(colorText)
            setPadding(0, dp(8), 0, 0)
        })
        card.addView(
            ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = pct
                progressTintList = ColorStateList.valueOf(colorPrimary)
                backgroundTintList = ColorStateList.valueOf(colorGreyBg)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(8)
                ).apply { topMargin = dp(6) }
            }
        )
        val lastText = if (channel.lastCheckedAt == 0L) {
            "Not checked yet"
        } else {
            "Last checked " +
                SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(channel.lastCheckedAt))
        }
        card.addView(TextView(this).apply {
            text = lastText
            textSize = 12f
            setTextColor(colorMuted)
            setPadding(0, dp(4), 0, 0)
        })

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        val viewBtn = makeSecondaryButton(if (isSelected) "Viewing ✓" else "View") {
            selectChannel(channel.input)
        }.apply {
            isEnabled = !isSelected
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { rightMargin = dp(6) }
        }
        val removeBtn = makeSecondaryButton("Remove") {
            confirmRemoveChannel(channel)
        }.apply {
            setTextColor(colorRed)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { leftMargin = dp(6) }
        }
        buttonRow.addView(viewBtn)
        buttonRow.addView(removeBtn)
        card.addView(buttonRow)
        return card
    }

    private fun confirmRemoveChannel(channel: ChannelAlert) {
        AlertDialog.Builder(this)
            .setTitle("Remove channel?")
            .setMessage(
                "${channel.displayName} will stop being monitored and its alarm " +
                    "target (${fmt(channel.target)} pending) will be deleted."
            )
            .setPositiveButton("Remove") { _, _ ->
                val wasAlarmed = channel.alarmed
                Prefs.removeChannel(this, channel.input)
                if (channel.input.equals(selectedKey, ignoreCase = true)) selectedKey = null
                if (wasAlarmed) AlarmTrigger.cancel(this)
                lastChannelsSignature = ""
                appendLog("Removed channel ${channel.displayName}")
                refreshUi()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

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
        // Keep any previously saved channels/targets/interval untouched.
        Prefs.saveCredentials(this, apiId, apiHashField.text.toString(), phone)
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
                // Stop monitoring/watchdog too, or the poll loop would spin
                // forever against the now-logged-out session.
                PollService.stop(this)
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
        if (duplicateChannel(channel, channelField) != null) return
        val target = parseTarget(targetField) ?: return
        val interval = parseInterval(intervalField)

        val added = Prefs.addChannel(this, channel, target, pickedTitleFor(channelField))
        pickedChatId = 0L
        pickedChatTitle = ""
        Prefs.setInterval(this, interval)
        selectedKey = added.input
        lastChannelsSignature = ""
        appendLog("Adding channel ${added.displayName}…")
        TdManager.resolveChannel(this, added.input)
        refreshUi()
    }

    /** Adds another monitored channel from the monitor screen. */
    private fun addAnotherChannel() {
        val channel = addChannelField.text.toString().trim()
        if (channel.isBlank()) {
            addChannelField.error = "Enter @username or chat ID"
            addChannelField.requestFocus()
            toast("Enter a channel first")
            return
        }
        if (duplicateChannel(channel, addChannelField) != null) return
        val target = parseTarget(addTargetField) ?: return

        val added = Prefs.addChannel(this, channel, target, pickedTitleFor(addChannelField))
        pickedChatId = 0L
        pickedChatTitle = ""
        addChannelField.setText("")
        addTargetField.setText("1000")
        selectedKey = added.input
        lastChannelsSignature = ""
        appendLog("Adding channel ${added.displayName}…")
        TdManager.resolveChannel(this, added.input)
        refreshUi()
    }

    /** Returns the already-monitored channel for this input, if any (and flags the field). */
    private fun duplicateChannel(input: String, field: EditText): ChannelAlert? {
        val byInput = Prefs.findChannelByInput(this, input)
        val numeric = input.trim().toLongOrNull()
        val duplicate = byInput ?: numeric?.let { Prefs.findChannelByChatId(this, it) }
        if (duplicate != null) {
            field.error = "Already monitored"
            field.requestFocus()
            toast("${duplicate.displayName} is already monitored — remove it first to re-add")
        }
        return duplicate
    }

    /** Title picked from "my chats" for this field, if the field still holds that chat ID. */
    private fun pickedTitleFor(field: EditText): String =
        if (pickedChatId != 0L &&
            field.text.toString().trim() == pickedChatId.toString() &&
            pickedChatTitle.isNotBlank()
        ) pickedChatTitle else ""

    // ------------------------------------------------------------------
    // Monitor: start/stop + confirmed editing
    // ------------------------------------------------------------------

    private fun toggleMonitoring() {
        if (PollService.isRunning) {
            // Clears the persisted flag + cancels watchdog first, so nothing
            // (boot receiver / watchdog / auto-resume) revives it afterwards.
            PollService.stop(this)
            appendLog("Monitoring stopped")
        } else {
            if (!TdManager.ready) {
                toast("Log in first")
                return
            }
            if (!Prefs.hasChannels(this)) {
                toast("Add a channel first")
                return
            }
            // Persist intent BEFORE starting: if the process dies right after,
            // boot/watchdog/auto-resume still know monitoring should be on.
            Prefs.setMonitoringEnabled(this, true)
            if (PollService.start(this)) {
                Watchdog.schedule(this)
                appendLog("Monitoring started — keep the notification alive")
            } else {
                Prefs.setMonitoringEnabled(this, false)
                toast("Couldn't start monitoring — check battery settings for this app")
                appendLog("Monitoring start refused by the system")
                return
            }
        }
        refreshUi()
    }

    private fun confirmEnterEdit() {
        AlertDialog.Builder(this)
            .setTitle("Edit settings?")
            .setMessage("The selected channel, its target and the check interval will become editable. Other channels are untouched. Nothing changes until you tap Save changes and confirm the summary.")
            .setPositiveButton("Edit settings") { _, _ -> openEditForm() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openEditForm() {
        val selected = selectedChannel()
        if (selected == null) {
            toast("Add a channel first")
            return
        }
        editScopeText.text = "Editing: ${selected.displayName} — target and interval are per-channel / global as labelled."
        editChannelField.setText(selected.input)
        editTargetField.setText(selected.target.toString())
        editIntervalField.setText(Prefs.intervalSec(this).toString())
        pickedChatId = 0L
        pickedChatTitle = ""
        editing = true
        refreshUi()
    }

    private fun confirmSaveEdit() {
        val selected = selectedChannel()
        if (selected == null) {
            toast("Add a channel first")
            return
        }
        val channel = editChannelField.text.toString().trim()
        if (channel.isBlank()) {
            editChannelField.error = "Enter @username or chat ID"
            editChannelField.requestFocus()
            toast("Enter your channel first")
            return
        }
        val channelChanged = !channel.equals(selected.input, ignoreCase = true)
        if (channelChanged) {
            val clash = Prefs.channels(this).firstOrNull {
                !it.input.equals(selected.input, ignoreCase = true) &&
                    (it.input.equals(channel, ignoreCase = true) ||
                        (channel.toLongOrNull() != null && it.chatId == channel.toLongOrNull()))
            }
            if (clash != null) {
                editChannelField.error = "Already monitored"
                editChannelField.requestFocus()
                toast("${clash.displayName} is already monitored — pick a different channel")
                return
            }
        }
        val target = parseTarget(editTargetField) ?: return
        val interval = parseInterval(editIntervalField)

        val oldChannel = selected.input
        val oldTarget = selected.target
        val oldInterval = Prefs.intervalSec(this)
        val lines = mutableListOf<String>()
        if (channelChanged) {
            lines.add("Channel: ${selected.displayName} → $channel")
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
                applyEdit(selected.input, channel, target, interval, changedChannel = channelChanged)
            }
            .setNegativeButton("Keep editing", null)
            .show()
    }

    private fun applyEdit(
        oldInput: String,
        channel: String,
        target: Int,
        interval: Int,
        changedChannel: Boolean
    ) {
        if (changedChannel) {
            val updated = Prefs.updateChannelInput(
                this, oldInput, channel, target, pickedTitleFor(editChannelField)
            )
            pickedChatId = 0L
            pickedChatTitle = ""
            selectedKey = updated?.input ?: channel
        } else {
            Prefs.updateChannelTarget(this, oldInput, target)
            selectedKey = oldInput
        }
        Prefs.setInterval(this, interval)
        editing = false
        lastChannelsSignature = ""
        appendLog("Settings saved")
        if (changedChannel) {
            TdManager.resolveChannel(this, channel)
        }
        refreshUi()
    }

    private fun confirmCancelEdit() {
        val selected = selectedChannel()
        val dirty = selected != null && (
            !editChannelField.text.toString().trim().equals(selected.input, ignoreCase = true) ||
                editTargetField.text.toString().trim().toIntOrNull() != selected.target ||
                editIntervalField.text.toString().trim().toIntOrNull() != Prefs.intervalSec(this)
            )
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
