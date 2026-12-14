package dev.akari.pulse.bridge.sync

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Daily aligned auto-sync.
 *
 * The existing [SyncScheduler.ensurePeriodic] already runs [UplinkWorker]
 * every 15 minutes, and [UplinkWorker] itself collects fresh phone-health
 * and vivo-private-health readings before uploading. This scheduler adds one
 * extra guarantee on top: a run aligned to every morning around 09:20
 * Asia/Shanghai (after the owner wakes up, before the assistant drains the
 * relay at 09:30), so last night's sleep summary is uploaded even if the
 * 15-minute periodic work was deferred by the OS overnight.
 */
object DailySyncScheduler {

    private const val UNIQUE_DAILY = "akari-pulse-daily-sync"
    private const val LOG_TAG = "AkariDailySync"

    // Flex window is the last 10 minutes of each 24h period, so with the
    // period ending at 09:25 the work runs between 09:15 and 09:25.
    private val TARGET_TIME: LocalTime = LocalTime.of(9, 25)
    private val ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    fun ensureDaily(context: Context) {
        val delay = delayUntilNextTarget()
        val work = PeriodicWorkRequestBuilder<UplinkWorker>(
            1, TimeUnit.DAYS,
            10, TimeUnit.MINUTES,
        )
            .setInitialDelay(delay)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        // UPDATE (not KEEP) so every app launch re-aligns the next run to
        // the coming 09:25 instead of drifting with install time.
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_DAILY,
            ExistingPeriodicWorkPolicy.UPDATE,
            work,
        )
        Log.i(LOG_TAG, "daily sync scheduled, first run in $delay")
    }

    private fun delayUntilNextTarget(): Duration {
        val now = ZonedDateTime.now(ZONE)
        var next = now.toLocalDate().atTime(TARGET_TIME).atZone(ZONE)
        if (!next.isAfter(now)) {
            next = next.plusDays(1)
        }
        return Duration.between(now, next)
    }
}
