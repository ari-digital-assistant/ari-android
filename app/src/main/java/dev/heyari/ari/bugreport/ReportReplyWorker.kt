package dev.heyari.ari.bugreport

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.heyari.ari.data.SettingsRepository
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Tells a tester when someone replies to a bug report they filed. GitHub only
 * tells them if they go and look, and most never will.
 *
 * Asks heyari.dev rather than GitHub: the phone already talks to it to file
 * reports, so nobody new learns the tester's address, and the server leaves
 * bots' comments out of the count. A report the server no longer knows,
 * withdrawn or expired, is skipped.
 */
@HiltWorker
class ReportReplyWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val settings: SettingsRepository,
    private val client: BugReportClient,
    private val notifier: ReportReplyNotifier,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val check = client.checkReplies(settings.filedReports.first())
        check.replied.forEach { notifier.notify(it) }
        // Lower too, when a reply was deleted, so the next one still counts as new.
        check.changed.forEach { settings.setSeenReplies(it.reportId, it.seenReplies) }
        if (check.retry) {
            Log.w(TAG, "reply check failed, trying again later")
            return Result.retry()
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "ReportReplyWorker"
        private const val UNIQUE_NAME = "report-reply-check"

        /** Twice a day. `KEEP`, so an app update doesn't restart the clock. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<ReportReplyWorker>(12, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
