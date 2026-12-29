package com.safad.joinalarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Revives monitoring after reboot / app update, but only if the user had
 * explicitly left it ON (persisted flag). Uses BOOT_COMPLETED (delivered
 * after first unlock) rather than LOCKED_BOOT_COMPLETED, because credential
 * storage — SharedPreferences and the TDLib session files — is unavailable
 * before unlock.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != ACTION_QUICKBOOT_POWERON
        ) return

        val ctx = context.applicationContext
        if (!Prefs.monitoringEnabled(ctx)) return
        if (!Prefs.hasChannels(ctx)) return
        if (Prefs.apiId(ctx) == 0 || Prefs.apiHash(ctx).isBlank()) return

        val started = PollService.start(ctx)
        // If the system refuses the foreground-service start (background-start
        // restrictions on some Android/OEM builds), run the watchdog now: it
        // performs a direct check itself and retries the service start on the
        // next ticks. Otherwise the watchdog simply maintains the 5-min chain.
        if (started) {
            Watchdog.schedule(ctx)
        } else {
            Watchdog.schedule(ctx, delayMinutes = 0)
        }
    }

    private companion object {
        const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
    }
}
