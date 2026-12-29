package com.safad.joinalarm

import android.content.Context
import android.os.PowerManager
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Dead-man's switch for PollService killing.
 *
 * WorkManager's PeriodicWorkRequest has a hard 15-minute minimum interval,
 * so instead this is a self-rescheduling OneTimeWorkRequest chain with a
 * 5-minute delay: each run enqueues the next one. WorkManager persists the
 * chain across process death and reboot (unless the app is force-stopped,
 * where Android blocks everything by design).
 *
 * Each run:
 *  - monitoring off / nothing configured -> stop the chain.
 *  - PollService not running -> try to restart the foreground service AND do
 *    a direct TDLib check in this worker, so the check happens even if the
 *    system refuses the background FGS start.
 *  - PollService running but data stale (wedged handler / dead TDLib session)
 *    -> direct check.
 *  - healthy -> do nothing.
 */
object Watchdog {
    const val INTERVAL_MINUTES = 5L
    private const val UNIQUE_NAME = "join_alarm_watchdog"

    /** (Re)start the chain, replacing any pending run. Default: first run in [INTERVAL_MINUTES]. */
    fun schedule(ctx: Context, delayMinutes: Long = INTERVAL_MINUTES) {
        enqueue(ctx, delayMinutes, ExistingWorkPolicy.REPLACE)
    }

    /** Enqueue the next tick from inside the worker, appended after this run. */
    fun scheduleNext(ctx: Context) {
        enqueue(ctx, INTERVAL_MINUTES, ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    fun cancel(ctx: Context) {
        try {
            WorkManager.getInstance(ctx.applicationContext).cancelUniqueWork(UNIQUE_NAME)
        } catch (_: Exception) {
        }
    }

    private fun enqueue(ctx: Context, delayMinutes: Long, policy: ExistingWorkPolicy) {
        try {
            val request = OneTimeWorkRequestBuilder<WatchdogWorker>()
                .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(ctx.applicationContext)
                .enqueueUniqueWork(UNIQUE_NAME, policy, request)
        } catch (_: Exception) {
            // WorkManager unavailable (shouldn't happen); service itself is primary.
        }
    }
}

class WatchdogWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {

    override fun doWork(): Result {
        try {
            if (!Prefs.monitoringEnabled(applicationContext)) return Result.success()
            if (!Prefs.hasChannels(applicationContext) ||
                Prefs.apiId(applicationContext) == 0 ||
                Prefs.apiHash(applicationContext).isBlank()
            ) return Result.success()

            val serviceRunning = PollService.isRunning
            if (!serviceRunning) {
                // Best effort: system may refuse background FGS starts; the
                // direct check below covers us regardless.
                PollService.start(applicationContext)
            }
            if (!serviceRunning || isDataStale()) {
                directCheck()
            }
            return Result.success()
        } catch (_: Exception) {
            // Swallow: retrying immediately would spin; the chain below keeps cadence.
            return Result.success()
        } finally {
            if (Prefs.monitoringEnabled(applicationContext)) {
                Watchdog.scheduleNext(applicationContext)
            }
        }
    }

    /** True if no channel has a fresh count (wedged poller / dead session). */
    private fun isDataStale(): Boolean {
        val last = Prefs.channels(applicationContext).maxOfOrNull { it.lastCheckedAt } ?: 0L
        if (last == 0L) return true
        val thresholdMs = maxOf(3L * Prefs.intervalSec(applicationContext) * 1000L, 5 * 60 * 1000L)
        return System.currentTimeMillis() - last > thresholdMs
    }

    /**
     * Start TDLib (if needed) and wait, bounded, for a real count to arrive.
     * Alarm firing happens inside TdManager.onCount, so this also raises the
     * alarm even when PollService itself could not be restarted.
     */
    private fun directCheck() {
        val ctx = applicationContext
        val readyLatch = CountDownLatch(1)
        val countLatch = CountDownLatch(1)
        val listener = object : TdManager.Listener {
            override fun onStatus(text: String) {}
            override fun onCount(chatId: Long, count: Int) {
                countLatch.countDown()
            }
            override fun onAuthState(stateName: String, ready: Boolean) {
                if (ready) readyLatch.countDown()
            }
        }
        TdManager.addListener(listener)

        val wakeLock = applicationContext.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JoinAlarm:watchdog")
            ?.apply {
                setReferenceCounted(false)
                acquire(90_000L)
            }
        try {
            TdManager.start(ctx)
            if (!TdManager.ready) {
                readyLatch.await(20, TimeUnit.SECONDS)
            }
            if (TdManager.ready) {
                TdManager.checkNow()
                countLatch.await(20, TimeUnit.SECONDS)
            }
            // Not ready (needs login code etc.): nothing more we can do here;
            // the service notification / UI surfaces that state.
        } catch (_: InterruptedException) {
            // Work cancelled/replaced externally.
        } catch (_: Exception) {
        } finally {
            TdManager.removeListener(listener)
            try {
                if (wakeLock?.isHeld == true) wakeLock.release()
            } catch (_: Exception) {
            }
        }
    }
}
